package kr.spotly.workflow.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import kr.spotly.workflow.dto.ApprovalDelivery;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "workflow_delivery")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class WorkflowDelivery {
    @Id
    @Column(name = "delivery_id", length = 191)
    private String deliveryId;

    @Column(name = "issue_key", nullable = false, length = 100)
    private String issueKey;

    @Column(name = "input_version", nullable = false)
    private long inputVersion;

    @Column(nullable = false)
    private long revision;

    @Column(nullable = false, length = 32)
    private String outcome;

    public WorkflowDelivery(ApprovalDelivery event, long revision, String outcome) {
        this.deliveryId = event.deliveryId();
        this.issueKey = event.issueKey();
        this.inputVersion = event.inputVersion();
        this.revision = revision;
        this.outcome = outcome;
    }

    public boolean matches(ApprovalDelivery event) {
        return issueKey.equals(event.issueKey()) && inputVersion == event.inputVersion();
    }
}
