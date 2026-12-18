package kr.spotly.workflow.dto;

/** 신뢰하는 승인 원본의 현재 상태. 승인·철회·범위 변경마다 revision이 증가한다. */
public record ApprovalSnapshot(String issueKey, long revision, long inputVersion,
                               boolean aiReady, Long approvedVersion, String approverId) {
    public ApprovalSnapshot {
        if (issueKey == null || issueKey.isBlank() || revision < 1 || inputVersion < 1) {
            throw new IllegalArgumentException("승인 원본의 이슈 키와 버전이 필요합니다.");
        }
    }

    public boolean permits(String authorizedApprover) {
        return aiReady && approvedVersion != null && approvedVersion == inputVersion
                && !authorizedApprover.isBlank() && authorizedApprover.equals(approverId);
    }
}
