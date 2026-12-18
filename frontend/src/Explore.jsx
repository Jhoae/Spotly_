import { lazy, Suspense, useEffect, useState } from 'react';
import { Link, useLocation, useSearchParams } from 'react-router';
import EventFilters, { neighborhoods } from './EventFilters.jsx';
import NearbyEvents from './NearbyEvents.jsx';
import { useHomeLocation } from './use-home-location.js';
import { useVisitor } from './VisitorSession.jsx';
import { useSavedEvents } from './use-saved-events.js';
import EventCalendar from './EventCalendar.jsx';
import { calendarPath } from './api.js';
import { useEventQuery } from './use-event-query.js';
import { dateLabel, isCalendarDate, seoulDate } from './dates.js';
import { useResource, eventFee, safeLink } from './activity.js';
import fallback from './assets/event-placeholder.svg';

export function Photo({ src, title, eager = false }) {
  const official = safeLink(src);
  return (
    <img
      key={official || fallback}
      loading={eager ? 'eager' : 'lazy'}
      referrerPolicy="no-referrer"
      src={official || fallback}
      alt={official ? title + ' 공식 이미지' : '문화행사 공통 이미지'}
      onError={(e) => {
        if (!e.currentTarget.src.endsWith(fallback)) {
          e.currentTarget.src = fallback;
          e.currentTarget.alt = '문화행사 공통 이미지';
        }
      }}
    />
  );
}

function useSeoulDay() {
  const [day, setDay] = useState(seoulDate);
  useEffect(() => {
    let timer;
    function refresh() {
      clearTimeout(timer);
      const now = new Date();
      const date = seoulDate(now);
      setDay(date);
      const midnight = Date.parse(offset(date, 1) + 'T00:00:00+09:00');
      timer = setTimeout(refresh, midnight - now.getTime());
    }
    refresh();
    document.addEventListener('visibilitychange', refresh);
    window.addEventListener('pageshow', refresh);
    return () => {
      clearTimeout(timer);
      document.removeEventListener('visibilitychange', refresh);
      window.removeEventListener('pageshow', refresh);
    };
  }, []);
  return day;
}

function RecentViews({ back, upcoming, today }) {
  const ranking = useResource('/api/events/recent-views', today);
  const [page, setPage] = useState(0);
  const active = (ranking.data || []).filter((row) => row.end_date >= today);
  const count = active.length;
  const current = count ? page % count : 0;
  const event = count ? active[current] : upcoming;
  const status = ranking.error ? '조회 순위를 불러오지 못했어요.' :
    ranking.data ? '아직 조회 기록이 없어요.' : '조회 순위를 확인하고 있어요.';
  return (
    <aside className="spotlight" aria-label="주목할 행사">
      {!count && (
        <div className="spotlight-status" data-testid="recent-views" role="status">
          {status}
          {ranking.error && <button onClick={ranking.retry}>다시 시도</button>}
        </div>
      )}
      {event && (
        <div className="spotlight-feature" data-testid={count ? 'recent-views' : undefined}>
          <Link to={'/events/' + event.id} state={back} aria-label={event.title + ' 상세 보기'}>
            <Photo src={event.image_url} title={event.title} eager />
            <div className="spotlight-copy" aria-live="polite">
              <strong>{count ? '최근 7일 조회 ' + (current + 1) + '위' : '다가오는 행사'}</strong>
              <h2>{event.title}</h2>
              <p>{event.start_date}{event.end_date !== event.start_date && ' – ' + event.end_date}</p>
              <p>{event.venue || '장소 확인 필요'}</p>
              <span>상세 보기 <span aria-hidden="true">→</span></span>
            </div>
          </Link>
          {count > 1 && (
            <div className="spotlight-controls">
              <span>{current + 1} / {count}</span>
              <button aria-label="이전 행사" onClick={() => setPage((current + count - 1) % count)}>←</button>
              <button aria-label="다음 행사" onClick={() => setPage((current + 1) % count)}>→</button>
            </div>
          )}
        </div>
      )}
    </aside>
  );
}
export function ResponseState({ resource, empty = '조건에 맞는 행사가 없어요.' }) {
  if (resource.error)
    return (
      <div className="response" role="alert">
        {resource.error.message} <button onClick={resource.retry}>다시 시도</button>
      </div>
    );
  if (resource.data == null)
    return (
      <p className="response" role="status">
        불러오는 중이에요.
      </p>
    );
  return resource.data.length === 0 ? <p className="response">{empty}</p> : null;
}
function offset(day, n) {
  return new Date(Date.parse(day) + n * 86400000).toISOString().slice(0, 10);
}
export function weekend(day) {
  const weekday = new Date(day).getUTCDay();
  const sat = offset(day, weekday === 0 ? -1 : 6 - weekday);
  return [sat, offset(sat, 1)];
}
function detailLink(id, date) {
  return '/events/' + id + (date ? '?date=' + date : '');
}
function Card({ row, back, favorites }) {
  return (
    <article className="tile-box">
      <Link className="event-tile" data-card={row.id} to={detailLink(row.id, back.date)} state={back}>
        <Photo src={row.image_url} title={row.title} />
        <div>
          <small>{[row.category, row.district].filter(Boolean).join(' · ')}</small>
          <h3>{row.title}</h3>
          <p>
            {row.start_date} – {row.end_date}
          </p>
          <p>{row.venue || '장소 확인 필요'}</p>
          <strong>
            {eventFee(row.fee, row.fee_text)}
            {row.meters != null && ' · ' + Math.round(row.meters).toLocaleString() + 'm'}
          </strong>
        </div>
      </Link>
      <button
        className="heart"
        aria-label={row.title + (favorites.contains(row.id) ? ' 저장 해제' : ' 저장')}
        aria-pressed={favorites.contains(row.id)}
        disabled={favorites.disabled}
        onClick={() => favorites.toggle(row.id)}
      >
        {favorites.contains(row.id) ? '♥' : '♡'}
      </button>
    </article>
  );
}
const EventMap = lazy(() => import('./EventMap.jsx'));

function RadiusMap(props) {
  return (
    <Suspense fallback={<p role="status">지도를 여는 중이에요.</p>}>
      <EventMap {...props} />
    </Suspense>
  );
}
export default function Explore({ view, device, setDevice }) {
  const [params, setParams] = useSearchParams(),
    loc = useLocation();
  const [term, setTerm] = useState(params.get('q') || ''),
    [open, setOpen] = useState(false),
    [limit, setLimit] = useState(9);

  const today = useSeoulDay();
  const day = params.get('date');
  const when = params.get('when');
  const home = view === 'home',
    map = view === 'map';
  const place = params.get('place');
  const places = useResource('/api/events/places');
  const { member } = useVisitor();
  const { area: homeArea, onLocation } = useHomeLocation(home ? member?.id : null, places.data || []);
  const center =
    place === 'device' ? device : [...neighborhoods, ...(places.data || [])].find((n) => n.key === place);
  const radius = [1000, 3000, 5000].includes(Number(params.get('radius')))
    ? Number(params.get('radius'))
    : 1000;
  const fee = ['PAID', 'FREE'].includes(params.get('fee')) ? params.get('fee') : 'ALL';
  const category = params.get('category') || '';
  const filters = { center, radius, fee, category };
  function update(fields) {
    const next = new URLSearchParams(params);
    for (const [k, v] of Object.entries(fields)) {
      if (v) next.set(k, v);
      else next.delete(k);
    }
    setParams(next);
    setLimit(9);
  }
  function changeFilters(changes) {
    const next = { ...filters, ...changes };
    if (next.center?.key === 'device') setDevice(next.center);
    update({
      place: next.center?.key,
      radius: next.radius,
      fee: next.fee === 'ALL' ? '' : next.fee,
      category: next.category,
    });
  }
  const singleDay = when !== 'today' && isCalendarDate(day) ? day : today;
  const showMonthAhead = !when && !day && (home || map);
  const range = when === 'weekend' ? weekend(today) : [singleDay, showMonthAhead ? offset(today, 29) : singleDay];
  const selected = range[0];
  const query = new URLSearchParams({
    first: range[0],
    last: range[1],
    term: params.get('q') || '',
    fee,
    category,
  });
  if (center) {
    query.set('latitude', center.latitude);
    query.set('longitude', center.longitude);
    query.set('radiusMeters', radius);
  }
  const missingCenter = Boolean(place && !center);
  const results = useResource(missingCenter ? null : '/api/events/discover?' + query);
  const canShowNotices = !map && !place && !category && fee === 'ALL';
  const notices = useResource(
    canShowNotices ? '/api/events/unconfirmed-schedules?' + new URLSearchParams({ term: params.get('q') || '' }) : null,
  );
  const previewQuery = new URLSearchParams(query);
  previewQuery.set('first', selected);
  previewQuery.set('last', selected);
  const dayPreview = useResource(
    home && !missingCenter && previewQuery.toString() !== query.toString()
      ? '/api/events/discover?' + previewQuery
      : null,
  );
  const preview = previewQuery.toString() === query.toString() ? results : dayPreview;
  const favorites = useSavedEvents(results.retry);
  const month = useEventQuery(calendarPath(selected.slice(0, 7), filters));
  const rows = results.data || [],
    popular = rows
      .filter((e) => e.saves >= 2)
      .sort((a, b) => b.saves - a.saves || a.id - b.id)
      .slice(0, 3);
  const title = home
    ? popular.length
      ? '지금 뜨는 행사'
      : '다가오는 행사'
    : map
      ? '내 주변 지도'
      : '날짜별 일정';
  const featured = home
    ? rows
        .filter((r) => !popular.some((p) => p.id === r.id))
        .sort(
          (a, b) =>
            (a.start_date < range[0] ? range[0] : a.start_date).localeCompare(
              b.start_date < range[0] ? range[0] : b.start_date,
            ) ||
            a.end_date.localeCompare(b.end_date) ||
            a.id - b.id,
        )
    : rows;
  const back = {
    listKey: loc.key,
    listUrl: loc.pathname + loc.search,
    date: range[0] === range[1] ? range[0] : null,
  };
  const placeName = center?.key === 'device' ? '현재 위치 주변' : center?.label;
  const dest = (path, fields = {}) => {
    const q = new URLSearchParams(params);
    for (const [k, v] of Object.entries(fields)) {
      if (v) q.set(k, v);
      else q.delete(k);
    }
    return path + '?' + q;
  };
  const datePicker = (
    <>
      <button id="event-date" className="v-btn" onClick={() => setOpen(true)} aria-haspopup="dialog">
        {when === 'weekend' ? range.map(dateLabel).join(' – ') : dateLabel(selected)} ▾
      </button>
      {open && (
        <EventCalendar
          date={selected}
          filters={filters}
          initialMonthResult={month.result}
          retryInitialMonth={month.retry}
          onClose={() => setOpen(false)}
          onSelect={(d) => {
            update({ date: d, when: null });
            setOpen(false);
          }}
        />
      )}
    </>
  );
  return (
    <>
      <section className={home ? 'v-hero' : 'compact-head'}>
        <div className="v-wrap discover-intro">
          <div>
            {!home && placeName && <small>{placeName}</small>}
            {home ? (
              <h1>
                이번 주말, <br />
                <em>{homeArea ? homeArea + '에서' : '어디로'}</em> {homeArea ? '뭐 할까?' : '갈까요?'}
              </h1>
            ) : (
              <h1>{title}</h1>
            )}
            <form
              className="find-form"
              onSubmit={(e) => {
                e.preventDefault();
                update({ q: term.trim() });
              }}
            >
              <input
                value={term}
                maxLength="200"
                onChange={(e) => setTerm(e.target.value)}
                aria-label="행사 검색"
                placeholder="동네, 행사명, 장르 검색"
              />
              <button className="v-btn coral">검색</button>
            </form>
            <div className="v-actions quick">
              <button
                aria-pressed={params.get('when') === 'today'}
                onClick={() => update({ when: 'today', date: null })}
              >
                오늘
              </button>
              <button
                aria-pressed={params.get('when') === 'weekend'}
                onClick={() => update({ when: 'weekend', date: null })}
              >
                이번 주말
              </button>
              <button
                aria-pressed={fee === 'FREE'}
                onClick={() => update({ fee: fee === 'FREE' ? null : 'FREE' })}
              >
                무료
              </button>
            </div>
          </div>
          {home && <RecentViews key={today} today={today} back={back} upcoming={rows.find((row) => row.end_date >= today)} />}
        </div>
      </section>
      <div className="v-wrap official">
        <EventFilters
          onLocation={onLocation}
          filters={filters}
          venues={places.data || []}
          onChange={changeFilters}
        />
        {places.error && (
          <div className="response" role="alert">
            행사장 기준점을 불러오지 못했어요. <button onClick={places.retry}>기준점 다시 불러오기</button>
          </div>
        )}
        {!home && !map && datePicker}
        <section className="discovery-section">
          <header>
            <div>
              <small>
                {range.join(' — ')} · 서울 시간{placeName ? ' · ' + placeName : ''}
              </small>
              <h2>{home ? title : map ? (center ? '거리순 행사' : '행사장 지도') : '행사 일정'}</h2>
            </div>
            {home && <Link to={dest('/schedule')}>날짜별로 보기 ↗</Link>}
          </header>
          {home && popular.length > 0 && (
            <>
              <p>최근 7일간 두 명 이상이 저장한 행사 · 저장한 회원 수 순</p>
              <div className="event-grid">
                {popular.map((row) => (
                  <Card key={row.id} row={row} back={back} favorites={favorites} />
                ))}
              </div>
              {featured.length > 0 && <h2 className="preview-title">다가오는 행사</h2>}
            </>
          )}
          {missingCenter ? (
            <p className="response">현재 위치를 다시 확인하거나 동네를 선택해 주세요.</p>
          ) : canShowNotices && results.data?.length === 0 && !notices.data && !notices.error ? (
            <p className="response" role="status">일정 확인 중인 행사도 찾고 있어요.</p>
          ) : (
            <ResponseState resource={results} />
          )}
          {view === 'schedule' && results.data?.length === 0 && (center || category || fee !== 'ALL') && (
            <button className="v-btn" type="reset" form="location-search">검색 조건 해제</button>
          )}
          {map && results.data ? (
            <RadiusMap rows={rows} center={center} radius={radius} back={back} />
          ) : (
            <>
              {favorites.saved.error && <ResponseState resource={favorites.saved} />}
              <div className="event-grid">
                {featured.slice(0, limit).map((row) => (
                  <Card key={row.id} row={row} back={back} favorites={favorites} />
                ))}
              </div>
              {featured.length > limit && (
                <button className="more" onClick={() => setLimit(limit + 12)}>
                  행사 더 보기 ({featured.length}건)
                </button>
              )}
            </>
          )}
        </section>
        {canShowNotices && (notices.error || notices.data?.length > 0) && (
          <section className="discovery-section" aria-labelledby="unconfirmed-heading">
            <header><h2 id="unconfirmed-heading">일정 확인 필요</h2></header>
            {notices.error ? <ResponseState resource={notices} /> : (
              <>
                <p>공식 자료에서 날짜를 확인할 수 없는 행사예요. 공식 원문에서 최신 일정을 확인해 주세요.</p>
                {notices.data.map(({ title, venue, originalUrl }) => (
                  <a className="preview-row" key={originalUrl} href={originalUrl} target="_blank"
                     rel="noopener noreferrer" aria-label={title + ' 공식 원문 보기 (새 창)'}>
                    <strong>{title}</strong><span>{venue && venue + ' · '}공식 원문 보기 ↗</span>
                  </a>
                ))}
              </>
            )}
          </section>
        )}
        {view === 'schedule' &&
          results.data?.length === 0 &&
          !center &&
          !category &&
          fee === 'ALL' &&
          !missingCenter &&
          !params.get('q') && <NearbyEvents date={selected} calendar={month.result?.data} />}
        {home && (
          <>
            <section className="discovery-section">
              <header>
                <h2>날짜별 일정</h2>
                {datePicker}
              </header>
              <div className="date-strip">
                {Array.from({ length: 7 }, (_, i) => offset(selected, i)).map((d) => (
                  <Link key={d} to={dest('/schedule', { date: d, when: null })}>
                    <small>{d.slice(5, 7)}월</small>
                    <b>{d.slice(-2)}</b>
                    <span>{'일월화수목금토'[new Date(d).getUTCDay()]}</span>
                  </Link>
                ))}
              </div>
              {!missingCenter && (
                <>
                  <h3 className="preview-title">{dateLabel(selected)} 일정</h3>
                  <ResponseState resource={preview} empty="이 날짜에 조건에 맞는 행사가 없어요." />
                  {preview.data?.slice(0, 3).map((r) => (
                    <Link className="preview-row" key={r.id} to={detailLink(r.id, selected)} state={back}>
                      <strong>{r.title}</strong>
                      <span>{r.venue || '장소 확인 필요'} ↗</span>
                    </Link>
                  ))}
                </>
              )}
            </section>
            <section className="discovery-section">
              <header>
                <h2>내 주변 지도</h2>
                <Link to={dest('/map')}>지도에서 보기 ↗</Link>
              </header>
              {!center ? (
                <p className="response">동네를 선택하거나 현재 위치를 사용해 가까운 행사장을 확인하세요.</p>
              ) : results.data && (
                <RadiusMap rows={rows} center={center} radius={radius} back={back} />
              )}
            </section>
          </>
        )}
      </div>
    </>
  );
}
