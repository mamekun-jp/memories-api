package jp.mamekun.memories.api.model.api;

import jp.mamekun.memories.api.model.enums.NotificationTypeEnum;
import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.List;

@Data
@AllArgsConstructor
public class UserSettingsResponse {
    /** Whether "Seen" is shared. Off means you don't see it from others either. */
    private boolean readReceipts;
    /** Space admins can invite people. */
    private Boolean isAdmin;
    private String spaceName;
    private boolean inviteOnly;
    /** Notification types that send no push and don't show in the notifications list. */
    private List<NotificationTypeEnum> mutedNotifications;
}
