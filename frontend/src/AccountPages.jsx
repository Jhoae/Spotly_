import { useState } from 'react';
import { Link } from 'react-router';
import { useVisitor } from './VisitorSession.jsx';
import { useResource, callApi, eventFee, timeLabel, safeLink } from './activity.js';
import { displayPeriod } from './dates.js';
import { ResponseState } from './Explore.jsx';

function SignIn() {
  const { identify } = useVisitor();
  return (
    <button className="v-btn green" onClick={() => identify('로그인 후 이 화면으로 돌아와요.', () => {})}>
      로그인하기
    </button>
  );
}
function MemberEventDetails({ event }) {
  return (
    <>
      {event.start_date && event.end_date && <p>{displayPeriod({ startDate: event.start_date, endDate: event.end_date })}</p>}
      <p>{event.venue || '장소 확인 필요'} · {eventFee(event.fee, event.fee_text)}</p>
    </>
  );
}
export function MemberPage() {
  const { member, logout, notify } = useVisitor();
  const saved = useResource(member ? '/api/member/saved' : null, member?.id),
    booked = useResource(member ? '/api/member/bookings' : null, member?.id);
  const [cancel, setCancel] = useState(null),
    [busy, setBusy] = useState(false);
  async function remove(path, reload) {
    setBusy(true);
    try {
      await callApi('/api/member/' + path, 'DELETE');
      setCancel(null);
      reload();
    } catch (e) {
      notify(e.message);
    } finally {
      setBusy(false);
    }
  }
  return (
    <div className="v-wrap official account">
      <h1>마이페이지</h1>
      {!member ? (
        <SignIn />
      ) : (
        <>
          <header>
            <h2>{member.name}님</h2>
            <button onClick={logout}>로그아웃</button>
          </header>
          <section>
            <h2>내 예약</h2>
            <ResponseState resource={booked} empty="예약한 행사가 없어요." />
            {booked.data?.map((b) => (
              <article key={b.id}>
                <small>{b.canceled ? '예약 취소됨' : '예약 확정'}</small>
                <h3>
                  <Link to={'/events/' + b.event_id}>{b.title}</Link>
                </h3>
                <p>
                  예약 회차 {timeLabel(b.starts_at)} · 집결지 {b.meeting_place}
                </p>
                <p className="booking-number">예약 번호 <code>{b.id}</code></p>
                <MemberEventDetails event={b} />
                {!b.canceled &&
                  b.cancelable &&
                  (cancel === b.id ? (
                    <div>
                      <p>이 예약을 취소할까요?</p>
                      <button onClick={() => setCancel(null)}>예약 유지</button>{' '}
                      <button disabled={busy} onClick={() => remove('bookings/' + b.id, booked.retry)}>
                        취소 확정
                      </button>
                    </div>
                  ) : (
                    <button onClick={() => setCancel(b.id)}>예약 취소</button>
                  ))}
              </article>
            ))}
          </section>
          <section>
            <h2>저장한 행사</h2>
            <ResponseState resource={saved} empty="저장한 행사가 없어요." />
            {saved.data?.map((s) => (
              <article key={s.id}>
                <h3>
                  <Link to={'/events/' + s.id}>{s.title}</Link>
                </h3>
                <MemberEventDetails event={s} />
                <button disabled={busy} onClick={() => remove('saved/' + s.id, saved.retry)}>
                  저장 해제
                </button>
              </article>
            ))}
          </section>
        </>
      )}
    </div>
  );
}
const decisionNames = { APPROVE: '승인', REQUEST_CHANGES: '보완 요청', REJECT: '반려' };

const observationStates = {
  WAITING: '최근 요청 관찰 전',
  OBSERVED: '최근 요청 감지 정상',
  UNAVAILABLE: '최근 요청 감지 불가',
};
const gapReasons = {
  REDIS_CONNECTION: 'Redis 연결',
  REDIS_COMMAND: 'Redis 응답 확인',
  REVIEW_STORE: '검토 기록 저장',
};

function emptyReviews(completed, coverage) {
  if (completed) return '검토를 마친 기록이 없어요.';
  if (coverage.gaps.length) return '현재 기록된 검토 후보는 없어요.';
  return coverage.state === 'OBSERVED' ? '검토 후보 0건' : '아직 확인된 검토 기록이 없어요.';
}

function ObservationCoverage({ coverage }) {
  const hasGaps = coverage.gaps.length > 0;
  return (
    <div className={'observation-coverage' + (hasGaps ? ' with-gaps' : '')} role="region" aria-label="예약 요청 감지 상태">
      <strong>{observationStates[coverage.state]}</strong>
      <small>서버 시작 {timeLabel(coverage.startedAt)}{coverage.lastAttemptAt && ' · 마지막 관찰 ' + timeLabel(coverage.lastAttemptAt)} · 서울 시간</small>
      {!hasGaps && coverage.state === 'OBSERVED' && <p>최근 24시간에 기록된 감지 공백이 없어요.</p>}
      {hasGaps && (
        <>
          <h2>최근 24시간 감지 공백</h2>
          <p>아래 시간대에 일부 신청을 확인하지 못했어요. 누락된 후보 수는 알 수 없어요.</p>
          <ul>
            {coverage.gaps.map(gap => (
              <li key={gap.start}>
                <span>{timeLabel(gap.start)} ~ {timeLabel(gap.end)}</span>
                <span>{gap.reasons.map(reason => gapReasons[reason]).join(' · ')} 실패</span>
              </li>
            ))}
          </ul>
        </>
      )}
    </div>
  );
}

export function BookingBurstPage() {
  const { member, notify } = useVisitor();
  const [completed, setCompleted] = useState(false);
  const [busy, setBusy] = useState(false);
  const endpoint = '/api/operator/booking-bursts';
  const list = useResource(member ? endpoint + '/overview?completed=' + completed : null, member?.id);
  const coverage = list.data?.coverage;
  const rows = list.data?.reviews;

  async function review(id, decision) {
    setBusy(true);
    try {
      await callApi(endpoint + '/' + id + '/decision', 'POST', { decision });
      notify('검토 결과를 기록했어요.');
      list.retry();
    } catch (error) {
      notify(error.message);
      if (error.status === 409) list.retry();
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="v-wrap official account">
      <Link to="/operator/venues">행사장 좌표 검수</Link>
      <h1>예약 반복 요청 검토</h1>
      {!member ? <SignIn /> : (
        <section>
          <p>한 회원이 1초 안에 예약을 16번 이상 요청한 기록이에요. 여러 탭이나 재전송도 포함돼요.</p>
          <div className="v-actions">
            <button aria-pressed={!completed} onClick={() => setCompleted(false)}>검토 대기</button>
            <button aria-pressed={completed} onClick={() => setCompleted(true)}>검토 완료</button>
            <button onClick={list.retry}>새로고침</button>
          </div>
          {!list.data && <ResponseState resource={list} />}
          {coverage && <ObservationCoverage coverage={coverage} />}
          {rows?.length === 0 && <p className="response">{emptyReviews(completed, coverage)}</p>}
          {rows?.map((row) => (
            <article key={row.id}>
              <h2>{row.title || '행사 정보 없음'} · 회차 {row.requested_session}</h2>
              <p>{timeLabel(row.detected_at)} · {row.interval_ms}ms 동안 예약 요청 {row.observed_requests}회</p>
              <p>회원 <code>{row.member_id}</code></p>
              {completed ? (
                <p>{row.decision === 'DISMISSED' ? '이상 없음' : '의심 기록 유지'} · {timeLabel(row.reviewed_at)}</p>
              ) : (
                <div className="v-actions">
                  <button disabled={busy} onClick={() => review(row.id, 'DISMISSED')}>이상 없음</button>
                  <button disabled={busy} onClick={() => review(row.id, 'SUSPICIOUS')}>의심 기록 유지</button>
                </div>
              )}
            </article>
          ))}
        </section>
      )}
    </div>
  );
}

function CoordinateComparison({ latitude, longitude, raw }) {
  const points = [
    { label: '공개 좌표', lat: latitude, lon: longitude },
    { label: '공급처 원본', lat: raw.LAT ?? raw.latitude, lon: raw.LOT ?? raw.longitude },
  ]
    .filter((p) => p.lat != null && p.lon != null && String(p.lat).trim() && String(p.lon).trim())
    .map((p) => ({ ...p, lat: Number(p.lat), lon: Number(p.lon) }))
    .filter(
      (p) =>
        Number.isFinite(p.lat) && Number.isFinite(p.lon) && Math.abs(p.lat) <= 90 && Math.abs(p.lon) <= 180,
    );
  if (!points.length) return <p>지도에 표시할 좌표가 없어요.</p>;
  const midLat = points.reduce((sum, p) => sum + p.lat, 0) / points.length;
  const midLon = points.reduce((sum, p) => sum + p.lon, 0) / points.length;
  const projected = points.map((p) => ({
    ...p,
    x: (p.lon - midLon) * Math.cos((midLat * Math.PI) / 180) * 111320,
    y: (p.lat - midLat) * 111320,
  }));
  const meters = Math.max(100, ...projected.map((p) => Math.max(Math.abs(p.x), Math.abs(p.y)) * 1.45));
  const overlap = points.length === 2 && points[0].lat === points[1].lat && points[0].lon === points[1].lon;
  return (
    <div className="coordinate-map review-map" aria-label="공개 좌표와 원본 좌표 비교">
      <span className="north">↑ 북</span>
      {(overlap ? [projected[0]] : projected).map((p) => (
        <span
          key={p.label}
          className="review-point"
          style={{ left: 50 + (45 * p.x) / meters + '%', top: 50 - (45 * p.y) / meters + '%' }}
        >
          {overlap ? '공개 · 원본 일치' : p.label}
        </span>
      ))}
      <small className="map-scale">중심에서 원까지 {Math.round(meters)}m</small>
    </div>
  );
}
export function OperatorPage() {
  const { member, notify } = useVisitor(),
    queue = useResource(member ? '/api/operator/venues' : null, member?.id);
  const [selected, setSelected] = useState(''),
    [memo, setMemo] = useState(''),
    [busy, setBusy] = useState(false);
  const row = queue.data?.find((r) => String(r.venue_id) === selected) || queue.data?.[0];
  const history = useResource(row ? '/api/operator/venues/' + row.venue_id + '/history' : null, member?.id);
  async function decide(decision) {
    setBusy(true);
    try {
      await callApi('/api/operator/venues/' + row.venue_id + '/decisions', 'POST', {
        revision: row.revision,
        decision,
        memo,
      });
      notify(decisionNames[decision] + ' 결과를 기록했어요.');
      setMemo('');
      queue.retry();
      history.retry();
    } catch (e) {
      notify(e.message);
      if (e.status === 409) queue.retry();
    } finally {
      setBusy(false);
    }
  }
  const raw = row ? JSON.parse(row.raw) : {};
  return (
    <div className="v-wrap official account">
      <small>운영자</small>
      <h1>행사장 좌표 검수</h1>
      <Link to="/operator/booking-bursts">예약 반복 요청 검토</Link>
      {!member ? (
        <SignIn />
      ) : (
        <>
          <ResponseState resource={queue} empty="검수할 행사장이 없어요." />
          {row && (
            <>
              <label>
                행사장 선택
                <select
                  value={row.venue_id}
                  onChange={(e) => {
                    setSelected(e.target.value);
                    setMemo('');
                  }}
                >
                  {queue.data.map((r) => (
                    <option key={r.event_id} value={r.venue_id}>
                      {r.venue || r.title}
                    </option>
                  ))}
                </select>
              </label>
              <section>
                <h2>{row.venue || row.title}</h2>
                <p>{row.title}</p>
                <p>공개 좌표 {row.latitude == null ? '미제공' : row.latitude + ', ' + row.longitude}</p>
                <p>
                  공급처 원본 위도 {String(raw.LAT ?? raw.latitude ?? '미제공')} · 경도{' '}
                  {String(raw.LOT ?? raw.longitude ?? '미제공')}
                </p>
                <CoordinateComparison latitude={row.latitude} longitude={row.longitude} raw={raw} />
                {safeLink(row.original_url) && (
                  <a href={row.original_url} target="_blank" rel="noreferrer">
                    공식 원문 열기 ↗
                  </a>
                )}
                <label>
                  검수 메모
                  <textarea value={memo} maxLength="500" onChange={(e) => setMemo(e.target.value)} />
                </label>
                <div className="v-actions">
                  {Object.entries(decisionNames).map(([key, label]) => (
                    <button key={key} disabled={busy || !memo.trim()} onClick={() => decide(key)}>
                      {label}
                    </button>
                  ))}
                </div>
              </section>
              <section>
                <h2>결정 이력</h2>
                <ResponseState resource={history} />
                {history.data?.map((h) => (
                  <article key={h.id}>
                    <b>
                      {decisionNames[h.operator_decision] || { ACCEPTED: '좌표 채택', HELD: '보류' }[h.outcome]}
                    </b>
                    <p>
                      {h.reason} · {timeLabel(h.reviewed_at)}
                    </p>
                  </article>
                ))}
              </section>
            </>
          )}
        </>
      )}
    </div>
  );
}
