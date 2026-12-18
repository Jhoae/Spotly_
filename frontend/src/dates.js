const seoulCalendar = new Intl.DateTimeFormat('en', {
  timeZone: 'Asia/Seoul',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
});

export function seoulDate(now = new Date()) {
  const parts = Object.fromEntries(seoulCalendar.formatToParts(now).map(({ type, value }) => [type, value]));
  return `${parts.year}-${parts.month}-${parts.day}`;
}

export function displayDate(date) {
  return date.replaceAll('-', '.');
}

export function displayPeriod({ startDate, endDate }) {
  return startDate === endDate ? displayDate(startDate) : `${displayDate(startDate)} – ${displayDate(endDate)}`;
}

const longDate = new Intl.DateTimeFormat('ko-KR', {
  timeZone: 'UTC', year: 'numeric', month: 'long', day: 'numeric', weekday: 'long',
});

export function isCalendarDate(date) {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(date) || date.startsWith('0000')) return false;
  const parsed = new Date(date);
  return Number.isFinite(parsed.getTime()) && parsed.toISOString().slice(0, 10) === date;
}

export function dateLabel(date) {
  return longDate.format(new Date(date));
}

export function closestEvents(date, events) {
  const selectedDay = Date.parse(date);
  return events.map((event) => {
    const nearestDay = date < event.startDate ? event.startDate : date > event.endDate ? event.endDate : date;
    const daysApart = (Date.parse(nearestDay) - selectedDay) / 86_400_000;
    return { event, nearestDay, daysApart };
  }).sort((a, b) =>
    Math.abs(a.daysApart) - Math.abs(b.daysApart) || b.daysApart - a.daysApart || a.event.id - b.event.id
  ).slice(0, 3);
}
