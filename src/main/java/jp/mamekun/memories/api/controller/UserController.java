package jp.mamekun.memories.api.controller;

import jakarta.transaction.Transactional;
import jakarta.validation.Valid;
import jp.mamekun.memories.api.config.SpaceSettings;
import jp.mamekun.memories.api.model.Block;
import jp.mamekun.memories.api.model.Complaint;
import jp.mamekun.memories.api.model.Follow;
import jp.mamekun.memories.api.model.User;
import jp.mamekun.memories.api.model.api.ChangePasswordRequest;
import jp.mamekun.memories.api.model.api.ReportRequest;
import jp.mamekun.memories.api.model.api.TokenRegistrationRequest;
import jp.mamekun.memories.api.model.api.UserRequest;
import jp.mamekun.memories.api.model.api.UserResponse;
import jp.mamekun.memories.api.model.api.UserSettingsRequest;
import jp.mamekun.memories.api.model.api.UserSettingsResponse;
import jp.mamekun.memories.api.model.enums.NotificationTypeEnum;
import jp.mamekun.memories.api.repository.BlockRepository;
import jp.mamekun.memories.api.repository.ComplaintRepository;
import jp.mamekun.memories.api.repository.FollowRepository;
import jp.mamekun.memories.api.repository.PostRepository;
import jp.mamekun.memories.api.repository.UserRepository;
import jp.mamekun.memories.api.service.AccountService;
import jp.mamekun.memories.api.service.MediaOwnershipService;
import jp.mamekun.memories.api.service.NotificationService;
import jp.mamekun.memories.api.util.JwtTokenUtil;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@RestController
@RequestMapping("/api/users")
public class UserController {
    private final JwtTokenUtil jwtTokenUtil;
    private final UserRepository userRepository;
    private final FollowRepository followRepository;
    private final BlockRepository blockRepository;
    private final PostRepository postRepository;
    private final AccountService accountService;
    private final NotificationService notificationService;
    private final MediaOwnershipService mediaOwnershipService;
    private final SpaceSettings spaceSettings;
    private final ComplaintRepository complaintRepository;
    private final PasswordEncoder passwordEncoder;

    public UserController(
            JwtTokenUtil jwtTokenUtil, UserRepository userRepository, FollowRepository followRepository,
            BlockRepository blockRepository, PostRepository postRepository, AccountService accountService,
            NotificationService notificationService, MediaOwnershipService mediaOwnershipService,
            SpaceSettings spaceSettings, ComplaintRepository complaintRepository, PasswordEncoder passwordEncoder
    ) {
        this.jwtTokenUtil = jwtTokenUtil;
        this.userRepository = userRepository;
        this.followRepository = followRepository;
        this.blockRepository = blockRepository;
        this.postRepository = postRepository;
        this.accountService = accountService;
        this.notificationService = notificationService;
        this.mediaOwnershipService = mediaOwnershipService;
        this.spaceSettings = spaceSettings;
        this.complaintRepository = complaintRepository;
        this.passwordEncoder = passwordEncoder;
    }

    /** Personal settings plus what the app needs to know about the space (admin, name). */
    @GetMapping("/me/settings")
    public ResponseEntity<UserSettingsResponse> getSettings(
            @RequestHeader("Authorization") String authorizationHeader
    ) {
        User user = jwtTokenUtil.getUserFromToken(userRepository, authorizationHeader);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        return ResponseEntity.ok(settingsOf(user));
    }

    @PutMapping("/me/settings")
    @Transactional
    public ResponseEntity<UserSettingsResponse> updateSettings(
            @RequestBody UserSettingsRequest request, @RequestHeader("Authorization") String authorizationHeader
    ) {
        User user = jwtTokenUtil.getUserFromToken(userRepository, authorizationHeader);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        if (request.getReadReceipts() != null) {
            user.setReadReceipts(request.getReadReceipts());
            userRepository.save(user);
        }
        if (request.getMutedNotifications() != null) {
            notificationService.setMutedTypes(user.getId(), request.getMutedNotifications());
        }
        return ResponseEntity.ok(settingsOf(user));
    }

    private UserSettingsResponse settingsOf(User user) {
        return new UserSettingsResponse(!Boolean.FALSE.equals(user.getReadReceipts()), spaceSettings.isAdmin(user),
                spaceSettings.getSpaceName(), spaceSettings.isInviteOnly(),
                notificationService.getMutedTypes(user.getId()));
    }

    @GetMapping
    public ResponseEntity<List<UserResponse>> getUsers(@RequestHeader("Authorization") String authorizationHeader) {
        User currentUser = jwtTokenUtil.getUserFromToken(userRepository, authorizationHeader);
        if (currentUser == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        List<UserResponse> response = userRepository.findAllByIsDeletedOrderByUsername(false).stream().map(user ->
                new UserResponse(user.getId().toString(), user.getUsername(), user.getProfileImageUrl(),
                        user.getFullName(), user.getBio(), user.getEmail(),
                        followRepository.existsByFollowerIdAndFolloweeId(currentUser.getId(), user.getId()), 0, 0, 0)).toList();
        return ResponseEntity.ok().body(response);
    }

    @GetMapping("/me")
    public ResponseEntity<UserResponse> getActiveUser(@RequestHeader("Authorization") String authorizationHeader) {
        User user = jwtTokenUtil.getUserFromToken(userRepository, authorizationHeader);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        UserResponse response = new UserResponse(user.getId().toString(), user.getUsername(),
                user.getProfileImageUrl(), user.getFullName(), user.getBio(), user.getEmail(), false,
                followRepository.countByFolloweeId(user.getId()), followRepository.countByFollowerId(user.getId()),
                postRepository.countRegularPostsByOwner(user.getId()));
        return ResponseEntity.ok().body(response);
    }

    @PutMapping("/me")
    @Transactional
    public ResponseEntity<UserResponse> updateActiveUser(
            @RequestBody UserRequest userRequest, @RequestHeader("Authorization") String authorizationHeader
    ) {
        User user = jwtTokenUtil.getUserFromToken(userRepository, authorizationHeader);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        String newUsername = userRequest.getUsername();
        String newEmail = userRequest.getEmail();

        if (newUsername != null && !user.getUsername().equals(newUsername) &&
                userRepository.findByUsername(newUsername).isEmpty()) {
            user.setUsername(newUsername);
        }
        if (newEmail != null && !user.getEmail().equals(newEmail) &&
                userRepository.findByEmail(newEmail).isEmpty()) {
            user.setEmail(newEmail);
        }
        if (userRequest.getProfileImageUrl() != null
                && !userRequest.getProfileImageUrl().equals(user.getProfileImageUrl())) {
            // A profile photo must be the user's own upload.
            if (!mediaOwnershipService.mayUse(userRequest.getProfileImageUrl(), user)) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
            }
            user.setProfileImageUrl(userRequest.getProfileImageUrl());
        }
        if (userRequest.getBio() != null) {
            user.setBio(userRequest.getBio());
        }
        if (userRequest.getFullName() != null) {
            user.setFullName(userRequest.getFullName());
        }

        userRepository.save(user);

        UserResponse response = new UserResponse(user.getId().toString(), user.getUsername(),
                user.getProfileImageUrl(), user.getFullName(), user.getBio(), user.getEmail(), false,
                followRepository.countByFolloweeId(user.getId()), followRepository.countByFollowerId(user.getId()),
                postRepository.countRegularPostsByOwner(user.getId()));

        return ResponseEntity.ok().body(response);
    }

    @DeleteMapping("/me")
    @Transactional
    public ResponseEntity<String> deleteActiveUser(@RequestHeader("Authorization") String authorizationHeader) {
        User user = jwtTokenUtil.getUserFromToken(userRepository, authorizationHeader);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        accountService.deleteAccount(user);

        return ResponseEntity.ok("OK");
    }

    /**
     * Change the password while signed in. Failures: {@code 403} + {@code WRONG_PASSWORD} when the current password
     * doesn't match, {@code 400} + {@code SAME_PASSWORD} when the new one is the same; {@code 400} when the new one
     * breaks the rules (8–128 characters).
     */
    @PutMapping("/me/password")
    @Transactional
    public ResponseEntity<Map<String, String>> changePassword(
            @RequestBody @Valid ChangePasswordRequest request, @RequestHeader("Authorization") String authorizationHeader
    ) {
        User user = jwtTokenUtil.getUserFromToken(userRepository, authorizationHeader);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        if (!passwordEncoder.matches(request.getCurrentPassword(), user.getPassword())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", "WRONG_PASSWORD"));
        }
        if (request.getCurrentPassword().equals(request.getNewPassword())) {
            return ResponseEntity.badRequest().body(Map.of("error", "SAME_PASSWORD"));
        }
        user.setPassword(passwordEncoder.encode(request.getNewPassword()));
        userRepository.save(user);
        return ResponseEntity.ok(Map.of("status", "OK"));
    }

    @PostMapping("/me/update-token")
    @Transactional
    public ResponseEntity<String> updateToken(
            @RequestBody TokenRegistrationRequest request, @RequestHeader("Authorization") String authorizationHeader
    ) {
        User user = jwtTokenUtil.getUserFromToken(userRepository, authorizationHeader);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        if (request.getToken().isBlank()) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).build();
        }

        user.setDeviceToken(request.getToken());
        userRepository.save(user);

        return ResponseEntity.ok("OK");
    }

    @GetMapping("/{userId}")
    public ResponseEntity<UserResponse> getUser(
            @RequestHeader("Authorization") String authorizationHeader, @PathVariable("userId") String userId
    ) {
        User currentUser = jwtTokenUtil.getUserFromToken(userRepository, authorizationHeader);
        if (currentUser == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        Optional<User> userOpt = userRepository.findById(UUID.fromString(userId));

        if (userOpt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }

        User user = userOpt.get();

        UserResponse response = new UserResponse(user.getId().toString(), user.getUsername(),
                user.getProfileImageUrl(), user.getFullName(), user.getBio(), user.getEmail(),
                followRepository.existsByFollowerIdAndFolloweeId(currentUser.getId(), user.getId()),
                followRepository.countByFolloweeId(user.getId()), followRepository.countByFollowerId(user.getId()),
                postRepository.countRegularPostsByOwner(user.getId()));
        return ResponseEntity.ok().body(response);
    }

    @GetMapping("/followers/{userId}")
    public ResponseEntity<List<UserResponse>> getFollowers(@PathVariable String userId) {
        List<UserResponse> response = followRepository.findFollowersByFolloweeId(UUID.fromString(userId))
                .stream().map(UserResponse::summary).toList();

        return ResponseEntity.ok(response);
    }

    @GetMapping("/following/{userId}")
    public ResponseEntity<List<UserResponse>> getFollowing(@PathVariable String userId) {
        List<UserResponse> response = followRepository.findAllByFollowerId(UUID.fromString(userId))
                .stream().map(UserResponse::summary).toList();

        return ResponseEntity.ok(response);
    }

    @GetMapping("/follow/{userId}")
    @Transactional
    public ResponseEntity<String> followUser(
            @RequestHeader("Authorization") String authorizationHeader, @PathVariable String userId
    ) {
        User currentUser = jwtTokenUtil.getUserFromToken(userRepository, authorizationHeader);
        if (currentUser == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        Optional<User> userOpt = userRepository.findById(UUID.fromString(userId));

        if (userOpt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }

        UUID followId = null;

        User user = userOpt.get();
        UUID followerId = currentUser.getId();
        UUID followeeId = user.getId();
        if (!followRepository.existsByFollowerIdAndFolloweeId(followerId, followeeId)) {
            Follow follow = new Follow(followerId, followeeId, ZonedDateTime.now());
            followId = followRepository.save(follow).getId();
            notificationService.notifyUser(currentUser, followeeId, followerId, NotificationTypeEnum.NEW_FOLLOWER,
                    "New follower", currentUser.getUsername() + " started following you");
        } else {
            return ResponseEntity.ok("OK");
        }
        return followId == null ? ResponseEntity.notFound().build() : ResponseEntity.ok("OK");
    }

    @GetMapping("/unfollow/{userId}")
    @Transactional
    public ResponseEntity<String> unfollowUser(
            @RequestHeader("Authorization") String authorizationHeader, @PathVariable String userId
    ) {
        User currentUser = jwtTokenUtil.getUserFromToken(userRepository, authorizationHeader);
        if (currentUser == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        Optional<User> userOpt = userRepository.findById(UUID.fromString(userId));

        if (userOpt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }

        User user = userOpt.get();
        UUID followerId = currentUser.getId();
        UUID followeeId = user.getId();

        followRepository.deleteAllByFollowerIdAndFolloweeId(followerId, followeeId);

        return ResponseEntity.ok("OK");
    }

    @GetMapping("/block/{userId}")
    @Transactional
    public ResponseEntity<String> blockUser(
            @PathVariable String userId, @RequestHeader("Authorization") String authorizationHeader
    ) {
        User user = jwtTokenUtil.getUserFromToken(userRepository, authorizationHeader);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        UUID blockerId = user.getId();
        UUID blockedUserId = UUID.fromString(userId);
        if (!blockedUserId.equals(blockerId) && !blockRepository.existsByUserIdAndBlockedUserId(blockerId, blockedUserId)
        ) {
            blockRepository.save(new Block(blockerId, blockedUserId, ZonedDateTime.now()));
            return ResponseEntity.ok("OK");
        }

        return ResponseEntity.status(HttpStatus.BAD_REQUEST).build();
    }

    @GetMapping("/blocked")
    public ResponseEntity<List<UserResponse>> getBlockedUsers(@RequestHeader("Authorization") String authorizationHeader) {
        User user = jwtTokenUtil.getUserFromToken(userRepository, authorizationHeader);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        List<UUID> blockedIds = blockRepository.findAllByUserId(user.getId()).stream()
                .map(Block::getBlockedUserId).toList();
        return ResponseEntity.ok(userRepository.findAllById(blockedIds).stream().map(UserResponse::summary).toList());
    }

    @DeleteMapping("/block/{userId}")
    @Transactional
    public ResponseEntity<String> unblockUser(
            @PathVariable String userId, @RequestHeader("Authorization") String authorizationHeader
    ) {
        User user = jwtTokenUtil.getUserFromToken(userRepository, authorizationHeader);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        blockRepository.deleteAllByUserIdAndBlockedUserId(user.getId(), UUID.fromString(userId));
        return ResponseEntity.ok("OK");
    }

    /** Reports someone from their profile or a chat. Messages are end-to-end encrypted, so only the reason is stored. */
    @PostMapping("/report/{userId}")
    @Transactional
    public ResponseEntity<String> reportUser(
            @PathVariable String userId, @RequestBody(required = false) ReportRequest request,
            @RequestHeader("Authorization") String authorizationHeader
    ) {
        User user = jwtTokenUtil.getUserFromToken(userRepository, authorizationHeader);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        Optional<User> reported = userRepository.findById(UUID.fromString(userId));
        if (reported.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        if (reported.get().getId().equals(user.getId())) {
            return ResponseEntity.badRequest().build();
        }

        String reason = request == null ? null : truncate(request.getReason(), 40);
        String context = request == null ? null : truncate(request.getContext(), 20);
        complaintRepository.save(Complaint.aboutUser(user.getId(), reported.get().getId(), reason, context));
        return ResponseEntity.ok("OK");
    }

    private static String truncate(String value, int max) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.length() > max ? trimmed.substring(0, max) : trimmed;
    }
}
