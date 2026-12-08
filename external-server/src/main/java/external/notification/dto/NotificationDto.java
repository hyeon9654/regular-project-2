package external.notification.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.time.LocalDateTime;

@Getter
@AllArgsConstructor
public class NotificationDto {
    private final Long notificationId;
    private final String type;
    private final String title;
    private final LocalDateTime readAt;
}
