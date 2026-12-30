package ra.demo.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.*;
import ra.demo.model.entity.SavedRoomSearch;

public interface SavedRoomSearchRepository extends JpaRepository<SavedRoomSearch,Long> {
    List<SavedRoomSearch> findByTenantIdOrderByIdDesc(Long id);
    @Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    Optional<SavedRoomSearch> findLockedById(Long id);
    @Query("select s.id from SavedRoomSearch s where s.nextCheck <= :now order by s.nextCheck,s.id")
    List<Long> dueIds(Instant now, org.springframework.data.domain.Pageable page);
}
