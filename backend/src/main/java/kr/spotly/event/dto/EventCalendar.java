package kr.spotly.event.dto;

import java.time.LocalDate;
import java.util.List;

public record EventCalendar(List<EventSummary> events, LocalDate previousEventDate, LocalDate nextEventDate) {}
