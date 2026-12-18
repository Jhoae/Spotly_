package kr.spotly.persistence;

import com.zaxxer.hikari.HikariDataSource;
import jakarta.persistence.EntityManagerFactory;
import javax.sql.DataSource;
import kr.spotly.event.entity.Event;
import kr.spotly.event.repository.EventRepository;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.orm.jpa.EntityManagerFactoryBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.DependsOn;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;

@Configuration(proxyBeanMethods = false)
@EnableJpaRepositories(basePackageClasses = EventRepository.class,
        entityManagerFactoryRef = "eventEntityManagerFactory", transactionManagerRef = "eventTransactionManager")
public class EventPersistenceConfiguration {
    @Bean
    @ConfigurationProperties("spotly.event.datasource")
    HikariDataSource eventDataSource() {
        return new HikariDataSource();
    }

    @Bean
    InitializingBean eventMigrations(@Qualifier("eventDataSource") DataSource postgres, Environment environment) {
        boolean seedFixture = environment.acceptsProfiles(Profiles.of("fixture & !public"))
                && environment.getProperty("spotly.event.seed-fixture", Boolean.class, true);
        return () -> EventDatabaseMigrations.migrate(postgres, seedFixture);
    }

    @Bean
    @DependsOn("eventMigrations")
    LocalContainerEntityManagerFactoryBean eventEntityManagerFactory(EntityManagerFactoryBuilder builder,
            @Qualifier("eventDataSource") DataSource postgres) {
        return builder.dataSource(postgres).packages(Event.class).persistenceUnit("events").build();
    }

    @Bean
    JpaTransactionManager eventTransactionManager(@Qualifier("eventEntityManagerFactory") EntityManagerFactory factory) {
        return new JpaTransactionManager(factory);
    }
}
