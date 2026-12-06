package jp.mamekun.memories.api.model.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.List;

@Data
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class PostRequest {
    @NotBlank
    private String caption;
    /** Single photo/video. Ignored when {@code imageUrls} is given. */
    private String imageUrl;
    private String postType;
    /** Multi-photo post: up to {@code app.max-post-photos} image urls, in swipe order. */
    private List<String> imageUrls;
}
