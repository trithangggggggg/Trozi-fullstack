package ra.demo.security;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationSuccessHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;

@Component
@RequiredArgsConstructor
public class OAuth2AuthenticationSuccessHandler extends SimpleUrlAuthenticationSuccessHandler {

    private final CustomOAuth2UserService accounts;
    private final OAuth2AuthenticationFailureHandler failures;

    public record Grant(String code, String email, Long userId, long version, java.time.Instant expiresAt) implements java.io.Serializable {}

    @Value("${app.oauth2.redirectUri}")
    private String redirectUri;

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws IOException, ServletException {

        CustomUserDetails userDetails;
        if (authentication.getPrincipal() instanceof CustomUserDetails account) {
            userDetails = account;
        } else if (authentication instanceof OAuth2AuthenticationToken oauth && oauth.getPrincipal() instanceof OidcUser profile) {
            // OpenID Connect uses Spring's OIDC service instead of DefaultOAuth2UserService.
            try {
                userDetails = accounts.resolveAccount(oauth.getAuthorizedClientRegistrationId(), profile);
            } catch (OAuth2AuthenticationException denied) {
                failures.onAuthenticationFailure(request, response, denied);
                return;
            }
        } else {
            response.sendError(HttpServletResponse.SC_UNAUTHORIZED);
            return;
        }
        var session = request.getSession(true);
        String code = java.util.UUID.randomUUID().toString();
        session.setAttribute("oauthGrant", new Grant(code, userDetails.getUsername(),
                userDetails.getUser().getId(), userDetails.getUser().getSessionVersion(), java.time.Instant.now().plusSeconds(60)));
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("Referrer-Policy", "no-referrer");
        String targetUrl = UriComponentsBuilder.fromUriString(redirectUri)
                .queryParam("code", code)
                .build().toUriString();

        getRedirectStrategy().sendRedirect(request, response, targetUrl);
    }
}
