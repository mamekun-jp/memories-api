package jp.mamekun.memories.api.repository;

import jp.mamekun.memories.api.model.MutedNotification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

public interface MutedNotificationRepository extends JpaRepository<MutedNotification, UUID> {
    List<MutedNotification> findAllByUserId(UUID userId);

    boolean existsByUserIdAndType(UUID userId, String type);

    @Query("SELECT m.userId FROM MutedNotification m WHERE m.type = :type")
    List<UUID> findUserIdsByType(String type);

    void deleteAllByUserId(UUID userId);
}
