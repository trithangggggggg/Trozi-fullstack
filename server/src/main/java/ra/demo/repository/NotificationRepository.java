package ra.demo.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import ra.demo.model.entity.Notification;
import ra.demo.model.entity.User;

import java.util.List;

@Repository
public interface NotificationRepository extends JpaRepository<Notification, Long> {

    @Query("select n from Notification n where n.user = :user order by n.createdAt desc, n.id desc")
    List<Notification> findAllByUserOrderByCreatedAtDesc(@Param("user") User user);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Notification n set n.isRead = true where n.user.id = :userId and n.isRead = false")
    int markAllUnreadAsRead(@Param("userId") Long userId);

    long countByUserAndIsReadFalse(User user);
}

