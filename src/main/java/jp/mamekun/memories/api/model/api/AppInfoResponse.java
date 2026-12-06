package jp.mamekun.memories.api.model.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Data;

/** What the app checks on launch (no login needed): the oldest app version this server supports. */
@Data
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class AppInfoResponse {
    /** e.g. "3.18"; null when every version is supported. */
    private String minAppVersion;
    private String appStoreUrl;
}
