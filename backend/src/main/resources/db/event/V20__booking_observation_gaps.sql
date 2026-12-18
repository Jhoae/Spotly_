CREATE TABLE booking_observation_gap (
    minute_start timestamptz NOT NULL,
    reason text NOT NULL CHECK (reason IN ('REDIS_CONNECTION', 'REDIS_COMMAND', 'REVIEW_STORE')),
    PRIMARY KEY (minute_start, reason)
);
