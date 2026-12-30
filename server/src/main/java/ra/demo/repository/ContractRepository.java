package ra.demo.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;
import ra.demo.model.entity.Contract;
import ra.demo.model.dto.response.RentalContact;
import ra.demo.model.enums.ContractStatus;

import java.util.List;

@Repository
public interface ContractRepository extends JpaRepository<Contract, Long> {
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"tenant", "landlord", "room"})
    @Query("""
        select c from Contract c
         where c.depositCustodyStatus <> ra.demo.model.enums.DepositCustodyStatus.NOT_HELD
         order by c.id desc
        """)
    List<Contract> contractsWithCustody();

    @Query("""
        select new ra.demo.model.dto.response.RentalContact(c.id, c.room.id, c.room.roomName,
            c.monthlyRent, c.tenant.id, c.tenant.fullName, a.nickname)
        from Contract c left join TenantAlias a on a.landlord = c.landlord and a.tenant = c.tenant
        where c.landlord.id = :id and c.status = ra.demo.model.enums.ContractStatus.ACTIVE
        order by c.id desc
        """)
    List<RentalContact> contactsForLandlord(@Param("id") Long id);

    @Query("""
        select new ra.demo.model.dto.response.RentalContact(c.id, c.room.id, c.room.roomName,
            c.monthlyRent, c.landlord.id, c.landlord.fullName, cast(null as string))
        from Contract c where c.tenant.id = :id and c.status = ra.demo.model.enums.ContractStatus.ACTIVE
        order by c.id desc
        """)
    List<RentalContact> contactsForTenant(@Param("id") Long id);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    java.util.Optional<Contract> findLockedById(Long id);

    @Query("""
            select c from Contract c where (:status is null or c.status = :status)
            and (:term = '' or cast(c.id as string) = :term or
              lower(c.room.roomName) like lower(concat('%', :term, '%')) or
              lower(c.roomNumber) like lower(concat('%', :term, '%')) or
              lower(c.tenant.fullName) like lower(concat('%', :term, '%')) or
              lower(c.landlord.fullName) like lower(concat('%', :term, '%')))
            """)
    Page<Contract> searchForAdmin(ContractStatus status, String term, Pageable pageable);

    @Query("""
            select new ra.demo.model.dto.response.InvoiceContractOption(
                c.id, c.room.roomName, coalesce(c.signedTenantName, c.tenant.fullName),
                c.room.internetPrice, c.room.cleaningFee, 1 + size(c.roommates), c.startDate, c.endDate,
                coalesce(c.electricityPrice, c.room.electricityPrice, 3500.0D),
                coalesce(c.waterPrice, c.room.waterPrice, 25000.0D))
            from Contract c where c.landlord.id = :owner and (c.status = ra.demo.model.enums.ContractStatus.ACTIVE
                or (c.status = ra.demo.model.enums.ContractStatus.EXPIRED and c.returnedOn is null
                    and c.room.status = ra.demo.model.enums.RoomStatus.RENTED
                    and not exists (select newer.id from Contract newer where newer.room.id = c.room.id
                        and newer.id > c.id and newer.status in (ra.demo.model.enums.ContractStatus.ACTIVE,
                                                               ra.demo.model.enums.ContractStatus.EXPIRED))))
            order by c.createdAt desc, c.id desc
            """)
    List<ra.demo.model.dto.response.InvoiceContractOption> invoiceOptions(@Param("owner") Long owner);

    Page<Contract> findByLandlordId(Long landlordId, Pageable pageable);
    Page<Contract> findByTenantId(Long tenantId, Pageable pageable);
    boolean existsByRoomIdAndIdGreaterThanAndStatusIn(Long roomId, Long id, List<ContractStatus> statuses);
    List<Contract> findByRoomIdAndStatus(Long roomId, ContractStatus status);
    boolean existsByRoomIdAndCreatedAtBetween(Long roomId, java.time.LocalDateTime from, java.time.LocalDateTime to);
    interface RefundTiming {
        java.time.LocalDate getReturnedOn();
        java.time.LocalDateTime getReleasedAt();
    }
    @Query("""
        select c.returnedOn as returnedOn, c.depositReleasedAt as releasedAt from Contract c
        where c.landlord.id = :owner and c.returnedOn between :since and :cutoff
          and coalesce(c.room.sampleListing,false) = false and c.heldDepositAmount > 0
          and (c.depositCustodyStatus not in ('RELEASED','READY_TO_RELEASE')
               or coalesce(c.settlementDeductionAmount,0) < c.heldDepositAmount)
        """)
    List<RefundTiming> refundTimings(@Param("owner") Long owner, @Param("since") java.time.LocalDate since,
                                     @Param("cutoff") java.time.LocalDate cutoff);

    // An expired or rejected contract alone is not proof that the tenant ever moved in.
    @Query("""
        select c.id from Contract c where c.tenant.id = :tenant and c.tenant.id <> c.landlord.id
          and (cast(:room as long) is null or c.room.id = :room)
          and c.startDate <= :today and c.status in (ra.demo.model.enums.ContractStatus.EXPIRED,
                                                     ra.demo.model.enums.ContractStatus.TERMINATED)
          and c.room.landlord.id = c.landlord.id and coalesce(c.room.sampleListing,false) = false
          and not exists (select v.id from Review v where v.contract.id = c.id)
          and not exists (select x.id from Invoice x where x.contract.id = c.id and x.cancelledBeforeStart = true)
          and (c.returnedOn is not null or exists (
              select e.id from LeaseEvent e where e.contract.id = c.id and e.kind = 'MOVE_IN' and e.state = 'ACCEPTED')
            or exists (select i.id from Invoice i where i.contract.id = c.id and i.status = 'PAID'
              and (i.checkedInAt is not null or (i.paymentRecipient = 'LANDLORD' and i.isFirstInvoice = false
                   and i.roomFee > 0 and i.paidAt is not null))))
        order by c.id desc
        """)
    List<Long> reviewableIds(@Param("tenant") Long tenant, @Param("room") Long room,
                             @Param("today") java.time.LocalDate today);

    List<Contract> findByTenantIdAndRoomId(Long tenantId, Long roomId);

    @Query("""
        select c.id from Contract c where c.status = ra.demo.model.enums.ContractStatus.ACTIVE
          and (c.endDate < :today or (c.endDate in :reminders and c.agreedMoveOut is null
               and (c.lastLeaseReminder is null or c.lastLeaseReminder <> :today)))
        order by c.id
        """)
    List<Long> expiringIds(@Param("today") java.time.LocalDate today,
                           @Param("reminders") List<java.time.LocalDate> reminders);

    interface MeterReminder {
        Long getContractId();
        ra.demo.model.entity.User getLandlord();
        String getRoomName();
    }

    // Clamp the billing day to month-end just like BillingPeriod.boundary.
    @Query("""
        select c.id as contractId, c.landlord as landlord, c.room.roomName as roomName
        from Contract c
        where c.status = ra.demo.model.enums.ContractStatus.ACTIVE and c.startDate < :target
          and c.endDate > :target
          and (day(c.startDate) = :billingDay or (:monthEnd = true and day(c.startDate) > :billingDay))
          and not exists (select i.id from Invoice i where i.contract = c and i.month = :m and i.year = :y)
        order by c.id
        """)
    List<MeterReminder> needingMeterReminder(@Param("target") java.time.LocalDate target,
                                       @Param("billingDay") int billingDay, @Param("monthEnd") boolean monthEnd,
                                       @Param("m") int month, @Param("y") int year);

    default List<MeterReminder> needingMeterReminder(java.time.LocalDate target) {
        return needingMeterReminder(target, target.getDayOfMonth(), target.getDayOfMonth() == target.lengthOfMonth(),
                target.getMonthValue(), target.getYear());
    }

    List<Contract> findByStatus(ContractStatus status);
    boolean existsByLandlordIdAndStatus(Long landlordId, ContractStatus status);
    boolean existsByTenantIdAndRoomIdAndStatus(Long tenantId, Long roomId, ContractStatus status);
    boolean existsByTenantIdAndLandlordIdAndStatus(Long tenantId, Long landlordId, ContractStatus status);
}
