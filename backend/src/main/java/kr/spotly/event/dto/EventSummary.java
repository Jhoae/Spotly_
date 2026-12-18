package kr.spotly.event.dto;

import java.time.LocalDate;

public record EventSummary(long id, String title, LocalDate startDate, LocalDate endDate) {}
