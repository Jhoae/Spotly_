package kr.spotly.workflow.repository;

import kr.spotly.workflow.entity.WorkflowCiEvent;
import org.springframework.data.repository.Repository;

public interface WorkflowCiEventRepository extends Repository<WorkflowCiEvent, Long> {
    boolean existsByJobIdAndDeliveryId(long jobId, String deliveryId);

    WorkflowCiEvent save(WorkflowCiEvent event);
}
