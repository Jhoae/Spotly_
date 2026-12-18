package kr.spotly.event;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration(proxyBeanMethods = false)
class EventTimeConfiguration {
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    @Bean
    @Profile("!fixture | public")
    Clock eventClock() {
        return Clock.system(SEOUL);
    }

    @Bean
    @Profile("fixture & !public")
    Clock fixtureEventClock() {
        var midnight = LocalDate.of(2026, 11, 23).atStartOfDay(SEOUL);
        return Clock.fixed(midnight.toInstant(), SEOUL);
    }
}
