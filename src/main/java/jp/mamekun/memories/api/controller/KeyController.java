package jp.mamekun.memories.api.controller;

import jakarta.validation.Valid;
import jp.mamekun.memories.api.model.User;
import jp.mamekun.memories.api.model.UserKey;
import jp.mamekun.memories.api.model.UserKeyHistory;
import jp.mamekun.memories.api.model.api.E2eStatusResponse;
import jp.mamekun.memories.api.model.api.PublicKeyRequest;
import jp.mamekun.memories.api.repository.UserKeyHistoryRepository;
import jp.mamekun.memories.api.repository.UserKeyRepository;
import jp.mamekun.memories.api.repository.UserRepository;
import jp.mamekun.memories.api.util.JwtTokenUtil;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.transaction.Transactional;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@RestController
@RequestMapping("/api/key")
public class KeyController {
    private final JwtTokenUtil jwtTokenUtil;
    private final UserRepository userRepository;
    private final UserKeyRepository userKeyRepository;
    private final UserKeyHistoryRepository userKeyHistoryRepository;

    @Value("${app.e2e-enabled:true}")
    private boolean e2eEnabled;

    public KeyController(
            JwtTokenUtil jwtTokenUtil, UserRepository userRepository, UserKeyRepository userKeyRepository,
            UserKeyHistoryRepository userKeyHistoryRepository
    ) {
        this.jwtTokenUtil = jwtTokenUtil;
        this.userRepository = userRepository;
        this.userKeyRepository = userKeyRepository;
        this.userKeyHistoryRepository = userKeyHistoryRepository;
    }

    /** Lets clients check whether the server currently supports E2E messages (APP_E2E_ENABLED). */
    @GetMapping("/status")
    public ResponseEntity<E2eStatusResponse> getE2eStatus(
            @RequestHeader("Authorization") String authorizationHeader
    ) {
        User user = jwtTokenUtil.getUserFromToken(userRepository, authorizationHeader);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        return ResponseEntity.ok(new E2eStatusResponse(e2eEnabled));
    }

    @PostMapping
    @Transactional
    public ResponseEntity<Void> uploadPublicKey(
            @RequestHeader("Authorization") String authorizationHeader,
            @RequestBody @Valid PublicKeyRequest request
    ) {
        User user = jwtTokenUtil.getUserFromToken(userRepository, authorizationHeader);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        if (!e2eEnabled) {
            // Clients treat 410 as "encryption disabled on this server" and fall back to plaintext.
            return ResponseEntity.status(HttpStatus.GONE).build();
        }

        // Upsert: a re-upload replaces the stored key (key rotation) instead of being rejected.
        Optional<UserKey> userKeyOpt = userKeyRepository.findByUser(user);
        ZonedDateTime now = ZonedDateTime.now();
        if (userKeyOpt.isPresent()) {
            UserKey userKey = userKeyOpt.get();
            // Keys from before the history existed go into it when they're replaced.
            remember(user, userKey.getContent(), userKey.getUpdatedAt() != null ? userKey.getUpdatedAt() : userKey.getCreatedAt());
            userKey.setContent(request.getPublicKey());
            userKey.setUpdatedAt(now);
            userKeyRepository.save(userKey);
        } else {
            userKeyRepository.save(new UserKey(user, request.getPublicKey(), now));
        }
        remember(user, request.getPublicKey(), now);

        return ResponseEntity.ok().build();
    }

    /**
     * The user's current public key first, then older ones (newest first, at most 20), for decrypting
     * messages sent before their key changed.
     */
    @GetMapping("/user/{userId}/history")
    public ResponseEntity<List<String>> getPublicKeyHistory(
            @PathVariable String userId, @RequestHeader("Authorization") String authorizationHeader
    ) {
        User user = jwtTokenUtil.getUserFromToken(userRepository, authorizationHeader);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        UUID id;
        try {
            id = UUID.fromString(userId);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().build();
        }
        List<String> keys = new ArrayList<>();
        userKeyRepository.findByUser_Id(id).ifPresent(key -> keys.add(key.getContent()));
        for (UserKeyHistory old : userKeyHistoryRepository.findTop20ByUser_IdOrderByLastUsedAtDesc(id)) {
            if (!keys.contains(old.getContent())) {
                keys.add(old.getContent());
            }
        }
        return ResponseEntity.ok(keys);
    }

    private void remember(User user, String content, ZonedDateTime usedAt) {
        if (content == null || content.isBlank()) {
            return;
        }
        ZonedDateTime at = usedAt != null ? usedAt : ZonedDateTime.now();
        UserKeyHistory entry = userKeyHistoryRepository.findByUserAndContent(user, content)
                .orElseGet(() -> new UserKeyHistory(user, content, at));
        if (entry.getLastUsedAt() == null || at.isAfter(entry.getLastUsedAt())) {
            entry.setLastUsedAt(at);
        }
        userKeyHistoryRepository.save(entry);
    }

    @GetMapping("/user/{userId}")
    public ResponseEntity<String> getPublicKey(@PathVariable String userId) {
        Optional<UserKey> userKeyOpt = userKeyRepository.findByUser_Id(UUID.fromString(userId));
        return userKeyOpt.map(userKey -> ResponseEntity.ok(userKey.getContent())).orElseGet(() ->
                ResponseEntity.status(HttpStatus.NOT_FOUND).build());
    }
}

