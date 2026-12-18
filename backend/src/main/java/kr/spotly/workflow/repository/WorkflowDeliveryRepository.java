package kr.spotly.workflow.repository;

import jakarta.persistence.EntityManager;
import kr.spotly.workflow.dto.ApprovalDelivery;
import kr.spotly.workflow.entity.WorkflowDelivery;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class WorkflowDeliveryRepository {
    private final EntityManager entityManager;

    public boolean alreadyReceived(ApprovalDelivery event) {
        WorkflowDelivery received = entityManager.find(WorkflowDelivery.class, event.deliveryId());
        if (received == null) return false;
        if (!received.matches(event)) {
            throw new IllegalArgumentException("기존 전달 ID와 이슈 또는 입력 버전이 다릅니다.");
        }
        return true;
    }

    public void record(WorkflowDelivery delivery) {
        // 외부에서 정한 ID다. 다른 전달과 충돌해도 이전 수신 기록을 덮어쓰지 않는다.
        entityManager.persist(delivery);
    }
}
