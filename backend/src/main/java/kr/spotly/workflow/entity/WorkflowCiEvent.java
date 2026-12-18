package kr.spotly.workflow.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import kr.spotly.workflow.dto.CiCandidate;
import kr.spotly.workflow.dto.CiEvent;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "workflow_ci_event")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class WorkflowCiEvent {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "job_id", nullable = false)
    private long jobId;

    @Column(name = "delivery_id", nullable = false, length = 191)
    private String deliveryId;

    @Embedded
    private CiCandidate candidate;

    @Column(nullable = false, length = 24)
    private String kind;

    @Column(nullable = false, length = 24)
    private String disposition;

    public WorkflowCiEvent(long jobId, CiEvent event, CiCandidate candidate, String disposition) {
        this.jobId = jobId;
        this.deliveryId = event.deliveryId();
        this.candidate = candidate;
        this.kind = event.kind().name();
        this.disposition = disposition;
    }
}
