package io.github.abdallahalhiary.wardadmissions.staff.infrastructure;

import static io.github.abdallahalhiary.wardadmissions.platform.persistence.Rows.uuid;

import io.github.abdallahalhiary.wardadmissions.shared.domain.ConflictException;
import io.github.abdallahalhiary.wardadmissions.shared.domain.NotFoundException;
import io.github.abdallahalhiary.wardadmissions.staff.application.StaffRepository;
import io.github.abdallahalhiary.wardadmissions.staff.domain.Role;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffMember;
import io.github.abdallahalhiary.wardadmissions.ward.domain.WardId;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Staff members with their ward assignments, read in one query (assignments aggregated into an array). The password
 * hash column is never read here: credentials stay in the authentication adapter (Stage 4).
 */
public final class JdbcStaffRepository implements StaffRepository {

    private static final String SELECT = """
            select s.id, s.username, s.display_name, s.role, s.active, s.version,
                   coalesce(array_agg(w.ward_id) filter (where w.ward_id is not null), '{}') as wards
              from staff_member s left join staff_ward w on w.staff_id = s.id
            """;

    private final JdbcClient jdbc;

    public JdbcStaffRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<StaffMember> findById(StaffId id) {
        return jdbc.sql(SELECT + " where s.id = ? group by s.id")
                .param(id.value())
                .query(JdbcStaffRepository::map)
                .optional();
    }

    @Override
    public Optional<StaffMember> findByUsername(String username) {
        return jdbc.sql(SELECT + " where s.username = ? group by s.id")
                .param(username)
                .query(JdbcStaffRepository::map)
                .optional();
    }

    @Override
    public List<StaffMember> all() {
        return jdbc.sql(SELECT + " group by s.id order by s.username")
                .query(JdbcStaffRepository::map)
                .list();
    }

    @Override
    public void insert(StaffMember s) {
        jdbc.sql("""
                        insert into staff_member (id, username, display_name, role, active, version)
                        values (?, ?, ?, ?, ?, ?)""")
                .params(s.id().value(), s.username(), s.displayName(), s.role().name(), s.active(), s.version())
                .update();
        replaceWards(s);
    }

    @Override
    public StaffMember update(StaffMember s) {
        int updated = jdbc.sql("""
                        update staff_member set display_name = ?, role = ?, active = ?, version = version + 1
                         where id = ? and version = ?""")
                .params(s.displayName(), s.role().name(), s.active(), s.id().value(), s.version())
                .update();
        if (updated != 1) {
            StaffMember current = findById(s.id()).orElseThrow(() -> new NotFoundException("staff member", s.id()));
            throw ConflictException.staleVersion("staff member", s.id(), s.version(), current.version());
        }
        replaceWards(s);
        return s.withVersion(s.version() + 1);
    }

    @Override
    public StaffMember lock(StaffId id) {
        jdbc.sql("select id from staff_member where id = ? for update")
                .param(id.value())
                .query(UUID.class)
                .optional()
                .orElseThrow(() -> new NotFoundException("staff member", id));
        return findById(id).orElseThrow();
    }

    /** Ward assignments are a set: delete the ones no longer present, insert the new ones. */
    private void replaceWards(StaffMember s) {
        UUID[] wards = s.wards().stream().map(WardId::value).toArray(UUID[]::new);
        jdbc.sql("delete from staff_ward where staff_id = ? and not (ward_id = any (?))")
                .param(s.id().value())
                .param(wards)
                .update();
        jdbc.sql("""
                        insert into staff_ward (staff_id, ward_id)
                        select ?, w from unnest(?::uuid[]) as w on conflict do nothing""").param(s.id().value()).param(wards).update();
    }

    static StaffMember map(ResultSet rs, int row) throws SQLException {
        Array array = rs.getArray("wards");
        Set<WardId> wards = Arrays.stream((Object[]) array.getArray())
                .map(o -> new WardId((UUID) o))
                .collect(Collectors.toUnmodifiableSet());
        return new StaffMember(
                new StaffId(uuid(rs, "id")),
                rs.getString("username"),
                rs.getString("display_name"),
                Role.valueOf(rs.getString("role")),
                rs.getBoolean("active"),
                wards,
                rs.getLong("version"));
    }
}
