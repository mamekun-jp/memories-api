package jp.mamekun.memories.api.controller;

import jp.mamekun.memories.api.config.SpaceSettings;
import jp.mamekun.memories.api.model.api.AppInfoResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public (no login) {@code /api/auth/app-info}: the app compares its version with
 * {@code minAppVersion} (APP_MIN_APP_VERSION) and asks people on older versions to update.
 */
@RestController
public class AppInfoController {
    private final SpaceSettings spaceSettings;

    public AppInfoController(SpaceSettings spaceSettings) {
        this.spaceSettings = spaceSettings;
    }

    @GetMapping("/api/auth/app-info")
    public ResponseEntity<AppInfoResponse> appInfo() {
        return ResponseEntity.ok(new AppInfoResponse(spaceSettings.getMinAppVersion(), spaceSettings.getAppStoreUrl()));
    }
}
