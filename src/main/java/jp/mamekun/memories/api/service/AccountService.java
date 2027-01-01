package jp.mamekun.memories.api.service;

import jakarta.transaction.Transactional;
import jp.mamekun.memories.api.model.Post;
import jp.mamekun.memories.api.model.User;
import jp.mamekun.memories.api.repository.BlockRepository;
import jp.mamekun.memories.api.repository.CommentLikeRepository;
import jp.mamekun.memories.api.repository.CommentRepository;
import jp.mamekun.memories.api.repository.ComplaintRepository;
import jp.mamekun.memories.api.repository.FollowRepository;
import jp.mamekun.memories.api.repository.LikeRepository;
import jp.mamekun.memories.api.repository.MessageRepository;
import jp.mamekun.memories.api.repository.MutedNotificationRepository;
import jp.mamekun.memories.api.repository.NotificationRepository;
import jp.mamekun.memories.api.repository.PasswordResetTokenRepository;
import jp.mamekun.memories.api.repository.PostMediaRepository;
import jp.mamekun.memories.api.repository.PostRepository;
import jp.mamekun.memories.api.repository.SavedPostRepository;
import jp.mamekun.memories.api.repository.StoryViewRepository;
import jp.mamekun.memories.api.repository.UserKeyHistoryRepository;
import jp.mamekun.memories.api.repository.UserKeyRepository;
import jp.mamekun.memories.api.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/** Deletes posts and accounts together with everything that references them. */
@Service
@RequiredArgsConstructor
public class AccountService {
    private final UserRepository userRepository;
    private final PostRepository postRepository;
    private final PostMediaRepository postMediaRepository;
    private final LikeRepository likeRepository;
    private final CommentRepository commentRepository;
    private final CommentLikeRepository commentLikeRepository;
    private final SavedPostRepository savedPostRepository;
    private final StoryViewRepository storyViewRepository;
    private final FollowRepository followRepository;
    private final BlockRepository blockRepository;
    private final MessageRepository messageRepository;
    private final NotificationRepository notificationRepository;
    private final MutedNotificationRepository mutedNotificationRepository;
    private final ComplaintRepository complaintRepository;
    private final UserKeyRepository userKeyRepository;
    private final UserKeyHistoryRepository userKeyHistoryRepository;
    private final PasswordResetTokenRepository passwordResetTokenRepository;
    private final MediaStorageService mediaStorageService;
    private final MessagePhotoStorage messagePhotoStorage;
    private final MediaOwnershipService mediaOwnershipService;
    private final GroupChatService groupChatService;
    private final NotificationService notificationService;

    @Transactional
    public void deletePost(Post post) {
        // Only remove a file when it is the owner's own upload and no other post or profile uses it.
        List<String> media = new ArrayList<>();
        media.add(post.getImageUrl());
        postMediaRepository.findAllByPostIdOrderByPosition(post.getId()).forEach(m -> media.add(m.getUrl()));
        List<String> filesToDelete = media.stream()
                .filter(url -> mediaOwnershipService.mayDeletePostFile(url, post.getOwner().getId(), post.getId()))
                .toList();
        postMediaRepository.deleteAllByPostId(post.getId());
        likeRepository.deleteAllByPostId(post.getId());
        commentLikeRepository.deleteAllByPostId(post.getId());
        commentRepository.deleteAllByPostId(post.getId());
        savedPostRepository.deleteAllByPostId(post.getId());
        storyViewRepository.deleteAllByPostId(post.getId());
        notificationService.retractPushes(post.getId());
        notificationRepository.deleteAllByTargetId(post.getId());
        postRepository.delete(post);
        filesToDelete.forEach(url -> {
            mediaStorageService.deleteMedia(url);
            mediaOwnershipService.forget(url);
        });
    }

    @Transactional
    public void deleteAccount(User user) {
        List<Post> posts = postRepository.findAllByOwner(user);
        posts.forEach(this::deletePost);

        likeRepository.deleteAllByUser(user);
        commentLikeRepository.deleteAllByUser(user);
        commentLikeRepository.deleteAllOnCommentsBy(user);
        commentRepository.deleteAllByOwner(user);
        savedPostRepository.deleteAllByUserId(user.getId());
        storyViewRepository.deleteAllByViewer(user);
        followRepository.deleteAllByFollowerId(user.getId());
        followRepository.deleteAllByFolloweeId(user.getId());
        blockRepository.deleteAllByUserId(user.getId());
        blockRepository.deleteAllByBlockedUserId(user.getId());
        groupChatService.deleteAllFor(user);
        // Private photos sent or received by this account go with it, from disk too.
        messageRepository.findAllWithPhotoInvolving(user)
                .forEach(m -> messagePhotoStorage.delete(m.getMediaFile()));
        messageRepository.deleteAllBySender(user);
        messageRepository.deleteAllByReceiver(user);
        notificationRepository.deleteAllInvolving(user, user.getId());
        mutedNotificationRepository.deleteAllByUserId(user.getId());
        complaintRepository.deleteAllByUserId(user.getId());
        complaintRepository.deleteAllByReportedUserId(user.getId());
        userKeyRepository.deleteAllByUser(user);
        userKeyHistoryRepository.deleteAllByUser(user);
        passwordResetTokenRepository.deleteByUserId(user.getId());

        String profileImageUrl = user.getProfileImageUrl();
        if (profileImageUrl != null && mediaOwnershipService.mayDeleteProfileFile(profileImageUrl, user.getId())) {
            mediaStorageService.deleteMedia(profileImageUrl);
            mediaOwnershipService.forget(profileImageUrl);
        }
        userRepository.delete(user);
    }
}
