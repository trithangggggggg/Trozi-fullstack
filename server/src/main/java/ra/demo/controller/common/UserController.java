package ra.demo.controller.common;

import jakarta.validation.Valid;
import java.security.Principal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import ra.demo.model.dto.request.ChangePasswordRequest;
import ra.demo.model.dto.request.ProfileUpdateRequest;
import ra.demo.model.dto.response.ApiResponse;
import ra.demo.model.entity.User;
import ra.demo.service.common.UserService;
import ra.demo.util.FileValidationUtils;

@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;

    @GetMapping("/profile")
    public ResponseEntity<?> getProfile(Principal principal) {
        User user = userService.getProfile(principal.getName());
        return ResponseEntity.ok(user);
    }

    @PutMapping("/profile")
    public ResponseEntity<?> updateProfile(Principal principal, @Valid @RequestBody ProfileUpdateRequest request) {
        return ResponseEntity.ok(userService.updateProfile(principal.getName(), request));
    }

    @PostMapping("/avatar")
    public ResponseEntity<?> uploadAvatar(Principal principal, @RequestParam("avatar") MultipartFile file) {
        FileValidationUtils.validateImageFile(file);
        User updatedUser = userService.updateAvatar(principal.getName(), file);
        return ResponseEntity.ok(updatedUser);
    }

    @PutMapping("/upgrade-role")
    @PreAuthorize("hasRole('TENANT')")
    public ResponseEntity<?> upgradeRole(Principal principal) {
        User updatedUser = userService.upgradeRoleToLandlord(principal.getName());
        return ResponseEntity.ok(updatedUser);
    }

    @PutMapping("/downgrade-role")
    @PreAuthorize("hasRole('LANDLORD')")
    public ResponseEntity<?> downgradeRole(Principal principal) {
        User updatedUser = userService.downgradeRoleToTenant(principal.getName());
        return ResponseEntity.ok(updatedUser);
    }

    @PutMapping("/change-email")
    public ResponseEntity<?> changeEmail(Principal principal, @Valid @RequestBody ra.demo.model.dto.request.ChangeEmailRequest request) {
        userService.changeEmail(principal.getName(), request);
        return ResponseEntity.ok(new ApiResponse(true, "Đổi email thành công. Vui lòng đăng nhập lại."));
    }

    @PutMapping("/change-password")
    public ResponseEntity<?> changePassword(Principal principal, @Valid @RequestBody ChangePasswordRequest request) {
        userService.changePassword(principal.getName(), request);
        return ResponseEntity.ok(new ApiResponse(true, "Đổi mật khẩu thành công. Vui lòng đăng nhập lại."));
    }

    @PutMapping("/profile/bank")
    @PreAuthorize("hasRole('LANDLORD')")
    public ResponseEntity<?> updateBankInfo(Principal principal, @Valid @RequestBody ra.demo.model.dto.request.BankInfoRequest request) {
        return ResponseEntity.ok(userService.updateBank(principal.getName(), request));
    }

    @PostMapping("/ekyc/submit")
    public ResponseEntity<?> submitEkyc(
            Principal principal,
            @RequestParam(value = "idCardNumber", required = false) String cardNumber,
            @RequestParam("idCardFront") MultipartFile front,
            @RequestParam("idCardBack") MultipartFile back) {
        FileValidationUtils.validateImageFile(front);
        FileValidationUtils.validateImageFile(back);
        userService.submitEkyc(principal.getName(), front, back, cardNumber);
        return ResponseEntity.ok(new ApiResponse(true, "Đã gửi yêu cầu xác minh danh tính. Vui lòng chờ phê duyệt."));
    }

    @GetMapping("/search-tenant")
    @PreAuthorize("hasRole('LANDLORD')")
    public ResponseEntity<?> searchTenant(@RequestParam("identifier") String identifier) {
        ra.demo.model.dto.response.TenantSearchResponse response = userService.searchTenant(identifier);
        return ResponseEntity.ok(response);
    }
}
