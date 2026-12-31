package jp.mamekun.memories.api.job;

import jakarta.transaction.Transactional;
import jp.mamekun.memories.api.model.Message;
import jp.mamekun.memories.api.repository.MessageRepository;
import jp.mamekun.memories.api.service.MessagePhotoStorage;
import lombok.extern.log4j.Log4j2;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.ZonedDateTime;
import java.util.List;

/** Deletes view-once photos nobody opened within APP_VIEW_ONCE_EXPIRY_DAYS, from disk too. */
@Component
@Log4j2
public class MessagePhotoCleanupJob {

    private final MessageRepository messageRepository;
    private final MessagePhotoStorage photoStorage;

    @Value("${app.view-once-expiry-days:14}")
    private int expiryDays;

    public MessagePhotoCleanupJob(MessageRepository messageRepository, MessagePhotoStorage photoStorage) {
        this.messageRepository = messageRepository;
        this.photoStorage = photoStorage;
    }

    @Scheduled(cron = "${app.message-photo-cleanup-cron:0 30 3 * * *}")
    @Transactional
    public void deleteExpiredViewOncePhotos() {
        if (expiryDays <= 0) {
            return;
        }
        List<Message> expired = messageRepository.findUnopenedViewOnceSentBefore(ZonedDateTime.now().minusDays(expiryDays));
        for (Message m : expired) {
            photoStorage.delete(m.getMediaFile());
            m.setMediaFile(null);
        }
        messageRepository.saveAll(expired);
        if (!expired.isEmpty()) {
            log.info("Deleted {} unopened view-once photos", expired.size());
        }
    }
}
