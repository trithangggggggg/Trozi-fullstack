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
import ra.demo.model.dto.request.RoomCriteria;
import ra.demo.model.entity.*;
import ra.demo.model.enums.*;
import ra.demo.repository.*;
import ra.demo.security.JwtTokenProvider;
import ra.demo.service.common.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties="spring.datasource.url=${TROZI_TEST_DISCOVERY_URL:jdbc:h2:mem:discovery;DB_CLOSE_DELAY=-1;MODE=PostgreSQL;NON_KEYWORDS=MONTH,YEAR;LOCK_TIMEOUT=10000}")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@DirtiesContext
class DiscoveryIntegrationTest {
    @Autowired UserRepository users;
    @Autowired RoomRepository rooms;
    @Autowired RoomWaitService queue;
    @Autowired RecommendationService recommendations;
    @Autowired SavedSearchService searches;
    @Autowired RentalRequestRepository requests;
    @Autowired NotificationRepository notifications;
    @Autowired MockMvc mvc;
    @Autowired JwtTokenProvider tokens;

    static final AtomicInteger seq=new AtomicInteger(942000000);
    User owner,holder,a,b;
    Room room;
    String term;

    User user(UserRole role) {
        String phone="0"+seq.incrementAndGet();
        return users.save(User.builder().fullName("Test").email(phone+"@example.org").phoneNumber(phone)
                .password("unused").status(UserStatus.ACTIVE).role(role).build());
    }
    String auth(User u) { return "Bearer "+tokens.generateToken(u.getEmail()); }
    Room listing(double rent) {
        return rooms.save(Room.builder().roomName(term).address("Cầu Giấy").landlord(owner).price(rent).area(24d)
                .latitude(21.03).longitude(105.85).maxCapacity(2).status(RoomStatus.DISPLAYING)
                .electricityPrice(3000d).waterPrice(20000d).internetPrice(0d).cleaningFee(0d).parkingFee(50000d).build());
    }
    @BeforeEach void init() {
        owner=user(UserRole.LANDLORD); holder=user(UserRole.TENANT); a=user(UserRole.TENANT); b=user(UserRole.TENANT);
        term="Studio"+seq.get();
        room=listing(3000000);
    }
    RentalRequest hold() {
        return requests.save(RentalRequest.builder().room(room).tenant(holder).holdStage(HoldStage.PAYMENT_DUE)
                .stageDeadline(Instant.now().plusSeconds(600)).status(RequestStatus.ACCEPTED).build());
    }
    RoomCriteria criteria() {
        return new RoomCriteria(term,null,null,null,null,null,null,null,null,null,null,null,21.03,105.85,2d,
                1787500L,2,"medium",true);
    }
    @Test void searchAppliesBudgetAndRadiusBeforePagination() throws Exception {
        listing(3000001);
        var far=listing(2000000);
        far.setLatitude(10.5); rooms.save(far);
        var tiny=listing(1500000);
        tiny.setMaxCapacity(1); rooms.save(tiny);
        // Two residents use 135 kWh, 6 cubic metres, and share one parking fee.
        mvc.perform(get("/api/rooms").param("search",term).param("lat","21.03").param("lng","105.85").param("radius","2")
                .param("budget","1787500").param("people","2").param("usage","medium").param("size","1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(room.getId()));
        mvc.perform(get("/api/rooms").param("budget","0")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/rooms").param("people","9")).andExpect(status().isBadRequest());
    }

    @Test void budgetIncludesServiceForEveryResidentButParkingOnlyOnce() throws Exception {
        room.setCleaningFee(100000d);
        room.setMaxCapacity(4);
        rooms.save(room);
        for (int people = 1; people <= 4; people++) {
            long total = 3050000L + (100 + (people - 1) * 35) * 3000L + people * 160000L;
            long perPerson = Math.ceilDiv(total,people);
            for (long budget : List.of(perPerson - 1, perPerson)) {
                mvc.perform(get("/api/rooms").param("search",term).param("people",String.valueOf(people))
                        .param("budget",String.valueOf(budget)).param("usage","medium"))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(budget == perPerson ? 1 : 0));
            }
        }
    }

    @Test void highestScoringSimilarRoomIsNotLostOnSecondPage() {
        room.setRoomType(RoomType.STUDIO);
        room.setLongitude(107d);
        rooms.save(room);
        var best = listing(3000000);
        best.setRoomType(RoomType.STUDIO);
        best.setLongitude(107d);
        rooms.save(best);
        for (int i=0; i<60; i++) {
            var other = listing(3000000);
            other.setRoomType(RoomType.SINGLE);
            other.setLongitude(107d);
            rooms.save(other);
        }
        var picks = recommendations.similar(room.getId()).content();
        assertEquals(1, picks.size());
        assertEquals(best.getId(), picks.getFirst().id());
    }

    @Test void actualHoldsAreLabelledWithoutLeakingTheOccupant() throws Exception {
        var h=hold();
        mvc.perform(get("/api/rooms/"+room.getId())).andExpect(status().isOk())
                .andExpect(jsonPath("$.onHold").value(true)).andExpect(jsonPath("$.tenantId").doesNotExist());
        mvc.perform(get("/api/rooms").param("search",term).param("availableOnly","true"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        h.setStageDeadline(Instant.now().minusSeconds(1)); requests.save(h);
        mvc.perform(get("/api/rooms").param("search",term).param("availableOnly","true"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].onHold").value(false));
        h.setStatus(RequestStatus.DEPOSIT_SUBMITTED); requests.save(h);
        mvc.perform(get("/api/rooms").param("search",term)).andExpect(jsonPath("$.content[0].onHold").value(true));
        mvc.perform(post("/api/rental-requests/"+room.getId()).header("Authorization",auth(a)).contentType("application/json")
                .content("{\"directHold\":true}")).andExpect(status().isConflict());
    }

    @Test void onlyEligibleTenantsJoinAndLeaveTheirOwnTicket() throws Exception {
        String url="/api/tenant/room-waits/"+room.getId();
        mvc.perform(put(url).header("Authorization",auth(a))).andExpect(status().isConflict());
        hold();
        mvc.perform(put(url).header("Authorization",auth(holder))).andExpect(status().isConflict());
        mvc.perform(put(url).header("Authorization",auth(owner))).andExpect(status().isForbidden());
        mvc.perform(put(url).header("Authorization",auth(a))).andExpect(status().isOk()).andExpect(jsonPath("$.position").value(1));
        mvc.perform(put(url).header("Authorization",auth(b))).andExpect(jsonPath("$.position").value(2));
        mvc.perform(delete(url).header("Authorization",auth(a))).andExpect(status().isOk());
        assertTrue(queue.mine(a.getId()).isEmpty());
        assertEquals(1,queue.mine(b.getId()).getFirst().position());
    }

    @Test void concurrentJoinsAndWorkersDoNotDuplicateNotifications() throws Exception {
        var h=hold();
        var id=room.getId();
        try(var pool=Executors.newFixedThreadPool(2)) {
            var x=pool.submit(()->queue.join(a.getId(),id));
            var y=pool.submit(()->queue.join(a.getId(),id));
            assertEquals(x.get(15,TimeUnit.SECONDS).position(),y.get(15,TimeUnit.SECONDS).position());
            assertEquals(1,queue.mine(a.getId()).size());
            assertEquals(2,queue.join(b.getId(),id).position());
            assertEquals(2,queue.mine(b.getId()).getFirst().position());
            queue.advance(id,Instant.now());
            assertEquals(0,notifications.countByUserAndIsReadFalse(a));
            h.setStageDeadline(Instant.now().minusSeconds(1)); requests.save(h);
            var now=Instant.now();
            var one=pool.submit(()->queue.advance(id,now));
            var two=pool.submit(()->queue.advance(id,now));
            one.get(15,TimeUnit.SECONDS); two.get(15,TimeUnit.SECONDS);
            assertEquals(1,notifications.countByUserAndIsReadFalse(a));
            assertEquals(0,notifications.countByUserAndIsReadFalse(b));
            assertEquals(0,queue.mine(a.getId()).getFirst().position());
            assertEquals(1,queue.mine(b.getId()).getFirst().position());
            queue.advance(id,now.plusSeconds(901));
            assertEquals(1,notifications.countByUserAndIsReadFalse(b));
            assertEquals(1,requests.findAllByRoom(room).size());
        }
    }

    @Test void heldDepositsDoNotTriggerAlertsAndRentedRoomsCloseTheQueue() {
        var h=hold();
        queue.join(a.getId(),room.getId());
        h.setStatus(RequestStatus.DEPOSIT_CONFIRMED); requests.save(h);
        room.setStatus(RoomStatus.TEMPORARILY_HIDDEN); rooms.save(room);
        queue.advance(room.getId(),Instant.now());
        assertEquals(1,queue.mine(a.getId()).size());
        room.setStatus(RoomStatus.RENTED); rooms.save(room);
        queue.advance(room.getId(),Instant.now());
        assertTrue(queue.mine(a.getId()).isEmpty());
        assertEquals(0,notifications.countByUserAndIsReadFalse(a));
    }

    @Test void availabilityConfirmationRequiresOwnerAndNoActiveHold() throws Exception {
        String url="/api/landlord/rooms/"+room.getId()+"/availability";
        mvc.perform(put(url).header("Authorization",auth(a))).andExpect(status().isForbidden());
        mvc.perform(put(url).header("Authorization",auth(user(UserRole.LANDLORD)))).andExpect(status().isForbidden());
        mvc.perform(put(url).header("Authorization",auth(owner))).andExpect(status().isOk());
        hold();
        mvc.perform(put(url).header("Authorization",auth(owner))).andExpect(status().isConflict());
    }

    @Test void savedAlertsMatchOnlyNewPublicAvailableListingsAndAreThrottled() {
        var saved=searches.create(a.getId(),"Quanh trường",criteria(),true);
        listing(9000000);
        var sample=listing(1500000); sample.setSampleListing(true); rooms.save(sample);
        var hidden=listing(1500000); hidden.setHiddenByAdmin(true); rooms.save(hidden);
        var fresh=listing(2999999);
        room=listing(1200000); hold();
        var now=Instant.now().plusSeconds(360);
        searches.check(saved.id(),now);
        searches.check(saved.id(),now.plusSeconds(120));
        var notes=notifications.findAllByUserOrderByCreatedAtDesc(a);
        assertEquals(1,notes.size());
        assertEquals("/rooms/"+fresh.getId(),notes.getFirst().getLink());
        assertTrue(notes.getFirst().getContent().startsWith("1 tin"));
        searches.check(saved.id(),now.plusSeconds(3700));
        assertEquals(1,notifications.countByUserAndIsReadFalse(a));
    }

    @Test void draftsAreAnnouncedOnPublicationButRoutineEditsDoNotTriggerAlerts() {
        var draft=listing(2000000);
        draft.setStatus(RoomStatus.DRAFT); rooms.save(draft);
        var saved=searches.create(a.getId(),"Đợi phòng",criteria(),true);
        var current=rooms.findById(room.getId()).orElseThrow();
        current.setDescription("Thay mô tả"); rooms.save(current);
        queue.confirmAvailable(owner.getId(),current.getId());
        var publish=rooms.findById(draft.getId()).orElseThrow();
        publish.setStatus(RoomStatus.DISPLAYING); rooms.save(publish);
        searches.check(saved.id(),Instant.now().plusSeconds(360));
        var notes=notifications.findAllByUserOrderByCreatedAtDesc(a);
        assertEquals(1,notes.size());
        assertEquals("/rooms/"+draft.getId(),notes.getFirst().getLink());
        assertTrue(notes.getFirst().getContent().startsWith("1 tin"));
    }

    @Test void nextTenantIsNotNotifiedDuringAnotherHoldOrAfterOptOut() {
        var h=hold();
        var id=room.getId();
        queue.join(a.getId(),id); queue.join(b.getId(),id);
        h.setStatus(RequestStatus.CANCELLED); requests.save(h);
        var now=Instant.now();
        queue.advance(id,now);
        assertEquals(1,notifications.countByUserAndIsReadFalse(a));
        var replacement=hold();
        replacement.setStatus(RequestStatus.DEPOSIT_SUBMITTED); requests.save(replacement);
        queue.advance(id,now.plusSeconds(905));
        assertEquals(0,notifications.countByUserAndIsReadFalse(b));
        queue.leave(b.getId(),id);
        replacement.setStatus(RequestStatus.REJECTED); requests.save(replacement);
        queue.advance(id,now.plusSeconds(1800));
        assertEquals(0,notifications.countByUserAndIsReadFalse(b));
    }

    @Test void savedSearchOwnerCanPauseAndDeleteWithoutExposingLocation() throws Exception {
        String url="/api/tenant/saved-searches";
        String body="""
                {"name":"Đại học","alerts":true,"filters":{"search":"HN","lat":21.02,"lng":105.8,"radius":3,"amenityIds":[1,2]}}
                """;
        mvc.perform(post(url).header("Authorization",auth(a)).contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.filters.radius").value(3));
        mvc.perform(post(url).header("Authorization",auth(a)).contentType("application/json").content(body))
                .andExpect(status().isConflict());
        var id=searches.mine(a.getId()).getFirst().id();
        mvc.perform(get(url).header("Authorization",auth(b))).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(delete(url+"/"+id).header("Authorization",auth(b))).andExpect(status().isNotFound());
        mvc.perform(put(url+"/"+id+"?alerts=false").header("Authorization",auth(a))).andExpect(jsonPath("$.alerts").value(false));
        assertThrows(CustomException.class,()->searches.remove(b.getId(),id));
        mvc.perform(delete(url+"/"+id).header("Authorization",auth(a))).andExpect(status().isOk());
        assertTrue(searches.mine(a.getId()).isEmpty());
    }
}
