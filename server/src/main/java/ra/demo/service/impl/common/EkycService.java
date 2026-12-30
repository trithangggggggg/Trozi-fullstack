package ra.demo.service.impl.common;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import ra.demo.exception.CustomException;
import ra.demo.model.entity.*;
import ra.demo.model.enums.*;
import ra.demo.repository.UserRepository;
import ra.demo.security.IdentityCrypto;
import ra.demo.service.common.IdentityService;
import ra.demo.service.common.NotificationService;
import ra.demo.service.common.UploadService;

@Service
@RequiredArgsConstructor
public class EkycService {
    private final UserRepository userRepository;
    private final IdentityService identities;
    private final UploadService uploadService;
    private final NotificationService notificationService;

    @Transactional
    public void submitEkyc(String email, MultipartFile front, MultipartFile back, String cardNumber) {
        User user = userRepository.findLockedByEmail(email)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy người dùng."));

        if (user.getEkycStatus() == EkycStatus.PENDING || user.getEkycStatus() == EkycStatus.VERIFIED) {
            throw CustomException.conflict("Tài khoản của bạn đang được duyệt hoặc đã xác minh.");
        }

        if (user.getStatus() != UserStatus.ACTIVE) throw CustomException.forbidden("Tài khoản không hoạt động.");
        if (front == null || front.isEmpty() || back == null || back.isEmpty())
            throw CustomException.invalid("Cần đủ hai mặt giấy tờ.");
        user.setIdCardNumber(IdentityCrypto.checkedCard(cardNumber == null ? user.getIdCardNumber() : cardNumber));
        identities.check(user, true);
        try {
            user.setIdCardFront(uploadService.uploadImage(front));
            user.setIdCardBack(uploadService.uploadImage(back));
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        user.setEkycStatus(EkycStatus.PENDING);
        userRepository.save(user);

        for (User admin : userRepository.findByRole(UserRole.ADMIN)) {
            notificationService.sendNotification(admin, "Yêu cầu duyệt eKYC mới",
                    "Người dùng " + user.getFullName() + " (" + user.getEmail()
                            + ") vừa gửi hồ sơ xác minh eKYC. Vui lòng kiểm tra và xét duyệt.", "/admin/ekyc");
        }
    }

    public Page<User> getPendingEkyc(Pageable pageable) {
        return userRepository.findByEkycStatus(EkycStatus.PENDING, pageable);
    }

    @Transactional
    public void reviewEkyc(String adminEmail, Long userId, String action) {
        User admin = userRepository.findByEmail(adminEmail)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy quản trị viên."));

        if (admin.getRole() != UserRole.ADMIN) {
            throw CustomException.forbidden("Bạn không có quyền thực hiện hành động này.");
        }

        User user = userRepository.findLockedById(userId)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy người dùng."));

        if (user.getEkycStatus() != EkycStatus.PENDING) {
            throw CustomException.conflict("Tài khoản này không ở trạng thái chờ duyệt.");
        }

        var status = switch (action == null ? "" : action.toUpperCase(java.util.Locale.ROOT)) {
            case "VERIFIED" -> EkycStatus.VERIFIED;
            case "REJECTED" -> EkycStatus.REJECTED;
            default -> throw CustomException.invalid("Hành động không hợp lệ. Chỉ chấp nhận VERIFIED hoặc REJECTED.");
        };

        if (status == EkycStatus.VERIFIED) {
            if (user.getStatus() != UserStatus.ACTIVE) throw CustomException.conflict("Tài khoản không hoạt động.");
            if (user.getIdCardFront() == null || user.getIdCardFront().isBlank()
                    || user.getIdCardBack() == null || user.getIdCardBack().isBlank())
                throw CustomException.conflict("Hồ sơ thiếu ảnh giấy tờ.");
            identities.check(user, true);
            if (user.getEkycVerifiedAt() == null) user.setEkycVerifiedAt(LocalDateTime.now());
        }
        user.setEkycStatus(status);
        userRepository.saveAndFlush(user);

        String title = status == EkycStatus.VERIFIED ? "eKYC Đã được duyệt" : "eKYC Bị từ chối";
        String content = status == EkycStatus.VERIFIED ?
            "Yêu cầu xác minh danh tính của bạn đã được phê duyệt. Bạn đã có tích xanh." :
            "Yêu cầu xác minh danh tính của bạn đã bị từ chối. Vui lòng gửi lại thông tin chính xác.";

        String redirectUrl = user.getRole() == UserRole.LANDLORD ? "/landlord/profile" : "/tenant/profile";
        notificationService.sendNotification(user, title, content, redirectUrl);
    }
}
