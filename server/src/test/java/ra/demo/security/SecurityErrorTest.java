package ra.demo.security;

import jakarta.servlet.FilterChain;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import ra.demo.model.entity.User;
import ra.demo.model.enums.UserRole;
import ra.demo.model.enums.UserStatus;
import ra.demo.repository.UserRepository;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SecurityErrorTest {
    private final JsonMapper json = new JsonMapper();
    private final SecurityErrorWriter errors = new SecurityErrorWriter(json);

    @Test void unavailableAccountStoreDoesNotImplyAnExpiredSession() throws Exception {
        var tokens = mock(JwtTokenProvider.class);
        var chain = mock(FilterChain.class);
        var filter = new JwtAuthenticationFilter(tokens, errors);
        var request = new MockHttpServletRequest("GET", "/api/users/profile");
        request.addHeader("Authorization", "Bearer test");
        when(tokens.verifySession("test")).thenThrow(new DataAccessResourceFailureException("internal detail"));
        var response = new MockHttpServletResponse();
        filter.doFilter(request, response, chain);
        assertEquals(503, response.getStatus());
        assertEquals(false, json.readValue(response.getContentAsString(), Map.class).get("success"));
        assertFalse(response.getContentAsString().contains("internal detail"));
        verifyNoInteractions(chain);
    }

    @Test void rateLimitKeepsRetryHeaderAndErrorBody() throws Exception {
        var filter = new RateLimitingFilter(errors);
        var chain = mock(FilterChain.class);
        for (int i = 0; i < 21; i++) {
            var request = new MockHttpServletRequest("POST", "/api/auth/login");
            request.setServletPath("/api/auth/login");
            var response = new MockHttpServletResponse();
            filter.doFilter(request, response, chain);
            if (i < 20) assertEquals(200, response.getStatus());
            else {
                assertEquals(429, response.getStatus());
                assertEquals("60", response.getHeader("Retry-After"));
                var result = json.readValue(response.getContentAsString(), Map.class);
                assertEquals(false, result.get("success"));
                assertNotNull(result.get("message"));
            }
        }
        verify(chain, times(20)).doFilter(any(), any());
    }

    @Test void socialLoginRequiresAVerifiedAndLinkedIdentity() {
        var users = mock(UserRepository.class);
        var oauth = new CustomOAuth2UserService(users, mock(PasswordEncoder.class));
        var email = "scope@example.org";
        var account = User.builder().email(email).role(UserRole.TENANT).status(UserStatus.ACTIVE).build();
        when(users.findByEmail(email)).thenReturn(Optional.of(account));
        var google = new DefaultOAuth2User(List.of(), Map.of("email", email, "sub", "id", "email_verified", true), "email");
        assertThrows(OAuth2AuthenticationException.class, () -> oauth.resolveAccount("google", google));
        account.setProvider(ra.demo.model.enums.AuthProvider.GOOGLE);
        account.setProviderId("another");
        assertThrows(OAuth2AuthenticationException.class, () -> oauth.resolveAccount("google", google));
        account.setProviderId("id");
        var unverified = new DefaultOAuth2User(List.of(), Map.of("email", email, "sub", "id"), "email");
        assertThrows(OAuth2AuthenticationException.class, () -> oauth.resolveAccount("google", unverified));
        var facebook = new DefaultOAuth2User(List.of(), Map.of("email", email, "id", "id"), "email");
        assertThrows(OAuth2AuthenticationException.class, () -> oauth.resolveAccount("facebook", facebook));
        account.setProvider(ra.demo.model.enums.AuthProvider.FACEBOOK);
        assertSame(account, oauth.resolveAccount("facebook", facebook).getUser());
    }

    @Test void socialLoginDistinguishesBusinessRejectionAndStoreFailure() {
        var users = mock(UserRepository.class);
        var oauth = new CustomOAuth2UserService(users, mock(PasswordEncoder.class));
        String email = "sample@example.org";
        var profile = new DefaultOAuth2User(List.of(), Map.of("email", email, "email_verified", true, "sub", "g1"), "email");
        var tenant = User.builder().email(email).role(UserRole.TENANT).status(UserStatus.ACTIVE)
                .provider(ra.demo.model.enums.AuthProvider.GOOGLE).providerId("g1").build();
        var admin = User.builder().email(email).role(UserRole.ADMIN).status(UserStatus.ACTIVE).build();
        when(users.findByEmail(email)).thenReturn(Optional.of(tenant)).thenReturn(Optional.of(admin))
                .thenThrow(new DataAccessResourceFailureException("internal detail"));
        assertSame(tenant, oauth.resolveAccount("google", profile).getUser());
        var denied = assertThrows(OAuth2AuthenticationException.class, () -> oauth.resolveAccount("google", profile));
        assertEquals("access_denied", denied.getError().getErrorCode());
        var offline = assertThrows(OAuth2AuthenticationException.class, () -> oauth.resolveAccount("google", profile));
        assertEquals("temporarily_unavailable", offline.getError().getErrorCode());
        assertFalse(offline.getMessage().contains("internal detail"));
        verify(users, never()).save(any());
    }
}
