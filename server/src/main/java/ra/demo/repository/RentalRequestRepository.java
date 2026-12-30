package ra.demo.repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import ra.demo.model.entity.RentalRequest;
import ra.demo.model.entity.Room;
import ra.demo.model.entity.User;
import ra.demo.model.enums.RequestStatus;

@Repository
public interface RentalRequestRepository extends JpaRepository<RentalRequest, Long> {
    @Query("""
        select count(r.landlordCancelledAt) as hits, count(r) as total from RentalRequest r
        where r.room.landlord.id = :owner and r.depositConfirmedAt >= :since
            and coalesce(r.room.sampleListing,false) = false
        """)
    RequestOutcomeRepository.Counts paidCancellations(@Param("owner") Long owner,
            @Param("since") java.time.LocalDateTime since);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    java.util.Optional<RentalRequest> findLockedById(Long id);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        select r from RentalRequest r where r.status = :status and r.postViewingFeedback is null and r.landlordCancelledAt is null
        and r.feedbackRemindedAt is null and r.preferredViewingTime <> ''
        and r.preferredViewingTime <= :cutoff order by r.id
        """)
    List<RentalRequest> findDueForFeedback(@Param("status") RequestStatus status, @Param("cutoff") String cutoff);


    @Query("select r.room.id from RentalRequest r where r.id = :id")
    java.util.Optional<Long> roomIdFor(@Param("id") Long id);

    @Query("select r.id from RentalRequest r where r.stageDeadline <= :now and r.status in :statuses")
    List<Long> dueIds(@Param("now") java.time.Instant now, @Param("statuses") List<RequestStatus> statuses);

    long countByTenantAndHoldStageIsNotNullAndStatusIn(User tenant, List<RequestStatus> statuses);
    boolean existsByTenantIdAndRoomIdAndHoldStageIsNotNullAndStatusIn(Long tenantId, Long roomId, List<RequestStatus> statuses);
    boolean existsByTenantIdAndRoomLandlordIdAndHoldStageIsNotNullAndStatusIn(Long tenantId, Long landlordId, List<RequestStatus> statuses);

    @Query("select r from RentalRequest r where r.tenant = :tenant and r.tenantArchived = false")
    Page<RentalRequest> findAllByTenant(@Param("tenant") User tenant, Pageable pageable);

    @Query("SELECT r FROM RentalRequest r WHERE r.room.landlord = :landlord AND r.ownerArchived = false AND (:status IS NULL OR r.status = :status)")
    Page<RentalRequest> findAllByLandlord(@Param("landlord") User landlord, @Param("status") RequestStatus status, Pageable pageable);

    boolean existsByTenantAndRoomAndStatus(User tenant, Room room, RequestStatus status);
    boolean existsByTenantIdAndRoomIdAndStatusIn(Long tenantId, Long roomId, List<RequestStatus> statuses);
    boolean existsByTenantIdAndRoomLandlordIdAndStatusIn(Long tenantId, Long landlordId, List<RequestStatus> statuses);

    // Closed requests remain available in history, without taking locks during a new lease or deposit.
    String OPEN_FOR_ROOM = """
        select r from RentalRequest r where r.room = :room and r.status in (
            ra.demo.model.enums.RequestStatus.PENDING, ra.demo.model.enums.RequestStatus.ACCEPTED,
            ra.demo.model.enums.RequestStatus.DEPOSIT_SUBMITTED, ra.demo.model.enums.RequestStatus.DEPOSIT_CONFIRMED)
        order by r.id
        """;

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query(OPEN_FOR_ROOM)
    List<RentalRequest> lockOpenForRoom(@Param("room") Room room);

    @Query(OPEN_FOR_ROOM)
    List<RentalRequest> openForRoom(@Param("room") Room room);

    boolean existsByRoomAndStatus(Room room, RequestStatus status);

    interface DepositGroup {
        RequestStatus getStage();
        long getEntries();
        double getAmount();
    }

    @Query("""
        select r.status as stage, count(r) as entries, sum(coalesce(r.depositAmount, :fallback)) as amount
        from RentalRequest r where r.status in :states group by r.status
        """)
    List<DepositGroup> depositGroups(List<RequestStatus> states, double fallback);

    interface MonthlyDeposit extends DepositGroup {
        int getPeriod();
    }

    @Query("""
        select month(r.createdAt) as period, r.status as stage, count(r) as entries,
               sum(coalesce(r.depositAmount, :fallback)) as amount
          from RentalRequest r
         where r.createdAt >= :start and r.createdAt < :end and r.status in :states
         group by month(r.createdAt), r.status
        """)
    List<MonthlyDeposit> monthlyDeposits(LocalDateTime start, LocalDateTime end,
                                        List<RequestStatus> states, double fallback);

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"tenant", "room.landlord"})
    @Query("""
        select r from RentalRequest r
         where r.createdAt >= :start and r.createdAt < :end and r.status in :states
         order by r.id
        """)
    List<RentalRequest> depositsForExport(LocalDateTime start, LocalDateTime end, List<RequestStatus> states);

    // Chat access applies to a pair, but room details require access to that exact listing.
    String CONTACT_REQUEST = "(r.status in :paid or (r.holdStage is not null and r.status in :approved))";

    @Query("""
        select c.id from Conversation c where c.id in :ids and (
            exists (select r.id from RentalRequest r where r.tenant = c.tenant
                    and r.room.landlord = c.landlord and
        """ + CONTACT_REQUEST + """
            ) or exists (select l.id from Contract l where l.tenant = c.tenant
                    and l.landlord = c.landlord and l.status = ra.demo.model.enums.ContractStatus.ACTIVE))
        """)
    Set<Long> unlockedConversationIds(@Param("ids") List<Long> ids, @Param("paid") List<RequestStatus> paid,
                                      @Param("approved") List<RequestStatus> approved);

    @Query("""
        select p.id from Room p where p.id in :ids and (
            exists (select r.id from RentalRequest r where r.tenant.id = :tenant and r.room = p and
        """ + CONTACT_REQUEST + """
            ) or exists (select l.id from Contract l where l.tenant.id = :tenant
                    and l.room = p and l.status = ra.demo.model.enums.ContractStatus.ACTIVE))
        """)
    Set<Long> unlockedRoomIds(@Param("tenant") Long tenant, @Param("ids") List<Long> ids,
                              @Param("paid") List<RequestStatus> paid, @Param("approved") List<RequestStatus> approved);

    // Shared with search and alerts. Keep aligned with RentalRequest.blocksNewHold().
    String BLOCKING_HOLD = """
            (h.status in (ra.demo.model.enums.RequestStatus.DEPOSIT_SUBMITTED, ra.demo.model.enums.RequestStatus.DEPOSIT_CONFIRMED)
              or (h.status = ra.demo.model.enums.RequestStatus.ACCEPTED and (h.holdStage is null or
                 (h.holdStage = ra.demo.model.enums.HoldStage.PAYMENT_DUE and h.stageDeadline > :now))))
            """;

    @Query("select distinct h.room.id from RentalRequest h where h.room.id in :ids and " + BLOCKING_HOLD)
    java.util.Set<Long> heldRoomIds(@Param("ids") java.util.Collection<Long> ids, @Param("now") java.time.Instant now);

    @Query("select count(h) > 0 from RentalRequest h where h.room.id = :room and h.id <> :id and " + BLOCKING_HOLD)
    boolean hasOtherHold(@Param("room") Long room, @Param("id") Long id, @Param("now") java.time.Instant now);

    @Query("select distinct h.tenant.id from RentalRequest h where h.room.id = :room and " + BLOCKING_HOLD)
    Set<Long> holdingTenantIds(@Param("room") Long room, @Param("now") java.time.Instant now);

    List<RentalRequest> findAllByRoom(Room room);

    List<RentalRequest> findAllByRoomAndStatus(Room room, RequestStatus status);

    @Query("SELECT r FROM RentalRequest r WHERE " +
           "(:search IS NULL OR LOWER(r.tenant.fullName) LIKE LOWER(CONCAT('%', CAST(:search AS string), '%')) " +
           "OR LOWER(r.room.roomName) LIKE LOWER(CONCAT('%', CAST(:search AS string), '%'))) " +
           "AND (:status IS NULL OR r.status = :status) " +
           "AND (:stage IS NULL OR (r.holdStage = :stage AND r.landlordCancelledAt IS NULL " +
           "AND r.status IN (ra.demo.model.enums.RequestStatus.PENDING, ra.demo.model.enums.RequestStatus.ACCEPTED, " +
           "ra.demo.model.enums.RequestStatus.DEPOSIT_SUBMITTED, ra.demo.model.enums.RequestStatus.DEPOSIT_CONFIRMED)))")
    Page<RentalRequest> searchAllRequestsForAdmin(@Param("search") String search, @Param("status") RequestStatus status,
            @Param("stage") ra.demo.model.enums.HoldStage stage, Pageable pageable);


    Page<RentalRequest> findByStatusIn(List<RequestStatus> statuses, Pageable pageable);
}


