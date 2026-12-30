package ra.demo.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import ra.demo.model.entity.User;
import ra.demo.model.enums.UserStatus;
import ra.demo.repository.UserRepository;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class JwtTokenProviderTest {

    private JwtTokenProvider jwtTokenProvider;

    @BeforeEach
    void setUp() {
        String secret = java.util.UUID.randomUUID().toString() + java.util.UUID.randomUUID();
        var users = mock(UserRepository.class);
        when(users.findByEmail(anyString())).thenAnswer(call -> Optional.of(User.builder()
                .id(1L).email(call.getArgument(0)).password("unused").status(UserStatus.ACTIVE).build()));
        jwtTokenProvider = new JwtTokenProvider(users, new AccountMac(secret));
        ReflectionTestUtils.setField(jwtTokenProvider, "jwtSecret", secret);
        ReflectionTestUtils.setField(jwtTokenProvider, "jwtExpiration", 3600000L);
        jwtTokenProvider.init();
    }

    @Test
    void generateAndValidateToken_shouldSucceedAndExtractEmail() {
        String token = jwtTokenProvider.generateToken("tenant@trozi.vn");

        assertNotNull(token);
        assertTrue(jwtTokenProvider.validateToken(token));
        assertEquals("tenant@trozi.vn", jwtTokenProvider.getEmailFromJWT(token));
    }

    @Test
    void validateToken_shouldRejectTamperedOrMalformedToken() {
        String token = jwtTokenProvider.generateToken("tenant@trozi.vn");
        String tampered = token.substring(0, token.length() - 4) + "XXXX";

        assertFalse(jwtTokenProvider.validateToken(tampered));
        assertFalse(jwtTokenProvider.validateToken("not.a.jwt"));
        assertFalse(jwtTokenProvider.validateToken(""));
    }

    @Test
    void validateToken_shouldRejectExpiredToken() {
        ReflectionTestUtils.setField(jwtTokenProvider, "jwtExpiration", -1000L);
        String expiredToken = jwtTokenProvider.generateToken("expired@trozi.vn");

        assertFalse(jwtTokenProvider.validateToken(expiredToken));
    }
}
