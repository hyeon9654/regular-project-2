package external.notification;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface NotificationRepository extends JpaRepository<NotificationEntity, Long> {
    @Query(value = """
            SELECT notification_id, member_id, type, title, read_at
            FROM notification
            WHERE member_id = :memberId
            ORDER BY notification_id DESC
            LIMIT :limit OFFSET :offset
            """, nativeQuery = true)
    List<NotificationEntity> findCustomerNotifications(@Param("memberId") Long memberId,
                                                       @Param("limit") int limit,
                                                       @Param("offset") long offset);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<NotificationEntity> findByNotificationIdAndMemberId(Long notificationId, Long memberId);
}
