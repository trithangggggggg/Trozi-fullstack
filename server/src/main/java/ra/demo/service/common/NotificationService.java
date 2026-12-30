package ra.demo.service.common;

import lombok.RequiredArgsConstructor;

import ra.demo.exception.CustomException;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import ra.demo.model.entity.Notification;
import ra.demo.model.entity.User;
import ra.demo.repository.NotificationRepository;
import ra.demo.repository.UserRepository;

import java.util.List;

@Service
@RequiredArgsConstructor
public class NotificationService {

    private final NotificationRepository notificationRepository;
    private final UserRepository userRepository;

    @Autowired(required = false)
    private SimpMessagingTemplate messagingTemplate;

    @Transactional
    public void sendNotification(User user, String title, String content) {
        sendNotification(user, title, content, null);
    }

    @Transactional
    public void sendNotification(User user, String title, String content, String link) {
        Notification notification = Notification.builder()
                .user(user)
                .title(title)
                .content(content)
                .link(link)
                .isRead(false)
                .build();
        Notification saved = notificationRepository.save(notification);

        if (messagingTemplate == null || user.getEmail() == null) return;
        String recipient = user.getEmail();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() {
                try {
                    messagingTemplate.convertAndSendToUser(recipient, "/queue/notifications", saved);
                } catch (RuntimeException ignored) {
                    // The durable notification is available when the client reconnects.
                }
            }
        });
    }

    public List<Notification> getNotificationsForUser(String email) {
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy người dùng."));
        return notificationRepository.findAllByUserOrderByCreatedAtDesc(user);
    }

    @Transactional
    public void markAsRead(Long id, String email) {
        Notification notification = notificationRepository.findById(id)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy thông báo."));
        if (!notification.getUser().getEmail().equals(email)) {
            throw CustomException.forbidden("Bạn không có quyền thực hiện thao tác này.");
        }
        notification.setIsRead(true);
        notificationRepository.save(notification);
    }

    @Transactional
    public void markAllAsRead(String email) {
        Long userId = userRepository.idByEmail(email)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy người dùng."));
        notificationRepository.markAllUnreadAsRead(userId);
    }

    @Transactional
    public void deleteNotification(Long id, String email) {
        Notification notification = notificationRepository.findById(id)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy thông báo."));
        if (!notification.getUser().getEmail().equals(email)) {
            throw CustomException.forbidden("Bạn không có quyền thực hiện thao tác này.");
        }
        notificationRepository.delete(notification);
    }
}
