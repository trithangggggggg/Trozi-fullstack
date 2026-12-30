package ra.demo.service;

import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import java.time.YearMonth;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import ra.demo.security.JwtTokenProvider;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.annotation.DirtiesContext;
import ra.demo.exception.CustomException;
import ra.demo.model.dto.request.InvoiceRequest;
import ra.demo.model.entity.*;
import ra.demo.model.enums.*;
import ra.demo.repository.*;
import ra.demo.service.admin.AdminOverviewService;
import ra.demo.service.admin.AdminRevenueService;
import ra.demo.service.common.BillingPeriod;
import ra.demo.service.common.LeaseService;
import ra.demo.service.common.PaymentTerms;
import ra.demo.service.landlord.LandlordInvoiceService;
import ra.demo.service.landlord.MonthlyBillingService;
import ra.demo.service.landlord.MonthlyBillingService.Batch;
import java.util.List;
import ra.demo.service.tenant.TenantInvoiceService;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = "spring.datasource.url=${TROZI_TEST_INVOICE_URL:jdbc:h2:mem:invoice;DB_CLOSE_DELAY=-1;MODE=PostgreSQL;NON_KEYWORDS=MONTH,YEAR;LOCK_TIMEOUT=10000}")
@ActiveProfiles("test")
@DirtiesContext
@AutoConfigureMockMvc
class InvoiceIntegrationTest {
    @Autowired MonthlyBillingService monthly;
    @Autowired LeaseService lease;
    @Autowired NotificationRepository notices;
    @Autowired MockMvc mvc;
    @Autowired JwtTokenProvider tokens;
    @Autowired LandlordInvoiceService landlord;
    @Autowired TenantInvoiceService tenant;
    @Autowired UserRepository users;
    @Autowired RoomRepository rooms;
    @Autowired ContractRepository contracts;
    @Autowired InvoiceRepository invoices;
    @Autowired RentalRequestRepository requests;
    @Autowired AdminOverviewService overview;
    @Autowired AdminRevenueService revenue;
    @Autowired JdbcTemplate jdbc;
    private static final AtomicInteger seq = new AtomicInteger(923000000);
    private Contract contract;
    private Long ownerId, tenantId;
    private final int year = LocalDate.now(PaymentTerms.ZONE).getYear();

    private User account(UserRole role) {
        var phone = "0" + seq.incrementAndGet();
        return users.save(User.builder().email(phone + "@example.com").fullName("Test " + role)
                .phoneNumber(phone).password("unused").role(role).status(UserStatus.ACTIVE)
                .bankName("vcb").bankAccountNumber(phone).bankAccountName("TEST").build());
    }

    @BeforeEach void setup() {
        var owner = account(UserRole.LANDLORD);
        var renter = account(UserRole.TENANT);
        ownerId = owner.getId();
        tenantId = renter.getId();
        var room = rooms.save(Room.builder().landlord(owner).roomName("Studio 505").address("Ha Noi")
                .area(25d).price(3000000d).internetPrice(100000d).cleaningFee(50000d).status(RoomStatus.RENTED).build());
        contract = contracts.save(Contract.builder().room(room).tenant(renter).landlord(owner)
                .roomNumber("P-505").startDate(LocalDate.of(year-1,1,31)).endDate(LocalDate.of(year+1,6,15))
                .monthlyRent(3000000d).electricityPrice(3500d).depositAmount(1000000d)
                .status(ContractStatus.ACTIVE).build());
    }

    private void revenueBill(int month, InvoiceStatus status, double amount, PayoutStatus payout) {
        invoices.save(Invoice.builder().contract(contract).year(year).month(month)
                .roomFee(amount).totalAmount(amount).dueDate(LocalDate.of(year, month, 1))
                .paymentRecipient(payout == null ? "LANDLORD" : "PLATFORM")
                .payoutStatus(payout == null ? PayoutStatus.NOT_APPLICABLE : payout)
                .landlordPayoutAmount(payout == null ? 0d : amount - 100d).status(status).build());
    }

    @Test void revenueSeparatesHeldAndDisbursedFundsAndOmitsCancelledBills() throws Exception {
        revenueBill(1, InvoiceStatus.PAID, 1000, null);
        revenueBill(2, InvoiceStatus.OVERDUE, 2000, null);
        revenueBill(3, InvoiceStatus.PENDING_CONFIRM, 500, null);
        revenueBill(4, InvoiceStatus.PAID, 1300, PayoutStatus.DISBURSED);
        revenueBill(5, InvoiceStatus.PAID, 900, PayoutStatus.WAITING_CHECKIN);
        revenueBill(6, InvoiceStatus.CANCELLED, 99000, null);

        var stats = landlord.getRevenueStats(ownerId, year);
        assertEquals(2200d, stats.totalPaidYear());
        assertEquals(1300d, stats.totalPendingYear());
        assertEquals(2000d, stats.totalOverdueYear());
        assertEquals(5500d, stats.totalRevenueYear());
        assertEquals(12, stats.monthlyBreakdown().size());
        assertEquals(1200d, stats.monthlyBreakdown().get(3).paid());
        assertEquals(800d, stats.monthlyBreakdown().get(4).unpaid());
        assertEquals(0d, stats.monthlyBreakdown().get(5).total());
        assertEquals(0d, landlord.getRevenueStats(ownerId, year - 1).totalRevenueYear());
        assertEquals(0d, landlord.getRevenueStats(account(UserRole.LANDLORD).getId(), year).totalRevenueYear());

        mvc.perform(get("/api/v1/invoices/landlord/revenue-stats").param("year", String.valueOf(year))
                        .header("Authorization", "Bearer " + tokens.generateToken(contract.getLandlord().getEmail())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalPaidYear").value(2200d))
                .andExpect(jsonPath("$.monthlyBreakdown[11].monthNumber").value(12))
                .andExpect(jsonPath("$.monthlyBreakdown[4].unpaid").value(800d));
    }

    @Test void dashboardAndWalletUseSameViewingDepositsIncludingLegacyFallback() {
        var before = overview.dashboard();
        var otherRoom = rooms.save(Room.builder().landlord(contract.getLandlord()).roomName("Studio 506")
                .address("Ha Noi").area(25d).price(3000000d).status(RoomStatus.DISPLAYING).build());
        requests.save(RentalRequest.builder().tenant(contract.getTenant()).room(contract.getRoom())
                .status(RequestStatus.DEPOSIT_CONFIRMED).depositAmount(87500d).build());
        requests.save(RentalRequest.builder().tenant(account(UserRole.TENANT)).room(otherRoom)
                .status(RequestStatus.DEPOSIT_SUBMITTED).build());
        var after = overview.dashboard();
        var wallet = overview.wallet(PageRequest.of(0, 10));
        assertEquals(before.confirmedDepositCount() + 1, after.confirmedDepositCount());
        assertEquals(before.pendingDepositCount() + 1, after.pendingDepositCount());
        assertEquals(before.confirmedDepositAmount() + 87500d, after.confirmedDepositAmount());
        assertEquals(before.pendingDepositAmount() + (Double) wallet.get("viewingDeposit"), after.pendingDepositAmount());
        assertEquals(after.confirmedDepositCount(), wallet.get("confirmedCount"));
        assertEquals(after.pendingDepositCount(), wallet.get("pendingCount"));
        assertEquals(after.confirmedDepositAmount(), wallet.get("confirmedAmount"));
        assertEquals(after.pendingDepositAmount(), wallet.get("pendingAmount"));
    }

    private Long depositOn(LocalDate date, RequestStatus status, Double amount) {
        var room = rooms.save(Room.builder().landlord(contract.getLandlord()).roomName("Studio " + date)
                .address("Ha Noi").area(25d).price(3000000d).status(RoomStatus.DISPLAYING).build());
        var request = requests.saveAndFlush(RentalRequest.builder().room(room).tenant(contract.getTenant())
                .status(status).depositAmount(amount).build());
        jdbc.update("update rental_requests set created_at = ? where id = ?", date.atStartOfDay(), request.getId());
        return request.getId();
    }

    @Test @Transactional
    void annualReportAndWorkbookRespectYearBoundariesAndDifferentDepositStates() throws Exception {
        var start = LocalDate.of(year - 3, 1, 1);
        depositOn(start.minusDays(1), RequestStatus.DEPOSIT_CONFIRMED, 900000d);
        Long first = depositOn(start, RequestStatus.DEPOSIT_CONFIRMED, 27000d);
        depositOn(start.plusMonths(2), RequestStatus.DISBURSED, 21000d);
        depositOn(start.plusMonths(4), RequestStatus.REFUNDED, 10000d);
        Long last = depositOn(start.plusYears(1).minusDays(1), RequestStatus.DEPOSIT_SUBMITTED, null);
        depositOn(start.plusYears(1), RequestStatus.DEPOSIT_SUBMITTED, 1000000d);
        invoices.saveAndFlush(Invoice.builder().contract(contract).year(start.getYear()).month(1)
                .isFirstInvoice(true).paymentRecipient("PLATFORM").payoutStatus(PayoutStatus.DISBURSED)
                .paidAt(start.atStartOfDay()).status(InvoiceStatus.PAID).dueDate(start)
                .roomFee(1000000d).totalAmount(1000000d).platformCommissionAmount(60000d)
                .tenantCashbackAmount(5000L).landlordPayoutAmount(940000d).build());

        var report = revenue.getRevenueAnalytics(start.getYear());
        var fallback = (Double) report.get("viewingDeposit");
        assertEquals(2L, report.get("confirmedCount"));
        assertEquals(48000d, report.get("confirmedAmount"));
        assertEquals(27000d, report.get("holdingDepositAmount"));
        assertEquals(10000d, report.get("refundedDepositAmount"));
        assertEquals(1L, report.get("pendingCount"));
        assertEquals(fallback, report.get("pendingAmount"));
        assertEquals(55000d, report.get("netPlatformRevenue"));
        assertEquals(940000d, report.get("disbursedLandlordPayoutAmount"));
        assertEquals(0d, revenue.getRevenueAnalytics(start.getYear() + 1).get("netPlatformRevenue"));

        var bytes = revenue.exportRevenueToExcel(start.getYear());
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            var sheet = workbook.getSheetAt(0);
            assertEquals(2, sheet.getLastRowNum());
            assertEquals("REQ-" + first, sheet.getRow(1).getCell(1).getStringCellValue());
            assertEquals(27000d, sheet.getRow(1).getCell(7).getNumericCellValue());
            assertEquals("REQ-" + last, sheet.getRow(2).getCell(1).getStringCellValue());
            assertEquals(fallback, sheet.getRow(2).getCell(7).getNumericCellValue());
        }
    }

    private InvoiceRequest request(int month, int year) {
        var req = new InvoiceRequest();
        req.setMonth(month);
        req.setYear(year);
        req.setContractId(contract.getId());
        return req;
    }

    private InvoiceRequest metered(int month, int year, double start, double end) {
        var req = request(month,year);
        req.setReadings(new MeterReadings(start,end,4.4,6.5));
        return req;
    }

    private LeaseService.Entry propose(LeaseEvent.Kind kind, LocalDate date) {
        return lease.propose(contract.getId(), contract.getLandlord(), new LeaseService.Proposal(
                kind, date, "Tốt", "Bàn", 2, 1000d, 100d, List.of()));
    }

    private void accept(LeaseService.Entry proposal) {
        lease.decide(contract.getId(), proposal.id(), contract.getTenant(),
                new LeaseService.Decision(LeaseEvent.State.ACCEPTED, ""));
    }

    @Test void handoverIsRecheckedBetweenPreviewAndIssueAndOnEdit() {
        var wrong = request(1,year-1);
        wrong.setReadings(new MeterReadings(0d,1100d,0d,110d));
        var items = List.of(wrong);
        var move = propose(LeaseEvent.Kind.MOVE_IN,contract.getStartDate());
        var preview = monthly.preview(ownerId, new Batch(items,null));
        accept(move);
        var row = monthly.worksheet(ownerId,1,year-1).getFirst();
        assertTrue(row.startsAtHandover());
        assertEquals(1000d,row.handover().electricity());
        assertEquals(100d,row.handover().water());
        assertFalse(monthly.worksheet(ownerId,2,year-1).getFirst().startsAtHandover());
        assertThrows(CustomException.class, () -> monthly.issue(ownerId,new Batch(items,preview)));
        assertThrows(CustomException.class, () -> monthly.preview(ownerId,new Batch(items,null)));
        assertThrows(CustomException.class, () -> landlord.generateInvoice(ownerId,wrong));
        var valid = request(1,year-1);
        valid.setReadings(new MeterReadings(1000d,1100d,100d,110d));
        var bill = landlord.generateInvoice(ownerId,valid);
        assertEquals(350000d,bill.getElectricityFee());
        assertEquals(250000d,bill.getWaterFee());
        wrong.setVersion(bill.getVersion());
        wrong.setReadings(new MeterReadings(1001d,1100d,100d,110d));
        assertThrows(CustomException.class, () -> landlord.updateInvoice(ownerId,bill.getId(),wrong));
    }

    @Test void handoverAndFirstMeterMustAlsoAgreeInReverseOrder() {
        var req = request(1,year-1);
        req.setReadings(new MeterReadings(1000d,1100d,101d,110d));
        landlord.generateInvoice(ownerId,req);
        assertThrows(CustomException.class, () -> propose(LeaseEvent.Kind.MOVE_IN,contract.getStartDate()));
    }

    @Test void nonAdjacentReadingsAllowBackfillButNeverReverseEitherMeter() {
        var dec = request(12,year-1);
        dec.setReadings(new MeterReadings(500d,600d,10d,20d));
        var feb = request(2,year);
        feb.setReadings(new MeterReadings(620d,650d,22d,24d));
        var first = landlord.generateInvoice(ownerId,dec);
        var bad = request(2,year);
        bad.setReadings(new MeterReadings(100d,150d,22d,24d));
        assertThrows(CustomException.class, () -> landlord.generateInvoice(ownerId,bad));
        bad.setReadings(new MeterReadings(620d,650d,5d,10d));
        assertThrows(CustomException.class, () -> landlord.previewInvoice(ownerId,bad));
        landlord.generateInvoice(ownerId,feb);
        dec.setVersion(first.getVersion());
        dec.setReadings(new MeterReadings(500d,621d,10d,20d));
        assertThrows(CustomException.class, () -> landlord.updateInvoice(ownerId,first.getId(),dec));
        var jan = request(1,year);
        jan.setReadings(new MeterReadings(600d,620d,20d,22d));
        assertEquals(20d,landlord.generateInvoice(ownerId,jan).getElectricityIndex());
    }

    @Test void futureDebtBlocksReturnAtBothStepsWithoutErasingExistingDebt() {
        var today = LocalDate.now(PaymentTerms.ZONE);
        var past = landlord.generateInvoice(ownerId,request(2,year-1));
        var move = propose(LeaseEvent.Kind.MOVE_OUT,today);
        var future = landlord.generateInvoice(ownerId,request(1,year+1));
        assertEquals(409,assertThrows(CustomException.class, () -> accept(move)).getStatus());
        assertNull(contracts.findById(contract.getId()).orElseThrow().getReturnedOn());
        lease.decide(contract.getId(),move.id(),contract.getLandlord(),new LeaseService.Decision(LeaseEvent.State.WITHDRAWN,""));
        assertThrows(CustomException.class, () -> propose(LeaseEvent.Kind.MOVE_OUT,today));
        landlord.deleteInvoice(ownerId,future.getId(),future.getVersion());
        accept(propose(LeaseEvent.Kind.MOVE_OUT,today));
        assertEquals(List.of(past.getId()), monthly.ledger(ownerId).items().stream().map(i -> i.id()).toList());
    }

    @Test void renewalExtendsOnlyTruncatedDatesAcrossShortMonthsAndInvalidatesOldEdits() {
        var req = request(5,year+1);
        var bill = landlord.generateInvoice(ownerId,req);
        assertEquals(LocalDate.of(year+1,6,15),bill.getBillingEndDate());
        accept(propose(LeaseEvent.Kind.RENEW,LocalDate.of(year+1,6,20)));
        assertEquals(LocalDate.of(year+1,6,20),invoices.findById(bill.getId()).orElseThrow().getBillingEndDate());
        accept(propose(LeaseEvent.Kind.RENEW,LocalDate.of(year+1,9,15)));
        var updated = invoices.findById(bill.getId()).orElseThrow();
        var next = landlord.previewInvoice(ownerId,request(6,year+1));
        assertEquals(next.getBillingStartDate(),updated.getBillingEndDate().plusDays(1));
        assertEquals(updated.getBillingEndDate().plusDays(5),updated.getDueDate());
        assertEquals(bill.getTotalAmount(),updated.getTotalAmount());
        req.setVersion(bill.getVersion());
        assertThrows(CustomException.class, () -> landlord.updateInvoice(ownerId,bill.getId(),req));
        assertThrows(CustomException.class, () -> landlord.generateInvoice(ownerId,req));
    }

    @Test void renewalKeepsReportedAndPaidEvidenceAndShowsExtendedCoverage() {
        var bill = landlord.generateInvoice(ownerId,request(5,year+1));
        tenant.tenantConfirmPayment(tenantId,bill.getId(),bill.getVersion());
        accept(propose(LeaseEvent.Kind.RENEW,LocalDate.of(year+1,6,22)));
        assertEquals(bill.getBillingEndDate(),invoices.findById(bill.getId()).orElseThrow().getBillingEndDate());
        landlord.markAsPaid(ownerId,bill.getId());
        accept(propose(LeaseEvent.Kind.RENEW,LocalDate.of(year+1,9,15)));
        var saved = invoices.findById(bill.getId()).orElseThrow();
        assertEquals(bill.getBillingEndDate(),saved.getBillingEndDate());
        assertEquals(bill.getDueDate(),saved.getDueDate());
        assertEquals(InvoiceStatus.PAID,saved.getStatus());
        var result = landlord.getLandlordInvoices(ownerId,null,null,null,"",PageRequest.of(0,10)).getContent().getFirst();
        assertEquals(bill.getBillingEndDate(),result.getIssuedBillingEndDate());
        assertEquals(LocalDate.of(year+1,6,29),result.getBillingEndDate());
    }

    @Test void meterHistoryAcrossYearsAndCorrections() {
        var dec = metered(12,year-1,20.1,30.2);
        dec.setElectricityIndex(99999d);
        var first = landlord.generateInvoice(ownerId,dec);
        assertEquals(10.1,first.getElectricityIndex());
        assertEquals(35350d,first.getElectricityFee());
        assertEquals(2.1,first.getWaterIndex());
        assertEquals(52500d,first.getWaterFee());
        var sheet = monthly.worksheet(ownerId,1,year).getFirst();
        assertEquals(3500d,sheet.contract().electricityPrice());
        assertEquals(25000d,sheet.contract().waterPrice());
        assertEquals(dec.getReadings(),sheet.previous());
        assertNull(sheet.invoiceId());
        var jan = metered(1,year,30.2,60);
        assertThrows(CustomException.class, () -> landlord.generateInvoice(ownerId,jan));
        jan.setReadings(new MeterReadings(30.2,60d,6.5,7d));
        var second = landlord.generateInvoice(ownerId,jan);
        assertEquals(second.getId(),monthly.worksheet(ownerId,1,year).getFirst().invoiceId());
        assertEquals(second.getReadings(),monthly.worksheet(ownerId,12,year-1).getFirst().next());
        assertThrows(CustomException.class, () -> landlord.deleteInvoice(ownerId,first.getId()));
        assertThrows(CustomException.class, () -> landlord.updateInvoice(ownerId,first.getId(),metered(12,year-1,20,99)));
        assertThrows(CustomException.class, () -> landlord.updateInvoice(ownerId,first.getId(),request(12,year-1)));
        assertThrows(CustomException.class, () -> landlord.updateInvoice(ownerId,second.getId(),metered(1,year,10,9)));
        jan.setReadings(new MeterReadings(30.2,61d,6.5,7d));
        assertEquals(30.8,landlord.updateInvoice(ownerId,second.getId(),jan).getElectricityIndex());
    }

    @Test void noInventedOpeningReadingAndNoInvalidConsumption() {
        var raw = request(2,year);
        raw.setElectricityIndex(42d);
        landlord.generateInvoice(ownerId,raw);
        var row = monthly.worksheet(ownerId,3,year).getFirst();
        assertEquals(42d,row.previousElectricity());
        assertNull(row.previous());
        for (var r : List.of(new MeterReadings(null,10d,0d,0d), new MeterReadings(1d,2d,10d,8d),
                new MeterReadings(-1d,2d,0d,1d), new MeterReadings(1d,1.0001,0d,0d))) {
            var item = request(3,year);
            item.setReadings(r);
            assertThrows(CustomException.class, () -> landlord.generateInvoice(ownerId,item));
        }
        var zero = request(3,year);
        zero.setReadings(new MeterReadings(0d,0d,0d,0d));
        assertEquals(0d,landlord.generateInvoice(ownerId,zero).getElectricityFee());
    }

    @Test void batchRechecksPreviewAndRollsBackEarlierRoomsAndNotices() {
        var owner = contract.getLandlord();
        var renter = contract.getTenant();
        var room = rooms.save(Room.builder().landlord(owner).roomName("Studio 506").address("Ha Noi")
                .area(20d).price(2000000d).status(RoomStatus.RENTED).build());
        var second = contracts.save(Contract.builder().room(room).tenant(renter).landlord(owner)
                .startDate(contract.getStartDate()).endDate(contract.getEndDate()).monthlyRent(2000000d)
                .depositAmount(0d).status(ContractStatus.ACTIVE).build());
        var a = metered(3,year,10,20);
        var b = metered(3,year,1,5);
        b.setContractId(second.getId());
        var items = List.of(b,a);
        var draft = new Batch(items,null);
        assertThrows(CustomException.class, () -> monthly.preview(ownerId,new Batch(List.of(a,a),null)));
        assertThrows(CustomException.class, () -> monthly.preview(ownerId,new Batch(List.of(a,metered(4,year,1,5)),null)));
        assertThrows(CustomException.class, () -> monthly.preview(tenantId,draft));
        assertThrows(CustomException.class, () -> monthly.issue(ownerId,draft));
        var quoted = monthly.preview(ownerId,draft);
        assertEquals(2,quoted.size());
        assertEquals(contract.getId(),quoted.getFirst().contractId());
        assertEquals(0,notices.countByUserAndIsReadFalse(renter));
        second.setMonthlyRent(2500000d);
        contracts.save(second);
        assertEquals(409,assertThrows(CustomException.class, () -> monthly.issue(ownerId,new Batch(items,quoted))).getStatus());
        assertFalse(invoices.existsByContractIdAndMonthAndYear(contract.getId(),3,year));
        assertEquals(0,notices.countByUserAndIsReadFalse(renter));
        var confirmed = new Batch(items,monthly.preview(ownerId,draft));
        assertEquals(2,monthly.issue(ownerId,confirmed).size());
        assertThrows(CustomException.class, () -> monthly.issue(ownerId,confirmed));
        assertEquals(2,notices.countByUserAndIsReadFalse(renter));
        assertEquals(2,monthly.ledger(ownerId).items().size());
    }

    @Test void concurrentBatchConfirmationsCannotChargeTwice() throws Exception {
        var items = List.of(metered(3,year,5,25));
        var batch = new Batch(items,monthly.preview(ownerId,new Batch(items,null)));
        var barrier = new CyclicBarrier(2);
        Callable<Integer> submit = () -> {
            barrier.await(10,TimeUnit.SECONDS);
            try {
                monthly.issue(ownerId,batch);
                return 200;
            } catch (CustomException e) {
                return e.getStatus();
            }
        };
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(submit);
            var b = pool.submit(submit);
            assertEquals(java.util.Set.of(200,409),java.util.Set.of(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS)));
        }
        assertEquals(1,monthly.ledger(ownerId).items().size());
        assertEquals(1,notices.countByUserAndIsReadFalse(contract.getTenant()));
    }

    @Test void previewAndConfirmRoundTripThroughHttp() throws Exception {
        String owner = "Bearer " + tokens.generateToken(contract.getLandlord().getEmail());
        String renter = "Bearer " + tokens.generateToken(contract.getTenant().getEmail());
        String url = "/api/v1/invoices/landlord/";
        String items = """
                [{"contractId":%d,"month":3,"year":%d,"internetFee":0,"readings":{
                "electricityStart":10,"electricityEnd":15.2,"waterStart":1,"waterEnd":2}}]
                """.formatted(contract.getId(),year);
        var preview = mvc.perform(post(url+"batch/preview").header("Authorization",owner)
                .contentType("application/json").content("{\"items\":" + items + "}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].electricity").value(5.2))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        String body = "{\"items\":" + items + ",\"reviewed\":" + preview + "}";
        mvc.perform(post(url+"batch").header("Authorization",renter).contentType("application/json").content(body))
                .andExpect(status().isForbidden());
        mvc.perform(post(url+"batch").header("Authorization",owner).contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0]").isNumber());
        mvc.perform(get(url+"meters?year="+year+"&month=4").header("Authorization",owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].previous.electricityEnd").value(15.2));
        mvc.perform(get(url+"receivables").header("Authorization",owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].totalAmount").value(3093200));
        mvc.perform(get(url+"receivables").header("Authorization",renter)).andExpect(status().isForbidden());
    }

    @Test void ledgerExcludesPlatformCancelledPaidAndOtherOwners() {
        var overdue = landlord.generateInvoice(ownerId,request(3,year-1));
        var pending = landlord.generateInvoice(ownerId,request(4,year-1));
        tenant.tenantConfirmPayment(tenantId,pending.getId());
        var cancelled = invoices.findById(landlord.generateInvoice(ownerId,request(5,year-1)).getId()).orElseThrow();
        cancelled.setStatus(InvoiceStatus.CANCELLED);
        invoices.save(cancelled);
        var platform = invoices.findById(landlord.generateInvoice(ownerId,request(6,year-1)).getId()).orElseThrow();
        platform.setPaymentRecipient("PLATFORM");
        invoices.save(platform);
        assertTrue(monthly.ledger(tenantId).items().isEmpty());
        var items = monthly.ledger(ownerId).items();
        assertEquals(2,items.size());
        assertEquals(overdue.getId(),items.getFirst().id());
        assertEquals(InvoiceStatus.PENDING_CONFIRM,items.getLast().status());
        landlord.markAsPaid(ownerId,pending.getId());
        assertEquals(1,monthly.ledger(ownerId).items().size());
    }

    @Test void consecutivePeriodsAndLeapYears() {
        for (int day = 29; day <= 31; day++) {
            contract.setStartDate(LocalDate.of(2023,1,day));
            contract.setEndDate(LocalDate.of(2025,1,day));
            var first = BillingPeriod.of(contract,1,2023);
            for (int i = 1; i < 24; i++) {
                var month = YearMonth.of(2023,1).plusMonths(i);
                var next = BillingPeriod.of(contract,month.getMonthValue(),month.getYear());
                assertEquals(first.end().plusDays(1), next.start());
                assertEquals(Math.min(day,month.lengthOfMonth()),next.start().getDayOfMonth());
                first = next;
            }
            assertThrows(CustomException.class, () -> BillingPeriod.of(contract,1,2025));
        }
    }

    @Test void validateBothWritesAndRecalculateDueDate() {
        assertThrows(CustomException.class, () -> landlord.generateInvoice(ownerId,request(12,year-2)));
        assertThrows(CustomException.class, () -> landlord.generateInvoice(ownerId,request(6,year+1)));
        var old = landlord.generateInvoice(ownerId,request(2,year-1));
        assertEquals(InvoiceStatus.OVERDUE, old.getStatus());
        assertEquals(LocalDate.of(year-1,3,30),old.getBillingEndDate());
        assertThrows(CustomException.class, () -> landlord.updateInvoice(ownerId,old.getId(),request(7,year+1)));
        var updated = landlord.updateInvoice(ownerId,old.getId(),request(5,year+1));
        assertEquals(contract.getEndDate(),updated.getBillingEndDate());
        assertEquals(contract.getEndDate().plusDays(5),updated.getDueDate());
        assertEquals(InvoiceStatus.UNPAID,updated.getStatus());
        var other = landlord.generateInvoice(ownerId,request(4,year+1));
        assertEquals(409,assertThrows(CustomException.class, () ->
                landlord.updateInvoice(ownerId,other.getId(),request(5,year+1))).getStatus());
    }

    @Test void explicitZeroVsDefaultsAndStaleEdits() {
        var req = request(2,year);
        var original = landlord.generateInvoice(ownerId,req);
        assertEquals(3150000d,original.getTotalAmount());
        req.setVersion(original.getVersion());
        req.setElectricityIndex(5d);
        req.setInternetFee(0d);
        req.setServiceFee(0d);
        var updated = landlord.updateInvoice(ownerId,original.getId(),req);
        assertEquals(3017500d,updated.getTotalAmount());
        assertTrue(updated.getVersion() > original.getVersion());
        assertEquals(409,assertThrows(CustomException.class, () ->
                landlord.updateInvoice(ownerId,updated.getId(),req)).getStatus());
        assertEquals(409,assertThrows(CustomException.class, () ->
                tenant.tenantConfirmPayment(tenantId,updated.getId(),original.getVersion())).getStatus());
        assertEquals(409,assertThrows(CustomException.class, () ->
                landlord.deleteInvoice(ownerId,updated.getId(),original.getVersion())).getStatus());
        req.setVersion(updated.getVersion());
        req.setAdditionalFee(Double.NaN);
        assertThrows(CustomException.class, () -> landlord.updateInvoice(ownerId,original.getId(),req));
        req.setAdditionalFee(-1d);
        assertThrows(CustomException.class, () -> landlord.updateInvoice(ownerId,original.getId(),req));
    }

    @Test void simultaneousCreatesAndDatabaseConstraint() throws Exception {
        var barrier = new CyclicBarrier(2);
        Callable<Integer> submit = () -> {
            barrier.await(10,TimeUnit.SECONDS);
            try {
                landlord.generateInvoice(ownerId,request(3,year));
                return 201;
            } catch (CustomException e) {
                return e.getStatus();
            }
        };
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(submit);
            var b = pool.submit(submit);
            assertEquals(java.util.Set.of(201,409),java.util.Set.of(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS)));
        }
        var page = invoices.findByContractId(contract.getId(),PageRequest.of(0,10));
        assertEquals(1,page.getTotalElements());
        var duplicate = page.getContent().getFirst();
        duplicate.setId(null);
        assertThrows(DataIntegrityViolationException.class, () -> invoices.saveAndFlush(duplicate));
    }

    @Test void protectPendingPaidAndCancelledInvoices() {
        var req = request(3,year);
        var id = landlord.generateInvoice(ownerId,req).getId();
        assertThrows(CustomException.class, () -> landlord.markAsPaid(ownerId,id));
        tenant.tenantConfirmPayment(tenantId,id);
        assertThrows(CustomException.class, () -> landlord.deleteInvoice(ownerId,id));
        assertThrows(CustomException.class, () -> landlord.updateInvoice(ownerId,id,req));
        landlord.markAsPaid(ownerId,id);
        assertThrows(CustomException.class, () -> landlord.markAsPaid(ownerId,id));
        assertThrows(CustomException.class, () -> landlord.deleteInvoice(ownerId,id));
        var other = landlord.generateInvoice(ownerId,request(4,year));
        var cancelled = invoices.findById(other.getId()).orElseThrow();
        cancelled.setStatus(InvoiceStatus.CANCELLED);
        invoices.save(cancelled);
        assertThrows(CustomException.class, () -> landlord.markAsPaid(ownerId,other.getId()));
        assertThrows(CustomException.class, () -> landlord.deleteInvoice(ownerId,other.getId()));
        assertThrows(CustomException.class, () -> landlord.updateInvoice(ownerId,other.getId(),req));
    }

    @Test void authenticatedApiHandlesContractPickerAndFilteredPages() throws Exception {
        String owner = "Bearer " + tokens.generateToken(contract.getLandlord().getEmail());
        String renter = "Bearer " + tokens.generateToken(contract.getTenant().getEmail());
        String url = "/api/v1/invoices/";
        mvc.perform(get(url+"landlord/contracts").header("Authorization",owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(contract.getId()))
                .andExpect(jsonPath("$[0].headcount").value(1));
        mvc.perform(get(url+"landlord/contracts").header("Authorization",renter)).andExpect(status().isForbidden());
        String body = """
                {"contractId":%d,"month":2,"year":%d,"internetFee":0,"serviceFee":0}
                """.formatted(contract.getId(),year-1);
        mvc.perform(post(url+"landlord").header("Authorization",owner).contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalAmount").value(3000000));
        mvc.perform(post(url+"landlord").header("Authorization",owner).contentType("application/json").content(body))
                .andExpect(status().isConflict());
        mvc.perform(get(url+"landlord?page=0&size=10&status=OVERDUE&month=2&search=Test").header("Authorization",owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].internetFee").value(0))
                .andExpect(jsonPath("$.totalPages").value(1));
        mvc.perform(get(url+"tenant?page=0&size=10&search=505").header("Authorization",renter))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].status").value("OVERDUE"));
    }

    @Test void filteredPagesAreScopedAndContractPickerDoesNotStopAtTen() {
        for (int i=0; i<10; i++) {
            contracts.save(Contract.builder().room(contract.getRoom()).landlord(contract.getLandlord())
                    .tenant(contract.getTenant()).startDate(contract.getStartDate()).endDate(contract.getEndDate())
                    .monthlyRent(1000000d).depositAmount(0d).status(ContractStatus.ACTIVE).build());
        }
        var options = landlord.invoiceOptions(ownerId);
        assertEquals(11,options.size());
        assertEquals(1,options.getFirst().headcount());
        assertTrue(landlord.invoiceOptions(tenantId).isEmpty());
        var first = landlord.generateInvoice(ownerId,request(2,year-1));
        var second = landlord.generateInvoice(ownerId,request(3,year-1));
        var page = PageRequest.of(1,1,Sort.by("id").descending());
        var result = landlord.getLandlordInvoices(ownerId,null,year-1,InvoiceStatus.OVERDUE," TENANT ",page);
        assertEquals(2,result.getTotalElements());
        assertEquals(first.getId(),result.getContent().getFirst().getId());
        assertEquals(second.getId(),landlord.getLandlordInvoices(ownerId,3,null,null,"studio",page.first())
                .getContent().getFirst().getId());
        assertEquals(0,landlord.getLandlordInvoices(ownerId,null,null,null,"%",page).getTotalElements());
        assertEquals(0,landlord.getLandlordInvoices(tenantId,null,null,null,"",page).getTotalElements());
        assertEquals(0,tenant.getTenantInvoices(ownerId,null,"",page).getTotalElements());
        assertEquals(2,tenant.getTenantInvoices(tenantId,null,"p-505",page).getTotalElements());
        assertEquals(2,tenant.getTenantInvoices(tenantId,InvoiceStatus.OVERDUE,"ha noi",page).getTotalElements());
        assertEquals(0,tenant.getTenantInvoices(tenantId,InvoiceStatus.PAID,"",page).getTotalElements());
    }
}
