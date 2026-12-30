package ra.demo.service;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import ra.demo.exception.CustomException;
import ra.demo.model.entity.*;
import ra.demo.model.enums.*;
import ra.demo.repository.*;
import ra.demo.scheduler.InvoiceScheduler;
import ra.demo.security.JwtTokenProvider;
import ra.demo.service.common.*;
import ra.demo.service.common.LeaseService.*;
import ra.demo.service.landlord.LandlordContractService;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static ra.demo.model.entity.LeaseEvent.Kind.*;
import static ra.demo.model.entity.LeaseEvent.State.*;
import static ra.demo.model.enums.DepositCustodyStatus.*;

@SpringBootTest(properties="spring.datasource.url=${TROZI_TEST_LEASE_URL:jdbc:h2:mem:lease;DB_CLOSE_DELAY=-1;MODE=PostgreSQL;NON_KEYWORDS=MONTH,YEAR;LOCK_TIMEOUT=10000}")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@DirtiesContext
class LeaseIntegrationTest {
    @Autowired LeaseService lease;
    @Autowired ra.demo.service.landlord.LandlordInvoiceService billing;
    @Autowired ra.demo.service.admin.SettlementService settlement;
    @Autowired ContractDepositSettlementService deposits;
    @Autowired LandlordContractService landlords;
    @Autowired UserRepository users;
    @Autowired RoomRepository rooms;
    @Autowired ContractRepository contracts;
    @Autowired InvoiceRepository invoices;
    @Autowired InvoiceScheduler scheduler;
    @Autowired NotificationRepository notifications;
    @Autowired MockMvc mvc;
    @Autowired JwtTokenProvider tokens;
    static final AtomicInteger seq = new AtomicInteger(938000000);
    final LocalDate today = LocalDate.now(PaymentTerms.ZONE);
    final Decision accept = new Decision(ACCEPTED,"");
    User owner,tenant,admin;
    Long id, roomId;
    User user(UserRole role) {
        var phone = "0"+seq.incrementAndGet();
        return users.save(User.builder().fullName("Test "+role).email(phone+"@example.org").phoneNumber(phone)
                .role(role).password("unused").status(UserStatus.ACTIVE).build());
    }

    @BeforeEach void setup() {
        owner=user(UserRole.LANDLORD);
        tenant=user(UserRole.TENANT);
        admin=user(UserRole.ADMIN);
        var room=rooms.save(Room.builder().roomName("P101").landlord(owner).address("HN").price(3000000d)
                .area(30d).status(RoomStatus.RENTED).build());
        roomId=room.getId();
        id=contracts.save(Contract.builder().room(room).tenant(tenant).landlord(owner)
                .startDate(today.minusMonths(3)).endDate(today.plusDays(30)).monthlyRent(3000000d)
                .depositAmount(2500000d).heldDepositAmount(2500000d).depositCustodyStatus(HELD_BY_PLATFORM)
                .status(ContractStatus.ACTIVE).build()).getId();
    }
    Contract current() { return contracts.findById(id).orElseThrow(); }
    String auth(User u) { return "Bearer "+tokens.generateToken(u.getEmail()); }
    Proposal renewal() { return new Proposal(RENEW,today.plusMonths(7),"Gia hạn",null,null,null,null,null); }
    Proposal report(LeaseEvent.Kind kind,double power) {
        return new Proposal(kind,today,"Sạch, cửa tốt","1 giường",2,power,10d,List.of());
    }
    void leave() {
        var event=lease.propose(id,owner,report(MOVE_OUT,100));
        lease.decide(id,event.id(),tenant,accept);
    }
    void release(double amount) {
        deposits.adminReleaseDeposit(admin.getEmail(),id,amount,"Đã đối soát","GD-"+id);
    }

    @Test void renewalNeedsOtherPartyAndDoesNotChargeAgain() {
        var e=lease.propose(id,tenant,renewal());
        assertEquals(today.plusDays(30),current().getEndDate());
        assertThrows(CustomException.class,()->lease.decide(id,e.id(),tenant,accept));
        assertThrows(CustomException.class,()->lease.propose(id,owner,renewal()));
        assertThrows(CustomException.class,()->lease.decide(id,e.id(),owner,new Decision(WITHDRAWN,"")));
        lease.decide(id,e.id(),owner,accept);
        assertEquals(today.plusDays(30),current().getOriginalEndDate());
        assertEquals(today.plusMonths(7),current().getEndDate());
        assertEquals(2500000d,current().getHeldDepositAmount());
        assertEquals(3000000d,current().getMonthlyRent());
        assertTrue(invoices.findByContractId(id,org.springframework.data.domain.Pageable.unpaged()).isEmpty());
        assertThrows(CustomException.class,()->lease.decide(id,e.id(),owner,accept));
        assertThrows(CustomException.class,()->lease.propose(id,owner,renewal()));
    }

    @Test void refusalWithdrawalAndAgreedNotice() {
        var e=lease.propose(id,owner,renewal());
        assertThrows(CustomException.class,()->lease.decide(id,e.id(),tenant,new Decision(REJECTED," ")));
        lease.decide(id,e.id(),tenant,new Decision(REJECTED,"Tôi sẽ chuyển đi"));
        assertEquals(today.plusDays(30),current().getEndDate());
        var draft=lease.propose(id,tenant,renewal());
        lease.decide(id,draft.id(),tenant,new Decision(WITHDRAWN,""));
        var n=lease.propose(id,tenant,new Proposal(NOTICE,today.plusDays(15),"",null,null,null,null,null));
        lease.decide(id,n.id(),owner,accept);
        assertEquals(today.plusDays(15),current().getAgreedMoveOut());
        assertEquals(ContractStatus.ACTIVE,current().getStatus());
        assertThrows(CustomException.class,()->lease.propose(id,owner,renewal()));
        assertEquals(3,lease.history(id,tenant).entries().size());
        var undo=lease.propose(id,owner,new Proposal(CANCEL_NOTICE,today.plusDays(15),"",null,null,null,null,null));
        assertNotNull(current().getAgreedMoveOut());
        lease.decide(id,undo.id(),tenant,accept);
        assertNull(current().getAgreedMoveOut());
        lease.propose(id,tenant,renewal());
    }

    @Test void twoHandoverReportsAndFullDeposit() {
        assertThrows(CustomException.class,()->deposits.proposeSettlement(owner.getEmail(),id,0d,""));
        assertThrows(CustomException.class,()->release(0));
        assertThrows(CustomException.class,()->landlords.terminateContract(owner.getId(),id));
        assertThrows(CustomException.class,()->lease.propose(id,tenant,report(MOVE_IN,50)));
        var enter=lease.propose(id,owner,report(MOVE_IN,50));
        lease.decide(id,enter.id(),tenant,accept);
        assertEquals(50d,lease.history(id,tenant).electricity());
        assertThrows(CustomException.class,()->lease.propose(id,owner,report(MOVE_IN,51)));
        assertThrows(CustomException.class,()->lease.propose(id,owner,report(MOVE_OUT,49)));
        leave();
        assertEquals(today,current().getReturnedOn());
        assertEquals(ContractStatus.TERMINATED,current().getStatus());
        assertEquals(RoomStatus.TEMPORARILY_HIDDEN,rooms.findById(roomId).orElseThrow().getStatus());
        assertThrows(CustomException.class,()->lease.propose(id,owner,renewal()));
        assertThrows(CustomException.class,()->deposits.proposeSettlement(owner.getEmail(),id,2500001d,"Lỗi"));
        assertThrows(CustomException.class,()->deposits.proposeSettlement(owner.getEmail(),id,null,""));
        deposits.proposeSettlement(owner.getEmail(),id,0d,"");
        assertEquals(READY_TO_RELEASE,current().getDepositCustodyStatus());
        assertThrows(CustomException.class,()->release(100));
        assertThrows(CustomException.class,()->deposits.adminReleaseDeposit(owner.getEmail(),id,0d,"","TEST"));
        assertThrows(CustomException.class,()->deposits.adminReleaseDeposit(admin.getEmail(),id,0d,"",""));
        release(0);
        assertEquals(RELEASED,current().getDepositCustodyStatus());
        assertEquals(2500000d,current().getSettlementRefundAmount());
        assertEquals("GD-"+id,current().getSettlementReference());
        assertThrows(CustomException.class,()->release(0));
    }

    @Test void deductionDisputeAndManualAdjudication() {
        leave();
        assertThrows(CustomException.class,()->deposits.proposeSettlement(owner.getEmail(),id,100000d,""));
        deposits.proposeSettlement(owner.getEmail(),id,200000d,"Hỏng bàn");
        assertThrows(CustomException.class,()->release(200000));
        deposits.tenantDisputeSettlement(tenant.getEmail(),id,"Bàn hỏng từ lúc nhận");
        assertThrows(CustomException.class,()->deposits.proposeSettlement(owner.getEmail(),id,0d,""));
        assertThrows(CustomException.class,()->deposits.adminReleaseDeposit(admin.getEmail(),id,100000d,"","GD1"));
        release(100000);
        assertEquals(2400000d,current().getSettlementRefundAmount());
        assertEquals(100000d,current().getSettlementDeductionAmount());
        assertEquals("Bàn hỏng từ lúc nhận",current().getSettlementTenantNote());
        assertEquals("Hỏng bàn",current().getSettlementReason());
        assertEquals("Đã đối soát",current().getSettlementDecisionNote());
    }

    @Test void approvedDeductionCannotBeChangedAndConcurrentReleasesOnlyCommitOnce() throws Exception {
        leave();
        deposits.proposeSettlement(owner.getEmail(),id,500000d,"Thay khóa");
        deposits.tenantConfirmSettlement(tenant.getEmail(),id);
        assertThrows(CustomException.class,()->release(600000));
        var gate=new CyclicBarrier(2);
        Callable<Integer> attempt=()->{
            gate.await(10,TimeUnit.SECONDS);
            try { release(500000); return 1; }
            catch(CustomException e) { assertEquals(409,e.getStatus()); return 0; }
        };
        try (var pool=Executors.newFixedThreadPool(2)) {
            var a=pool.submit(attempt);
            var b=pool.submit(attempt);
            assertEquals(1,a.get(20,TimeUnit.SECONDS)+b.get(20,TimeUnit.SECONDS));
        }
        assertEquals(2000000d,current().getSettlementRefundAmount());
    }

    @Test void openEscrowAndUnreconciledPaymentBlockReturn() {
        var bill=invoices.save(Invoice.builder().contract(current()).isFirstInvoice(true).paymentRecipient("PLATFORM")
                .payoutStatus(PayoutStatus.WAITING_CHECKIN).status(InvoiceStatus.PAID).year(today.getYear()).month(1)
                .roomFee(3000000d).totalAmount(5500000d).dueDate(today).build());
        assertThrows(CustomException.class,()->lease.propose(id,owner,report(MOVE_OUT,23)));
        bill.setPayoutStatus(PayoutStatus.DISBURSED);
        invoices.save(bill);
        var out=lease.propose(id,owner,report(MOVE_OUT,23));
        invoices.save(Invoice.builder().contract(current()).status(InvoiceStatus.PENDING_CONFIRM).year(today.getYear())
                .month(2).roomFee(3000000d).totalAmount(3000000d).dueDate(today).build());
        assertThrows(CustomException.class,()->lease.decide(id,out.id(),tenant,accept));
        assertEquals(3000000d,lease.history(id,tenant).pending());
    }

    @Test void expiryAndRemindersDoNotRelistOccupiedRoom() {
        scheduler.dailyInvoiceCheck();
        scheduler.dailyInvoiceCheck();
        assertEquals(1,notifications.countByUserAndIsReadFalse(tenant));
        var c=current();
        c.setEndDate(today.minusDays(1));
        contracts.save(c);
        scheduler.dailyInvoiceCheck();
        assertEquals(ContractStatus.EXPIRED,current().getStatus());
        assertEquals(RoomStatus.RENTED,rooms.findById(roomId).orElseThrow().getStatus());
        assertThrows(CustomException.class,()->lease.propose(id,owner,renewal()));
        leave();
    }

    @Test void signedHandoverPreservesMeterEvidenceAndOutstandingDebt() {
        var bill=invoices.save(Invoice.builder().contract(current()).status(InvoiceStatus.UNPAID).year(today.getYear())
                .month(1).roomFee(3000000d).totalAmount(3120000d).dueDate(today)
                .readings(new MeterReadings(30d,80d,1d,8d)).build());
        assertThrows(CustomException.class,()->lease.propose(id,owner,report(MOVE_IN,35)));
        assertThrows(CustomException.class,()->lease.propose(id,owner,report(MOVE_OUT,70)));
        leave();
        deposits.proposeSettlement(owner.getEmail(),id,0d,"");
        release(0);
        assertEquals(3120000d,lease.history(id,tenant).unpaid());
        assertThrows(CustomException.class,()->billing.deleteInvoice(owner.getId(),bill.getId(),bill.getVersion()));
        assertEquals(InvoiceStatus.UNPAID,invoices.findById(bill.getId()).orElseThrow().getStatus());
    }

    @Test void previousTenancyIsExcludedWhenARoomIsRentedAgain() {
        var old=current();
        old.setStatus(ContractStatus.EXPIRED);
        old.setEndDate(today.minusDays(1));
        contracts.save(old);
        var next=contracts.save(Contract.builder().room(old.getRoom()).landlord(owner).tenant(user(UserRole.TENANT))
                .startDate(today).endDate(today.plusMonths(6)).monthlyRent(3000000d).depositAmount(2500000d)
                .status(ContractStatus.ACTIVE).build());
        var options=contracts.invoiceOptions(owner.getId());
        assertEquals(1,options.size());
        assertEquals(next.getId(),options.getFirst().id());
    }

    @Test void expiryAllowsReconciliationAndFinalBillingOnlyUntilReturn() {
        var c=current();
        c.setEndDate(today.minusDays(1));
        c.setDepositCustodyStatus(NOT_HELD);
        c.setHeldDepositAmount(0d);
        contracts.save(c);
        var first=invoices.save(Invoice.builder().contract(current()).isFirstInvoice(true).paymentRecipient("PLATFORM")
                .payoutStatus(PayoutStatus.PENDING).status(InvoiceStatus.PENDING_CONFIRM).year(today.getYear()).month(1)
                .roomFee(3000000d).totalAmount(5500000d).dueDate(today).build());
        scheduler.dailyInvoiceCheck();
        assertEquals(ContractStatus.EXPIRED,current().getStatus());
        assertFalse(lease.history(id,tenant).firstSettled());
        settlement.confirm(admin.getEmail(),first.getId(),5500000d);
        assertEquals(HELD_BY_PLATFORM,current().getDepositCustodyStatus());
        assertTrue(settlement.unlockIfDue(first.getId()));
        settlement.disburse(admin.getEmail(),first.getId());
        assertEquals(1,contracts.invoiceOptions(owner.getId()).size());
        leave();
        assertTrue(contracts.invoiceOptions(owner.getId()).isEmpty());
    }

    @Test void httpDepositReleaseNeedsTenantConsentAndAdminReceipt() throws Exception {
        leave();
        String url="/api/v1/contracts/"+id+"/deposit/";
        String payout="/api/admin/contracts/"+id+"/deposit/release";
        String proposal="""
                {"deductionAmount":200000,"reason":"Hỏng ghế"}
                """;
        String receipt="""
                {"deductionAmount":200000,"note":"Đã chuyển","reference":"GD-123"}
                """;
        mvc.perform(post(url+"propose-settlement").header("Authorization",auth(owner))
                .contentType("application/json").content(proposal)).andExpect(status().isOk());
        mvc.perform(put(payout).header("Authorization",auth(admin)).contentType("application/json")
                .content(receipt)).andExpect(status().isConflict());
        mvc.perform(put(url+"tenant-confirm").header("Authorization",auth(tenant))).andExpect(status().isOk());
        mvc.perform(put(payout).header("Authorization",auth(owner)).contentType("application/json")
                .content(receipt)).andExpect(status().isForbidden());
        mvc.perform(put(payout).header("Authorization",auth(admin)).contentType("application/json")
                .content(receipt)).andExpect(status().isOk());
        assertEquals(2300000d,current().getSettlementRefundAmount());
        assertEquals("GD-123",current().getSettlementReference());
    }

    @Test void privatePhotosAndActorChecksOverHttp() throws Exception {
        var outsider=user(UserRole.TENANT);
        String url="/api/v1/contracts/"+id+"/lease";
        var bytes=new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(100,100,1),"jpeg",bytes);
        String body="""
                {"kind":"MOVE_IN","effectiveDate":"%s","notes":"OK","inventory":"Bed",
                "keyCount":1,"electricity":10,"water":0,"photos":["%s"]}
                """.formatted(today, Base64.getEncoder().encodeToString(bytes.toByteArray()));
        mvc.perform(post(url).header("Authorization",auth(owner)).contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.photoCount").value(1));
        Long event=lease.history(id,owner).entries().getFirst().id();
        mvc.perform(get(url).header("Authorization",auth(outsider))).andExpect(status().isForbidden());
        mvc.perform(get(url+"/"+event+"/photos").header("Authorization",auth(outsider))).andExpect(status().isForbidden());
        mvc.perform(get(url+"/"+event+"/photos").header("Authorization",auth(tenant))).andExpect(status().isOk())
                .andExpect(jsonPath("$[0]").isString()).andExpect(header().string("Cache-Control","no-store"));
        mvc.perform(put(url+"/"+event).header("Authorization",auth(tenant)).contentType("application/json")
                .content("{\"state\":\"ACCEPTED\"}")).andExpect(status().isOk());
        mvc.perform(get(url).header("Authorization",auth(admin))).andExpect(status().isOk())
                .andExpect(jsonPath("$.entries[0].state").value("ACCEPTED"));
    }
}
