package kr.spotly.event.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDate;
import java.util.Objects;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "event_sources")
@IdClass(EventSource.Key.class)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class EventSource {
    @Id
    @Column(nullable = false, length = 64)
    private String provider;
    // 어느 API나 데이터 공급처에서 가져왔는지
    // EX) 한국관광공사 TourAPI를 tour_api

    @Id
    @Column(name = "source_key", nullable = false, length = 191)
    private String sourceKey;
    // 그 공급처에서 해당 행사 레코드를 식별하는 값
    // KOPi0rhml

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "event_id", nullable = false)
    private Event event;

    @Column(name = "original_url", nullable = false, length = 2048)
    private String originalUrl;

    @Column(name = "checked_on")
    private LocalDate checkedOn;

    public LocalDate checkedOn() {
        return checkedOn;
    }

    public String provider() {
        return provider;
    }

    public String sourceKey() {
        return sourceKey;
    }

    public String originalUrl() {
        return originalUrl;
    }

    @NoArgsConstructor(access = AccessLevel.PUBLIC)
    public static class Key implements Serializable {
        @Serial
        private static final long serialVersionUID = 1L;

        private String provider;
        private String sourceKey;

        @Override
        public boolean equals(Object other) {
            return other instanceof Key key
                    && Objects.equals(provider, key.provider)
                    && Objects.equals(sourceKey, key.sourceKey);
        }

        @Override
        public int hashCode() {
            return Objects.hash(provider, sourceKey);
        }
    }
}
