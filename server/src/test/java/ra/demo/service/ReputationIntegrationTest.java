package ra.demo.service;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import ra.demo.model.entity.*;
import ra.demo.model.enums.*;
import ra.demo.repository.*;
import ra.demo.service.common.ReputationService;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:reputation_demo;DB_CLOSE_DELAY=-1;MODE=PostgreSQL;NON_KEYWORDS=MONTH,YEAR")
@ActiveProfiles("test")
@Transactional
class ReputationIntegrationTest {
    @Autowired UserRepository users;
    @Autowired RoomRepository rooms;
    @Autowired RentalRequestRepository requests;
    @Autowired ReputationService reputation;

    static final AtomicInteger seq = new AtomicInteger(945000000);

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

    @Test
    void tracksBasicScoreAdjustmentsIdempotentlyAndClampsBounds() {
        User owner = user(UserRole.LANDLORD);
        User tenant = user(UserRole.TENANT);
        Room room = rooms.save(Room.builder()
                .roomName("Reputation Demo Room")
                .address("Cầu Giấy, Hà Nội")
                .landlord(owner)
                .price(3000000d)
                .area(25d)
                .status(RoomStatus.DISPLAYING)
                .build());
        RentalRequest request = requests.save(RentalRequest.builder()
                .room(room)
                .tenant(tenant)
                .status(RequestStatus.ACCEPTED)
                .build());

        int initial = reputation.summary(owner.getId()).score();
        reputation.viewingPenalty(request, ReputationEvent.CANCELLED_VIEWING);
        reputation.viewingPenalty(request, ReputationEvent.CANCELLED_VIEWING); // idempotent

        var afterPenalty = reputation.summary(owner.getId());
        assertEquals(Math.clamp(initial + ReputationEvent.CANCELLED_VIEWING.points, 0, 100), afterPenalty.score());
        assertEquals(1, afterPenalty.history().size());

        reputation.recover(owner.getId(), YearMonth.of(2026, 1));
        var afterRecover = reputation.summary(owner.getId());
        assertTrue(afterRecover.score() >= afterPenalty.score());
        assertTrue(afterRecover.score() <= 100);
    }
}
