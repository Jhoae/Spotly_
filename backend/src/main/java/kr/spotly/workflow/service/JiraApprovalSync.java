package kr.spotly.workflow.service;

import kr.spotly.workflow.dto.ApprovalSnapshot;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class JiraApprovalSync {
    private final JiraApprovalSource jira;
    private final ApprovalService approvals;
    private final String approverId;

    public JiraApprovalSync(JiraApprovalSource jira, ApprovalService approvals,
                            @Value("${spotly.workflow.approver-id:}") String approverId) {
        this.jira = jira;
        this.approvals = approvals;
        this.approverId = approverId;
    }

    public ApprovalService.Result reconcile(String issueKey) {
        if (approverId.isBlank()) {
            throw new IllegalStateException("Jira 승인자의 계정 ID를 설정해야 합니다.");
        }
        // Jira 조회를 끝낸 뒤에만 MySQL 트랜잭션을 시작한다.
        return reconcile(jira.current(issueKey));
    }

    public ApprovalService.Result reconcile(ApprovalSnapshot current) {
        return approvals.receiveJira(current);
    }
}
