package ra.demo.repository;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.*;
import ra.demo.model.entity.RoomWait;

public interface RoomWaitRepository extends JpaRepository<RoomWait,Long> {
    Optional<RoomWait> findByTenantIdAndRoomId(Long tenant,Long room);
    long countByTenantId(Long tenant);
    @Query("select distinct w.room.id from RoomWait w")
    List<Long> roomIds();

    @EntityGraph(attributePaths={"room","room.landlord"})
    List<RoomWait> findByTenantIdOrderByIdDesc(Long tenant);
    @EntityGraph(attributePaths="tenant")
    List<RoomWait> findByRoomIdOrderById(Long room);
    interface Position {
        Long getTicketId();
        long getPlace();
    }

    @Query("""
        select w.id as ticketId, count(a.id) + 1 as place
        from RoomWait w left join RoomWait a
          on a.room.id = w.room.id and a.notifiedAt is null and a.id < w.id
        where w.tenant.id = :tenant and w.notifiedAt is null
        group by w.id
        """)
    List<Position> positions(Long tenant);
    long countByRoomIdAndNotifiedAtIsNullAndIdLessThan(Long room,Long id);
}
