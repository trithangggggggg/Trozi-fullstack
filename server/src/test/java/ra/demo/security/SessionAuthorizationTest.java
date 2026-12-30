package ra.demo.security;

import jakarta.servlet.http.Cookie;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import ra.demo.exception.ExpiredSessionException;
import ra.demo.model.entity.*;
import ra.demo.model.enums.*;
import ra.demo.repository.*;
import ra.demo.service.RefreshTokenService;
import ra.demo.service.common.ChatService;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
class SessionAuthorizationTest {
    @Autowired MockMvc mvc;
    @Autowired JwtTokenProvider tokens;
    @Autowired RefreshTokenService refresh;
    @Autowired UserRepository users;
    @Autowired ContractRepository contracts;
    @Autowired RoomRepository rooms;
    @Autowired InvoiceRepository invoices;
    @Autowired NotificationRepository notices;
    @Autowired RentalRequestRepository bookings;
    @Autowired ChatService chat;

    private User account(int i, UserRole role) {
        return users.save(User.builder().fullName("Session " + i).email("scope" + i + "@example.org")
                .phoneNumber("094881%04d".formatted(i)).password("unused")
                .status(UserStatus.ACTIVE).role(role).build());
    }

    private String auth(User account) {
        return "Bearer " + tokens.generateToken(account.getEmail());
    }

    private Room room(User owner) {
        return rooms.save(Room.builder().landlord(owner).roomName("Studio").address("Ha Noi")
                .area(21d).price(3000000d).status(RoomStatus.DISPLAYING).build());
    }

    @Test void browserLogoutRevokesBothCredentialsWithoutRevokingAnotherAccount() throws Exception {
        var tenant = account(1, UserRole.TENANT);
        var other = account(2, UserRole.TENANT);
        var session = refresh.createRefreshToken(tenant.getId());
        var access = auth(tenant);
        var unaffected = auth(other);
        mvc.perform(get("/api/users/profile").header("Authorization", access))
                .andExpect(status().isOk()).andExpect(jsonPath("$.sessionVersion").doesNotExist())
                .andExpect(jsonPath("$.password").doesNotExist()).andExpect(jsonPath("$.providerId").doesNotExist());
        mvc.perform(post("/api/auth/logout").header("X-Requested-With", "XMLHttpRequest")
                        .cookie(new Cookie("roommatch_refresh",session.getToken())).contentType(MediaType.APPLICATION_JSON)
                        .content("{}")).andExpect(status().isOk());
        assertTrue(refresh.findByToken(session.getToken()).isEmpty());
        mvc.perform(get("/api/users/profile").header("Authorization",access)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/users/profile").header("Authorization",unaffected)).andExpect(status().isOk());
        assertThrows(ExpiredSessionException.class,
                () -> refresh.createForSocialLogin(tenant.getId(), tenant.getEmail(), 0));
    }

    @Test void mascotPreferencesRequireLoginAndBelongOnlyToTheCurrentAccount() throws Exception {
        String path = "/api/me/mascot";
        var tenant = auth(account(91, UserRole.TENANT));
        var landlord = auth(account(92, UserRole.LANDLORD));
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(put(path + "/color").contentType(MediaType.APPLICATION_JSON)
                .content("{\"color\":\"sky\"}")).andExpect(status().isUnauthorized());
        mvc.perform(put(path + "/position").header("Authorization", tenant)
                .contentType(MediaType.APPLICATION_JSON).content("{\"x\":0.25,\"y\":1}"))
                .andExpect(status().isOk());
        mvc.perform(put(path + "/color").header("Authorization", tenant)
                .contentType(MediaType.APPLICATION_JSON).content("{\"color\":\"lavender\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.position.x").value(0.25));
        mvc.perform(put(path + "/color").header("Authorization", tenant)
                .contentType(MediaType.APPLICATION_JSON).content("{\"color\":\"unknown\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(put(path + "/position").header("Authorization", tenant)
                .contentType(MediaType.APPLICATION_JSON).content("{\"x\":-1,\"y\":2}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get(path).header("Authorization", landlord)).andExpect(status().isOk())
                .andExpect(jsonPath("$.color").value("mint")).andExpect(jsonPath("$.position").doesNotExist());
        mvc.perform(get(path).header("Authorization", tenant)).andExpect(status().isOk())
                .andExpect(jsonPath("$.color").value("lavender")).andExpect(jsonPath("$.position.x").value(0.25));
        mvc.perform(delete(path + "/position").header("Authorization", tenant)).andExpect(status().isOk())
                .andExpect(jsonPath("$.position").doesNotExist()).andExpect(jsonPath("$.color").value("lavender"));
    }

    @Test void browserMigratesOldSessionCookieOnRefresh() throws Exception {
        var user = account(90, UserRole.TENANT);
        var session = refresh.createRefreshToken(user.getId());
        mvc.perform(post("/api/auth/refresh").header("X-Requested-With", "XMLHttpRequest")
                        .cookie(new Cookie("roommatch_refresh",session.getToken())).contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(cookie().httpOnly("trozi_refresh", true))
                .andExpect(cookie().maxAge("roommatch_refresh", 0));
    }

    @Test void lateLogoutForAnOlderSessionDoesNotRevokeItsReplacement() throws Exception {
        var user = account(3, UserRole.TENANT);
        var previous = refresh.createRefreshToken(user.getId());
        var current = refresh.createRefreshToken(user.getId());
        var token = auth(user);
        refresh.deleteByToken(previous.getToken());
        mvc.perform(get("/api/users/profile").header("Authorization", token)).andExpect(status().isOk());
        assertTrue(refresh.findByToken(current.getToken()).isPresent());
    }

    @Test void unlockingDoesNotReactivateAnOldAccessToken() throws Exception {
        var admin = auth(account(4, UserRole.ADMIN));
        var tenant = account(5, UserRole.TENANT);
        var access = auth(tenant);
        for (String status : List.of("LOCKED", "ACTIVE")) {
            mvc.perform(put("/api/admin/users/{id}/status", tenant.getId()).param("status", status)
                    .header("Authorization", admin)).andExpect(status().isOk());
            mvc.perform(get("/api/users/profile").header("Authorization", access)).andExpect(status().isUnauthorized());
        }
        mvc.perform(get("/api/users/profile").header("Authorization", auth(tenant))).andExpect(status().isOk());
    }

    @Test void roleChangeRequiresNewSignInAndAnAdminCannotDemoteThemself() throws Exception {
        var admin = account(6, UserRole.ADMIN);
        var tenant = account(7, UserRole.TENANT);
        var access = auth(tenant);
        var old = refresh.createRefreshToken(tenant.getId());
        String payload = """
                {"fullName":"Session user", "phoneNumber":"%s", "role":"LANDLORD"}
                """;
        mvc.perform(put("/api/admin/users/{id}",admin.getId()).header("Authorization",auth(admin))
                        .contentType(MediaType.APPLICATION_JSON).content(payload.formatted(admin.getPhoneNumber())))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/admin/users/{id}",tenant.getId()).header("Authorization",auth(admin))
                        .contentType(MediaType.APPLICATION_JSON).content(payload.formatted(tenant.getPhoneNumber())))
                .andExpect(status().isOk());
        assertTrue(refresh.findByToken(old.getToken()).isEmpty());
        mvc.perform(get("/api/users/profile").header("Authorization",access)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/users/profile").header("Authorization",auth(tenant)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.role").value("LANDLORD"));
    }

    @Test void onlyTenantsCanSavePublishedRoomsAndHiddenRoomsDisappear() throws Exception {
        var tenant = auth(account(8, UserRole.TENANT));
        var owner = account(9, UserRole.LANDLORD);
        var room = room(owner);
        var endpoint = "/api/favorites/" + room.getId();
        mvc.perform(post(endpoint).header("Authorization",auth(owner))).andExpect(status().isForbidden());
        mvc.perform(post(endpoint).header("Authorization",tenant)).andExpect(status().isOk());
        mvc.perform(get("/api/favorites").header("Authorization",tenant)).andExpect(jsonPath("$[0].id").value(room.getId()));
        room.setHiddenByAdmin(true);
        rooms.save(room);
        mvc.perform(get("/api/favorites").header("Authorization",tenant)).andExpect(jsonPath("$").isEmpty());
        mvc.perform(post(endpoint).header("Authorization",tenant)).andExpect(status().isNotFound());
        mvc.perform(delete(endpoint).header("Authorization",tenant)).andExpect(status().isOk());
    }

    @Test void unrelatedUsersCannotReadOrChangePrivateResources() throws Exception {
        var tenant = account(10, UserRole.TENANT);
        var owner = account(11, UserRole.LANDLORD);
        var room = room(owner);
        var today = LocalDate.now();
        var contract = contracts.save(Contract.builder().landlord(owner).tenant(tenant).room(room)
                .startDate(today.minusMonths(1)).endDate(today.plusMonths(4)).status(ContractStatus.ACTIVE)
                .depositAmount(2000000d).monthlyRent(3000000d).build());
        var invoice = invoices.save(Invoice.builder().contract(contract).month(2).year(2026)
                .roomFee(3000000d).totalAmount(3000000d).status(InvoiceStatus.UNPAID).dueDate(today.plusDays(5)).build());
        var notice = notices.save(Notification.builder().user(tenant).title("Private").content("Private").build());
        var request = bookings.save(RentalRequest.builder().tenant(tenant).room(room).status(RequestStatus.PENDING).build());
        var thread = chat.getOrCreateConversation(tenant.getEmail(),owner.getId(),room.getId());
        for (String other : List.of(auth(account(12,UserRole.TENANT)), auth(account(13,UserRole.LANDLORD)))) {
            for (String url : List.of("/api/v1/contracts/" + contract.getId(), "/api/v1/invoices/" + invoice.getId(),
                    "/api/v1/roommates/contract/" + contract.getId(), "/api/rental-requests/" + request.getId(),
                    "/api/chat/conversations/" + thread.getId() + "/messages")) {
                mvc.perform(get(url).header("Authorization",other)).andExpect(status().isForbidden());
            }
            mvc.perform(put("/api/notifications/{id}/read",notice.getId()).header("Authorization", other))
                    .andExpect(status().isForbidden());
            mvc.perform(delete("/api/chat/conversations/{id}",thread.getId()).header("Authorization",other))
                    .andExpect(status().isForbidden());
        }
        assertFalse(notices.findById(notice.getId()).orElseThrow().getIsRead());
        assertEquals(1, chat.getUserConversations(tenant.getEmail()).size());
    }
}
