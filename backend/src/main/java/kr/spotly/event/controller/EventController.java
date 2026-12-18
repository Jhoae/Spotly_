package kr.spotly.event.controller;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;
import kr.spotly.event.dto.EventCalendar;
import kr.spotly.event.dto.EventDetail;
import kr.spotly.event.dto.EventListItem;
import kr.spotly.event.dto.EventSearchFilter;
import kr.spotly.event.dto.EventSummary;
import kr.spotly.event.service.EventQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/events")
@RequiredArgsConstructor
public class EventController {
    private final EventQueryService events;
    private final Clock clock;

    // GET /api/events?date=2026-11-23
    @GetMapping
    ResponseEntity<List<EventListItem>> list(@RequestParam("date") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                                             Optional<LocalDate> date, @ModelAttribute EventSearchFilter filter) {
        filter.validateLocation(false);
        LocalDate selectedDate = date.orElseGet(() -> LocalDate.now(clock));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(events.findScheduledOn(selectedDate, filter));
    }

    @GetMapping("/nearby")
    ResponseEntity<List<EventListItem>> nearby(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                                               @ModelAttribute EventSearchFilter filter) {
        filter.validateLocation(true);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(events.findScheduledOn(date, filter));
    }

    @GetMapping("/categories")
    List<String> categories() {
        return events.categories();
    }

    @GetMapping("/closest-dates")
    ResponseEntity<List<EventSummary>> closestDates(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(events.closestDates(date));
    }

    @GetMapping("/calendar")
    ResponseEntity<EventCalendar> calendar(@RequestParam("month") YearMonth month, @ModelAttribute EventSearchFilter filter) {
        filter.validateLocation(false);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(events.findCalendar(month, filter));
    }

    // GET /api/events/101
    @GetMapping("/{id}")
    ResponseEntity<EventDetail> detail(@PathVariable("id") long id) {
        return events.findDetailById(id)
                .map(detail -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(detail))
                .orElseGet(() -> ResponseEntity.notFound().cacheControl(CacheControl.noStore()).build());
    }
}
