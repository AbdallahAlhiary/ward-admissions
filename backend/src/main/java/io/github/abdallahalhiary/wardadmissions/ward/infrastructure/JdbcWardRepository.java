package io.github.abdallahalhiary.wardadmissions.ward.infrastructure;

import static io.github.abdallahalhiary.wardadmissions.platform.persistence.Rows.uuid;

import io.github.abdallahalhiary.wardadmissions.shared.domain.ConflictException;
import io.github.abdallahalhiary.wardadmissions.shared.domain.NotFoundException;
import io.github.abdallahalhiary.wardadmissions.ward.application.WardRepository;
import io.github.abdallahalhiary.wardadmissions.ward.domain.Bed;
import io.github.abdallahalhiary.wardadmissions.ward.domain.BedId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.BedStatus;
import io.github.abdallahalhiary.wardadmissions.ward.domain.Room;
import io.github.abdallahalhiary.wardadmissions.ward.domain.RoomId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.Ward;
import io.github.abdallahalhiary.wardadmissions.ward.domain.WardId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

public final class JdbcWardRepository implements WardRepository {

    private static final String BED_COLUMNS =
            "b.id, b.ward_id, b.room_id, b.label, b.status, b.out_of_service_reason, b.version";

    private final JdbcClient jdbc;

    public JdbcWardRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void insertWard(Ward w) {
        jdbc.sql("insert into ward (id, code, name, active) values (?, ?, ?, ?)")
                .params(w.id().value(), w.code(), w.name(), w.active())
                .update();
    }

    @Override
    public Optional<Ward> findWard(WardId id) {
        return jdbc.sql("select id, code, name, active from ward where id = ?")
                .param(id.value())
                .query(JdbcWardRepository::mapWard)
                .optional();
    }

    @Override
    public Optional<Ward> findWardByCode(String code) {
        return jdbc.sql("select id, code, name, active from ward where code = ?")
                .param(code)
                .query(JdbcWardRepository::mapWard)
                .optional();
    }

    @Override
    public List<Ward> allWards() {
        return jdbc.sql("select id, code, name, active from ward order by code")
                .query(JdbcWardRepository::mapWard)
                .list();
    }

    @Override
    public void insertRoom(Room r) {
        jdbc.sql("insert into room (id, ward_id, name) values (?, ?, ?)")
                .params(r.id().value(), r.wardId().value(), r.name())
                .update();
    }

    @Override
    public Optional<Room> findRoom(RoomId id) {
        return jdbc.sql("select id, ward_id, name from room where id = ?")
                .param(id.value())
                .query(JdbcWardRepository::mapRoom)
                .optional();
    }

    @Override
    public List<Room> roomsInWard(WardId ward) {
        return jdbc.sql("select id, ward_id, name from room where ward_id = ? order by name")
                .param(ward.value())
                .query(JdbcWardRepository::mapRoom)
                .list();
    }

    @Override
    public void insertBed(Bed b) {
        jdbc.sql("""
                        insert into bed (id, ward_id, room_id, label, status, out_of_service_reason, version)
                        values (?, ?, ?, ?, ?, ?, ?)""")
                .params(
                        b.id().value(),
                        b.wardId().value(),
                        b.roomId().value(),
                        b.label(),
                        b.status().name(),
                        b.outOfServiceReason(),
                        b.version())
                .update();
    }

    @Override
    public Optional<Bed> findBed(BedId id) {
        return jdbc.sql("select " + BED_COLUMNS + " from bed b where b.id = ?")
                .param(id.value())
                .query(JdbcWardRepository::mapBed)
                .optional();
    }

    @Override
    public List<Bed> bedsInWard(WardId ward) {
        return jdbc.sql("select " + BED_COLUMNS + " from bed b where b.ward_id = ? order by b.label")
                .param(ward.value())
                .query(JdbcWardRepository::mapBed)
                .list();
    }

    @Override
    public Bed updateBed(Bed b) {
        int updated = jdbc.sql("""
                        update bed set status = ?, out_of_service_reason = ?, version = version + 1
                         where id = ? and version = ?""")
                .params(b.status().name(), b.outOfServiceReason(), b.id().value(), b.version())
                .update();
        if (updated != 1) {
            Bed current = findBed(b.id()).orElseThrow(() -> new NotFoundException("bed", b.id()));
            throw ConflictException.staleVersion("bed", b.id(), b.version(), current.version());
        }
        return b.withVersion(b.version() + 1);
    }

    @Override
    public Bed lockBed(BedId id) {
        return jdbc.sql("select " + BED_COLUMNS + " from bed b where b.id = ? for update")
                .param(id.value())
                .query(JdbcWardRepository::mapBed)
                .optional()
                .orElseThrow(() -> new NotFoundException("bed", id));
    }

    /**
     * ADR 0003: pick a candidate that looks free in this statement's snapshot, skipping beds other transactions hold;
     * then, holding the lock, check occupancy again in a new statement (which sees anything committed while we waited).
     * A bed that turned out to be taken is skipped and the next one is tried.
     */
    @Override
    public Optional<Bed> lockAnyFreeBed(WardId ward) {
        List<UUID> skipped = new ArrayList<>();
        while (true) {
            Optional<Bed> candidate = jdbc.sql("select " + BED_COLUMNS + """
                             from bed b
                            where b.ward_id = ? and b.status = 'IN_SERVICE'
                              and b.id <> all (?::uuid[])
                              and not exists (select 1 from bed_stay s where s.bed_id = b.id and s.ended_at is null)
                            order by b.label
                            limit 1
                            for update of b skip locked""")
                    .param(ward.value())
                    .param(skipped.toArray(UUID[]::new))
                    .query(JdbcWardRepository::mapBed)
                    .optional();
            if (candidate.isEmpty()) {
                return Optional.empty();
            }
            Bed bed = candidate.get();
            boolean occupied = jdbc.sql("select exists (select 1 from bed_stay where bed_id = ? and ended_at is null)")
                    .param(bed.id().value())
                    .query(Boolean.class)
                    .single();
            if (!occupied) {
                return Optional.of(bed);
            }
            skipped.add(bed.id().value());
        }
    }

    static Ward mapWard(ResultSet rs, int row) throws SQLException {
        return new Ward(
                new WardId(uuid(rs, "id")), rs.getString("code"), rs.getString("name"), rs.getBoolean("active"));
    }

    static Room mapRoom(ResultSet rs, int row) throws SQLException {
        return new Room(new RoomId(uuid(rs, "id")), new WardId(uuid(rs, "ward_id")), rs.getString("name"));
    }

    static Bed mapBed(ResultSet rs, int row) throws SQLException {
        return new Bed(
                new BedId(uuid(rs, "id")),
                new WardId(uuid(rs, "ward_id")),
                new RoomId(uuid(rs, "room_id")),
                rs.getString("label"),
                BedStatus.valueOf(rs.getString("status")),
                rs.getString("out_of_service_reason"),
                rs.getLong("version"));
    }
}
