package jp.mamekun.memories.api.repository;

import jp.mamekun.memories.api.model.User;
import jp.mamekun.memories.api.model.UserKeyHistory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserKeyHistoryRepository extends JpaRepository<UserKeyHistory, UUID> {
    Optional<UserKeyHistory> findByUserAndContent(User user, String content);

    List<UserKeyHistory> findTop20ByUser_IdOrderByLastUsedAtDesc(UUID userId);

    void deleteAllByUser(User user);
}
