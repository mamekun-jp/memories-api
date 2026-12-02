package jp.mamekun.memories.api.model.api;

import jp.mamekun.memories.api.model.enums.NotificationTypeEnum;
import lombok.Data;

import java.util.List;

@Data
public class UserSettingsRequest {
    private Boolean readReceipts;
    /** When present, replaces the muted notification types (empty list = everything on). */
    private List<NotificationTypeEnum> mutedNotifications;
}
