package kr.spotly.workflow.service;

import com.fasterxml.jackson.databind.JsonNode;
import kr.spotly.workflow.dto.ApprovalSnapshot;

/** Jira가 오래된 순서로 반환한 전체 변경 이력에서 승인 대상 버전과 실제 전이자를 구한다. */
final class JiraApprovalHistory {
    private final String readyStatusId;
    private long lastId;
    private long revision = 1;
    private long inputVersion = 1;
    private String lastStatus;
    private Long approvedVersion;
    private String approver;

    JiraApprovalHistory(String readyStatusId) {
        this.readyStatusId = readyStatusId;
    }

    void add(JsonNode entry) {
        long id;
        try {
            id = Long.parseLong(requiredText(entry.path("id")));
        } catch (NumberFormatException invalidId) {
            throw incomplete();
        }
        if (id <= lastId || id == Long.MAX_VALUE) throw incomplete();
        lastId = id;
        // 1은 생성 당시의 버전이다. 무관한 변경으로 승인 작업이 새로 생기지 않게 한다.
        long version = id + 1;
        JsonNode items = entry.path("items");
        if (!items.isArray() || items.isEmpty()) throw incomplete();
        JsonNode transition = null;
        for (JsonNode item : items) {
            String field = requiredText(item.hasNonNull("fieldId") ? item.get("fieldId") : item.path("field"));
            if ("summary".equals(field) || "description".equals(field)) {
                inputVersion = version;
                revision = version;
                approvedVersion = null;
                approver = null;
            }
            if ("status".equals(field)) {
                if (transition != null) throw incomplete();
                transition = item;
            }
        }
        if (transition == null) return;
        String from = transition.path("from").textValue();
        if (lastStatus != null && !lastStatus.equals(from)) throw incomplete();
        lastStatus = requiredText(transition.path("to"));
        if (lastStatus.equals(from)) return;
        revision = version;
        approvedVersion = null;
        approver = null;
        // 처음 생성될 때부터 Ready였던 이슈에는 사람이 상태를 전환했다는 근거가 없다.
        if (readyStatusId.equals(lastStatus) && from != null && !from.isBlank()) {
            approver = entry.path("author").path("accountId").textValue();
            if (approver != null && !approver.isBlank()) approvedVersion = inputVersion;
        }
    }

    ApprovalSnapshot snapshot(String issueKey, String currentStatus, boolean hasWrittenScope) {
        if (lastStatus != null && !lastStatus.equals(currentStatus)) throw incomplete();
        return new ApprovalSnapshot(issueKey, revision, inputVersion, readyStatusId.equals(currentStatus),
                hasWrittenScope ? approvedVersion : null, hasWrittenScope ? approver : null);
    }

    static String requiredText(JsonNode value) {
        if (!value.isTextual() || value.textValue().isBlank()) throw incomplete();
        return value.textValue();
    }

    static IllegalStateException incomplete() {
        return new IllegalStateException("Jira 이슈와 변경 이력을 일관되게 확인할 수 없습니다.");
    }
}
