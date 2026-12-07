package jp.mamekun.memories.api.service;

import jp.mamekun.memories.api.model.MutedNotification;
import jp.mamekun.memories.api.model.Notification;
import jp.mamekun.memories.api.model.User;
import jp.mamekun.memories.api.model.enums.NotificationTypeEnum;
import jp.mamekun.memories.api.repository.MutedNotificationRepository;
import jp.mamekun.memories.api.repository.NotificationRepository;
import jp.mamekun.memories.api.repository.UserRepository;
import lombok.extern.log4j.Log4j2;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Stores in-app notifications and, when push is enabled, sends the matching APNs push.
 * Push failures are logged and never break the request that triggered them.
 * Types a receiver muted get no push; the in-app list and badge filter them in {@link NotificationRepository}.
 */
@Service
@Log4j2
public class NotificationService {
    private final NotificationRepository notificationRepository;
    private final UserRepository userRepository;
    private final PushNotificationService pushNotificationService;
    private final MutedNotificationRepository mutedNotificationRepository;

    @Value("${app.push-enabled:false}")
    private boolean pushEnabled;

    public NotificationService(NotificationRepository notificationRepository, UserRepository userRepository,
                               PushNotificationService pushNotificationService,
                               MutedNotificationRepository mutedNotificationRepository) {
        this.notificationRepository = notificationRepository;
        this.userRepository = userRepository;
        this.pushNotificationService = pushNotificationService;
        this.mutedNotificationRepository = mutedNotificationRepository;
    }

    public List<NotificationTypeEnum> getMutedTypes(UUID userId) {
        return mutedNotificationRepository.findAllByUserId(userId).stream()
                .map(m -> NotificationTypeEnum.valueOf(m.getType()))
                .sorted()
                .toList();
    }

    /** Replaces the user's muted types with {@code types}. Call inside a transaction. */
    public void setMutedTypes(UUID userId, Collection<NotificationTypeEnum> types) {
        mutedNotificationRepository.deleteAllByUserId(userId);
        mutedNotificationRepository.flush();
        new HashSet<>(types).forEach(type ->
                mutedNotificationRepository.save(new MutedNotification(userId, type.name())));
    }

    private boolean isMuted(UUID userId, NotificationTypeEnum type) {
        return mutedNotificationRepository.existsByUserIdAndType(userId, type.name());
    }

    /** Notify one person about something {@code actor} did. Does nothing if they are the same person. */
    public void notifyUser(User actor, UUID receiverId, UUID targetId, NotificationTypeEnum type,
                           String pushTitle, String pushBody) {
        if (receiverId == null || receiverId.equals(actor.getId())) {
            return;
        }
        save(actor, receiverId, targetId, type, false);
        if (!pushEnabled || isMuted(receiverId, type)) {
            return;
        }
        userRepository.findById(receiverId)
                .ifPresent(receiver -> push(receiver.getDeviceToken(), actor, targetId, type, pushTitle, pushBody));
    }

    /**
     * Push only, without an entry in the notifications list (group messages would flood it).
     * Does nothing if the receiver is the actor.
     */
    public void pushUser(User actor, User receiver, UUID targetId, NotificationTypeEnum type,
                         String pushTitle, String pushBody) {
        if (receiver == null || receiver.getId().equals(actor.getId()) || !pushEnabled
                || isMuted(receiver.getId(), type)) {
            return;
        }
        push(receiver.getDeviceToken(), actor, targetId, type, pushTitle, pushBody);
    }

    /** Notify everyone on the server (used for new posts and stories). */
    public void notifyEveryone(User actor, UUID targetId, NotificationTypeEnum type, String pushTitle, String pushBody) {
        save(actor, null, targetId, type, true);
        if (!pushEnabled) {
            return;
        }
        Set<UUID> muted = new HashSet<>(mutedNotificationRepository.findUserIdsByType(type.name()));
        userRepository.findAll().stream()
                .filter(u -> !u.getId().equals(actor.getId()) && !muted.contains(u.getId()))
                .map(User::getDeviceToken)
                .filter(Objects::nonNull)
                .forEach(token -> push(token, actor, targetId, type, pushTitle, pushBody));
    }

    /**
     * Before a post or story is deleted: sends a silent push to everyone who may have been notified about it,
     * so the app removes those pushes from Notification Center. Call before the notifications are deleted.
     * iOS may delay or drop silent pushes, so this is best effort.
     */
    public void retractPushes(UUID targetId) {
        if (!pushEnabled) {
            return;
        }
        List<User> receivers = notificationRepository.existsByTargetIdAndIsPublicTrue(targetId)
                ? userRepository.findAll()
                : userRepository.findAllById(notificationRepository.findReceiversByTargetId(targetId));
        receivers.stream()
                .map(User::getDeviceToken)
                .filter(token -> token != null && !token.isBlank())
                .distinct()
                .forEach(token -> {
                    try {
                        pushNotificationService.sendPush(token, PushMessage.retract(targetId.toString()))
                                .thenAccept(result -> log.debug("Retract push result: {}", result));
                    } catch (Exception e) {
                        log.error("Failed to send retract push", e);
                    }
                });
    }

    private void save(User actor, UUID receiverId, UUID targetId, NotificationTypeEnum type, boolean isPublic) {
        Notification notification = new Notification();
        notification.setOwner(actor);
        notification.setReceiver(receiverId);
        notification.setTargetId(targetId);
        notification.setContent(type.name());
        notification.setIsPublic(isPublic);
        notification.setTimestamp(ZonedDateTime.now());
        notificationRepository.save(notification);
    }

    private void push(String deviceToken, User actor, UUID targetId, NotificationTypeEnum type,
                      String title, String body) {
        if (!pushEnabled || deviceToken == null || deviceToken.isBlank()) {
            return;
        }
        try {
            PushMessage message = PushMessage.alert(
                    title, body, type.name(),
                    targetId != null ? targetId.toString() : null,
                    actor.getId().toString(),
                    threadId(type, targetId, actor)
            );
            pushNotificationService.sendPush(deviceToken, message)
                    .thenAccept(result -> log.debug("Push result: {}", result));
        } catch (Exception e) {
            log.error("Failed to send push notification", e);
        }
    }

    /**
     * APNs {@code thread-id}: iOS stacks pushes with the same id, so a burst of likes on one post
     * or a busy chat collapses into one group on the lock screen.
     */
    static String threadId(NotificationTypeEnum type, UUID targetId, User actor) {
        return switch (type) {
            case NEW_LIKE, NEW_COMMENT, NEW_COMMENT_LIKE -> "post-" + targetId;
            case NEW_MESSAGE -> "chat-" + actor.getId();
            case NEW_GROUP_MESSAGE -> "group-" + targetId;
            case NEW_POST, NEW_STORY -> "new-posts";
            case NEW_FOLLOWER -> "followers";
        };
    }
}
