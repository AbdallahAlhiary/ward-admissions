package io.github.abdallahalhiary.wardadmissions.ward.application;

import io.github.abdallahalhiary.wardadmissions.ward.domain.Bed;
import io.github.abdallahalhiary.wardadmissions.ward.domain.BedId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.Room;
import io.github.abdallahalhiary.wardadmissions.ward.domain.RoomId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.Ward;
import io.github.abdallahalhiary.wardadmissions.ward.domain.WardId;
import java.util.List;
import java.util.Optional;

public interface WardRepository {

    void insertWard(Ward ward);

    Optional<Ward> findWard(WardId id);

    Optional<Ward> findWardByCode(String code);

    List<Ward> allWards();

    void insertRoom(Room room);

    Optional<Room> findRoom(RoomId id);

    List<Room> roomsInWard(WardId ward);

    void insertBed(Bed bed);

    Optional<Bed> findBed(BedId id);

    List<Bed> bedsInWard(WardId ward);

    /** Stores the change if the stored version still equals {@code bed.version()}; returns it with version + 1. */
    Bed updateBed(Bed bed);

    /** Locks one bed row for the rest of the transaction ({@code SELECT ... FOR UPDATE}). */
    Bed lockBed(BedId id);

    /**
     * Finds and locks one in-service bed on the ward that no active admission occupies. Beds other transactions have
     * locked are skipped rather than waited for ({@code FOR UPDATE SKIP LOCKED}), and occupancy is checked again after
     * the lock is taken; see ADR 0003. Empty when the ward is full.
     */
    Optional<Bed> lockAnyFreeBed(WardId ward);
}
