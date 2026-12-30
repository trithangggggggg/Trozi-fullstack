package ra.demo.service;

import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import ra.demo.model.entity.*;
import ra.demo.model.enums.*;
import ra.demo.repository.InvoiceRepository;
import ra.demo.security.JwtTokenProvider;
import ra.demo.service.common.*;
import ra.demo.service.tenant.TenantContractService;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static ra.demo.service.common.PaymentTerms.ZONE;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:cashback_demo;DB_CLOSE_DELAY=-1;MODE=PostgreSQL;NON_KEYWORDS=MONTH,YEAR")
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class CashbackIntegrationTest {
    @Autowired EntityManager em;
    @Autowired MockMvc mvc;
    @Autowired JwtTokenProvider tokens;
    @Autowired PlatformSettingsService settings;
    @Autowired CashbackService cashback;
    @Autowired InvoiceRepository invoices;
    @Autowired TenantContractService signatures;

    static final String URL = "/api/admin/platform-settings";
    static final AtomicInteger sequence = new AtomicInteger(920000000);
    final LocalDate start = LocalDate.now(ZONE).plusDays(3);

    private User user(UserRole role) {
        String number = String.valueOf(sequence.incrementAndGet());
        var user = User.builder().email(number + "@example.org").phoneNumber("0" + number)
                .fullName(role.name()).role(role).status(UserStatus.ACTIVE).password("unused")
                .ekycStatus(EkycStatus.VERIFIED).idCardNumber("001" + number)
                .bankName("vcb").bankAccountNumber(number).bankAccountName("TEST").build();
        em.persist(user);
        return user;
    }

    private String auth(User actor) {
        return "Bearer " + tokens.generateToken(actor.getEmail());
    }

    private Room room(User owner) {
        var room = Room.builder().roomName("Promo Room").address("HN").landlord(owner).area(30d)
                .price(3000000d).status(RoomStatus.DISPLAYING).build();
        em.persist(room);
        return room;
    }

    private Contract draft(User tenant, User owner) {
        var c = Contract.builder().tenant(tenant).landlord(owner).room(room(owner))
                .tenantCmnd(tenant.getIdCardNumber())
                .startDate(start).endDate(start.plusYears(1)).status(ContractStatus.PENDING_CONFIRM)
                .monthlyRent(3000000d).depositAmount(3000000d).build();
        cashback.prepareDraft(c, settings.current().isCommercialFeesEnabled());
        em.persist(c);
        return c;
    }

    @Test
    void adminSettingsAndSimpleDemoPromoDiscount() throws Exception {
        String admin = auth(user(UserRole.ADMIN));
        String landlordToken = auth(user(UserRole.LANDLORD));

        mvc.perform(get(URL).header("Authorization", landlordToken)).andExpect(status().isForbidden());
        mvc.perform(get(URL).header("Authorization", admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.commercialFeesEnabled").value(false))
                .andExpect(jsonPath("$.cashbackEnabled").value(false));

        var updatePayload = """
                {"version":%d,"commercialFeesEnabled":true,"cashbackEnabled":true,
                 "cashbackRateOfCommission":0.10,"cashbackMin":40000,"cashbackMax":100000}
                """.formatted(settings.current().getVersion());

        mvc.perform(put(URL).header("Authorization", admin).contentType("application/json").content(updatePayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cashbackEnabled").value(true));

        Contract contract = draft(user(UserRole.TENANT), user(UserRole.LANDLORD));
        signatures.confirmContract(contract.getTenant().getId(), contract.getId());
        Invoice firstInvoice = invoices.findById(invoices.findPlatformId(contract.getId()).orElseThrow()).orElseThrow();

        assertEquals(40000L, firstInvoice.getTenantCashbackAmount());
        assertEquals(PaymentTerms.STANDARD_DEMO_FEE_RATE, firstInvoice.getPlatformCommissionRate());
    }
}
