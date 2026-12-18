package kr.spotly.workflow.service;

import java.util.function.BiFunction;
import kr.spotly.workflow.entity.WorkflowJob;
import kr.spotly.workflow.repository.ApprovalRepository;
import kr.spotly.workflow.repository.WorkflowJobRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
@Profile({"live-worker", "live-publisher & !public & !ec2"})
public class LiveApprovedJob {
    private final WorkflowJobRepository jobs;
    private final ApprovalRepository issues;
    private final JiraApprovalSource jira;
    private final JiraApprovalSync sync;
    private final TransactionTemplate transactions;
    private final String approver;

    public LiveApprovedJob(WorkflowJobRepository jobs, ApprovalRepository issues, JiraApprovalSource jira,
                           JiraApprovalSync sync, TransactionTemplate transactions,
                           @Value("${spotly.workflow.approver-id:}") String approver) {
        if (approver.isBlank()) throw new IllegalArgumentException("실제 승인자가 필요합니다.");
        this.jobs = jobs;
        this.issues = issues;
        this.jira = jira;
        this.sync = sync;
        this.transactions = transactions;
        this.approver = approver;
    }

    public <T> T apply(long id, BiFunction<WorkflowJob, JiraApprovalSource.Scope, T> action) {
        String key = jobs.findJiraIssueKey(id).orElseThrow(LiveApprovedJob::conflict);
        // 외부 왕복은 잠금 밖에서 끝내고, 철회는 이후 작업의 거절과 독립적으로 보존한다.
        var scope = jira.currentScope(key);
        var current = scope.approval();
        sync.reconcile(current);
        return transactions.execute(tx -> {
            var issue = issues.findById(key).orElseThrow(LiveApprovedJob::conflict);
            var job = jobs.findById(id).orElseThrow(LiveApprovedJob::conflict);
            if (!current.permits(approver) || current.revision() != issue.revision() || !job.matchesApproval(current)) {
                throw conflict();
            }
            return action.apply(job, scope);
        });
    }

    static ResponseStatusException conflict() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "현재 작업의 승인·범위·결과와 일치하지 않습니다.");
    }
}
