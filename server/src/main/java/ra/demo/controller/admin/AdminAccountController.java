package ra.demo.controller.admin;

import jakarta.validation.Valid;
import java.security.Principal;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import ra.demo.model.dto.request.AdminUpdateUserRequest;
import ra.demo.model.dto.request.RegisterRequest;
import ra.demo.model.dto.response.ApiResponse;
import ra.demo.model.entity.User;
import ra.demo.model.enums.UserRole;
import ra.demo.model.enums.UserStatus;
import ra.demo.repository.UserRepository;
import ra.demo.service.common.IdentityService;
import ra.demo.service.common.UserService;

@RestController
@RequestMapping("/api/admin")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminAccountController {

    private final UserRepository userRepository;
    private final UserService userService;
    private final IdentityService identities;

    // --- User management ---
    @GetMapping("/users")
    public ResponseEntity<?> getAllUsers(
            @RequestParam(value = "role", required = false) String roleStr,
            @RequestParam(value = "search", required = false) String search,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "20") int size) {
        UserRole role = null;
        if (roleStr != null && !roleStr.isEmpty() && !roleStr.equalsIgnoreCase("ALL")) {
            role = UserRole.valueOf(roleStr.toUpperCase(java.util.Locale.ROOT));
        }

        Pageable pageable = PageRequest.of(page, size, Sort.by("createdAt").descending());
        Page<User> users = userRepository.searchUsers(role, search, pageable);
        return ResponseEntity.ok(users);
    }

    @PostMapping("/users")
    public ResponseEntity<?> createUser(@Valid @RequestBody RegisterRequest request) {
        User user = userService.adminCreateUser(request);
        return ResponseEntity.ok(user);
    }

    @PutMapping("/users/{id}")
    public ResponseEntity<?> updateUser(
            @PathVariable Long id,
            @Valid @RequestBody AdminUpdateUserRequest request) {
        User user = userService.adminUpdateUser(id, request);
        return ResponseEntity.ok(user);
    }

    @PutMapping("/users/{id}/status")
    public ResponseEntity<?> changeUserStatus(
            Principal principal,
            @PathVariable Long id,
            @RequestParam("status") String statusStr) {
        identities.changeStatus(principal.getName(), id, UserStatus.valueOf(statusStr.toUpperCase(java.util.Locale.ROOT)));
        return ResponseEntity.ok(new ApiResponse(true, "Cập nhật trạng thái người dùng thành công"));
    }

    // --- eKYC management ---
    @GetMapping("/ekyc/pending")
    public ResponseEntity<?> getPendingEkyc(
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "20") int size) {
        Pageable pageable = PageRequest.of(page, size, Sort.by("updatedAt","id").ascending());
        Page<User> users = userService.getPendingEkyc(pageable);
        return ResponseEntity.ok(users);
    }

    @PutMapping("/ekyc/review/{userId}")
    public ResponseEntity<?> reviewEkyc(
            Principal principal,
            @PathVariable Long userId,
            @RequestParam("action") String action) {
        userService.reviewEkyc(principal.getName(), userId, action);
        return ResponseEntity.ok(new ApiResponse(true, "Đã xử lý yêu cầu xác minh danh tính."));
    }
}
