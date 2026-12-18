package kr.spotly.workflow.dto;

public record WorkerCompletionRequest(String workerId, long attempt, String result) {}
