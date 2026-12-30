package ra.demo.service;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.domain.Pageable;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import ra.demo.exception.CustomException;
import ra.demo.model.dto.request.RentalRequestDto;
import ra.demo.model.entity.*;
import ra.demo.model.entity.BookingEvent.Kind;
import ra.demo.model.enums.*;
import ra.demo.repository.*;
import ra.demo.security.JwtTokenProvider;
import ra.demo.service.admin.AdminRentalRequestService;
import ra.demo.service.common.*;
import ra.demo.service.landlord.LandlordRentalRequestService;
import ra.demo.service.tenant.TenantRentalRequestService;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static ra.demo.service.common.ViewingHoldService.Action.*;

@SpringBootTest(properties="spring.datasource.url=${TROZI_TEST_BOOKING_URL:jdbc:h2:mem:booking;DB_CLOSE_DELAY=-1;MODE=PostgreSQL;NON_KEYWORDS=MONTH,YEAR;LOCK_TIMEOUT=10000}")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@DirtiesContext
class BookingHistoryIntegrationTest {
    @Autowired UserRepository users;
    @Autowired RoomRepository rooms;
    @Autowired RentalRequestRepository requests;
    @Autowired TenantRentalRequestService tenants;
    @Autowired LandlordRentalRequestService owners;
    @Autowired AdminRentalRequestService deposits;
    @Autowired ViewingHoldService holds;
    @Autowired BookingHistory history;
    @Autowired TransactionTemplate tx;
    @Autowired MockMvc mvc;
    @Autowired JwtTokenProvider jwt;
    static final AtomicInteger seq = new AtomicInteger(936000000);
    User owner, a, b, admin;
    Room room;

    User user(UserRole role) {
        String phone = "0"+seq.incrementAndGet();
        return users.save(User.builder().fullName("Private Name").email(phone+"@example.org").phoneNumber(phone)
                .password("unused").status(UserStatus.ACTIVE).role(role).build());
    }
    String auth(User user) { return "Bearer "+jwt.generateToken(user.getEmail()); }
    String url(Long id) { return "/api/rental-requests/"+id; }
    String time(int days) { return LocalDate.now(PaymentTerms.ZONE).plusDays(days)+"T15:00"; }
    Long create(User tenant, boolean direct) {
        var dto = new RentalRequestDto();
        dto.setDirectHold(direct);
        if (!direct) dto.setPreferredViewingTime(time(1));
        dto.setMessage("Private viewing note");
        return tenants.createRequest(tenant.getEmail(),room.getId(),dto).getId();
    }
    List<Kind> kinds(Long id) {
        return history.get(id,admin).entries().stream().map(BookingHistory.Entry::kind).toList();
    }
    void past(Long id) {
        var r = requests.findById(id).orElseThrow();
        r.setStageDeadline(Instant.now().minusSeconds(30));
        requests.save(r);
    }
    @BeforeEach void init() {
        owner=user(UserRole.LANDLORD); a=user(UserRole.TENANT); b=user(UserRole.TENANT); admin=user(UserRole.ADMIN);
        room=rooms.save(Room.builder().landlord(owner).roomName("Studio").price(3000000d)
                .area(25d).address("123 Cầu Giấy, Hà Nội").status(RoomStatus.DISPLAYING).build());
    }

    @Test void reschedulePreservesPreviousTimeAndCancellationIsPrivateToTheParties() throws Exception {
        var id=create(a,false);
        owners.updateRequestStatus(owner.getEmail(),id,"ACCEPTED",null);
        holds.act(a.getEmail(),id,RESCHEDULE,time(2));
        mvc.perform(put(url(id)+"/cancel").header("Authorization",auth(a)).contentType("application/json")
                .content("{\"reason\":\"Đổi lịch 0987654321 tại 123 Cầu Giấy\"}")).andExpect(status().isOk());
        assertEquals(List.of(Kind.CANCELLED,Kind.RESCHEDULED,Kind.VIEWING_APPROVED,Kind.VIEWING_REQUESTED),kinds(id));
        assertNull(requests.findById(id).orElseThrow().getStageDeadline());
        var rows=history.get(id,owner).entries();
        assertEquals(rows.get(1).viewingAt(),rows.get(3).viewingAt().plus(Duration.ofDays(1)));
        for (var user : List.of(a,owner,admin)) {
            var body=mvc.perform(get(url(id)+"/history").header("Authorization",auth(user)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.complete").value(true))
                    .andExpect(jsonPath("$.entries[0].reason").value("Đổi lịch *** tại ***"))
                    .andExpect(jsonPath("$.entries[0].actor").value("TENANT"))
                    .andReturn().getResponse().getContentAsString();
            assertFalse(body.contains("0987654321") || body.contains("Private") || body.contains("@example.org"));
        }
        mvc.perform(get(url(id)+"/history")).andExpect(status().isUnauthorized());
        for (var outsider : List.of(b,user(UserRole.LANDLORD)))
            mvc.perform(get(url(id)+"/history").header("Authorization",auth(outsider))).andExpect(status().isNotFound());
        mvc.perform(delete(url(id)).header("Authorization",auth(a))).andExpect(status().isOk());
        assertTrue(tenants.getMyRequests(a.getEmail(), Pageable.unpaged()).isEmpty());
        assertEquals(1,owners.getLandlordRequests(owner.getEmail(),null,Pageable.unpaged()).getTotalElements());
        assertEquals(4,history.get(id,owner).entries().size());
    }

    @Test void ownerCancellationAndRefundHaveSeparateReasonsAndCannotRepeat() throws Exception {
        var id=create(a,true);
        var rival=create(b,true);
        holds.act(owner.getEmail(),id,APPROVE,null);
        tenants.tenantConfirmDeposit(a.getEmail(),id);
        deposits.adminConfirmDeposit(admin.getEmail(),id);
        assertEquals(Kind.ROOM_TAKEN,kinds(rival).getFirst());
        mvc.perform(put(url(id)+"/cancel-paid-viewing").header("Authorization",auth(owner))
                .contentType("application/json").content("{\"reason\":\"Phòng cần sửa mái\"}")).andExpect(status().isOk());
        assertThrows(CustomException.class,()->owners.cancelPaidViewing(owner.getEmail(),id,"Lặp"));
        assertThrows(RuntimeException.class,()->tenants.createRequest(b.getEmail(),room.getId(),new RentalRequestDto()));
        deposits.adminRefundDeposit(admin.getEmail(),id,"Đã hoàn đủ");
        assertThrows(CustomException.class,()->deposits.adminRefundDeposit(admin.getEmail(),id,"Lặp"));
        var entries=history.get(id,a).entries();
        assertEquals(List.of(Kind.REFUNDED,Kind.OWNER_CANCELLED,Kind.DEPOSIT_CONFIRMED,
                Kind.TRANSFER_REPORTED,Kind.HOLD_APPROVED,Kind.HOLD_REQUESTED),kinds(id));
        assertEquals("Đã hoàn đủ",entries.get(0).reason());
        assertEquals("Phòng cần sửa mái",entries.get(1).reason());
        assertNotNull(create(b,true));
    }

    @Test void concurrentDirectHoldsAndDuplicateCallbackProduceOneWinner() throws Exception {
        var x=create(a,true);
        var y=create(b,true);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var gate=new CyclicBarrier(2);
            List<Future<Boolean>> results=new ArrayList<>();
            for(var id:List.of(x,y)) results.add(pool.submit(()->{
                gate.await(10,TimeUnit.SECONDS);
                try { holds.act(owner.getEmail(),id,APPROVE,null); return true; }
                catch(CustomException conflict) { assertEquals(409,conflict.getStatus()); return false; }
            }));
            boolean first=results.get(0).get(20,TimeUnit.SECONDS);
            assertNotEquals(first,results.get(1).get(20,TimeUnit.SECONDS));
            Long winner=first ? x : y;
            assertEquals(List.of(Kind.HOLD_REQUESTED),kinds(first ? y : x));
            double amount=requests.findById(winner).orElseThrow().getDepositAmount();
            var p=pool.submit(()->deposits.receiveDeposit(winner,amount));
            var q=pool.submit(()->deposits.receiveDeposit(winner,amount));
            p.get(15,TimeUnit.SECONDS); q.get(15,TimeUnit.SECONDS);
            assertEquals(List.of(Kind.DEPOSIT_CONFIRMED,Kind.HOLD_APPROVED,Kind.HOLD_REQUESTED),kinds(winner));
        }
    }

    @Test void failedChangesDoNotLeaveEventsAndNewerDecisionSurvives() throws Exception {
        var id=create(a,true);
        tx.executeWithoutResult(t->{holds.act(owner.getEmail(),id,APPROVE,null);t.setRollbackOnly();});
        mvc.perform(put(url(id)+"/hold").param("action","REJECT").header("Authorization",auth(owner))
                .contentType("application/json").content("{\"reason\":\""+"a".repeat(241)+"\"}"))
                .andExpect(status().isBadRequest());
        assertEquals(List.of(Kind.HOLD_REQUESTED),kinds(id));
        mvc.perform(put(url(id)+"/hold").param("action","REJECT").header("Authorization",auth(owner))
                .contentType("application/json").content("{\"reason\":\"Trùng giờ bàn giao\"}"))
                .andExpect(status().isOk());
        assertThrows(CustomException.class,()->holds.act(owner.getEmail(),id,APPROVE,null));
        assertEquals("Trùng giờ bàn giao",history.get(id,a).entries().getFirst().reason());
        assertEquals(List.of(Kind.REJECTED,Kind.HOLD_REQUESTED),kinds(id));
    }

    @Test void expiredCodeCannotConsumeTheNextHold() {
        var x=create(a,true);
        var y=create(b,true);
        holds.act(owner.getEmail(),x,APPROVE,null);
        past(x);
        holds.act(owner.getEmail(),y,APPROVE,null);
        deposits.receiveDeposit(x,50000d);
        holds.expire(x);
        holds.expire(x);
        assertEquals(List.of(Kind.PAYMENT_EXPIRED,Kind.HOLD_APPROVED,Kind.HOLD_REQUESTED),kinds(x));
        assertTrue(requests.findById(y).orElseThrow().paymentOpen());
        assertThrows(RuntimeException.class,()->tenants.tenantConfirmDeposit(a.getEmail(),x));
    }

    @Test void hiddenListingAndLegacyPaymentAreCheckedAtApproval() {
        var id=create(a,true);
        room.setHiddenByAdmin(true); rooms.save(room);
        assertThrows(CustomException.class,()->holds.act(owner.getEmail(),id,APPROVE,null));
        room.setHiddenByAdmin(false); rooms.save(room);
        var old=requests.save(RentalRequest.builder().room(room).tenant(b).status(RequestStatus.PENDING).build());
        assertFalse(history.get(old.getId(),b).complete());
        assertTrue(kinds(old.getId()).isEmpty());
        holds.act(owner.getEmail(),id,APPROVE,null);
        assertThrows(CustomException.class,()->owners.updateRequestStatus(owner.getEmail(),old.getId(),"ACCEPTED",null));
        assertTrue(kinds(old.getId()).isEmpty());
        room.setHiddenByAdmin(true); rooms.save(room);
        assertThrows(CustomException.class,()->tenants.tenantConfirmDeposit(a.getEmail(),id));
        assertEquals(Kind.HOLD_APPROVED,kinds(id).getFirst());
    }

    @Test void oldClientsCanCancelWithoutSendingNotesAndDeadlineExpiryIsRecordedOnce() throws Exception {
        var id=create(a,false);
        mvc.perform(put(url(id)+"/cancel").header("Authorization",auth(a))).andExpect(status().isOk());
        assertEquals("Người thuê đã rút yêu cầu.",history.get(id,a).entries().getFirst().reason());
        var other=create(b,true);
        past(other);
        holds.expire(other);
        holds.expire(other);
        assertEquals(List.of(Kind.APPROVAL_EXPIRED,Kind.HOLD_REQUESTED),kinds(other));
    }
}
