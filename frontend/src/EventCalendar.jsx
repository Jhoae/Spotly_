import { useLayoutEffect, useRef, useState } from 'react';
import { calendarPath } from './api.js';
import { seoulDate } from './dates.js';
import { useEventQuery } from './use-event-query.js';
import './calendar.css';

const weekdays = ['일', '월', '화', '수', '목', '금', '토'];

function asUtcDate(iso) {
  return new Date(`${iso}T00:00:00Z`);
}

function toIso(date) {
  const year = date.getUTCFullYear();
  return year >= 1 && year <= 9999 ? date.toISOString().slice(0, 10) : null;
}

function daysInMonth(date) {
  const end = new Date(date);
  end.setUTCMonth(end.getUTCMonth() + 1, 0);
  return end.getUTCDate();
}

function shiftMonth(iso, amount) {
  const date = asUtcDate(iso);
  const day = date.getUTCDate();
  date.setUTCMonth(date.getUTCMonth() + amount, 1);
  date.setUTCDate(Math.min(day, daysInMonth(date)));
  return toIso(date);
}

function OtherMonth({ month, filters, children }) {
  const { result, retry } = useEventQuery(calendarPath(month, filters));
  return children(result, retry);
}

export default function EventCalendar({ date, filters, onSelect, onClose, initialMonthResult, retryInitialMonth }) {
  const dialogRef = useRef(null);
  const focusAfterKey = useRef(false);
  const [cursor, setCursor] = useState(date);
  const today = seoulDate();
  const month = cursor.slice(0, 7);
  const first = asUtcDate(`${month}-01`);
  const monthTitle = `${first.getUTCFullYear()}년 ${first.getUTCMonth() + 1}월`;
  const previous = shiftMonth(cursor, -1);
  const next = shiftMonth(cursor, 1);

  useLayoutEffect(() => {
    const dialog = dialogRef.current;
    const opener = document.activeElement;
    dialog.showModal();
    dialog.querySelector('[tabindex="0"]')?.focus();
    return () => {
      dialog.close();
      // 새 날짜에 행사가 있으면 빈 화면의 열기 버튼은 사라진다.
      const fallback = () => document.getElementById('event-date')?.focus({ preventScroll: true });
      if (opener?.isConnected && opener !== document.body) opener.focus({ preventScroll: true });
      else fallback();
      requestAnimationFrame(() => {
        if (document.activeElement === document.body && !opener?.isConnected) fallback();
      });
    };
  }, []);

  useLayoutEffect(() => {
    if (focusAfterKey.current) {
      dialogRef.current.querySelector('[tabindex="0"]')?.focus();
      focusAfterKey.current = false;
    }
  }, [cursor]);

  function select(iso) {
    onSelect(iso);
    onClose();
  }

  function moveByKey(event, iso) {
    const day = asUtcDate(iso);
    const offsets = {
      ArrowLeft: -1, ArrowRight: 1, ArrowUp: -7, ArrowDown: 7,
      Home: -day.getUTCDay(), End: 6 - day.getUTCDay(),
    };
    let target;
    if (Object.hasOwn(offsets, event.key)) {
      day.setUTCDate(day.getUTCDate() + offsets[event.key]);
      target = toIso(day);
    } else if (event.key === 'PageUp' || event.key === 'PageDown') {
      target = shiftMonth(iso, event.key === 'PageUp' ? -1 : 1);
    } else {
      return;
    }
    event.preventDefault();
    if (target && target !== cursor) {
      focusAfterKey.current = true;
      setCursor(target);
    }
  }

  function renderDays(result, retry) {
    const startWeekday = first.getUTCDay();
    const count = daysInMonth(first);
    const events = result?.data?.events;
    return (
      <>
        <div className="calendar-grid" role="group" aria-label={monthTitle}>
          {weekdays.map((name) => <span key={name} className="calendar-weekday" aria-hidden="true">{name}</span>)}
          {Array.from({ length: startWeekday }, (_, index) => <span key={`blank-${index}`} aria-hidden="true" />)}
          {Array.from({ length: count }, (_, index) => {
            const day = index + 1;
            const iso = `${month}-${String(day).padStart(2, '0')}`;
            const weekday = weekdays[(startWeekday + index) % 7];
            const hasEvents = events?.some((event) => event.startDate <= iso && iso <= event.endDate);
            return (
              <button key={iso} type="button" className={`calendar-day${hasEvents ? ' has-events' : ''}`}
                aria-label={`${monthTitle} ${day}일 ${weekday}요일${hasEvents ? ', 행사 있음' : ''}`}
                aria-pressed={iso === date} aria-current={iso === today ? 'date' : undefined}
                tabIndex={iso === cursor ? 0 : -1} onKeyDown={(event) => moveByKey(event, iso)}
                onClick={() => select(iso)}>{day}</button>
            );
          })}
        </div>
        <footer className="calendar-footer">
          {result?.error ? (
            <span className="calendar-fetch-error" role="status">행사 표시를 불러오지 못했어요. <button type="button" onClick={retry}>다시 시도</button></span>
          ) : (
            <span className="calendar-legend" role="status">
              {!events && '행사 날짜 확인 중…'}
              {events?.length === 0 && '이달은 등록된 행사가 없어요.'}
              {events?.length > 0 && <><i aria-hidden="true" /> 행사 있는 날</>}
            </span>
          )}
          <button type="button" className="calendar-today" onClick={() => select(today)}>오늘 선택</button>
        </footer>
      </>
    );
  }

  return (
    <dialog ref={dialogRef} className="event-calendar" aria-labelledby="calendar-label"
      onCancel={(event) => { event.preventDefault(); onClose(); }}
      onClick={(event) => { if (event.target === event.currentTarget) onClose(); }}>
      <div className="calendar-panel">
        <header className="calendar-heading">
          <h2 id="calendar-label">행사 날짜 선택</h2>
          <button type="button" className="calendar-icon-button calendar-dismiss" aria-label="달력 닫기" onClick={onClose}>
            <span aria-hidden="true" />
          </button>
        </header>
        <div className="calendar-month">
          <h3 aria-live="polite">{monthTitle}</h3>
          <div className="calendar-controls">
            <button type="button" className="calendar-icon-button" aria-label="이전 달" disabled={!previous} onClick={() => setCursor(previous)}><span className="calendar-arrow previous" aria-hidden="true" /></button>
            <button type="button" className="calendar-icon-button" aria-label="다음 달" disabled={!next} onClick={() => setCursor(next)}><span className="calendar-arrow" aria-hidden="true" /></button>
          </div>
        </div>
        {month === date.slice(0, 7)
          ? renderDays(initialMonthResult, retryInitialMonth)
          : <OtherMonth month={month} filters={filters}>{renderDays}</OtherMonth>}
      </div>
    </dialog>
  );
}
