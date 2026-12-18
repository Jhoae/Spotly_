package kr.spotly.workflow.dto;

import java.util.regex.Pattern;

/** 실제 작업자가 확보한 시도와 제출하는 근거. 완료 요청의 세 식별값은 Git SHA와 diff의 SHA-256이다. */
public final class LiveWorker {
    private static final Pattern REGRESSION = Pattern.compile(
            "exit=([01]) oracle-sha256=([0-9a-f]{64}) log-sha256=([0-9a-f]{64})");

    private LiveWorker() {}

    public record Claim(String workerId, String issueKey, long approvalRevision, long inputVersion, String baseSha) {
        public Claim {
            requireText(workerId, 191);
            requireText(issueKey, 100);
            if (approvalRevision <= 0 || inputVersion <= 0) throw new IllegalArgumentException("승인 버전이 필요합니다.");
            requireHash(baseSha, 40);
        }
    }

    public record Lease(long jobId, String workerId, long attempt, String issueKey, long approvalRevision,
                        long inputVersion, String baseSha, String summary, String description) {}

    public record Attempt(String workerId, long attempt) {
        public Attempt {
            requireText(workerId, 191);
            if (attempt <= 0) throw new IllegalArgumentException("양수 시도 번호가 필요합니다.");
        }
    }

    public record Resume(String issueKey, long approvalRevision, long inputVersion, String baseSha, long attempt,
                         String workerId) {
        public Resume(String issueKey, long approvalRevision, long inputVersion, String baseSha, long attempt) {
            this(issueKey, approvalRevision, inputVersion, baseSha, attempt, null);
        }

        public Resume {
            requireText(issueKey, 100);
            requireHash(baseSha, 40);
            if (workerId != null && !workerId.matches("[a-zA-Z0-9_.-]{1,80}")) {
                throw new IllegalArgumentException("재개할 작업자 식별자를 확인하세요.");
            }
            if (approvalRevision <= 0 || inputVersion <= 0 || attempt <= 0) {
                throw new IllegalArgumentException("승인 버전과 직전 시도 번호가 필요합니다.");
            }
        }
    }

    public record Completion(String workerId, long attempt, String baseSha, String candidateSha, String diffSha256,
                             String regressionBefore, String regressionAfter) {
        public Completion {
            new Attempt(workerId, attempt);
            requireHash(baseSha, 40);
            requireHash(candidateSha, 40);
            requireHash(diffSha256, 64);
            if (baseSha.equals(candidateSha)) throw new IllegalArgumentException("수정된 후보 커밋이 필요합니다.");
            if (!oracleDigest(regressionBefore, "1").equals(oracleDigest(regressionAfter, "0"))) {
                throw new IllegalArgumentException("수정 전후에 동일한 검사를 실행해야 합니다.");
            }
        }
    }

    public enum HoldReason { AUTH_REQUIRED, SUBSCRIPTION_BLOCKED, SCOPE_REQUIRED, VERIFICATION_REQUIRED, EDITOR_INTERRUPTED }

    public record Hold(String workerId, long attempt, HoldReason reason) {
        public Hold {
            new Attempt(workerId, attempt);
            if (reason == null) throw new IllegalArgumentException("인계 사유가 필요합니다.");
        }
    }

    private static String oracleDigest(String record, String expectedExit) {
        var fields = REGRESSION.matcher(record == null ? "" : record);
        if (!fields.matches() || !fields.group(1).equals(expectedExit)) {
            throw new IllegalArgumentException("회귀 검사 종료 코드와 검사·출력의 SHA-256이 필요합니다.");
        }
        return fields.group(2);
    }

    private static void requireText(String text, int limit) {
        if (text == null || text.isBlank() || text.length() > limit) {
            throw new IllegalArgumentException("필수 문자열의 길이를 확인하세요.");
        }
    }

    private static void requireHash(String value, int length) {
        if (value == null || value.length() != length || !value.matches("[a-f0-9]+")) {
            throw new IllegalArgumentException("전체 소문자 16진수 식별값이 필요합니다.");
        }
    }
}
