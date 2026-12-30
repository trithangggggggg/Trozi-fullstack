package ra.demo.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import ra.demo.model.dto.response.ApiResponse;
import ra.demo.model.entity.Notification;
import ra.demo.service.common.NotificationService;

import java.security.Principal;
import java.util.List;

@RestController
@RequestMapping("/api/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService notificationService;

    @GetMapping
    public ResponseEntity<?> getMyNotifications(Principal principal) {
        List<Notification> notifications = notificationService.getNotificationsForUser(principal.getName());
        return ResponseEntity.ok(notifications);
    }

    @PutMapping("/{id}/read")
    public ResponseEntity<?> markAsRead(Principal principal, @PathVariable Long id) {
        notificationService.markAsRead(id, principal.getName());
        return ResponseEntity.ok(new ApiResponse(true, "Đã đánh dấu thông báo đã đọc"));
    }

    @PutMapping("/read-all")
    public ResponseEntity<?> markAllAsRead(Principal principal) {
        notificationService.markAllAsRead(principal.getName());
        return ResponseEntity.ok(new ApiResponse(true, "Đã đánh dấu tất cả thông báo đã đọc"));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> deleteNotification(Principal principal, @PathVariable Long id) {
        notificationService.deleteNotification(id, principal.getName());
        return ResponseEntity.ok(new ApiResponse(true, "Xóa thông báo thành công"));
    }
}

