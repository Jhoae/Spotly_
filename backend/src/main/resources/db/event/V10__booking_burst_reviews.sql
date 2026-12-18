CREATE TABLE booking_burst_review (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    member_id uuid NOT NULL REFERENCES visitor_accounts ON DELETE CASCADE,
    requested_session bigint NOT NULL,
    window_start timestamptz NOT NULL,
    detected_at timestamptz NOT NULL,
    observed_requests smallint NOT NULL CHECK (observed_requests > 15),
    decision text CHECK (decision IN ('DISMISSED', 'SUSPICIOUS')),
    reviewed_by uuid REFERENCES visitor_accounts,
    reviewed_at timestamptz,
    CHECK (detected_at >= window_start AND detected_at < window_start + interval '1 second'),
    CHECK ((decision IS NULL AND reviewed_by IS NULL AND reviewed_at IS NULL)
        OR (decision IS NOT NULL AND reviewed_by IS NOT NULL AND reviewed_at IS NOT NULL))
);
CREATE UNIQUE INDEX one_open_booking_burst ON booking_burst_review(member_id) WHERE decision IS NULL;
CREATE INDEX booking_burst_queue ON booking_burst_review(id) WHERE decision IS NULL;
