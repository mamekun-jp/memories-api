# Push notifications — memories-api

Two complementary mechanisms:

1. **Native APNs pushes** sent by this backend when `APP_ENABLE_PUSH=true` (payload carries routing data).
2. **Background update check** — the app's `BGAppRefreshTask` (`jp.mamekun.background.updateChecker`) polls
   `GET /api/notification/check` and posts a *local* notification. This keeps working even when APNs is off.

## APNs setup (one-time)

1. Apple Developer portal → Keys → create an **Apple Push Notification service key (APNs)** → download the `.p8`.
   Note the **Key ID** and **Team ID**.
2. Base64-encode the `.p8` file content (single line, no headers):
   ```bash
   base64 -i AuthKey_XXXX.p8 | tr -d '\n'
   ```
3. Set the env vars (see `.env.sample` / `docs/TOKENS.md`):
   ```
   APP_ENABLE_PUSH=true
   APNS_KEY_ID=XXXX
   APNS_TEAM_ID=YYYY
   APNS_BUNDLE_ID=jp.mamekun.memories   # app bundle id, used as the APNs topic
   APNS_PRIVATE_KEY_BASE64=<base64 of .p8>
   APNS_PRODUCTION=false                  # true for App Store builds
   ```
4. The iOS app must have the Push Notification capability and `aps-environment` entitlement (already in
   `MemoriesApp.entitlements`); it registers its device token via `POST /api/users/me/update-token`.

## Payload structure

`PushNotificationServiceImpl` builds the APNs JSON from `PushMessage`:

```json
{
  "aps": {
    "alert": { "title": "...", "body": "..." },
    "sound": "default",
    "mutable-content": 1,
    "thread-id": "post-<post UUID>"
  },
  "type": "NEW_COMMENT",
  "targetId": "<post UUID>",
  "actorId": "<user UUID>"
}
```

- Alert pushes use `PushType.ALERT` / `IMMEDIATE`.
- `thread-id` makes iOS stack related pushes (`NotificationService.threadId`): likes/comments/comment likes on one
  post → `post-<postId>`, a direct chat → `chat-<senderId>`, a group chat → `group-<groupId>`, new posts/stories →
  `new-posts`, follows → `followers`. No app changes needed; the app can add a `summaryFormat` to its
  notification category to get "5 more notifications" style summaries.
- Silent pushes (`sendBackgroundPush`) send `{"aps":{"content-available":1}}` with
  `PushType.BACKGROUND` / `CONSERVE_POWER` to wake the app's background check.
- Deleting a post or story (`AccountService.deletePost`, also used by account deletion) first sends a silent
  retract push, `{"aps":{"content-available":1},"type":"POST_DELETED","targetId":"<post UUID>"}`, to everyone who
  may have a push about it (all users if it was broadcast as a new post/story, otherwise the receivers of its like and
  comment notifications); then its in-app notifications are deleted. The app (3.18+) removes the delivered pushes with
  that `targetId` from Notification Center. iOS can delay or drop silent pushes, so this is best effort.
- Invalid device tokens are nulled on the user (`UserService.nullifyToken`) when APNs reports an invalidation timestamp.

## Deep links on the app side

The app reads `userInfo["type"|"targetId"|"actorId"]` in `AppDelegate.didReceive` → `NotificationRouter` →
pushed on the feed navigation stack:

| `type` | route |
|---|---|
| `NEW_POST`, `NEW_COMMENT`, `NEW_LIKE`, `NEW_COMMENT_LIKE` | single post view (`targetId`) |
| `NEW_STORY` | story viewer (`targetId`) |
| `NEW_MESSAGE` | messages inbox |
| `NEW_FOLLOWER` | actor's profile (`actorId`) |

Push bodies never contain message content — for messages the body is just "Sent you a message"
(see `MessageController`).

## Preferences

Users mute notification types via `PUT /api/users/me/settings` with `{"mutedNotifications": ["NEW_LIKE", ...]}`
(the list replaces the previous one; `[]` turns everything back on). Muted types get no push and are filtered out of
`/api/notification/since/*` and `/api/notification/check`, so the background check doesn't raise them either. They're
stored in `muted_notification` (one row per user and type).

## Troubleshooting

- No pushes at all: check `APP_ENABLE_PUSH=true`, key/team/bundle id, `APNS_PRODUCTION` matches the build,
  and that the app re-registered its token after reinstall (`/users/me/update-token`).
- `ApnsConfig` fails at startup when push is enabled but `APNS_PRIVATE_KEY_BASE64` is missing/invalid —
  the bean is only created when `app.push-enabled=true`.
- Badge counts come from the app's background check (`/api/notification/check`), independent of APNs.
