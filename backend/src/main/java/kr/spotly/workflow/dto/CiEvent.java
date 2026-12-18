package kr.spotly.workflow.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.databind.JsonNode;

public record CiEvent(String deliveryId, int prNumber, String sha, String workflow,
                      String runId, int runAttempt, Kind kind) {
    public CiEvent {
        CiCandidate.requireIdentifier(deliveryId, 191);
        if (kind == null) {
            throw new IllegalArgumentException("CI 이벤트 종류가 필요합니다.");
        }
    }

    public CiCandidate candidate() {
        return new CiCandidate(prNumber, sha, workflow, runId, runAttempt);
    }

    public enum Kind {
        WAITING, STARTED, PASSED, FAILED, CANCELLED, INFRA_FAILED, DEPLOY_SMOKE_PASSED, DEPLOY_SMOKE_FAILED;

        @JsonCreator
        public static Kind fromJson(JsonNode value) {
            if (!value.isTextual()) {
                throw new IllegalArgumentException("CI 이벤트 종류는 문자열이어야 합니다.");
            }
            return valueOf(value.textValue());
        }
    }
}
