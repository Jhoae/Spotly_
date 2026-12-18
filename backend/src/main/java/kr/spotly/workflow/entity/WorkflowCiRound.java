package kr.spotly.workflow.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import kr.spotly.workflow.dto.LiveCi;
import kr.spotly.workflow.dto.CiCandidate;
import kr.spotly.workflow.dto.CiEvent;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "workflow_ci_round")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class WorkflowCiRound {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "job_id", nullable = false)
    private long jobId;

    @Column(name = "round_no", nullable = false)
    private int roundNo;

    @Embedded
    private CiCandidate candidate;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20)
    private Phase phase = Phase.RESERVED;

    private enum Phase { RESERVED, STARTED, PASSED, FAILED, CANCELLED, INFRA_FAILED }

    public WorkflowCiRound(long jobId, int roundNo, CiCandidate candidate) {
        this.jobId = jobId;
        this.roundNo = roundNo;
        this.candidate = candidate;
    }

    public CiCandidate candidate() {
        return candidate;
    }

    public boolean hasRun() {
        return phase != Phase.RESERVED;
    }

    public boolean allowsFix() {
        return roundNo < LiveCi.MAX_ROUNDS && phase == Phase.FAILED;
    }

    public String state() {
        return switch (phase) {
            case RESERVED -> "WAITING_CI";
            case STARTED -> "RUNNING_CI";
            case PASSED -> "HUMAN_REVIEW";
            case FAILED -> allowsFix() ? "FIX_REQUIRED" : "NEEDS_HUMAN";
            case CANCELLED, INFRA_FAILED -> "NEEDS_HUMAN";
        };
    }

    /** 종료 통지는 시작 통지보다 먼저 도착할 수 있다. 종료 후에는 같은 실행의 상태를 되돌리지 않는다. */
    public boolean observe(CiEvent.Kind kind) {
        Phase next = switch (kind) {
            case STARTED -> Phase.STARTED;
            case PASSED -> Phase.PASSED;
            case FAILED -> Phase.FAILED;
            case CANCELLED -> Phase.CANCELLED;
            case INFRA_FAILED -> Phase.INFRA_FAILED;
            default -> throw new IllegalArgumentException("검증 회차의 실행 이벤트가 아닙니다.");
        };
        boolean acceptsEvents = phase == Phase.RESERVED || phase == Phase.STARTED;
        if (!acceptsEvents || phase == next) {
            return false;
        }
        phase = next;
        return true;
    }
}
