package kr.spotly.event.dto;

import java.time.LocalDate;
import java.util.List;

public record EventListItem(long id, String title, LocalDate startDate, LocalDate endDate,
                            String category, String fee, List<String> providers, Double distanceMeters) {}
