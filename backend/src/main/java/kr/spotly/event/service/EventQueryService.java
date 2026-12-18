package kr.spotly.event.service;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;
import kr.spotly.event.dto.EventCalendar;
import kr.spotly.event.dto.EventDetail;
import kr.spotly.event.dto.EventListItem;
import kr.spotly.event.dto.EventSearchFilter;
import kr.spotly.event.dto.EventSummary;
import kr.spotly.event.dto.SourceDetail;
import kr.spotly.event.entity.Event;
import kr.spotly.event.entity.EventSource;
import kr.spotly.event.repository.EventRepository;
import kr.spotly.event.repository.EventSearchRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class EventQueryService {
    private final EventRepository repository;
    private final EventSearchRepository search;
    private final EventDetailCache detailCache;

    public List<String> categories() {
        return search.categories();
    }

    public List<EventSummary> closestDates(LocalDate date) {
        return search.closestDates(date);
    }

    @Transactional(transactionManager = "eventTransactionManager", readOnly = true)
    public List<EventListItem> findScheduledOn(LocalDate date, EventSearchFilter filter) {
        if (!filter.isUnfiltered()) return search.onDate(date, filter);
        return repository.findByStartDateLessThanEqualAndEndDateGreaterThanEqualOrderByIdAsc(date, date).stream()
                .map(event -> new EventListItem(event.id(), event.title(), event.startDate(), event.endDate(),
                        event.category(), event.fee(), event.sources().stream().map(EventSource::provider).distinct().toList(), null))
                .toList();
    }

    @Transactional(transactionManager = "eventTransactionManager", readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public EventCalendar findCalendar(YearMonth month, EventSearchFilter filter) {
        if (!filter.isUnfiltered()) return search.calendar(month, filter);
        LocalDate first = month.atDay(1);
        LocalDate last = month.atEndOfMonth();
        List<EventSummary> events = repository.findCalendarEvents(first, last);
        if (!events.isEmpty()) return new EventCalendar(events, null, null);

        LocalDate previous = repository.findFirstByEndDateBeforeOrderByEndDateDesc(first).map(Event::endDate).orElse(null);
        LocalDate next = repository.findFirstByStartDateAfterOrderByStartDateAsc(last).map(Event::startDate).orElse(null);
        return new EventCalendar(events, previous, next);
    }

    public Optional<EventDetail> findDetailById(long id) {
        return detailCache.find(id, () -> readDetail(id), this::matchesPublishedDetail);
    }

    private boolean matchesPublishedDetail(EventDetail cached) {
        // 출처 없는 행사와 삭제된 행사를 구분할 때는 상세 원장을 직접 읽는다.
        if (cached.sources().isEmpty()) return false;
        var sources = repository.sourcesMatchingPublishedFields(cached.id(), cached.title(), cached.startDate(),
                cached.endDate(), cached.fee(), cached.feeText(), cached.venue(), cached.category());
        return sources.equals(cached.sources());
    }

    private Optional<EventDetail> readDetail(long id) {
        return repository.findById(id).map(event -> {
            List<SourceDetail> sources = event.sources().stream()
                    .map(source -> new SourceDetail(source.provider(), source.sourceKey(), source.originalUrl(), source.checkedOn()))
                    .toList();
            return new EventDetail(event.id(), event.title(), event.startDate(), event.endDate(),
                    event.venue(), event.category(), event.fee(), event.feeText(), sources);
        });
    }
}
