package kr.spotly.workflow.dto;

/** 같은 job을 재확보하면 attempt가 증가한다. 작업자는 완료 요청에 받은 번호를 그대로 보낸다. */
public record JobLease(long jobId, String issueKey, long inputVersion, long attempt, String workerId) {}
