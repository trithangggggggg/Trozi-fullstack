package ra.demo.service;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import ra.demo.exception.CustomException;
import ra.demo.model.dto.request.ReviewRequest;
import ra.demo.model.dto.request.RoomCriteria;
import ra.demo.model.entity.*;
import ra.demo.model.enums.*;
import ra.demo.repository.*;
import ra.demo.security.JwtTokenProvider;
import ra.demo.service.common.*;
import ra.demo.service.landlord.LandlordRentalRequestService;
import ra.demo.service.tenant.ReviewService;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties="spring.datasource.url=${TROZI_TEST_TRUST_URL:jdbc:h2:mem:trust;DB_CLOSE_DELAY=-1;MODE=PostgreSQL;NON_KEYWORDS=MONTH,YEAR;LOCK_TIMEOUT=10000}")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@DirtiesContext
class TrustIntegrationTest {
    @Autowired UserRepository users;
    @Autowired RoomRepository rooms;
    @Autowired ContractRepository contracts;
    @Autowired InvoiceRepository invoices;
    @Autowired RentalRequestRepository requests;
    @Autowired ReviewService reviews;
    @Autowired OwnerActivityService activity;
    @Autowired SavedSearchService saved;
    @Autowired ViewingHoldService holds;
    @Autowired LandlordRentalRequestService decisions;
    @Autowired MockMvc mvc;
    @Autowired JwtTokenProvider tokens;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

    static final AtomicInteger seq = new AtomicInteger(937000000);
    User owner, tenant, other;
    Room room;
    LocalDate today = LocalDate.now(PaymentTerms.ZONE);

    User user(UserRole role) {
        String phone = "0" + seq.incrementAndGet();
        return users.save(User.builder().fullName("Private Tenant").email(phone+"@example.org").phoneNumber(phone)
                .password("unused").status(UserStatus.ACTIVE).role(role).build());
    }
    String auth(User u) { return "Bearer " + tokens.generateToken(u.getEmail()); }
    Room listing(double rent) {
        return rooms.save(Room.builder().roomName("Trust"+owner.getId()).address("Cầu Giấy").landlord(owner)
                .price(rent).area(24d).latitude(21.03).longitude(105.85).maxCapacity(2)
                .status(RoomStatus.DISPLAYING).build());
    }
    Contract ended() {
        return contracts.save(Contract.builder().room(room).landlord(owner).tenant(tenant)
                .startDate(today.minusMonths(6)).endDate(today.minusDays(10)).status(ContractStatus.TERMINATED)
                .monthlyRent(room.getPrice()).depositAmount(50000d).build());
    }
    @BeforeEach void init() {
        owner = user(UserRole.LANDLORD);
        tenant = user(UserRole.TENANT);
        other = user(UserRole.TENANT);
        room = listing(3000000);
    }
    @Test void viewingAndCancellationNeverCountAsAStay() throws Exception {
        var c = ended();
        requests.save(RentalRequest.builder().tenant(tenant).room(room).status(RequestStatus.ACCEPTED)
                .postViewingFeedback(ViewingFeedback.MATCHED_WAITING_CONTRACT).build());
        var i = Invoice.builder().contract(c).month(1).year(2026).dueDate(today).status(InvoiceStatus.PAID).build();
        PaymentTerms.firstInvoice(i,null,50000);
        invoices.save(i);
        String path = "/api/reviews/room/"+room.getId();
        mvc.perform(get(path)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(post(path).header("Authorization",auth(tenant)).contentType("application/json")
                .content("{\"rating\":4}")).andExpect(status().isConflict());
        i.setCheckedInAt(Instant.now());
        i.setCancelledBeforeStart(true);
        i = invoices.save(i);
        assertTrue(reviews.eligible(tenant.getId(),room.getId()).isEmpty());
        i.setCancelledBeforeStart(false);
        invoices.save(i);
        assertEquals(List.of(c.getId()),reviews.eligible(tenant.getId(),room.getId()));
        jdbc.update("update contracts set start_date = ? where id = ?", today.plusDays(1),c.getId());
        assertTrue(reviews.eligible(tenant.getId(),room.getId()).isEmpty());
    }

    @Test void eligibilityStaysInSyncWithContractAndRepliesRemainAnonymous() throws Exception {
        var c = ended();
        c.setReturnedOn(today.minusDays(10));
        contracts.save(c);
        String path = "/api/reviews/room/"+room.getId();
        String eligibility = "/api/reviews/eligible/"+room.getId();
        mvc.perform(get(eligibility).header("Authorization",auth(tenant))).andExpect(status().isOk())
                .andExpect(jsonPath("$[0]").value(c.getId()));
        mvc.perform(get("/api/v1/contracts/tenant").header("Authorization",auth(tenant)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].reviewEligible").value(true));
        String body = "{\"rating\":4,\"comment\":\"Liên hệ 0987654321\",\"contractId\":"+c.getId()+"}";
        mvc.perform(post(path).header("Authorization",auth(other)).contentType("application/json")
                .content(body)).andExpect(status().isConflict());
        mvc.perform(post(path).header("Authorization",auth(tenant)).contentType("application/json")
                .content(body)).andExpect(status().isOk()).andExpect(jsonPath("$.verifiedStay").value(true));
        mvc.perform(get(eligibility).header("Authorization",auth(tenant))).andExpect(jsonPath("$.length()").value(0));
        var review = reviews.getReviewsForRoom(room.getId()).getFirst();
        var reply = "/api/reviews/"+review.getId()+"/reply";
        var wrong = user(UserRole.LANDLORD);
        for (var u : List.of(wrong,owner,owner)) {
            var result = mvc.perform(put(reply).header("Authorization",auth(u)).contentType("application/json")
                    .content("{\"replyContent\":\"Cảm ơn 0987654321\"}"));
            if (u == wrong) result.andExpect(status().isForbidden());
            else if (review.getReplyContent()==null) {
                result.andExpect(status().isOk());
                review = reviews.getReviewsForRoom(room.getId()).getFirst();
                assertNotNull(review.getReplyContent());
            } else result.andExpect(status().isConflict());
        }
        var json = mvc.perform(get(path)).andExpect(jsonPath("$[0].tenant.fullName").value("Người thuê"))
                .andExpect(jsonPath("$[0].tenant.id").doesNotExist()).andReturn().getResponse().getContentAsString();
        assertFalse(json.contains("Private Tenant"));
        assertFalse(json.contains("0987654321"));
        mvc.perform(get("/api/v1/contracts/tenant").header("Authorization",auth(tenant)))
                .andExpect(jsonPath("$.content[0].reviewEligible").value(false))
                .andExpect(jsonPath("$.content[0].reviewed").value(true));
    }

    @Test void twoSimultaneousReviewsCreateOneRating() throws Exception {
        var c = ended();
        invoices.save(Invoice.builder().contract(c).month(2).year(2026).dueDate(today)
                .status(InvoiceStatus.PAID).paidAt(LocalDateTime.now()).roomFee(3000000d).totalAmount(3000000d).build());
        var body = new ReviewRequest();
        body.setRating(3);
        body.setContractId(c.getId());
        Callable<Boolean> submit = () -> {
            try { reviews.addReview(tenant.getEmail(),room.getId(),body); return true; }
            catch (CustomException duplicate) { return false; }
        };
        try (var pool = Executors.newFixedThreadPool(2)) {
            var x = pool.submit(submit);
            var y = pool.submit(submit);
            assertNotEquals(x.get(15,TimeUnit.SECONDS),y.get(15,TimeUnit.SECONDS));
        }
        assertEquals(1,reviews.getReviewsForRoom(room.getId()).size());
    }

    RentalRequest pending(HoldStage stage, int seconds) {
        return requests.save(RentalRequest.builder().tenant(tenant).room(room).status(RequestStatus.PENDING)
                .holdStage(stage).viewingAt(Instant.now().plusSeconds(3600))
                .stageDeadline(Instant.now().plusSeconds(seconds)).build());
    }
    @Test void firstDecisionExcludesReschedulesAndPaymentExpiry() throws Exception {
        assertEquals(0,activity.summary(owner.getId()).responses().total());
        var accepted = pending(HoldStage.VIEWING, 1200);
        decisions.updateRequestStatus(owner.getEmail(),accepted.getId(),"ACCEPTED",null);
        holds.act(tenant.getEmail(),accepted.getId(),ViewingHoldService.Action.RESCHEDULE,today.plusDays(2)+"T15:00");
        decisions.updateRequestStatus(owner.getEmail(),accepted.getId(),"REJECTED",null);
        var direct = pending(HoldStage.INTERESTED,1200);
        holds.act(owner.getEmail(),direct.getId(),ViewingHoldService.Action.REJECT,null);
        var expired = pending(HoldStage.VIEWING,-60);
        holds.expire(expired.getId());
        holds.expire(expired.getId());
        var payment = pending(HoldStage.PAYMENT_DUE,-60);
        payment.setStatus(RequestStatus.ACCEPTED);
        requests.save(payment);
        holds.expire(payment.getId());
        mvc.perform(get("/api/rooms/"+room.getId())).andExpect(status().isOk())
                .andExpect(jsonPath("$.ownerActivity.responses.hits").value(2))
                .andExpect(jsonPath("$.ownerActivity.responses.total").value(3));
        assertEquals(0,activity.summary(user(UserRole.LANDLORD).getId()).responses().total());
    }

    @Test void refundsHaveAFullWindowAndCountOutstandingAmountsAndOwnerCancellations() {
        for (int day : List.of(7,8,0,-1,-2)) {
            var c = ended();
            c.setReturnedOn(today.minusDays(day==-1 ? 3 : 10));
            c.setHeldDepositAmount(50000d);
            if (day>0 || day==-2) {
                c.setDepositCustodyStatus(DepositCustodyStatus.RELEASED);
                c.setDepositReleasedAt(c.getReturnedOn().plusDays(Math.abs(day)).atTime(23,59));
                if (day==-2) c.setSettlementDeductionAmount(50000d);
            }
            contracts.save(c);
        }
        for (int days : List.of(3,6,95)) {
            var paid = requests.save(RentalRequest.builder().tenant(tenant).room(room)
                    .status(RequestStatus.DEPOSIT_CONFIRMED).depositConfirmedAt(LocalDateTime.now().minusDays(days))
                    .depositAmount(50000d).build());
            if (days==3) decisions.cancelPaidViewing(owner.getEmail(),paid.getId());
        }
        var stats = activity.summary(owner.getId());
        assertEquals(1,stats.refunds().hits());
        assertEquals(3,stats.refunds().total());
        assertEquals(1,stats.cancellations().hits());
        assertEquals(2,stats.cancellations().total());
    }

    @Test void privateFiltersAreStrictAndNeverSuggestHeldHiddenSavedOrSampleRooms() throws Exception {
        var criteria = new RoomCriteria(room.getRoomName(),null,null,3000000d,null,null,null,null,null,null,null,null,
                null,null,null,null,null,null,false);
        var filter = saved.create(tenant.getId(),"Gần trường",criteria,false);
        listing(3000001);
        var hidden = listing(2000000);
        hidden.setHiddenByAdmin(true);
        rooms.save(hidden);
        var sample = listing(2000000);
        sample.setSampleListing(true);
        rooms.save(sample);
        var held = listing(2000000);
        requests.save(RentalRequest.builder().tenant(other).room(held).holdStage(HoldStage.PAYMENT_DUE)
                .stageDeadline(Instant.now().plusSeconds(600)).status(RequestStatus.ACCEPTED).build());
        requests.save(RentalRequest.builder().tenant(tenant).room(listing(2500000))
                .status(RequestStatus.PENDING).holdStage(HoldStage.VIEWING).build());
        var favorite = listing(2950000);
        jdbc.update("insert into favorites(user_id,room_id) values(?,?)",tenant.getId(),favorite.getId());
        var url = "/api/tenant/recommendations";
        mvc.perform(get(url).header("Authorization",auth(tenant))).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(room.getId()))
                .andExpect(jsonPath("$.content[0].recommendationReasons[0]").value("Khớp bộ lọc"))
                .andExpect(jsonPath("$.content[0].latitude").doesNotExist())
                .andExpect(jsonPath("$.content[0].landlordPhone").doesNotExist());
        var noResult = new RoomCriteria("Nonexistent listing",null,null,null,null,null,null,null,null,null,
                null,null,null,null,null,null,null,null,false);
        saved.create(tenant.getId(),"Trống",noResult,false);
        mvc.perform(get(url).header("Authorization",auth(tenant))).andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty());
        mvc.perform(get(url).header("Authorization",auth(tenant)).param("searchId",filter.id().toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].id").value(room.getId()));
        mvc.perform(get(url).header("Authorization",auth(other)).param("searchId",filter.id().toString()))
                .andExpect(status().isNotFound());
        mvc.perform(get(url).header("Authorization",auth(owner))).andExpect(status().isForbidden());
        mvc.perform(get("/api/public/rooms/"+hidden.getId()+"/similar")).andExpect(status().isNotFound());
        mvc.perform(get("/api/public/rooms/"+room.getId()+"/similar")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[?(@.id == "+room.getId()+")]").isEmpty());
    }
}
