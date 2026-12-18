package kr.spotly.event.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "events")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Event {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String title;

    private String venue;
    private String category;
    private String fee;
    @Column(name = "fee_text")
    private String feeText;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date", nullable = false)
    private LocalDate endDate;


    @OneToMany(mappedBy = "event")
    @OrderBy("provider ASC, sourceKey ASC")
    private List<EventSource> sources = new ArrayList<>();

    public long id() {
        return id;
    }

    public String title() {
        return title;
    }

    public String venue() {
        return venue;
    }

    public String fee() {
        return fee;
    }

    public String category() {
        return category == null || category.isBlank() ? null : category.strip();
    }

    public String feeText() {
        return feeText;
    }

    public LocalDate startDate() {
        return startDate;
    }

    public LocalDate endDate() {
        return endDate;
    }

    public List<EventSource> sources() {
        return sources;
    }
}
