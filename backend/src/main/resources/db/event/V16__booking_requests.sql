CREATE TABLE visitor_booking_request (
    member_id uuid NOT NULL REFERENCES visitor_accounts ON DELETE CASCADE,
    request_id uuid NOT NULL,
    -- 존재하지 않는 회차에 대한 최초 404도 같은 요청에 보존한다.
    session_id bigint NOT NULL,
    booking_id uuid REFERENCES visitor_booking,
    outcome text NOT NULL DEFAULT 'REJECTED' CHECK (outcome IN ('BOOKED','REJECTED','NOT_FOUND')),
    PRIMARY KEY (member_id, request_id),
    CHECK ((outcome = 'BOOKED') = (booking_id IS NOT NULL))
);
