package kr.spotly.workflow.dto;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.util.regex.Pattern;

/** 같은 모의 저장소 안에서 검증할 PR, 커밋, 검증 묶음, 실행을 식별한다. */
@Embeddable
public record CiCandidate(
        @Column(name = "pr_number", nullable = false) int prNumber,
        @Column(nullable = false, length = 40) String sha,
        @Column(nullable = false, length = 100) String workflow,
        @Column(name = "run_id", nullable = false, length = 191) String runId,
        @Column(name = "run_attempt", nullable = false) int runAttempt) {
    private static final Pattern COMMIT = Pattern.compile("[0-9a-f]{40}");

    public CiCandidate {
        if (prNumber < 1 || runAttempt < 1 || sha == null || !COMMIT.matcher(sha).matches()) {
            throw new IllegalArgumentException("양수 PR 번호·실행 시도와 소문자 40자리 커밋 SHA가 필요합니다.");
        }
        requireIdentifier(workflow, 100);
        requireIdentifier(runId, 191);
    }

    static void requireIdentifier(String value, int limit) {
        if (value == null || value.isBlank() || value.length() > limit || !value.equals(value.strip())) {
            throw new IllegalArgumentException("식별자의 길이와 앞뒤 공백을 확인하세요.");
        }
    }
}
