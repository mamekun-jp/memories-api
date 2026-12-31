package jp.mamekun.memories.api.model.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Data;

@Data
@AllArgsConstructor
public class MessageResponse {
    private String id;
    private String content;
    private String sender;
    private String timestamp;
    private Boolean isRead;
    private Boolean secured;

    // Private photos only (left out for text messages).
    /** "photo" for a private photo. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String type;
    /** The photo is end-to-end encrypted: decrypt what {@code GET /api/message/{id}/photo} returns. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Boolean mediaSecured;
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Boolean viewOnce;
    /** A view-once photo was opened (and its file deleted). */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Boolean viewed;
    /** The photo can still be downloaded. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Boolean photoAvailable;

    public MessageResponse(String id, String content, String sender, String timestamp, Boolean isRead, Boolean secured) {
        this(id, content, sender, timestamp, isRead, secured, null, null, null, null, null);
    }
}
