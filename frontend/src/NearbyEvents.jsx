import { Link, useLocation } from 'react-router';
import { closestEvents, dateLabel, displayPeriod } from './dates.js';
import { useEventQuery } from './use-event-query.js';

function AvailableDate({ date, label }) {
  return (
    <Link className="available-date" to={`/?date=${date}`}>
      <span>{label}</span>
      <strong><time dateTime={date}>{dateLabel(date)}</time></strong>
      <span className="link-chevron" aria-hidden="true" />
    </Link>
  );
}

export default function NearbyEvents({ date, calendar }) {
  const location = useLocation();
  const { result, retry } = useEventQuery('/api/events/closest-dates?date=' + date);
  if (!result) return <p className="suggestion-feedback" role="status">가까운 일정을 찾는 중이에요.</p>;
  if (result.error) {
    return (
      <div className="suggestion-feedback" role="alert">
        가까운 일정을 불러오지 못했어요.
        <button type="button" className="text-action" onClick={retry}>일정 다시 불러오기</button>
      </div>
    );
  }

  const events = result.data;
  if (!events.length) return null;
  const { previousEventDate, nextEventDate } = calendar || {};
  return (
    <section className="suggestions" aria-labelledby="suggestion-heading">
      <header>
        <h3 id="suggestion-heading">가까운 날짜의 행사</h3>
        <p>선택한 날과 행사 기간이 가까운 순서예요.</p>
      </header>
      <ul className="nearby-list">
        {closestEvents(date, events).map(({ event, daysApart, nearestDay }) => (
          <li key={event.id}>
            <Link className="nearby-event" state={{listKey:location.key,listUrl:location.pathname+location.search}} to={`/events/${event.id}?date=${date}`}>
              <time className="nearby-day" dateTime={nearestDay}>
                <span>{Number(nearestDay.slice(5, 7))}월</span>
                <strong>{Number(nearestDay.slice(8))}</strong>
              </time>
              <div className="nearby-copy">
                <h4>{event.title}</h4>
                <p>{displayPeriod(event)}</p>
              </div>
              <span className={`relative-day${daysApart > 0 ? ' future' : ''}`}>
                {daysApart > 0
                  ? `선택일 ${daysApart}일 뒤 시작`
                  : daysApart < 0
                    ? `선택일 ${-daysApart}일 전 종료`
                    : '선택일에 진행'}
              </span>
              <span className="link-chevron" aria-hidden="true" />
            </Link>
          </li>
        ))}
      </ul>
      {(previousEventDate || nextEventDate) && (
        <>
          <h3>행사가 있는 가까운 날짜</h3>
          <div className="available-dates">
            {previousEventDate && <AvailableDate date={previousEventDate} label="이전 행사일" />}
            {nextEventDate && <AvailableDate date={nextEventDate} label="다음 행사일" />}
          </div>
        </>
      )}
    </section>
  );
}
