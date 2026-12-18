package kr.spotly.event.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.LocalDate;
import java.util.List;

public record EventDetail(long id, String title, LocalDate startDate, LocalDate endDate,
                          String venue, @JsonProperty(required = true) String category,
                          String fee, String feeText, List<SourceDetail> sources) {}
