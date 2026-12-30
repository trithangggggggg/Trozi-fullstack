package ra.demo.service.impl.common;

import java.io.IOException;
import java.io.UncheckedIOException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import ra.demo.exception.CustomException;
import ra.demo.model.dto.request.*;
import ra.demo.model.dto.response.*;
import ra.demo.model.entity.*;
import ra.demo.model.enums.*;
import ra.demo.repository.ContractRepository;
import ra.demo.repository.RoomRepository;
import ra.demo.repository.UserRepository;
import ra.demo.security.IdentityCrypto;
import ra.demo.security.LocalDemoAccounts;
import ra.demo.service.RefreshTokenService;
import ra.demo.service.common.ActionOtpService;
import ra.demo.service.common.IdentityService;
import ra.demo.service.common.OtpPrompt;
import ra.demo.service.common.UploadService;
import ra.demo.service.common.UserService;
import ra.demo.util.IdentityCardMask;
import ra.demo.util.SecurityUtils;

@Service
@RequiredArgsConstructor
public class UserServiceImpl implements UserService {
    private final AccountAccessService access;
    private final EkycService verification;
    private final UserRepository userRepository;
    private final ActionOtpService actionOtp;
    private final LocalDemoAccounts localDemo;
    private final IdentityService identities;
    private final RefreshTokenService refreshTokenService;
    private final PasswordEncoder passwordEncoder;
    private final UploadService uploadService;
    private final RoomRepository roomRepository;
    private final ContractRepository contractRepository;

    @Override
    public User register(RegisterRequest request) {
        return access.register(request);
    }

    @Override
    public JwtResponse login(LoginRequest request) {
        return access.login(request);
    }

    @Override
    public TokenRefreshResponse refreshToken(TokenRefreshRequest request) {
        return access.refreshToken(request);
    }

    @Override
    public void logout(String refreshToken) {
        access.logout(refreshToken);
    }

    @Override
    public void forgotPassword(ForgotPasswordRequest request) {
        access.forgotPassword(request);
    }

    @Override
    public void verifyOtp(VerifyOtpRequest request) {
        access.verifyOtp(request);
    }

    @Override
    public String verifyRegisterOtp(VerifyRegisterOtpRequest request) {
        return access.verifyRegisterOtp(request);
    }

    @Override
    public User getProfile(String email) {
        return userRepository.findByEmail(email)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy người dùng."));
    }

    @Override
    @Transactional
    public User updateProfile(String email, ProfileUpdateRequest request) {
        User user = userRepository.findLockedByEmail(email)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy người dùng."));
        if (user.getStatus() != UserStatus.ACTIVE) throw CustomException.forbidden("Tài khoản không hoạt động.");

        if (request.getPhoneNumber() != null &&
                !java.util.Objects.equals(user.getPhoneNumber(), request.getPhoneNumber()) &&
                userRepository.existsByPhoneNumber(request.getPhoneNumber())) {
            throw CustomException.conflict("Số điện thoại đã được sử dụng.");
        }

        if (request.getFullName() != null && !request.getFullName().trim().isEmpty()) {
            user.setFullName(request.getFullName().trim());
        }

        boolean isEkycVerified = user.getEkycStatus() == EkycStatus.VERIFIED;
        if (request.getDob() != null && (!isEkycVerified || user.getDob() == null || user.getDob().isBlank())) {
            user.setDob(request.getDob());
        }
        if (request.getHktt() != null && (!isEkycVerified || user.getHktt() == null || user.getHktt().isBlank())) {
            user.setHktt(request.getHktt());
        }
        if (request.getIdCardNumber() != null && user.getEkycStatus() != EkycStatus.PENDING
                && (!isEkycVerified || user.getIdCardNumber() == null || user.getIdCardNumber().isBlank())) {
            user.setIdCardNumber(request.getIdCardNumber().isBlank() ? null : IdentityCrypto.checkedCard(request.getIdCardNumber()));
        }
        if (request.getIdCardDate() != null && (!isEkycVerified || user.getIdCardDate() == null || user.getIdCardDate().isBlank())) {
            user.setIdCardDate(request.getIdCardDate());
        }
        if (request.getIdCardPlace() != null && (!isEkycVerified || user.getIdCardPlace() == null || user.getIdCardPlace().isBlank())) {
            user.setIdCardPlace(request.getIdCardPlace());
        }
        if (request.getPhoneNumber() != null) user.setPhoneNumber(request.getPhoneNumber());
        if (request.getAvatar() != null) {
            user.setAvatar(request.getAvatar());
        }
        if (request.getBankName() != null || request.getBankAccountNumber() != null || request.getBankAccountName() != null) {
            identities.checkBank(request.getBankName() != null ? request.getBankName() : user.getBankName(),
                    request.getBankAccountNumber() != null ? request.getBankAccountNumber() : user.getBankAccountNumber());
            throw CustomException.invalid("Vui lòng cập nhật ngân hàng qua bước xác thực riêng.");
        }
        identities.check(user, false);

        return userRepository.save(user);
    }

    @Override
    @Transactional
    public User updateAvatar(String email, MultipartFile avatar) {
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy người dùng."));

        try {
            user.setAvatar(uploadService.uploadImage(avatar));
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        return userRepository.save(user);
    }

    @Override
    @Transactional(noRollbackFor = OtpPrompt.class)
    public void changeEmail(String email, ChangeEmailRequest request) {
        User user = userRepository.findLockedByEmail(email)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy người dùng."));
        if (user.getStatus() != UserStatus.ACTIVE || user.getProvider() != AuthProvider.LOCAL) {
            throw CustomException.forbidden("Chỉ tài khoản đăng ký trực tiếp trên Trozi mới có thể đổi email.");
        }
        if (!passwordEncoder.matches(request.currentPassword(), user.getPassword())) {
            throw CustomException.invalid("Mật khẩu hiện tại không chính xác.");
        }
        String target = request.email().trim().toLowerCase(java.util.Locale.ROOT);
        AccountRules.validateEmailDomain(target);
        if (target.equalsIgnoreCase(email) || userRepository.existsByEmailIgnoreCase(target)) {
            throw CustomException.invalid("Hãy chọn địa chỉ email khác.");
        }
        if (!request.newAddress()) {
            if (!localDemo.matches(user)) {
                actionOtp.require(user, OtpPurpose.CHANGE_EMAIL, request.otpCode(), target);
            }
            actionOtp.require(user, OtpPurpose.VERIFY_NEW_EMAIL, null, target);
            throw CustomException.invalid("Cần xác minh email mới.");
        }
        // Only the old mailbox proof above can issue the second challenge.
        if (request.otpCode() == null || request.otpCode().isBlank()) {
            throw CustomException.invalid("Hãy xác minh lại email hiện tại để nhận mã mới.");
        }
        actionOtp.require(user, OtpPurpose.VERIFY_NEW_EMAIL, request.otpCode(), target);
        refreshTokenService.deleteByUserId(user.getId());
        user.setEmail(target);
    }

    @Override
    @Transactional(noRollbackFor = OtpPrompt.class)
    public void changePassword(String email, ChangePasswordRequest request) {
        User user = userRepository.findLockedByEmail(email)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy người dùng."));

        if (!passwordEncoder.matches(request.getCurrentPassword(), user.getPassword())) {
            throw CustomException.invalid("Mật khẩu hiện tại không chính xác.");
        }

        if (passwordEncoder.matches(request.getNewPassword(), user.getPassword())) {
            throw CustomException.invalid("Mật khẩu mới không được trùng với mật khẩu cũ.");
        }

        if (user.getStatus() != UserStatus.ACTIVE) throw CustomException.forbidden("Tài khoản không hoạt động.");
        if (!localDemo.matches(user)) {
            actionOtp.require(user, OtpPurpose.CHANGE_PASSWORD, request.getOtpCode(), request.getNewPassword());
        }
        user.setPassword(passwordEncoder.encode(request.getNewPassword()));
        userRepository.save(user);

        // Revoke refresh token since password changed
        refreshTokenService.deleteByUserId(user.getId());
    }

    @Override
    @Transactional
    public User upgradeRoleToLandlord(String email) {
        User user = userRepository.findLockedByEmail(email)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy người dùng."));

        if (user.getRole() == UserRole.LANDLORD) {
            throw CustomException.conflict("Bạn đã là Chủ trọ rồi.");
        }

        if (user.getRole() == UserRole.ADMIN) {
            throw CustomException.forbidden("Admin không thể chuyển thành Chủ trọ.");
        }

        identities.check(user, false);
        user.setRole(UserRole.LANDLORD);
        return userRepository.save(user);
    }

    @Override
    @Transactional
    public User downgradeRoleToTenant(String email) {
        User user = userRepository.findLockedByEmail(email)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy người dùng."));

        if (user.getRole() == UserRole.ADMIN) {
            throw CustomException.forbidden("Quản trị viên không thể tự hạ quyền thành Người thuê trọ.");
        }

        if (user.getRole() == UserRole.TENANT) {
            throw CustomException.conflict("Bạn đã là người thuê trọ rồi.");
        }

        boolean hasActiveRooms = roomRepository.findAllByLandlord(user).stream()
                .anyMatch(r -> r.getStatus() != RoomStatus.INACTIVE);
        if (hasActiveRooms) {
            throw CustomException.conflict("Không thể chuyển sang Người thuê khi bạn vẫn còn phòng trọ đang hoạt động.");
        }

        if (contractRepository.existsByLandlordIdAndStatus(user.getId(), ContractStatus.ACTIVE)) {
            throw CustomException.conflict("Không thể chuyển sang Người thuê khi bạn vẫn còn hợp đồng đang hiệu lực.");
        }

        user.setRole(UserRole.TENANT);
        return userRepository.save(user);
    }

    @Override
    public void submitEkyc(String email, MultipartFile front, MultipartFile back, String cardNumber) {
        verification.submitEkyc(email, front, back, cardNumber);
    }

    @Override
    public Page<User> getPendingEkyc(Pageable pageable) {
        return verification.getPendingEkyc(pageable);
    }

    @Override
    public void reviewEkyc(String adminEmail, Long userId, String action) {
        verification.reviewEkyc(adminEmail, userId, action);
    }

    @Override
    @Transactional
    public User adminCreateUser(RegisterRequest request) {
        AccountRules.validateEmailDomain(request.getEmail());
        if (userRepository.existsByEmail(request.getEmail())) {
            throw CustomException.conflict("Email đã được sử dụng.");
        }
        if (userRepository.existsByPhoneNumber(request.getPhoneNumber())) {
            throw CustomException.conflict("Số điện thoại đã được sử dụng.");
        }

        UserRole role = AccountRules.role(request.getRole());
        User user = User.builder()
                .fullName(request.getFullName())
                .email(request.getEmail())
                .phoneNumber(request.getPhoneNumber())
                .password(passwordEncoder.encode(request.getPassword()))
                .role(role)
                .status(UserStatus.ACTIVE)
                .build();

        return userRepository.save(user);
    }

    @Override
    @Transactional
    public User adminUpdateUser(Long id, AdminUpdateUserRequest request) {
        User user = userRepository.findLockedById(id)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy người dùng."));

        if (request.getPhoneNumber() != null &&
                !java.util.Objects.equals(user.getPhoneNumber(), request.getPhoneNumber()) &&
                userRepository.existsByPhoneNumber(request.getPhoneNumber())) {
            throw CustomException.conflict("Số điện thoại đã được sử dụng.");
        }

        if (request.getFullName() != null && !request.getFullName().trim().isEmpty()) {
            user.setFullName(request.getFullName().trim());
        }
        if (request.getPhoneNumber() != null) user.setPhoneNumber(request.getPhoneNumber());

        if (request.getRole() != null && !request.getRole().isBlank()) {
            var role = AccountRules.role(request.getRole());
            if (role != user.getRole()) {
                if (id.equals(SecurityUtils.getCurrentUser().getUser().getId())) {
                    throw CustomException.forbidden("Bạn không thể tự thay đổi vai trò quản trị của mình.");
                }
                if (role == UserRole.LANDLORD) identities.check(user, false);
                refreshTokenService.deleteByUserId(id);
                user.setRole(role);
            }
        }

        return userRepository.save(user);
    }

    @Override
    public TenantSearchResponse searchTenant(String identifier) {
        String callerEmail = SecurityUtils.getCurrentUser().getUsername();
        User caller = userRepository.findByEmail(callerEmail)
                .orElseThrow(() -> CustomException.unauthorized("Không tìm thấy tài khoản hiện tại."));
        if (caller.getRole() != UserRole.ADMIN && caller.getEkycStatus() != EkycStatus.VERIFIED) {
            throw CustomException.forbidden("Chủ trọ cần hoàn tất xác minh danh tính (eKYC) trước khi tra cứu thông tin khách thuê.");
        }

        String query = identifier.trim();
        User tenant = userRepository.findByEmail(query)
                .orElseGet(() -> userRepository.findByPhoneNumber(query)
                        .orElseThrow(() -> CustomException.notFound("Không tìm thấy khách thuê với Email hoặc SĐT này.")));

        if (tenant.getStatus() != UserStatus.ACTIVE) {
            throw CustomException.notFound("Không tìm thấy khách thuê với Email hoặc SĐT này.");
        }
        if (tenant.getRole() != UserRole.TENANT) {
            throw CustomException.invalid("Tài khoản này không phải là khách thuê.");
        }

        if (tenant.getEkycStatus() != ra.demo.model.enums.EkycStatus.VERIFIED) {
            String tenantName = tenant.getFullName() != null && !tenant.getFullName().isBlank() ? tenant.getFullName() : tenant.getEmail();
            throw CustomException.invalid("Tài khoản của khách thuê (" + tenantName + ") chưa được xác minh danh tính (eKYC). Vui lòng yêu cầu khách thuê hoàn tất xác minh eKYC trước khi tạo hợp đồng.");
        }

        return TenantSearchResponse.builder()
                .fullName(tenant.getFullName())
                .phoneNumber(tenant.getPhoneNumber())
                .email(tenant.getEmail())
                .dob(tenant.getDob())
                .hktt(tenant.getHktt())
                .cmnd(IdentityCardMask.forDisplay(tenant.getIdCardNumber()))
                .ekycStatus(tenant.getEkycStatus() != null ? tenant.getEkycStatus().name() : "UNVERIFIED")
                .build();
    }

    @Override
    @Transactional(noRollbackFor = OtpPrompt.class)
    public User updateBank(String email, BankInfoRequest request) {
        User user = userRepository.findLockedByEmail(email)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy người dùng."));
        if (user.getStatus() != UserStatus.ACTIVE) throw CustomException.forbidden("Tài khoản không hoạt động.");
        if (user.getRole() != UserRole.LANDLORD) throw CustomException.forbidden("Chỉ dành cho chủ trọ.");
        identities.checkBank(request.getBankName(), request.getBankAccountNumber());
        if (!localDemo.matches(user)) {
            actionOtp.require(user, OtpPurpose.CHANGE_BANK, request.getOtpCode(),
                    request.getBankName(), request.getBankAccountNumber(), request.getBankAccountName());
        }
        identities.updateBank(user, request.getBankName(), request.getBankAccountNumber(), request.getBankAccountName());
        return userRepository.save(user);
    }
}
