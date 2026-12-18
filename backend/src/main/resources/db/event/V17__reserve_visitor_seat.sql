-- 각각의 SQL은 READ COMMITTED에서 최신 커밋을 본다. 잠금 대기 후의 좌석 확인을 별도 문장으로 유지한다.
CREATE FUNCTION reserve_visitor_seat(p_member uuid, p_session bigint, p_request uuid)
RETURNS TABLE(result text, receipt_id uuid)
LANGUAGE plpgsql VOLATILE AS $$
DECLARE
    prior record;
    full_for_member boolean;
    booked uuid;
BEGIN
    INSERT INTO visitor_booking_request(member_id, request_id, session_id)
    VALUES (p_member, p_request, p_session)
    ON CONFLICT (member_id, request_id) DO NOTHING;

    IF NOT FOUND THEN
        SELECT r.session_id, r.outcome, r.booking_id, b.canceled_at
        INTO STRICT prior
        FROM visitor_booking_request r LEFT JOIN visitor_booking b ON b.id = r.booking_id
        WHERE r.member_id = p_member AND r.request_id = p_request;

        IF prior.session_id <> p_session THEN
            RETURN QUERY SELECT 'REJECTED'::text, NULL::uuid;
        ELSIF prior.outcome = 'BOOKED' THEN
            RETURN QUERY SELECT CASE WHEN prior.canceled_at IS NULL THEN 'CONFIRMED' ELSE 'CANCELED' END, prior.booking_id;
        ELSE
            RETURN QUERY SELECT prior.outcome, NULL::uuid;
        END IF;
        RETURN;
    END IF;

    SELECT (SELECT count(*) >= s.capacity AND count(*) FILTER (WHERE b.member_id = p_member) = 0
            FROM visitor_booking b WHERE b.session_id = s.id AND b.canceled_at IS NULL)
    INTO full_for_member
    FROM event_session s WHERE s.id = p_session;
    IF FOUND AND full_for_member THEN
        RETURN QUERY SELECT 'REJECTED'::text, NULL::uuid;
        RETURN;
    END IF;

    PERFORM id FROM event_session WHERE id = p_session FOR UPDATE;
    IF NOT FOUND THEN
        UPDATE visitor_booking_request SET outcome = 'NOT_FOUND'
        WHERE member_id = p_member AND request_id = p_request;
        RETURN QUERY SELECT 'NOT_FOUND'::text, NULL::uuid;
        RETURN;
    END IF;

    SELECT b.id INTO booked FROM visitor_booking b
    WHERE b.session_id = p_session AND b.member_id = p_member AND b.canceled_at IS NULL;
    IF NOT FOUND THEN
        INSERT INTO visitor_booking(id, member_id, session_id, booked_at)
        SELECT gen_random_uuid(), p_member, s.id, accepted.at
        FROM event_session s CROSS JOIN (SELECT clock_timestamp() AS at) accepted
        WHERE s.id = p_session AND accepted.at < s.cancel_before AND accepted.at < s.starts_at
          AND s.capacity > (SELECT count(*) FROM visitor_booking b WHERE b.session_id = s.id AND b.canceled_at IS NULL)
        RETURNING id INTO booked;
        IF NOT FOUND THEN
            RETURN QUERY SELECT 'REJECTED'::text, NULL::uuid;
            RETURN;
        END IF;
    END IF;

    UPDATE visitor_booking_request SET outcome = 'BOOKED', booking_id = booked
    WHERE member_id = p_member AND request_id = p_request;
    RETURN QUERY SELECT 'CONFIRMED'::text, booked;
END
$$;
