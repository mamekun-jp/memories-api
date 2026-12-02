package jp.mamekun.memories.api.model;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;

/** A notification type the user turned off: no push, no in-app entry, no badge. */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "muted_notification")
public class MutedNotification {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    private UUID userId;
    /** {@code NotificationTypeEnum} name, same as {@code Notification.content}, so queries can compare them. */
    private String type;

    public MutedNotification(UUID userId, String type) {
        this.userId = userId;
        this.type = type;
    }
}
