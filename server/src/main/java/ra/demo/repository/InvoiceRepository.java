package ra.demo.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import ra.demo.model.entity.Invoice;
import ra.demo.model.enums.InvoiceStatus;

@Repository
public interface InvoiceRepository extends JpaRepository<Invoice, Long> {
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    java.util.Optional<Invoice> findLockedById(Long id);

    @Query("select i.contract.id from Invoice i where i.id = :id")
    java.util.Optional<Long> contractIdForInvoice(Long id);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        select i from Invoice i where i.contract.id = :contractId and i.billingEndDate = :oldEnd
          and (i.paymentRecipient is null or i.paymentRecipient = 'LANDLORD')
          and i.status in (ra.demo.model.enums.InvoiceStatus.UNPAID, ra.demo.model.enums.InvoiceStatus.OVERDUE)
        order by i.id
        """)
    java.util.List<Invoice> editableEndingOn(Long contractId, java.time.LocalDate oldEnd);

    String METERED = """
        select i from Invoice i where i.contract.id = :contractId
          and i.status <> ra.demo.model.enums.InvoiceStatus.CANCELLED
          and i.readings.electricityStart is not null
        """;

    @Query(METERED + " and i.year * 12 + i.month < :period order by i.year desc, i.month desc limit 1")
    java.util.Optional<Invoice> previousMeter(Long contractId, int period);

    @Query(METERED + " and i.year * 12 + i.month > :period order by i.year, i.month limit 1")
    java.util.Optional<Invoice> nextMeter(Long contractId, int period);

    @Query("""
        select count(i) > 0 from Invoice i
        where i.cashbackEligibleAt > :now
          and (i.contract.tenant.id = :tenantId or i.cashbackCardHash = :cardHash)
          and i.status <> ra.demo.model.enums.InvoiceStatus.CANCELLED
          and i.payoutStatus <> ra.demo.model.enums.PayoutStatus.REFUNDED
        """)
    boolean hasRecentCashback(@Param("tenantId") Long tenantId, @Param("cardHash") String cardHash,
                              @Param("now") java.time.Instant now);

    @Query("select i.id from Invoice i where i.contract.id = :contractId and i.isFirstInvoice = true and i.paymentRecipient = 'PLATFORM'")
    java.util.Optional<Long> findPlatformId(@Param("contractId") Long contractId);

    boolean existsByContractTenantIdAndFalseClaimRestrictionThroughGreaterThanEqual(
            Long tenantId, java.time.LocalDate today);

    @Query("""
        select i.id from Invoice i where i.isFirstInvoice = true and i.paymentRecipient = 'PLATFORM'
        and i.status = ra.demo.model.enums.InvoiceStatus.PAID
        and (i.payoutStatus = ra.demo.model.enums.PayoutStatus.PENDING or
          (i.payoutStatus = ra.demo.model.enums.PayoutStatus.WAITING_CHECKIN and i.disbursementUnlockAt <= :now))
        order by i.id
        """)
    java.util.List<Long> findUnlockCandidates(@Param("now") java.time.Instant now);
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths={"contract.tenant","contract.landlord","contract.room"})
    @Query("select i from Invoice i where i.paymentRecipient = 'PLATFORM' and i.isFirstInvoice = true order by i.id desc")
    java.util.List<Invoice> platformFirstInvoices();

    @Query("""
        select i from Invoice i where i.paymentRecipient = 'PLATFORM' and i.isFirstInvoice = true
          and coalesce(i.paidAt, i.createdAt) >= :start and coalesce(i.paidAt, i.createdAt) < :end
        """)
    java.util.List<Invoice> platformFirstInvoicesBetween(java.time.LocalDateTime start, java.time.LocalDateTime end);

    boolean existsByViewingRequestId(Long id);
    boolean existsByContractIdAndIsFirstInvoiceTrueAndPaymentRecipientAndStatusAndPayoutStatus(
            Long id, String recipient, InvoiceStatus status, ra.demo.model.enums.PayoutStatus payout);

    Page<Invoice> findByContractLandlordId(Long landlordId, Pageable pageable);
    Page<Invoice> findByContractTenantId(Long tenantId, Pageable pageable);
    Page<Invoice> findByContractId(Long contractId, Pageable pageable);

    @Query("""
            select i from Invoice i where i.contract.landlord.id = :landlordId
            and (:month is null or i.month = :month)
            and (:year is null or i.year = :year)
            and (:status is null or i.status = :status)
            and (:search = '' or locate(lower(:search), lower(i.contract.tenant.fullName)) > 0
                              or locate(lower(:search), lower(i.contract.room.roomName)) > 0)
            """)
    Page<Invoice> findByFilters(Long landlordId, Integer month, Integer year,
                                InvoiceStatus status, String search, Pageable pageable);

    @Query("""
            select i from Invoice i where i.contract.tenant.id = :tenantId
            and (:status is null or i.status = :status)
            and (:search = '' or locate(lower(:search), lower(i.contract.room.roomName)) > 0
                              or locate(lower(:search), lower(i.contract.roomNumber)) > 0
                              or locate(lower(:search), lower(i.contract.room.address)) > 0)
            """)
    Page<Invoice> searchTenantInvoices(Long tenantId, InvoiceStatus status, String search, Pageable pageable);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    java.util.List<Invoice> findByStatusAndDueDateBefore(InvoiceStatus status, java.time.LocalDate date);

    java.util.Optional<Invoice> findByContractIdAndMonthAndYear(Long contractId, Integer month, Integer year);

    @Query("""
            select i from Invoice i where i.contract.landlord.id = :owner
                and (i.year * 12 + i.month) between :first and :last
            """)
    java.util.List<Invoice> billingWindow(Long owner, int first, int last);

    @Query("""
            select new ra.demo.model.dto.response.Receivable(i.id, i.contract.id, i.contract.room.roomName,
                i.contract.roomNumber, i.contract.tenant.fullName, i.month, i.year, i.dueDate, i.totalAmount, i.status)
            from Invoice i where i.contract.landlord.id = :owner
            and (i.paymentRecipient is null or i.paymentRecipient = 'LANDLORD')
            and i.status in (ra.demo.model.enums.InvoiceStatus.UNPAID, ra.demo.model.enums.InvoiceStatus.OVERDUE,
                             ra.demo.model.enums.InvoiceStatus.PENDING_CONFIRM)
            order by i.dueDate, i.id
            """)
    java.util.List<ra.demo.model.dto.response.Receivable> openReceivables(Long owner);

    boolean existsByContractIdAndMonthAndYear(Long contractId, Integer month, Integer year);

    // Group by invoice state and payout so the application can use PayoutStatus.paidToLandlord().
    @Query("""
        select i.month as period, i.status as state, i.paymentRecipient as recipient, i.payoutStatus as payout,
               sum(case when i.paymentRecipient = 'PLATFORM' then coalesce(i.landlordPayoutAmount, 0.0)
                        else coalesce(i.totalAmount, 0.0) end) as amount
          from Invoice i where i.contract.landlord.id = :landlordId and i.year = :year
            and i.month between 1 and 12 and i.status <> ra.demo.model.enums.InvoiceStatus.CANCELLED
         group by i.month, i.status, i.paymentRecipient, i.payoutStatus
        """)
    java.util.List<RevenueGroup> revenueByMonth(Long landlordId, Integer year);

    interface RevenueGroup {
        Integer getPeriod();
        InvoiceStatus getState();
        String getRecipient();
        ra.demo.model.enums.PayoutStatus getPayout();
        double getAmount();
    }
}

