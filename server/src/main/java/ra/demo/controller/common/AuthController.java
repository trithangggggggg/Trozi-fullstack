package ra.demo.controller.common;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.WebUtils;
import ra.demo.exception.OtpDeliveryException;
import ra.demo.model.dto.request.*;
import ra.demo.model.dto.response.*;
import ra.demo.security.JwtTokenProvider;
import ra.demo.security.OAuth2AuthenticationSuccessHandler.Grant;
import ra.demo.service.RefreshTokenService;
import ra.demo.service.common.OtpPrompt;
import ra.demo.service.common.UserService;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final UserService userService;
    private final JwtTokenProvider jwt;
    private final RefreshTokenService refreshTokens;
    @Value("${app.oauth2.redirectUri}")
    private String frontendRedirect;

    private static final String COOKIE = "trozi_refresh";
    private static final String LEGACY_COOKIE = "roommatch_refresh";

    private static String browserToken(HttpServletRequest request, String token) {
        if (token != null) return token;
        var previous = WebUtils.getCookie(request, LEGACY_COOKIE);
        return previous == null ? null : previous.getValue();
    }

    private static ResponseEntity<ApiResponse> invalidSession() {
        return ResponseEntity.status(401).body(new ApiResponse(false, "Phiên đăng nhập không hợp lệ hoặc đã hết hạn."));
    }

    private void refreshCookie(HttpServletRequest request, HttpServletResponse response, String token) {
        var cookie = ResponseCookie.from(COOKIE, token).path("/api/auth").httpOnly(true)
                .sameSite("Lax").secure(request.isSecure() || frontendRedirect.startsWith("https://"))
                .maxAge(token.isEmpty() ? 0 : 7 * 24 * 3600).build();
        response.addHeader("Set-Cookie", cookie.toString());
        if (WebUtils.getCookie(request, LEGACY_COOKIE) != null) {
            response.addHeader("Set-Cookie", ResponseCookie.from(LEGACY_COOKIE, "").path("/api/auth")
                    .httpOnly(true).secure(cookie.isSecure()).sameSite("Lax").maxAge(0).build().toString());
        }
        response.setHeader("Cache-Control", "no-store");
    }

    @org.springframework.transaction.annotation.Transactional
    @PostMapping(value = "/oauth/exchange", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> exchange(@RequestBody Map<String, String> body, HttpServletRequest request,
                                      HttpServletResponse response) {
        var session = request.getSession(false);
        if (session == null) return invalidSession();
        Grant grant;
        synchronized (WebUtils.getSessionMutex(session)) {
            grant = (Grant) session.getAttribute("oauthGrant");
            if (grant == null || !grant.code().equals(body.get("code")) || !Instant.now().isBefore(grant.expiresAt())) {
                return invalidSession();
            }
            session.removeAttribute("oauthGrant");
        }
        var refresh = refreshTokens.createForSocialLogin(grant.userId(), grant.email(), grant.version());
        refreshCookie(request, response, refresh.getToken());
        return ResponseEntity.ok(Map.of("accessToken", jwt.generateToken(grant.email())));
    }

    @PostMapping("/register")
    public ResponseEntity<?> registerUser(@Valid @RequestBody RegisterRequest registerRequest) {
        userService.register(registerRequest);
        return ResponseEntity.ok(new ApiResponse(true, "Mã xác thực OTP đã được gửi về email của bạn. Vui lòng kiểm tra."));
    }

    private void deviceCookie(HttpServletRequest request, HttpServletResponse response, String token) {
        if (token != null) {
            response.addHeader("Set-Cookie", ResponseCookie.from("trozi_device", token)
                    .httpOnly(true).secure(request.isSecure() || frontendRedirect.startsWith("https://"))
                    .sameSite("Lax").path("/api/auth/login").maxAge(30L * 86400).build().toString());
        }
    }

    @PostMapping("/register/verify-otp")
    public ResponseEntity<?> verifyRegisterOtp(@Valid @RequestBody VerifyRegisterOtpRequest request,
            HttpServletRequest http, HttpServletResponse response) {
        deviceCookie(http, response, userService.verifyRegisterOtp(request));
        return ResponseEntity.ok(new ApiResponse(true, "Xác thực tài khoản thành công."));
    }

    @PostMapping("/login")
    public ResponseEntity<?> authenticateUser(@Valid @RequestBody LoginRequest loginRequest, HttpServletRequest request, HttpServletResponse response) {
        var cookies = request.getCookies();
        if (cookies != null) {
            for (var cookie : cookies) {
                if ("trozi_device".equals(cookie.getName())) loginRequest.setDeviceCookie(cookie.getValue());
            }
        }
        JwtResponse jwtResponse = userService.login(loginRequest);
        deviceCookie(request, response, loginRequest.getDeviceCookie());
        if ("XMLHttpRequest".equals(request.getHeader("X-Requested-With"))) {
            refreshCookie(request, response, jwtResponse.getRefreshToken());
            jwtResponse.setRefreshToken(null);
        }
        return ResponseEntity.ok(jwtResponse);
    }

    @PostMapping(value = "/refresh", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> refreshAccessToken(@RequestBody TokenRefreshRequest body,
            @CookieValue(name = COOKIE, required = false) String cookie,
            HttpServletRequest request, HttpServletResponse response) {
        boolean browser = "XMLHttpRequest".equals(request.getHeader("X-Requested-With"));
        if (browser) cookie = browserToken(request, cookie);
        if (browser && cookie != null) body.setRefreshToken(cookie);
        if (body.getRefreshToken() == null || body.getRefreshToken().isBlank()) return invalidSession();
        try {
            var result = userService.refreshToken(body);
            if (browser) {
                refreshCookie(request, response, result.getRefreshToken());
                result.setRefreshToken(null);
            }
            return ResponseEntity.ok(result);
        } catch (DataAccessException | TransactionException e) {
            return ResponseEntity.status(503).body(new ApiResponse(false, "Dịch vụ tạm thời gián đoạn."));
        }
    }

    @PostMapping("/forgot-password")
    public ResponseEntity<?> forgotPassword(@Valid @RequestBody ForgotPasswordRequest request) {
        try {
            userService.forgotPassword(request);
        } catch (OtpPrompt | OtpDeliveryException ignored) {
            // Delivery errors are logged by the sender. Do not reveal which addresses exist.
        }
        return ResponseEntity.ok(new ApiResponse(true,
                "Nếu tài khoản hợp lệ, vui lòng kiểm tra email để lấy mã xác minh."));
    }

    @PostMapping("/verify-otp")
    public ResponseEntity<?> verifyOtpAndResetPassword(@Valid @RequestBody VerifyOtpRequest request) {
        userService.verifyOtp(request);
        return ResponseEntity.ok(new ApiResponse(true, "Đổi mật khẩu thành công. Vui lòng đăng nhập lại."));
    }

    @PostMapping(value = "/logout", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> logout(@RequestBody(required = false) Map<String, String> body,
            @CookieValue(name = COOKIE, required = false) String cookie,
            HttpServletRequest request, HttpServletResponse response) {
        boolean browser = "XMLHttpRequest".equals(request.getHeader("X-Requested-With"));
        if (browser) cookie = browserToken(request, cookie);
        String token = browser && cookie != null ? cookie : body == null ? null : body.get("refreshToken");
        userService.logout(token);
        if (browser) refreshCookie(request, response, "");
        return ResponseEntity.ok(new ApiResponse(true, "Đăng xuất thành công."));
    }
}
