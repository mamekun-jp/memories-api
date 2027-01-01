package jp.mamekun.memories.api.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.ZonedDateTime;
import java.util.UUID;

/**
 * Every public key a user has uploaded. Messages stay encrypted with the key that was current when they
 * were sent, so the other person needs older keys to read them after the sender's key changes (a new phone,
 * or one account on two phones).
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "user_key_history")
public class UserKeyHistory {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private User user;

    @Column(length = 512)
    private String content;

    /** When this key was last uploaded. */
    private ZonedDateTime lastUsedAt;

    public UserKeyHistory(User user, String content, ZonedDateTime lastUsedAt) {
        this.user = user;
        this.content = content;
        this.lastUsedAt = lastUsedAt;
    }
}
