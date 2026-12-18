package kr.spotly.event.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.LocalDate;

public record SourceDetail(String provider, String sourceKey, String originalUrl,
                           @JsonInclude(JsonInclude.Include.NON_NULL) LocalDate checkedOn) {}
