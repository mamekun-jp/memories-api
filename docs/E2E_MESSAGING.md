# End-to-end encrypted direct messages

Direct messages can be E2E-encrypted on the device; the server only ever stores base64 ciphertext
and a `secured` flag.

## How it works

- **Keys (app, `CryptoHelper.swift`)**: each device generates a P-256 ECDH key pair. The private key stays in
  the iOS Keychain (`jp.mamekun.memories`); the public key is uploaded to `POST /api/key` (upsert — re-upload
  rotates the key) and can be fetched via `GET /api/key/user/{userId}`.
- **Encryption**: ECDH shared secret between sender private key and recipient public key →
  `x963DerivedSymmetricKey` (SHA-256, 32 bytes, sharedInfo = both public keys sorted) → AES-256-GCM.
  The sealed box is base64-encoded and sent as `content` with `secured: true`.
- **Decryption**: the recipient derives the same key from their private key + the sender's public key.
  Both thread directions work with the same key material.
- **Server**: `Message.secured` flag, `MessageRequest.secured`, `MessageResponse.secured`. Content column is
  `varchar(8192)` to fit ciphertext. Push notifications never include message content.

## Several devices and key changes

- Each account's private keys are kept in an iCloud-synced keyring on the device (app 3.20+, one keychain item per
  key under `jp.mamekun.memories.keyring`), so the same account on several phones with the same iCloud account has
  every key it ever used and can decrypt everything. Decryption tries each known key.
- When the server already has one of the keyring's keys, a device adopts it instead of uploading its own, so the
  devices settle on one current key instead of replacing each other's on every launch.
- Messages stay encrypted with the sender's key from the time they were sent. The server keeps every uploaded
  public key (`UserKeyHistory`), and the other person's app tries those older keys (`GET /api/key/user/{id}/history`)
  when the current one doesn't work.
- A device with iCloud Keychain off (or another iCloud account) still has only its own key.

## Private photos

- The app resizes the photo (max 2048 px, JPEG) and, when the chat is encrypted, seals the JPEG bytes with
  the same AES-GCM key as text messages (`CryptoHelper.encryptData`). It uploads the result to
  `POST /api/message/photo` with `secured=true`; the server stores the bytes opaquely (`mediaSecured`).
- When encryption isn't available (server switch off → 400, or no key for the recipient) the photo is sent
  unencrypted, like text messages. It's still private: photos live in `MESSAGE_PHOTO_PATH`, apart from post
  images, and `GET /api/message/{id}/photo` serves them only to the sender and receiver, with `no-store`.
- **View once**: the receiver's first `GET .../photo` returns the bytes and physically deletes the file
  (overwritten with zeros, then removed); the sender can't open it at all. The app keeps the photo only in
  memory while it's on screen, with screenshot protection, and closes it when the app leaves the foreground.
  Unopened view-once photos are deleted after `APP_VIEW_ONCE_EXPIRY_DAYS` (default 14).

## On/off switch and fallback (server-controlled)

`APP_E2E_ENABLED` (default `true`) is the server-side kill switch:

- `GET /api/key/status` → `{"enabled": bool}` — the app checks this (cached 5 min) before encrypting.
- When disabled: `POST /api/key` → **410 Gone**, and `POST /api/message` with `secured:true` → **400**,
  so clients fall back to plaintext (`MessageService.sendMessage` retries plaintext on 400/410).
- When the recipient has **no public key** (old app version that never uploaded one), the sender also
  falls back to plaintext automatically.
- Any failure of the status check (e.g. an old server without `/key/status`) is treated as "disabled".

So: flip `APP_E2E_ENABLED=false` in `.env` and redeploy → new messages go plaintext; already-stored
secured messages stay encrypted and readable. Toggling only affects **new** messages.

## Testing

- Unit-ish: register two users, upload a key for one (`POST /api/key`), send `secured:true` message →
  expect 201 and `"secured":true` in `GET /api/message/with/{id}`; with `APP_E2E_ENABLED=false` expect 400/410.
- On device: both users on the new app version → bubbles show a lock icon; inbox preview shows
  "Encrypted message". Delete one user's key from the server → next message is plaintext.
