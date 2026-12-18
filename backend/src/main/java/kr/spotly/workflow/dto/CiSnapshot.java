package kr.spotly.workflow.dto;

public record CiSnapshot(long jobId, String state, int runs, int fixes, int slots, CiCandidate candidate) {}
