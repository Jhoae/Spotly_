package kr.spotly.event.repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import kr.spotly.event.dto.EventSummary;
import kr.spotly.event.dto.SourceDetail;
import kr.spotly.event.entity.Event;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface EventRepository extends JpaRepository<Event, Long> {
    @EntityGraph(attributePaths = "sources")
    List<Event> findByStartDateLessThanEqualAndEndDateGreaterThanEqualOrderByIdAsc(
            LocalDate latestStartDate, LocalDate earliestEndDate);

    @Query("""
            select new kr.spotly.event.dto.EventSummary(e.id, e.title, e.startDate, e.endDate)
            from Event e where e.startDate <= :last and e.endDate >= :first order by e.id
            """)
    List<EventSummary> findCalendarEvents(LocalDate first, LocalDate last);

    Optional<Event> findFirstByEndDateBeforeOrderByEndDateDesc(LocalDate date);

    Optional<Event> findFirstByStartDateAfterOrderByStartDateAsc(LocalDate date);

    @Query("""
            select new kr.spotly.event.dto.SourceDetail(s.provider, s.sourceKey, s.originalUrl, s.checkedOn)
            from Event e join e.sources s
            where e.id = :id and e.title = :title and e.startDate = :start and e.endDate = :end
              and e.fee is not distinct from :fee and e.feeText is not distinct from :feeText
              and e.venue is not distinct from :venue and nullif(trim(e.category), '') is not distinct from :category
            order by s.provider, s.sourceKey
            """)
    List<SourceDetail> sourcesMatchingPublishedFields(long id, String title, LocalDate start, LocalDate end,
            String fee, String feeText, String venue, String category);

    @Override
    @EntityGraph(attributePaths = "sources")
    //
    // Spring Data JPA 어노테이션 - JPA의 엔티티 그래프 기능
    // 이번 조회에서 어떤 연관 객체까지 읽을지 지정
    Optional<Event> findById(Long id);
}
