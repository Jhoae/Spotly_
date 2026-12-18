package kr.spotly.workflow.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;

public final class LiveCi {
    public static final int MAX_ROUNDS = 4;

    private LiveCi() {}

    public enum State {
        WAITING, RUNNING, PASSED, FAILED, INFRA_FAILED;

        @JsonCreator
        public static State fromJson(JsonNode value) {
            if (!value.isTextual()) throw new IllegalArgumentException("검사 상태는 문자열이어야 합니다.");
            return valueOf(value.textValue());
        }
    }

    /** 게시자가 GitHub의 현재 PR과 지정 워크플로·필수 검사에서 확인한 한 회차의 관찰. */
    public record Observation(int prNumber, int round, String baseSha, String headSha, String previousHeadSha,
                              Long runId, Integer runAttempt, Long checkRunId, String checkoutSha, State state) {
        public Observation {
            if (prNumber < 1 || round < 1 || round > MAX_ROUNDS || state == null || !sha(baseSha) || !sha(headSha)
                    || baseSha.equals(headSha)) throw invalid();
            if (round == 1 && previousHeadSha != null) throw invalid();
            if (round > 1 && (!sha(previousHeadSha) || headSha.equals(previousHeadSha))) throw invalid();
            if (checkRunId != null && checkRunId < 1 || checkoutSha != null && !headSha.equals(checkoutSha)) throw invalid();
            if (state == State.WAITING) {
                if (runId != null || runAttempt != null || checkRunId != null || checkoutSha != null) throw invalid();
            } else {
                if (runId == null || runId < 1 || runAttempt == null || runAttempt != 1) throw invalid();
                if ((state == State.PASSED || state == State.FAILED) && (checkRunId == null || checkoutSha == null)) {
                    throw invalid();
                }
            }
        }

        private static boolean sha(String text) {
            return text != null && text.matches("[0-9a-f]{40}");
        }

        private static IllegalArgumentException invalid() {
            return new IllegalArgumentException("PR·회차·현재 head와 일치하는 GitHub 검사 근거가 필요합니다.");
        }

        public String workflowState() {
            return switch (state) {
                case WAITING -> "WAITING_CI";
                case RUNNING -> "RUNNING_CI";
                case PASSED -> "HUMAN_REVIEW";
                case FAILED -> round < MAX_ROUNDS ? "FIX_REQUIRED" : "NEEDS_HUMAN";
                case INFRA_FAILED -> "NEEDS_HUMAN";
            };
        }
    }

    public record Evidence(long jobId, String issueKey, long approvalRevision, long inputVersion,
                           String baseSha, String candidateSha, String diffSha256,
                           String state, List<Observation> rounds) {}
}
