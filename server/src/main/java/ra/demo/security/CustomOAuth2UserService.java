package ra.demo.security;

import java.util.UUID;
import org.springframework.context.annotation.Lazy;
import org.springframework.dao.DataAccessException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;
import ra.demo.model.entity.User;
import ra.demo.model.enums.AuthProvider;
import ra.demo.model.enums.EkycStatus;
import ra.demo.model.enums.UserRole;
import ra.demo.model.enums.UserStatus;
import ra.demo.repository.UserRepository;

@Service
public class CustomOAuth2UserService extends DefaultOAuth2UserService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public CustomOAuth2UserService(UserRepository userRepository, @Lazy PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    public OAuth2User loadUser(OAuth2UserRequest request) throws OAuth2AuthenticationException {
        OAuth2User profile = super.loadUser(request);
        return resolveAccount(request.getClientRegistration().getRegistrationId(), profile);
    }

    CustomUserDetails resolveAccount(String registrationId, OAuth2User profile) {
        try {
            return new CustomUserDetails(account(registrationId, profile), profile.getAttributes());
        } catch (DataAccessException | TransactionException failure) {
            throw new OAuth2AuthenticationException(new OAuth2Error("temporarily_unavailable"),
                    "Dịch vụ đăng nhập tạm thời gián đoạn.", failure);
        }
    }

    private User account(String registrationId, OAuth2User profile) {
        AuthProvider provider = switch (registrationId) {
            case "google" -> AuthProvider.GOOGLE;
            case "facebook" -> AuthProvider.FACEBOOK;
            default -> throw denied("Nhà cung cấp đăng nhập không được hỗ trợ.");
        };
        if (provider == AuthProvider.GOOGLE && !Boolean.TRUE.equals(profile.getAttribute("email_verified"))) {
            throw denied("Email Google chưa được xác thực.");
        }
        String email = profile.getAttribute("email");
        String providerId = profile.getAttribute(provider == AuthProvider.GOOGLE ? "sub" : "id");
        if (email == null || email.isBlank() || providerId == null || providerId.isBlank()) {
            throw denied("Thiếu thông tin xác minh tài khoản.");
        }
        email = email.strip().toLowerCase(java.util.Locale.ROOT);
        var existing = userRepository.findByEmail(email);
        if (existing.isPresent()) {
            User user = existing.get();
            if (user.getRole() == UserRole.ADMIN) {
                throw denied("Tài khoản quản trị viên không được phép đăng nhập qua OAuth2.");
            }
            if (user.getStatus() != UserStatus.ACTIVE) {
                throw denied("Tài khoản đã bị khóa hoặc chưa được kích hoạt.");
            }
            if (user.getProvider() != provider || !providerId.equals(user.getProviderId())) {
                throw denied("Vui lòng dùng phương thức đăng nhập đã đăng ký.");
            }
            return user;
        }
        if (userRepository.existsByEmailIgnoreCase(email) || userRepository.existsByProviderAndProviderId(provider, providerId)) {
            throw denied("Thông tin tài khoản đã thay đổi. Vui lòng liên hệ hỗ trợ.");
        }
        var user = User.builder().email(email).fullName(profile.getAttribute("name"))
                .provider(provider).providerId(providerId).role(UserRole.TENANT).status(UserStatus.ACTIVE)
                .ekycStatus(EkycStatus.UNVERIFIED).password(passwordEncoder.encode(UUID.randomUUID().toString()))
                .phoneNumber("OAUTH_" + UUID.randomUUID().toString().substring(0, 8)).build();
        return userRepository.save(user);
    }

    private static OAuth2AuthenticationException denied(String message) {
        return new OAuth2AuthenticationException(new OAuth2Error("access_denied"), message);
    }
}
