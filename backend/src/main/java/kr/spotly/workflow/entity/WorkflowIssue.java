package kr.spotly.workflow.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "workflow_issue")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class WorkflowIssue {
    @Id
    @Column(name = "issue_key", length = 100)
    private String issueKey;

    @Column(nullable = false)
    private long revision;

    public long revision() {
        return revision;
    }

    public void advanceTo(long revision) {
        this.revision = revision;
    }
}
