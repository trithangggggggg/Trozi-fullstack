package ra.demo;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import ra.demo.model.entity.*;
import ra.demo.model.enums.*;
import ra.demo.repository.*;
import ra.demo.security.JwtTokenProvider;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:leakage_demo;DB_CLOSE_DELAY=-1;MODE=PostgreSQL;NON_KEYWORDS=MONTH,YEAR")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class LeakageIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JwtTokenProvider tokens;
    @Autowired UserRepository users;
    @Autowired RoomRepository rooms;
    @Autowired RentalRequestRepository requests;

    static final AtomicInteger seq = new AtomicInteger(955000000);

    private User user(UserRole role) {
        String phone = "0" + seq.incrementAndGet();
        return users.save(User.builder()
                .fullName(role.name())
                .email(phone + "@example.org")
                .phoneNumber(phone)
                .password("unused")
                .status(UserStatus.ACTIVE)
                .role(role)
                .build());
    }

    private String auth(User u) {
        return "Bearer " + tokens.generateToken(u.getEmail());
    }

    @Test
    void rejectsInvalidImageUploadInModerationFeedback() throws Exception {
        User landlord = user(UserRole.LANDLORD);
        User tenant = user(UserRole.TENANT);
        Room room = rooms.save(Room.builder()
                .roomName("Moderation Test Room")
                .address("Hà Nội")
                .landlord(landlord)
                .price(3000000d)
                .area(25d)
                .status(RoomStatus.DISPLAYING)
                .build());
        RentalRequest req = requests.save(RentalRequest.builder()
                .room(room)
                .tenant(tenant)
                .status(RequestStatus.DEPOSIT_CONFIRMED)
                .viewingAt(Instant.now().minusSeconds(3600))
                .build());

        MockMultipartFile fakeImage = new MockMultipartFile("images", "fake.png", "image/png", "not-a-real-png".getBytes());

        mvc.perform(multipart("/api/v1/rental-requests/" + req.getId() + "/post-viewing-feedback")
                        .file(fakeImage)
                        .param("feedback", "LANDLORD_FORCED_OFF_PLATFORM")
                        .param("evidenceNote", "Test moderation report")
                        .header("Authorization", auth(tenant)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void adminAlertEndpointRequiresAdminRole() throws Exception {
        User tenant = user(UserRole.TENANT);
        User admin = user(UserRole.ADMIN);

        mvc.perform(get("/api/v1/admin/leakage-alerts").header("Authorization", auth(tenant)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/leakage-alerts").header("Authorization", auth(admin)))
                .andExpect(status().isOk());
    }
}
