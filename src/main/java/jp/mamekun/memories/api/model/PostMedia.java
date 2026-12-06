package jp.mamekun.memories.api.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;

/**
 * An extra photo of a multi-photo post. The first photo stays in {@code Post.imageUrl}
 * (so older app versions still show it); these are the 2nd..nth, ordered by {@code position}.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "post_media")
public class PostMedia {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private UUID postId;

    @Column(nullable = false)
    private String url;

    /** 1-based: position 1 is the post's second photo. */
    private Integer position;

    public PostMedia(UUID postId, String url, Integer position) {
        this.postId = postId;
        this.url = url;
        this.position = position;
    }
}
