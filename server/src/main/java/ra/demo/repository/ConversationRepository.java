package ra.demo.repository;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ra.demo.model.entity.Conversation;

import java.util.List;
import java.util.Optional;

public interface ConversationRepository extends JpaRepository<Conversation, Long> {

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    Optional<Conversation> findLockedById(Long id);

    @EntityGraph(attributePaths = {"tenant", "landlord", "room"})
    @Query("""
        select c from Conversation c
        where (c.tenant.id = :userId and coalesce(c.deletedByTenant, false) = false)
           or (c.landlord.id = :userId and coalesce(c.deletedByLandlord, false) = false)
        order by c.updatedAt desc, c.id desc
        """)
    List<Conversation> findAllByUserIdOrderByUpdatedAtDesc(@Param("userId") Long userId);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Conversation c WHERE c.tenant.id = :tenantId AND c.landlord.id = :landlordId AND c.room.id = :roomId")
    Optional<Conversation> findByTenantAndLandlordAndRoom(@Param("tenantId") Long tenantId, @Param("landlordId") Long landlordId, @Param("roomId") Long roomId);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        select c from Conversation c where c.room is null
          and ((c.tenant.id = :a and c.landlord.id = :b) or (c.tenant.id = :b and c.landlord.id = :a))
        order by c.updatedAt desc, c.id desc
        """)
    List<Conversation> generalBetween(@Param("a") Long a, @Param("b") Long b, Pageable limit);
}
