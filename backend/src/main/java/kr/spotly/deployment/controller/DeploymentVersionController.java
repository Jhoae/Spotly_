package kr.spotly.deployment.controller;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import kr.spotly.deployment.dto.DeploymentVersion;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class DeploymentVersionController {
    private final DeploymentVersion version;

    public DeploymentVersionController(@Value("classpath:spotly-build-id.txt") Resource buildId) throws IOException {
        String id = buildId.getContentAsString(StandardCharsets.UTF_8).strip();
        if (id.isEmpty()) {
            throw new IllegalStateException("빌드 식별자가 비어 있습니다.");
        }
        this.version = new DeploymentVersion(id);
    }

    @GetMapping("/api/version")
    public ResponseEntity<DeploymentVersion> version() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(version);
    }
}
