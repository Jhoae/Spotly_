package kr.spotly.visitor.dto;

import java.time.Instant;

/** 실패를 관찰한 분과 처리 단계. 개별 회원이나 신청을 식별하지 않는다. */
public record ObservationGapMinute(Instant minute, Reason reason) {
    public enum Reason { REDIS_CONNECTION, REDIS_COMMAND, REVIEW_STORE }
}
