package external.notification;

import external.common.exception.BusinessException;
import external.common.exception.CommonErrorCode;
import external.common.log.LoginPerson;
import external.notification.dto.NotificationDto;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class NotificationService {
    private static final Set<String> NOTIFICATION_TYPES = Set.of("탐지", "소명요청", "결과");

    private final NotificationRepository notificationRepository;

    @Transactional
    public void saveNotification(Long memberId, String type, String title) {
        if (memberId == null || memberId <= 0 || type == null || !NOTIFICATION_TYPES.contains(type)
                || title == null || title.codePointCount(0, title.length()) > 100) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }

        // 사건 처리 측에서 전달한 수신 회원 번호로 미열람 알림을 저장한다.
        notificationRepository.save(new NotificationEntity(memberId, type, title));
    }

    @Transactional(readOnly = true)
    public List<NotificationDto> readList(int page, int size) {
        Long memberId = currentMemberId();
        if (page < 0 || size < 1 || size > 100) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }

        return notificationRepository.findCustomerNotifications(memberId, size, (long) page * size)
                .stream()
                .map(notification -> new NotificationDto(notification.getNotificationId(),
                        notification.getType(), notification.getTitle(), notification.getReadAt()))
                .toList();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void markAsRead(Long notificationId) {
        Long memberId = currentMemberId();

        // 소유자의 행만 잠근다. 뒤따르는 요청은 앞선 요청이 기록한 읽음 시각을 확인한다.
        NotificationEntity notification = notificationRepository
                .findByNotificationIdAndMemberId(notificationId, memberId)
                .orElseThrow(() -> new BusinessException(NotificationErrorCode.NOTIFICATION_NOT_FOUND));
        notification.markAsRead();
    }

    private Long currentMemberId() {
        Long memberId;
        try {
            memberId = LoginPerson.findNow().memberId();
        } catch (NumberFormatException e) {
            throw new BusinessException(CommonErrorCode.UNAUTHORIZED);
        }
        if (memberId == null || memberId <= 0) {
            throw new BusinessException(CommonErrorCode.UNAUTHORIZED);
        }
        return memberId;
    }
}
