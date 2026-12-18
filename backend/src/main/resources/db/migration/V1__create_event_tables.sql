CREATE TABLE events (
    id BIGINT NOT NULL AUTO_INCREMENT,
    title VARCHAR(255) NOT NULL,
    start_date DATE NOT NULL,
    end_date DATE NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT chk_event_period CHECK (end_date >= start_date)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE event_sources (
    event_id BIGINT NOT NULL,
    provider VARCHAR(64) NOT NULL,
    source_key VARCHAR(191) NOT NULL,
    original_url VARCHAR(2048) NOT NULL,
    PRIMARY KEY (provider, source_key),
    CONSTRAINT fk_source_event FOREIGN KEY (event_id) REFERENCES events (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
