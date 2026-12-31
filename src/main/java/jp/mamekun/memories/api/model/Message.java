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
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.ZonedDateTime;
import java.util.UUID;

@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "user_message")
public class Message {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @EqualsAndHashCode.Include
    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "sender_id")
    private User sender;

    @EqualsAndHashCode.Include
    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "receiver_uid")
    private User receiver;

    // Encrypted (secured) messages are base64 ciphertext, which is longer than the plaintext.
    @Column(length = 8192)
    private String content;

    private Boolean read;
    private Boolean secured;
    /** The receiver deleted this message. It stays visible to the sender. */
    private Boolean deletedByReceiver;
    private ZonedDateTime sentAt;
    private ZonedDateTime receivedAt;

    /** "photo" for a private photo, null for a text message. */
    private String mediaType;
    /** The photo's file in the message photo folder (never sent to clients). Null once it's deleted. */
    @Column(length = 64)
    private String mediaFile;
    /** The photo bytes are end-to-end encrypted: the server stores them without looking inside. */
    private Boolean mediaSecured;
    /** View-once photo: the file is deleted as soon as the receiver opens it. */
    private Boolean viewOnce;
    /** When the receiver opened a view-once photo. */
    private ZonedDateTime viewedAt;

    public boolean isPhoto() {
        return "photo".equals(mediaType);
    }

    public Message(User sender, User receiver, String content, Boolean read, Boolean secured, ZonedDateTime sentAt) {
        this.sender = sender;
        this.receiver = receiver;
        this.content = content;
        this.read = read;
        this.secured = secured;
        this.sentAt = sentAt;
    }
}
