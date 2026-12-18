ALTER TABLE events ADD COLUMN image_url text, ADD COLUMN organizer_url text,
    ADD COLUMN booking_url text, ADD COLUMN free_entry boolean NOT NULL DEFAULT false;

CREATE TABLE visitor_saved_event (
    member_id uuid REFERENCES visitor_accounts ON DELETE CASCADE,
    event_id bigint REFERENCES events ON DELETE CASCADE,
    saved_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY(member_id,event_id)
);
CREATE INDEX recent_event_saves ON visitor_saved_event(event_id,saved_at);
-- 운영자가 접수를 위임받고 출처와 정원을 확인한 무료 회차만 등록한다.
CREATE TABLE event_session (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    event_id bigint NOT NULL REFERENCES events,
    starts_at timestamptz NOT NULL,
    cancel_before timestamptz NOT NULL CHECK (cancel_before <= starts_at),
    capacity integer NOT NULL CHECK (capacity > 0),
    meeting_place text NOT NULL CHECK (trim(meeting_place) <> ''),
    authorization_reference text NOT NULL CHECK (trim(authorization_reference) <> ''),
    UNIQUE(event_id,starts_at)
);
CREATE TABLE visitor_booking (
    id uuid PRIMARY KEY,
    member_id uuid NOT NULL REFERENCES visitor_accounts,
    session_id bigint NOT NULL REFERENCES event_session,
    booked_at timestamptz NOT NULL DEFAULT now(),
    canceled_at timestamptz
);
CREATE UNIQUE INDEX one_active_booking ON visitor_booking(session_id,member_id) WHERE canceled_at IS NULL;
CREATE INDEX member_booking_history ON visitor_booking(member_id,booked_at);
CREATE TABLE venue_catalog.operator_account (member_id uuid PRIMARY KEY REFERENCES visitor_accounts);
ALTER TABLE venue_catalog.coordinate_review ADD COLUMN operator_decision text
    CHECK (operator_decision IN ('APPROVE','REQUEST_CHANGES','REJECT')),
    ADD COLUMN operator_id uuid REFERENCES visitor_accounts;
