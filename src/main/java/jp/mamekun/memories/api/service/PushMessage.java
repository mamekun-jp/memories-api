package jp.mamekun.memories.api.service;

/**
 * Structured native push message sent over APNs.
 *
 * <p>Alert pushes carry a title/body plus routing data ({@code type}, {@code targetId},
 * {@code actorId}) at the top level of the payload so the app can deep-link when the
 * notification is tapped. {@code threadId} becomes {@code aps.thread-id} so iOS groups related pushes. Background pushes carry no alert and only set
 * {@code content-available} so the app can run its background update check; a retract push is a background push
 * with {@code type} {@value #POST_DELETED} and the deleted post's {@code targetId}, so the app can remove the
 * pushes about it that are still on the device.
 */
public record PushMessage(
        String title,
        String body,
        String type,
        String targetId,
        String actorId,
        String threadId,
        boolean background
) {

    public static PushMessage alert(String title, String body, String type, String targetId, String actorId) {
        return alert(title, body, type, targetId, actorId, null);
    }

    public static PushMessage alert(String title, String body, String type, String targetId, String actorId,
                                    String threadId) {
        return new PushMessage(title, body, type, targetId, actorId, threadId, false);
    }

    public static final String POST_DELETED = "POST_DELETED";

    public static PushMessage silent() {
        return new PushMessage(null, null, null, null, null, null, true);
    }

    public static PushMessage retract(String targetId) {
        return new PushMessage(null, null, POST_DELETED, targetId, null, null, true);
    }
}
