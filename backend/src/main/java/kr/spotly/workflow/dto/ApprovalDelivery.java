package kr.spotly.workflow.dto;

public record ApprovalDelivery(String deliveryId, String issueKey, long inputVersion) {
    public ApprovalDelivery {
        if (deliveryId == null || deliveryId.isBlank() || issueKey == null || issueKey.isBlank()
                || inputVersion < 1) {
            throw new IllegalArgumentException("전달 ID, 이슈 키와 입력 버전이 필요합니다.");
        }
    }
}
