package jp.mamekun.memories.api.model.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class PostResponse {
    private String id;
    private String ownerUid;
    private String caption;
    private Integer likes;
    private Integer comments;
    private String imageUrl;
    private String postType;
    private String timestamp;
    private String profileImageUrl;
    private String username;
    private Boolean isLiked;
    private Boolean isSaved;
    private Boolean isHighlighted;
    /** Every photo in swipe order; the first equals {@code imageUrl}. Single-photo posts have one entry. */
    private List<String> imageUrls;

    /** {@code extraImageUrls}: the post's photos after the first (empty for single-photo posts). */
    public static PostResponse from(PostDetailsProjection p, List<String> extraImageUrls) {
        return new PostResponse(
                p.getPostId(), p.getOwnerId(), p.getCaption(), p.getLikeCount(), p.getCommentCount(),
                p.getImageUrl(), p.getPostType(), p.getTimestamp(), p.getProfileImageUrl(), p.getUsername(),
                Boolean.TRUE.equals(p.getLiked()), Boolean.TRUE.equals(p.getSaved()),
                Boolean.TRUE.equals(p.getHighlighted()), allImageUrls(p.getImageUrl(), extraImageUrls)
        );
    }

    public static List<String> allImageUrls(String imageUrl, List<String> extraImageUrls) {
        List<String> urls = new ArrayList<>();
        if (imageUrl != null) {
            urls.add(imageUrl);
        }
        urls.addAll(extraImageUrls);
        return urls;
    }
}
