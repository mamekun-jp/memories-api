package jp.mamekun.memories.api.repository;

import jp.mamekun.memories.api.model.PostMedia;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface PostMediaRepository extends JpaRepository<PostMedia, UUID> {
    List<PostMedia> findAllByPostIdInOrderByPosition(Collection<UUID> postIds);

    List<PostMedia> findAllByPostIdOrderByPosition(UUID postId);

    boolean existsByUrl(String url);

    /** Whether any post other than {@code postId} has this file as an extra photo. */
    boolean existsByUrlAndPostIdNot(String url, UUID postId);

    /** Whether someone other than {@code ownerId} has a post with this file as an extra photo. */
    @Query("SELECT COUNT(m) > 0 FROM PostMedia m, Post p WHERE p.id = m.postId AND m.url = :url AND p.owner.id <> :ownerId")
    boolean existsByUrlAndOwnerIdNot(String url, UUID ownerId);

    void deleteAllByPostId(UUID postId);
}
