package ra.demo.service.impl.common;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ra.demo.exception.CustomException;
import ra.demo.exception.ExpiredSessionException;
import ra.demo.model.dto.request.*;
import ra.demo.model.dto.response.*;
import ra.demo.model.entity.*;
import ra.demo.model.enums.*;
import ra.demo.repository.UserRepository;
import ra.demo.security.JwtTokenProvider;
import ra.demo.security.LocalDemoAccounts;
import ra.demo.service.RefreshTokenService;
import ra.demo.service.common.ActionOtpService;
import ra.demo.service.common.OtpPrompt;

@Service
@RequiredArgsConstructor
public class AccountAccessService {
    private final UserRepository userRepository;
    private final ActionOtpService actionOtp;
    private final LocalDemoAccounts localDemo;
    private final RefreshTokenService refreshTokenService;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final JwtTokenProvider tokenProvider;
    private final EntityManager entityManager;

    @Transactional
    public User register(RegisterRequest request) {
        AccountRules.validateEmailDomain(request.getEmail());
        User user = userRepository.findLockedByEmail(request.getEmail()).orElse(null);
        if (user != null && user.getStatus() != UserStatus.PENDING) {
            throw CustomException.conflict("Email đã được sử dụng.");
        }
        if (userRepository.existsByPhoneNumber(request.getPhoneNumber())) {
            User userByPhone = userRepository.findLockedByPhoneNumber(request.getPhoneNumber())
                    .orElseThrow(() -> CustomException.conflict("Số điện thoại vừa thay đổi. Vui lòng thử lại."));
            if (userByPhone.getStatus() != UserStatus.PENDING) {
                throw CustomException.conflict("Số điện thoại đã được sử dụng.");
            }
            if (user == null) {
                user = userByPhone;
            } else if (!user.getId().equals(userByPhone.getId())) {
                throw CustomException.conflict("Số điện thoại đang chờ xác minh cho email khác.");
            }
        }

        var role = AccountRules.role(request.getRole());
        if (role == UserRole.ADMIN) throw CustomException.forbidden("Không được phép đăng ký tài khoản Admin.");

        if (user == null) user = new User();
        user.setFullName(request.getFullName());
        user.setEmail(request.getEmail());
        user.setPhoneNumber(request.getPhoneNumber());
        user.setPassword(passwordEncoder.encode(request.getPassword()));
        user.setRole(role);
        user.setStatus(UserStatus.PENDING);

        user = userRepository.saveAndFlush(user);
        actionOtp.issue(user, OtpPurpose.REGISTER);
        return user;
    }

    @Transactional(noRollbackFor = OtpPrompt.class)
    public JwtResponse login(LoginRequest request) {
        User user = userRepository.findByEmail(request.getEmail())
                .orElseGet(() -> userRepository.findByPhoneNumber(request.getEmail())
                        .orElseThrow(() -> CustomException.unauthorized("Email/SĐT hoặc mật khẩu không chính xác.")));

        if (user.getStatus() != UserStatus.ACTIVE
                && (user.getStatus() == UserStatus.SOFT_DELETED || !passwordEncoder.matches(request.getPassword(), user.getPassword()))) {
            throw CustomException.unauthorized("Email/SĐT hoặc mật khẩu không chính xác.");
        }
        if (user.getStatus() == UserStatus.PENDING) {
            throw CustomException.forbidden("Tài khoản chưa được xác thực OTP. Vui lòng kiểm tra mã OTP để hoàn tất đăng ký.");
        }

        if (user.getStatus() == UserStatus.LOCKED) {
            throw CustomException.forbidden("Tài khoản đã bị khoá. Vui lòng liên hệ quản trị viên.");
        }

        Authentication authentication;
        try {
            authentication = authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(user.getEmail(), request.getPassword())
            );
        } catch (BadCredentialsException e) {
            throw CustomException.unauthorized("Email/SĐT hoặc mật khẩu không chính xác.");
        }

        // Re-read under a write lock before issuing any token.
        entityManager.refresh(user, LockModeType.PESSIMISTIC_WRITE);
        if (user.getStatus() != UserStatus.ACTIVE || !passwordEncoder.matches(request.getPassword(), user.getPassword())
                || !authentication.getName().equals(user.getEmail())) {
            throw CustomException.conflict("Thông tin đăng nhập đã thay đổi. Vui lòng thử lại.");
        }
        if (user.getRole() == UserRole.TENANT || localDemo.matchesLogin(user)) {
            // Never turn a demo exception into portable device trust.
            request.setDeviceCookie(null);
        } else if (user.getRole() == UserRole.ADMIN || !actionOtp.trusted(user, request.getDeviceCookie())) {
            actionOtp.require(user, OtpPurpose.LOGIN_DEVICE, request.getOtpCode());
            request.setDeviceCookie(user.getRole() == UserRole.ADMIN ? null : actionOtp.remember(user));
        }

        SecurityContextHolder.getContext().setAuthentication(authentication);
        String jwt = tokenProvider.generateToken(authentication);

        RefreshToken refreshToken = refreshTokenService.createRefreshToken(user.getId());

        return JwtResponse.builder()
                .token(jwt)
                .refreshToken(refreshToken.getToken())
                .id(user.getId())
                .fullName(user.getFullName())
                .email(user.getEmail())
                .phoneNumber(user.getPhoneNumber())
                .role(user.getRole().name())
                .ekycStatus(user.getEkycStatus())
                .avatar(user.getAvatar())
                .build();
    }

    @Transactional(noRollbackFor = ExpiredSessionException.class)
    public TokenRefreshResponse refreshToken(TokenRefreshRequest request) {
        String requestRefreshToken = request.getRefreshToken();

        return refreshTokenService.findByToken(requestRefreshToken)
                .map(refreshTokenService::verifyExpiration)
                .map(RefreshToken::getUser)
                .map(user -> {
                    if (user.getStatus() != UserStatus.ACTIVE) {
                        refreshTokenService.deleteByUserId(user.getId());
                        throw new ExpiredSessionException();
                    }
                    String token = tokenProvider.generateToken(user.getEmail());
                    return new TokenRefreshResponse(token, requestRefreshToken);
                })
                .orElseThrow(ExpiredSessionException::new);
    }

    @Transactional
    public void logout(String refreshToken) {
        if (refreshToken != null && !refreshToken.isBlank()) {
            refreshTokenService.deleteByToken(refreshToken);
        }
    }

    @Transactional
    public void forgotPassword(ForgotPasswordRequest request) {
        userRepository.findLockedByEmail(request.getEmail())
                .filter(user -> user.getStatus() == UserStatus.ACTIVE)
                .ifPresent(user -> actionOtp.issue(user, OtpPurpose.RESET_PASSWORD));
    }

    @Transactional(noRollbackFor = OtpPrompt.class)
    public void verifyOtp(VerifyOtpRequest request) {
        User user = userRepository.findLockedByEmail(request.getEmail())
                .filter(account -> account.getStatus() == UserStatus.ACTIVE)
                .orElseThrow(() -> CustomException.invalid("Mã xác thực không đúng hoặc đã hết hạn."));
        actionOtp.require(user, OtpPurpose.RESET_PASSWORD, request.getOtpCode());

        if (passwordEncoder.matches(request.getNewPassword(), user.getPassword())) {
            throw CustomException.invalid("Mật khẩu mới không được trùng với mật khẩu cũ.");
        }

        user.setPassword(passwordEncoder.encode(request.getNewPassword()));
        userRepository.save(user);

        refreshTokenService.deleteByUserId(user.getId());
    }

    @Transactional(noRollbackFor = OtpPrompt.class)
    public String verifyRegisterOtp(VerifyRegisterOtpRequest request) {
        User user = userRepository.findLockedByEmail(request.getEmail())
                .filter(account -> account.getStatus() == UserStatus.PENDING)
                .orElseThrow(() -> CustomException.invalid("Mã xác thực không đúng hoặc đã hết hạn."));
        actionOtp.require(user, OtpPurpose.REGISTER, request.getOtpCode());
        user.setStatus(UserStatus.ACTIVE);
        userRepository.save(user);
        return user.getRole() == UserRole.LANDLORD ? actionOtp.remember(user) : null;
    }
}
