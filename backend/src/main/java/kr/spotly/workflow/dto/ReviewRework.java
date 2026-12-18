package kr.spotly.workflow.dto;

public final class ReviewRework {
    private ReviewRework() {}

    public enum Action { RECEIVE, PREPARE, PUBLISH, HANDOFF }

    public record Event(Long reviewId, Long ciRunId, int prNumber, String reviewedSha, String feedbackSha256,
                        Action action, String candidateSha, String nextBaseSha) {
        public Event {
            if (nextBaseSha != null && (ciRunId == null || !nextBaseSha.matches("[a-f0-9]{40}")))
                throw new IllegalArgumentException("검사 실패 재개에 사용할 기준 커밋이 필요합니다.");
            if ((reviewId == null) == (ciRunId == null) || reviewId != null && reviewId <= 0
                    || ciRunId != null && ciRunId <= 0 || prNumber <= 0 || action == null || reviewedSha == null
                    || !reviewedSha.matches("[a-f0-9]{40}") || feedbackSha256 == null
                    || !feedbackSha256.matches("[a-f0-9]{64}")) throw new IllegalArgumentException("리뷰 식별자와 근거가 필요합니다.");
            boolean candidateRequired = action == Action.PREPARE || action == Action.PUBLISH;
            if (candidateRequired != (candidateSha != null) || candidateSha != null
                    && (!candidateSha.matches("[a-f0-9]{40}") || candidateSha.equals(reviewedSha))) {
                throw new IllegalArgumentException("수정 커밋을 확인하세요.");
            }
        }
    }

    public record Receipt(Long reviewId, Long ciRunId, long jobId, int prNumber, String reviewedSha, String feedbackSha256,
                          String candidateSha, String state, String nextBaseSha) {}
    public record Work(Receipt receipt, String summary, String description) {}
}
