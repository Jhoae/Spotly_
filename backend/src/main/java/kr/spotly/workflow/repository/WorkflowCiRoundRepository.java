package kr.spotly.workflow.repository;

import java.util.List;
import kr.spotly.workflow.entity.WorkflowCiRound;
import org.springframework.data.repository.Repository;

public interface WorkflowCiRoundRepository extends Repository<WorkflowCiRound, Long> {
    List<WorkflowCiRound> findByJobIdOrderByRoundNo(long jobId);

    WorkflowCiRound save(WorkflowCiRound round);
}
