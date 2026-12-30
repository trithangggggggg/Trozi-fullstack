package ra.demo.service;

import jakarta.persistence.EntityManager;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.support.TransactionTemplate;
import ra.demo.exception.CustomException;
import ra.demo.model.dto.request.ChatMessageRequest;
import ra.demo.model.entity.*;
import ra.demo.model.enums.*;
import ra.demo.repository.NotificationRepository;
import ra.demo.repository.ContractRepository;
import ra.demo.security.CustomUserDetails;
import ra.demo.service.common.ChatService;
import ra.demo.service.common.CommonRoomService;
import ra.demo.service.common.NotificationService;
import ra.demo.service.landlord.LandlordRoomService;

import javax.sql.DataSource;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest(properties = {
        "spring.datasource.url=${TROZI_TEST_PERF_URL:jdbc:h2:mem:dbperf;DB_CLOSE_DELAY=-1;MODE=PostgreSQL;NON_KEYWORDS=MONTH,YEAR;LOCK_TIMEOUT=10000}",
        "spring.jpa.open-in-view=false",
        "spring.jpa.properties.hibernate.generate_statistics=true",
        "logging.level.org.hibernate.stat=OFF",
        "logging.level.org.hibernate.engine.internal.StatisticalLoggingSessionEventListener=OFF"
})
@ActiveProfiles("test")
@DirtiesContext
@Transactional
class DatabasePerformanceTest {
    @Autowired EntityManager em;
    @Autowired ChatService chat;
    @Autowired NotificationService notifications;
    @Autowired NotificationRepository inbox;
    @Autowired LandlordRoomService listings;
    @Autowired CommonRoomService rooms;
    @Autowired ContractRepository contracts;
    @Autowired TransactionTemplate transactions;

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void indexesExistOnFreshSchemasAndPostgresUpgrades(@Autowired DataSource dataSource) throws Exception {
        try (var connection = dataSource.getConnection()) {
            var meta = connection.getMetaData();
            boolean postgres = "PostgreSQL".equals(meta.getDatabaseProductName());
            if (postgres) {
                // Exercise the actual release scripts only in the dedicated disposable database.
                assertThat(meta.getURL()).isEqualTo(System.getenv("TROZI_TEST_PERF_URL"));
                assertThat(connection.getAutoCommit()).isTrue();
                for (String script : List.of("payment_flow", "invoice_period", "invoice_meters", "lease_lifecycle",
                        "free_viewings", "booking_history", "database_performance", "database_performance",
                        "session_version", "session_version")) {
                    ScriptUtils.executeSqlScript(connection, new ClassPathResource(script + "_postgresql.sql"));
                }
            }

            var indexes = new HashSet<String>();
            for (String table : List.of("notifications", "messages", "conversations", "rental_requests",
                    "contracts", "invoices", "reviews", "room_images", "rooms", "lease_events")) {
                var name = meta.storesUpperCaseIdentifiers() ? table.toUpperCase(Locale.ROOT) : table;
                try (var rows = meta.getIndexInfo(null, connection.getSchema(), name, false, false)) {
                    while (rows.next()) {
                        var index = rows.getString("INDEX_NAME");
                        if (index != null) indexes.add(index.toLowerCase(Locale.ROOT));
                    }
                }
            }
            assertThat(indexes).contains("ix_notifications_user_recent", "ix_messages_thread_time", "ix_messages_unread",
                    "ix_conversations_landlord", "ix_conversations_tenant", "ix_request_hold_lookup",
                    "ix_request_tenant_status", "ix_request_deadlines", "ix_contracts_tenant_status",
                    "ix_contracts_expiration", "ix_invoices_due", "ix_reviews_room_recent", "ix_room_images_room",
                    "ix_rooms_owner");
            if (postgres) {
                assertThat(indexes).contains("invoices_one_credit", "invoices_one_first", "uk_lease_pending",
                        "uk_invoice_contract_period", "uq_room_pending_deposit");
                try (var stmt = connection.createStatement();
                     var rows = stmt.executeQuery("""
                         select indexrelid::regclass from pg_index where not indisvalid
                           and indrelid in (select oid from pg_class where relnamespace = current_schema()::regnamespace)
                         """)) {
                    assertThat(rows.next()).isFalse();
                }
            }
        }
    }

    private User user(int id, UserRole role) {
        var user = User.builder().email("person" + id + "@example.org").fullName("Person " + id)
                .phoneNumber("090000%04d".formatted(id)).password("unused").role(role).status(UserStatus.ACTIVE).build();
        em.persist(user);
        return user;
    }

    private Room room(User owner, int id) {
        var room = Room.builder().landlord(owner).roomName("Studio " + id).price(3000000d)
                .area(20d).address("Ha Noi").status(RoomStatus.DISPLAYING).build();
        em.persist(room);
        return room;
    }

    private Statistics startCounting() {
        em.flush();
        em.clear();
        var stats = em.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        stats.clear();
        return stats;
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 20})
    void conversationListCountsOnlyIncomingUnreadAndChecksEachPair(int size) {
        var tenant = user(0, UserRole.TENANT);
        String preview = "Gọi 0987654321";
        for (int i = 1; i <= size; i++) {
            var owner = user(i, UserRole.LANDLORD);
            var room = room(owner, i);
            var conversation = Conversation.builder().tenant(tenant).landlord(owner).room(room).lastMessage(preview).build();
            em.persist(conversation);
            em.persist(ChatMessage.builder().conversation(conversation).sender(owner).content(preview).type(MessageType.TEXT).build());
            em.persist(ChatMessage.builder().conversation(conversation).sender(owner).content("Read").isRead(true).type(MessageType.TEXT).build());
            em.persist(ChatMessage.builder().conversation(conversation).sender(tenant).content("Own").type(MessageType.TEXT).build());
            if (i == 1) {
                em.persist(RentalRequest.builder().tenant(tenant).room(room).status(RequestStatus.DEPOSIT_CONFIRMED).build());
            }
        }

        var stats = startCounting();
        var result = chat.getUserConversations(tenant.getEmail());
        assertThat(stats.getPrepareStatementCount()).as("chat, %d entries", size).isLessThanOrEqualTo(4);
        assertThat(result).hasSize(size).allSatisfy(row -> {
            assertThat(row.getUnreadCount()).isOne();
            assertThat(row.getLastMessage().contains("0987654321")).isEqualTo(row.getRoomName().equals("Studio 1"));
        });
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 20})
    void markAllIsScopedToOneUser(int size) {
        var tenant = user(0, UserRole.TENANT);
        var other = user(1, UserRole.TENANT);
        for (int i = 0; i < size; i++) {
            em.persist(Notification.builder().user(tenant).title("Title").content("Unread").build());
        }
        em.persist(Notification.builder().user(other).title("Title").content("Other").build());
        em.persist(Notification.builder().user(tenant).title("Title").content("Read").isRead(true).build());

        var stats = startCounting();
        notifications.markAllAsRead(tenant.getEmail());
        em.flush();
        assertThat(stats.getPrepareStatementCount()).as("notifications, %d entries", size).isLessThanOrEqualTo(2);
        em.clear();
        assertThat(inbox.countByUserAndIsReadFalse(tenant)).isZero();
        assertThat(inbox.countByUserAndIsReadFalse(other)).isOne();
        assertThat(inbox.findAllByUserOrderByCreatedAtDesc(tenant)).hasSize(size + 1);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 20})
    void ownerRoomList(int size) {
        var owner = user(1, UserRole.LANDLORD);
        for (int i = 0; i < size; i++) room(owner, i);

        var stats = startCounting();
        var result = listings.getMyListings(owner.getEmail(), PageRequest.of(0, 25));
        assertThat(stats.getPrepareStatementCount()).as("listings, %d entries", size).isLessThanOrEqualTo(5);
        assertThat(result.getContent()).hasSize(size);
    }

    @Test
    void onlyTheApprovedRoomRevealsThePhoneEvenForTheSameOwner() {
        var tenant = user(0, UserRole.TENANT);
        var owner = user(1, UserRole.LANDLORD);
        var first = room(owner, 1);
        var second = room(owner, 2);
        em.persist(RentalRequest.builder().tenant(tenant).room(first).status(RequestStatus.DEPOSIT_CONFIRMED).build());
        var contract = lease(tenant, owner, second, LocalDate.of(2024, 1, 1), LocalDate.of(2024, 8, 1));
        contract.setStatus(ContractStatus.EXPIRED);
        em.persist(Review.builder().tenant(tenant).contract(contract).room(second).rating(4).build());
        em.flush();
        var principal = new CustomUserDetails(tenant);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
        try {
            var result = rooms.mapRooms(List.of(first, second));
            assertThat(result.getFirst().getLandlordPhone()).isEqualTo(owner.getPhoneNumber());
            assertThat(result.getLast().getLandlordPhone()).isNull();
            assertThat(result.getLast().getRatingAverage()).isEqualTo(4d);
            assertThat(result.getLast().getRatingCount()).isOne();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private Contract lease(User tenant, User owner, Room room, LocalDate start, LocalDate end) {
        var contract = Contract.builder().tenant(tenant).landlord(owner).room(room)
                .status(ContractStatus.ACTIVE).startDate(start).endDate(end)
                .monthlyRent(3000000d).depositAmount(2000000d).build();
        em.persist(contract);
        return contract;
    }

    @Test
    void meterRemindersClampAtMonthEndAndSkipIssuedFirstAndExpiredPeriods() {
        var owner = user(1, UserRole.LANDLORD);
        var tenant = user(2, UserRole.TENANT);
        var start = LocalDate.of(2024, 1, 31);
        var target = LocalDate.of(2024, 2, 29);
        var end = target.plusYears(1);
        var due = lease(tenant, owner, room(owner, 1), start, end);
        lease(tenant, owner, room(owner, 2), start, target);
        lease(tenant, owner, room(owner, 3), target, end);
        var issued = lease(tenant, owner, room(owner, 4), start, end);
        em.persist(Invoice.builder().contract(issued).month(2).year(2024).roomFee(3000000d).totalAmount(3000000d)
                .status(InvoiceStatus.UNPAID).dueDate(target.plusMonths(1)).build());
        lease(tenant, owner, room(owner, 5), start.minusDays(3), end);

        var stats = startCounting();
        assertThat(contracts.needingMeterReminder(target)).singleElement().satisfies(reminder -> {
            assertThat(reminder.getContractId()).isEqualTo(due.getId());
            assertThat(reminder.getRoomName()).isEqualTo("Studio 1");
            assertThat(reminder.getLandlord().getEmail()).isEqualTo(owner.getEmail());
        });
        assertThat(stats.getPrepareStatementCount()).isOne();
        assertThat(contracts.needingMeterReminder(target.minusDays(2))).isEmpty();
    }

    @Test
    void incorrectRoomsAndSelfChatCannotCreateAGeneralConversation() {
        var tenant = user(0, UserRole.TENANT);
        var owner = user(1, UserRole.LANDLORD);
        var unrelated = room(user(2, UserRole.LANDLORD), 3);
        assertThat(assertThrows(CustomException.class,
                () -> chat.getOrCreateConversation(tenant.getEmail(), owner.getId(), -1L)).getStatus()).isEqualTo(404);
        assertThat(assertThrows(CustomException.class,
                () -> chat.getOrCreateConversation(tenant.getEmail(), owner.getId(), unrelated.getId())).getStatus()).isEqualTo(403);
        assertThrows(CustomException.class, () -> chat.getOrCreateConversation(tenant.getEmail(), tenant.getId(), null));
        assertThat(chat.getUserConversations(tenant.getEmail())).isEmpty();
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void openingFromBothSidesCreatesOneThreadAndOnlyNewMessagesRestoreTheOtherInbox() throws Exception {
        var tenant = transactions.execute(status -> user(101, UserRole.TENANT));
        var owner = transactions.execute(status -> user(102, UserRole.LANDLORD));
        var start = new CyclicBarrier(2);
        Long id;
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return chat.getOrCreateConversation(owner.getEmail(), tenant.getId(), null).getId();
            });
            var b = pool.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return chat.getOrCreateConversation(tenant.getEmail(), owner.getId(), null).getId();
            });
            id = a.get(20, TimeUnit.SECONDS);
            assertThat(b.get(20, TimeUnit.SECONDS)).isEqualTo(id);
        }
        chat.deleteConversation(tenant.getEmail(), id);
        chat.getOrCreateConversation(owner.getEmail(), tenant.getId(), null);
        assertThat(chat.getUserConversations(tenant.getEmail())).isEmpty();

        var msg = new ChatMessageRequest();
        msg.setConversationId(id);
        msg.setReceiverId(tenant.getId());
        msg.setContent("Xin chào");
        chat.sendMessage(owner.getEmail(), msg);
        assertThat(chat.getUserConversations(tenant.getEmail())).singleElement()
                .satisfies(row -> assertThat(row.getUnreadCount()).isOne());
        chat.markAsRead(tenant.getEmail(), id);
        assertThat(chat.getConversationMessages(tenant.getEmail(), id)).singleElement()
                .satisfies(row -> assertThat(row.isRead()).isTrue());
    }
}
