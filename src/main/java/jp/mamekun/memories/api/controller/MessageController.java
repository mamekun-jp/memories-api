package jp.mamekun.memories.api.controller;

import jakarta.transaction.Transactional;
import jakarta.validation.Valid;
import jp.mamekun.memories.api.model.Message;
import jp.mamekun.memories.api.model.User;
import jp.mamekun.memories.api.model.api.ConversationResponse;
import jp.mamekun.memories.api.model.api.DeleteMessagesRequest;
import jp.mamekun.memories.api.model.api.MessageRequest;
import jp.mamekun.memories.api.model.api.MessageResponse;
import jp.mamekun.memories.api.model.api.UserResponse;
import jp.mamekun.memories.api.model.enums.NotificationTypeEnum;
import jp.mamekun.memories.api.repository.BlockRepository;
import jp.mamekun.memories.api.repository.MessageRepository;
import jp.mamekun.memories.api.repository.UserRepository;
import jp.mamekun.memories.api.service.MessagePhotoStorage;
import jp.mamekun.memories.api.service.NotificationService;
import jp.mamekun.memories.api.util.JwtTokenUtil;
import jp.mamekun.memories.api.util.TimeFormat;
import lombok.extern.log4j.Log4j2;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@RestController
@RequestMapping("/api/message")
@Log4j2
public class MessageController {
    /** Text stored with a private photo, so older apps show something sensible. */
    static final String PHOTO_PLACEHOLDER = "\uD83D\uDCF7 Photo";

    private final JwtTokenUtil jwtTokenUtil;
    private final UserRepository userRepository;
    private final MessageRepository messageRepository;
    private final BlockRepository blockRepository;
    private final NotificationService notificationService;
    private final MessagePhotoStorage photoStorage;

    @Value("${app.e2e-enabled:true}")
    private boolean e2eEnabled;

    /** Largest private photo (after encryption) accepted, in bytes. */
    @Value("${message.photo-max-bytes:10485760}")
    private long photoMaxBytes;

    public MessageController(
            JwtTokenUtil jwtTokenUtil, UserRepository userRepository, MessageRepository messageRepository,
            BlockRepository blockRepository, NotificationService notificationService,
            MessagePhotoStorage photoStorage
    ) {
        this.jwtTokenUtil = jwtTokenUtil;
        this.userRepository = userRepository;
        this.messageRepository = messageRepository;
        this.blockRepository = blockRepository;
        this.notificationService = notificationService;
        this.photoStorage = photoStorage;
    }

    @PostMapping
    @Transactional
    public ResponseEntity<MessageResponse> newMessage(
            @RequestBody @Valid MessageRequest messageRequest, @RequestHeader("Authorization") String authorizationHeader
    ) {
        User user = jwtTokenUtil.getUserFromToken(userRepository, authorizationHeader);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        Optional<User> receiverOpt = userRepository.findById(UUID.fromString(messageRequest.getReceiver()));
        if (receiverOpt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        User receiver = receiverOpt.get();

        // You can't send a message to yourself.
        if (receiver.getId().equals(user.getId())) {
            return ResponseEntity.badRequest().body(null);
        }

        // Unblock someone before writing to them.
        if (blockRepository.existsByUserIdAndBlockedUserId(user.getId(), receiver.getId())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }

        // Messages to someone who blocked you are silently dropped.
        if (blockRepository.existsByUserIdAndBlockedUserId(receiver.getId(), user.getId())) {
            return ResponseEntity.status(HttpStatus.CREATED).build();
        }

        boolean secured = Boolean.TRUE.equals(messageRequest.getSecured());
        if (secured && !e2eEnabled) {
            // E2E is switched off on this server (APP_E2E_ENABLED=false): refuse the
            // encrypted payload so the client falls back to sending plaintext.
            return ResponseEntity.badRequest().body(null);
        }
        Message message = messageRepository.save(new Message(
                user, receiver, messageRequest.getContent(), false, secured, ZonedDateTime.now()
        ));

        // Never put encrypted or private text into the push itself.
        notificationService.notifyUser(user, receiver.getId(), user.getId(), NotificationTypeEnum.NEW_MESSAGE,
                user.getUsername(), "Sent you a message");

        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(message));
    }

    /**
     * Sends a private photo. {@code secured=true} means the bytes are end-to-end encrypted by the app
     * (stored as-is); otherwise they must be a JPEG, PNG or HEIC image. With {@code viewOnce=true} the
     * photo is deleted from the server the first time the receiver opens it.
     */
    @PostMapping(value = "/photo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Transactional
    public ResponseEntity<MessageResponse> sendPhoto(
            @RequestParam("file") MultipartFile file, @RequestParam("receiver") String receiverId,
            @RequestParam(value = "viewOnce", defaultValue = "false") boolean viewOnce,
            @RequestParam(value = "secured", defaultValue = "false") boolean secured,
            @RequestHeader("Authorization") String authorizationHeader
    ) {
        User user = jwtTokenUtil.getUserFromToken(userRepository, authorizationHeader);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        UUID receiverUuid;
        try {
            receiverUuid = UUID.fromString(receiverId);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().build();
        }
        Optional<User> receiverOpt = userRepository.findById(receiverUuid);
        if (receiverOpt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        User receiver = receiverOpt.get();
        if (receiver.getId().equals(user.getId())) {
            return ResponseEntity.badRequest().build();
        }
        if (blockRepository.existsByUserIdAndBlockedUserId(user.getId(), receiver.getId())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        if (blockRepository.existsByUserIdAndBlockedUserId(receiver.getId(), user.getId())) {
            return ResponseEntity.status(HttpStatus.CREATED).build();
        }
        if (secured && !e2eEnabled) {
            // Same as text messages: the app retries without encryption.
            return ResponseEntity.badRequest().build();
        }
        if (file.isEmpty()) {
            return ResponseEntity.badRequest().build();
        }
        if (file.getSize() > photoMaxBytes) {
            return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).build();
        }

        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            log.error("Couldn't read the uploaded message photo", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
        // Encrypted bytes can't be checked; plain ones must be a photo, so this isn't a file drop.
        if (!secured && !looksLikeImage(bytes)) {
            return ResponseEntity.status(HttpStatus.UNSUPPORTED_MEDIA_TYPE).build();
        }

        String fileName;
        try {
            fileName = photoStorage.save(bytes);
        } catch (IOException e) {
            log.error("Couldn't store the message photo", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }

        Message message = new Message(user, receiver, PHOTO_PLACEHOLDER, false, false, ZonedDateTime.now());
        message.setMediaType("photo");
        message.setMediaFile(fileName);
        message.setMediaSecured(secured);
        message.setViewOnce(viewOnce);
        try {
            message = messageRepository.save(message);
        } catch (RuntimeException e) {
            photoStorage.delete(fileName);
            throw e;
        }

        notificationService.notifyUser(user, receiver.getId(), user.getId(), NotificationTypeEnum.NEW_MESSAGE,
                user.getUsername(), "Sent you a photo");

        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(message));
    }

    /**
     * The bytes of a private photo, for the two people in the conversation only and never cached.
     * A view-once photo can only be opened by the receiver, once: the file is physically deleted
     * while it's being sent, and later requests get 410 Gone.
     */
    @GetMapping("/{messageId}/photo")
    @Transactional
    public ResponseEntity<byte[]> getPhoto(
            @PathVariable String messageId, @RequestHeader("Authorization") String authorizationHeader
    ) {
        User user = jwtTokenUtil.getUserFromToken(userRepository, authorizationHeader);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        UUID id;
        try {
            id = UUID.fromString(messageId);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().build();
        }
        Optional<Message> messageOpt = messageRepository.findByIdForUpdate(id);
        if (messageOpt.isEmpty() || !messageOpt.get().isPhoto()) {
            return ResponseEntity.notFound().build();
        }
        Message message = messageOpt.get();
        boolean isSender = message.getSender().getId().equals(user.getId());
        boolean isReceiver = message.getReceiver().getId().equals(user.getId());
        if (!isSender && !isReceiver) {
            return ResponseEntity.notFound().build();
        }
        if (isReceiver && Boolean.TRUE.equals(message.getDeletedByReceiver())) {
            return ResponseEntity.notFound().build();
        }
        boolean viewOnce = Boolean.TRUE.equals(message.getViewOnce());
        if (viewOnce && !isReceiver) {
            // Not even the sender sees a view-once photo again.
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        if (message.getMediaFile() == null) {
            return ResponseEntity.status(HttpStatus.GONE).build();
        }

        byte[] bytes;
        try {
            bytes = photoStorage.read(message.getMediaFile());
        } catch (IOException e) {
            log.error("Couldn't read message photo {}", message.getId(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
        if (bytes == null) {
            message.setMediaFile(null);
            messageRepository.save(message);
            return ResponseEntity.status(HttpStatus.GONE).build();
        }

        if (viewOnce) {
            photoStorage.delete(message.getMediaFile());
            message.setMediaFile(null);
            message.setViewedAt(ZonedDateTime.now());
            if (!Boolean.TRUE.equals(message.getRead())) {
                message.setRead(true);
                message.setReceivedAt(ZonedDateTime.now());
            }
            messageRepository.save(message);
        }

        return ResponseEntity.ok()
                .contentType(Boolean.TRUE.equals(message.getMediaSecured())
                        ? MediaType.APPLICATION_OCTET_STREAM : imageType(bytes))
                .cacheControl(CacheControl.noStore())
                .header("Pragma", "no-cache")
                .body(bytes);
    }

    /** People you have a conversation with (kept for older app versions). */
    @GetMapping
    public ResponseEntity<List<UserResponse>> getMessages(
            @RequestHeader("Authorization") String authorizationHeader
    ) {
        User user = jwtTokenUtil.getUserFromToken(userRepository, authorizationHeader);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        return ResponseEntity.ok(messageRepository.findDistinctByReceiver(user).stream()
                .map(UserResponse::summary).toList());
    }

    /** Inbox: one row per person, newest conversation first, with last message and unread count. */
    @GetMapping("/conversations")
    public ResponseEntity<List<ConversationResponse>> getConversations(
            @RequestHeader("Authorization") String authorizationHeader
    ) {
        User user = jwtTokenUtil.getUserFromToken(userRepository, authorizationHeader);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        // Messages come newest first, so the first one seen per person is the latest.
        Map<UUID, Message> latest = new LinkedHashMap<>();
        Map<UUID, Integer> unread = new LinkedHashMap<>();
        for (Message m : messageRepository.findAllInvolving(user)) {
            boolean incoming = m.getReceiver().getId().equals(user.getId());
            User other = incoming ? m.getSender() : m.getReceiver();
            latest.putIfAbsent(other.getId(), m);
            if (incoming && !Boolean.TRUE.equals(m.getRead())) {
                unread.merge(other.getId(), 1, Integer::sum);
            }
        }

        List<ConversationResponse> response = new ArrayList<>();
        latest.forEach((otherId, m) -> {
            User other = m.getSender().getId().equals(otherId) ? m.getSender() : m.getReceiver();
            response.add(new ConversationResponse(
                    UserResponse.summary(other), m.getContent(), m.getSender().getId().toString(),
                    TimeFormat.iso(m.getSentAt()), Boolean.TRUE.equals(m.getSecured()),
                    unread.getOrDefault(otherId, 0), m.isPhoto() ? "photo" : null));
        });
        return ResponseEntity.ok(response);
    }

    /** The full thread with one person. Reading it marks their messages to you as read. */
    @GetMapping("/with/{senderId}")
    @Transactional
    public ResponseEntity<List<MessageResponse>> getMessagesWithSender(
            @PathVariable String senderId, @RequestHeader("Authorization") String authorizationHeader
    ) {
        User user = jwtTokenUtil.getUserFromToken(userRepository, authorizationHeader);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        UUID otherId;
        try {
            otherId = UUID.fromString(senderId);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().build();
        }
        User other = userRepository.findById(otherId).orElse(new User(otherId));
        // "Seen" is only shared when both people have read receipts on (like WhatsApp).
        boolean shareReceipts = !Boolean.FALSE.equals(user.getReadReceipts())
                && !Boolean.FALSE.equals(other.getReadReceipts());
        List<MessageResponse> thread = messageRepository.findMessageThread(user, other)
                .stream().map(message -> {
                    MessageResponse response = toResponse(message);
                    if (!shareReceipts) {
                        response.setIsRead(null);
                    }
                    return response;
                }).toList();
        messageRepository.markThreadRead(other, user, ZonedDateTime.now());
        return ResponseEntity.ok(thread);
    }

    /**
     * Deletes one message. The sender's delete removes it for both people; the receiver's
     * delete only hides it from the receiver.
     */
    @DeleteMapping("/{messageId}")
    @Transactional
    public ResponseEntity<String> deleteMessage(
            @PathVariable String messageId, @RequestHeader("Authorization") String authorizationHeader
    ) {
        User user = jwtTokenUtil.getUserFromToken(userRepository, authorizationHeader);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        UUID id;
        try {
            id = UUID.fromString(messageId);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body("Invalid message id.");
        }
        deleteForUser(user, messageRepository.findAllByIdInvolving(user, List.of(id)));

        return ResponseEntity.ok("Message deleted.");
    }

    /** Deletes several messages at once, with the same rules as deleting one. */
    @PostMapping("/delete")
    @Transactional
    public ResponseEntity<String> deleteMessages(
            @RequestBody @Valid DeleteMessagesRequest request, @RequestHeader("Authorization") String authorizationHeader
    ) {
        User user = jwtTokenUtil.getUserFromToken(userRepository, authorizationHeader);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        List<UUID> ids;
        try {
            ids = request.getIds().stream().map(UUID::fromString).toList();
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body("Invalid message id.");
        }
        deleteForUser(user, messageRepository.findAllByIdInvolving(user, ids));

        return ResponseEntity.ok("Messages deleted.");
    }

    private void deleteForUser(User user, List<Message> messages) {
        for (Message m : messages) {
            if (m.getSender().getId().equals(user.getId())) {
                photoStorage.delete(m.getMediaFile());
                messageRepository.delete(m);
            } else {
                m.setDeletedByReceiver(true);
                // The sender can't see a view-once photo either, so nobody needs the file anymore.
                if (Boolean.TRUE.equals(m.getViewOnce()) && m.getMediaFile() != null) {
                    photoStorage.delete(m.getMediaFile());
                    m.setMediaFile(null);
                }
                messageRepository.save(m);
            }
        }
    }

    private static MessageResponse toResponse(Message message) {
        MessageResponse response = new MessageResponse(
                message.getId().toString(), message.getContent(), message.getSender().getId().toString(),
                TimeFormat.iso(message.getSentAt()), message.getRead(), message.getSecured());
        if (message.isPhoto()) {
            response.setType("photo");
            response.setMediaSecured(Boolean.TRUE.equals(message.getMediaSecured()));
            response.setViewOnce(Boolean.TRUE.equals(message.getViewOnce()));
            response.setViewed(message.getViewedAt() != null);
            response.setPhotoAvailable(message.getMediaFile() != null);
        }
        return response;
    }

    private static boolean looksLikeImage(byte[] b) {
        return imageType(b) != MediaType.APPLICATION_OCTET_STREAM;
    }

    /** JPEG, PNG or HEIC by their first bytes; anything else is octet-stream. */
    private static MediaType imageType(byte[] b) {
        if (b.length >= 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) {
            return MediaType.IMAGE_JPEG;
        }
        if (b.length >= 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') {
            return MediaType.IMAGE_PNG;
        }
        if (b.length >= 12 && b[4] == 'f' && b[5] == 't' && b[6] == 'y' && b[7] == 'p') {
            String brand = new String(b, 8, 4, java.nio.charset.StandardCharsets.US_ASCII);
            if (brand.startsWith("hei") || brand.startsWith("mif") || brand.equals("heix")) {
                return MediaType.parseMediaType("image/heic");
            }
        }
        return MediaType.APPLICATION_OCTET_STREAM;
    }
}
