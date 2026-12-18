import { useEffect, useState } from 'react';
import { Link, useLocation, useParams, useSearchParams } from 'react-router';
import { callApi, useResource, eventFee, timeLabel, instant, safeLink } from './activity.js';
import { useVisitor } from './VisitorSession.jsx';
import { useSavedEvents } from './use-saved-events.js';
import { Photo, ResponseState } from './Explore.jsx';
import { displayPeriod, seoulDate, isCalendarDate } from './dates.js';

function sessionIdentity() {
  const key = 'spotly.browser-viewer';
  function shared() {
    let id = localStorage.getItem(key);
    if (!id) {
      id = crypto.randomUUID();
      localStorage.setItem(key, id);
    }
    return id;
  }
  return navigator.locks ? navigator.locks.request(key, shared) : Promise.resolve(shared());
}
function Viewers({ id }) {
  const [reading, setReading] = useState(null);
  useEffect(() => {
    const controller = new AbortController();
    let opened = false;
    let sending = false;
    async function touch() {
      if (sending || document.visibilityState !== 'visible') return;
      sending = true;
      try {
        const session = await sessionIdentity();
        if (controller.signal.aborted) return;
        const body = opened ? { session } : { session, opened: true };
        const data = await callApi('/api/events/' + id + '/presence', 'POST', body, controller.signal);
        // 응답이 끊긴 경우에도 다음 갱신에서 같은 식별자로 재시도한다. Redis가 중복을 제외한다.
        opened = true;
        if (!controller.signal.aborted) setReading({ id, count: data.count });
      } catch {
        if (!controller.signal.aborted) setReading(null);
      } finally {
        sending = false;
      }
    }
    touch();
    const timer = setInterval(touch, 20000);
    document.addEventListener('visibilitychange', touch);
    return () => {
      controller.abort();
      clearInterval(timer);
      document.removeEventListener('visibilitychange', touch);
    };
  }, [id]);
  return reading?.id === id ? (
    <p className="viewer" title="최근 1분 안에 이 상세를 열어 둔 브라우저 수">
      지금 {reading.count}명이 보고 있어요
    </p>
  ) : null;
}
export default function EventPage() {
  const { eventId } = useParams(),
    location = useLocation(),
    [params, setParams] = useSearchParams();
  const event = useResource('/api/events/' + encodeURIComponent(eventId)),
    admission = useResource('/api/events/' + encodeURIComponent(eventId) + '/admission');
  const { member, identify, notify } = useVisitor(),
    favorites = useSavedEvents(),
    saved = favorites.saved;
  const [confirm, setConfirm] = useState(false),
    [busy, setBusy] = useState(false),
    [receipt, setReceipt] = useState(null);
  const selectedSession = params.get('session');
  function bookingKey(sessionId) {
    return member && sessionId ? ['spotly.pending-booking', member.id, eventId, sessionId].join('.') : null;
  }
  const intentKey = bookingKey(selectedSession);
  const pending = intentKey && sessionStorage.getItem(intentKey);
  const outcome = receipt?.intentKey === intentKey ? receipt?.status : null;
  const e = event.data,
    a = admission.data,
    slot = a?.sessions.find((s) => String(s.id) === params.get('session'));
  const day = params.get('date');
  const slots =
    a?.sessions.filter((s) => !isCalendarDate(day) || seoulDate(instant(s.starts_at)) === day) || [];
  const venue = a?.latitude != null ? a.published_venue : e?.venue;
  const mapUrl = Number.isFinite(a?.latitude) && Number.isFinite(a?.longitude)
    && Math.abs(a.latitude) <= 90 && Math.abs(a.longitude) <= 180
    ? 'https://www.google.com/maps/search/?' + new URLSearchParams({ api: '1', query: [a.latitude, a.longitude].join(',') })
    : null;
  const officialUrl = e?.sources.map(source => safeLink(source.originalUrl)).find(Boolean);
  const marked = favorites.contains(eventId);
  const back =
    location.state?.listUrl ||
    (params.get('date') ? '/schedule?date=' + encodeURIComponent(params.get('date')) : '/');
  function select(id) {
    const q = new URLSearchParams(params);
    q.set('session', id);
    const chosen = a.sessions.find((s) => s.id === id);
    if (chosen) q.set('date', seoulDate(instant(chosen.starts_at)));
    setParams(q, { replace: true, state: location.state });
    setConfirm(false);
    setReceipt(null);
  }
  async function reserve() {
    if (!intentKey || (!pending && !slot) || busy) return;
    setBusy(true);
    try {
      const requestId = sessionStorage.getItem(intentKey) || crypto.randomUUID();
      sessionStorage.setItem(intentKey, requestId);
      const result = await callApi('/api/member/sessions/' + encodeURIComponent(selectedSession) + '/booking',
        'POST', null, AbortSignal.timeout(15000), { 'Idempotency-Key': requestId });
      if (!result?.id || !['CONFIRMED', 'CANCELED'].includes(result.status)) throw new Error();
      sessionStorage.removeItem(intentKey);
      setReceipt({ intentKey, id: result.id, status: result.status });
      setConfirm(false);
    } catch (error) {
      if ([400, 404, 409].includes(error.status)) {
        sessionStorage.removeItem(intentKey);
        notify(error.message);
      } else {
        notify(error.status === 401 ? error.message : '예약 결과를 받지 못했어요. 같은 신청의 결과를 다시 확인해 주세요.');
      }
      setConfirm(false);
    } finally {
      setBusy(false);
      admission.retry();
    }
  }
  return (
    <article className="v-wrap official detail-shell">
      <Link to={back} state={{ restoreKey: location.state?.listKey }}>
        ← 행사 목록
      </Link>
      <ResponseState resource={event} />
      {e && (
        <>
          <header className="detail-grid">
            <Photo src={a?.image_url} title={e.title} eager />
            <div>
              <small>{[a?.district, e.category].filter(Boolean).join(' · ')}</small>
              <h1>{e.title}</h1>
              <p>{displayPeriod(e)}</p>
              <p>{venue || '장소 확인 필요'}</p>
              <Viewers id={eventId} />
              <button
                className="v-btn"
                disabled={busy || favorites.disabled}
                onClick={() => favorites.toggle(eventId)}
              >
                {marked ? '저장 해제' : '행사 저장'}
              </button>
              {saved.error && <ResponseState resource={saved} />}
            </div>
          </header>
          <nav className="detail-tabs">
            <a href="#about">행사 안내</a>
            <a href="#admission">일정·예약</a>
            <a href="#venue">장소</a>
            <a href="#source">공식 출처</a>
          </nav>
          <section id="about">
            <h2>행사 안내</h2>
            <p>
              {eventFee(e.fee, e.feeText)}
            </p>
            <p>{a?.schedule_text || '세부 운영시간 확인 필요'}</p>
          </section>
          <section id="admission">
            <h2>일정·예약</h2>
            <ResponseState resource={admission} />
            {pending && (
              <div className="response" role="status">
                <p>{busy ? '예약 결과를 확인하고 있어요.' : '결과를 확인할 예약 신청이 있어요.'}</p>
                <button className="v-btn coral" disabled={busy} onClick={reserve}>신청 결과 다시 확인</button>
              </div>
            )}
            {a && (
              <>
                {a.sessions.length > 0 && (
                  <>
                    <p>{isCalendarDate(day) ? day + ' 회차' : '회차를 선택하세요.'}</p>
                    {isCalendarDate(day) && (
                      <button
                        onClick={() => {
                          const q = new URLSearchParams(params);
                          q.delete('date');
                          q.delete('session');
                          setParams(q, { replace: true, state: location.state });
                          setConfirm(false);
                        }}
                      >
                        모든 날짜의 회차 보기
                      </button>
                    )}
                    {!slots.length && <p>이 날짜에 등록된 회차가 없어요.</p>}
                    <div className="slot-list">
                      {slots.map((s) => (
                        <button
                          key={s.id}
                          disabled={s.remaining === 0 && !(member && sessionStorage.getItem(bookingKey(s.id)))}
                          aria-pressed={slot?.id === s.id}
                          onClick={() => select(s.id)}
                        >
                          {timeLabel(s.starts_at)} · {s.remaining === 0 ? '마감' : s.remaining + '자리'}
                        </button>
                      ))}
                    </div>
                    {slot && !outcome && !pending && (
                      <div className="response">
                        <b>{timeLabel(slot.starts_at)}</b>
                        <p>집결지 {slot.meeting_place}</p>
                        <p>인원 1명 · 참가비 {eventFee(e.fee, e.feeText)}</p>
                        <p>취소 기한 {timeLabel(slot.cancel_before)}</p>
                        {slot.remaining === 0 ? (
                          <p>이 회차는 마감됐어요. 다른 회차를 선택해 주세요.</p>
                        ) : confirm && member ? (
                          <button className="v-btn coral" disabled={busy} onClick={reserve}>
                            1명 예약 확정
                          </button>
                        ) : (
                          <button
                            className="v-btn coral"
                            onClick={() =>
                              identify('로그인 후 선택한 회차를 확인해요.', () => setConfirm(true))
                            }
                          >
                            선택 회차 예약하기
                          </button>
                        )}
                      </div>
                    )}
                  </>
                )}
                {safeLink(a.booking_url) && (
                  <a className="v-btn coral" target="_blank" rel="noreferrer" href={a.booking_url}>
                    공식 예매처로 이동 ↗
                  </a>
                )}
                {!a.sessions.length && !safeLink(a.booking_url) && (
                  <p>
                    {a.free_entry
                      ? '자유 관람 행사예요. 장소와 운영시간을 확인해 주세요.'
                      : '접수 방법은 주최 측 공식 안내를 확인해 주세요.'}
                  </p>
                )}
                {officialUrl && officialUrl !== safeLink(a.booking_url) && (
                  <a href={officialUrl} target="_blank" rel="noreferrer">공식 일정 확인 ↗</a>
                )}
              </>
            )}
            {outcome && (
              <div className="response" role="status">
                <p>{outcome === 'CANCELED' ? '이미 취소된 예약이에요.' : '예약이 확정됐어요.'}</p>
                <p className="booking-number">예약 번호 <code>{receipt.id}</code></p>
                <Link to="/me">내 예약 보기 →</Link>
              </div>
            )}
          </section>
          <section id="venue">
            <h2>장소 안내</h2>
            <p>{venue || '장소 확인 필요'}</p>
            {mapUrl && (
              <>
                <p>검수된 위치 · {a.latitude.toFixed(5)}, {a.longitude.toFixed(5)}</p>
                <a href={mapUrl} target="_blank" rel="noreferrer">지도에서 보기 ↗</a>
              </>
            )}
          </section>
          <section id="source">
            <h2>공식 출처</h2>
            {safeLink(a?.organizer_url) && (
              <p>
                <a href={a.organizer_url} target="_blank" rel="noreferrer">
                  주최 측 홈페이지 ↗
                </a>
              </p>
            )}
            {e.sources.map((s) => (
              <p key={s.provider + s.sourceKey}>
                {s.provider === 'seoul_culture'
                  ? '서울문화포털'
                  : s.provider === 'spotly_manual'
                    ? '관리자 등록'
                    : s.provider}
                {' · '}
                {safeLink(s.originalUrl) && (
                  <a href={s.originalUrl} target="_blank" rel="noreferrer">
                    원문 열기 ↗
                  </a>
                )}
                {s.checkedOn && ' · 확인일 ' + s.checkedOn}
              </p>
            ))}
          </section>
        </>
      )}
    </article>
  );
}
