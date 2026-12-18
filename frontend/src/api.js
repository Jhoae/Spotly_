export class ApiError extends Error {
  constructor(status) {
    super(`행사 API 응답 오류 (${status})`);
    this.status = status;
  }
}

export async function request(path, signal) {
  const response = await fetch(path, { signal });
  if (!response.ok) {
    throw new ApiError(response.status);
  }
  return response.json();
}

function searchParams(initial, { center, radius, category, fee } = {}) {
  const params = new URLSearchParams(initial);
  if (center) {
    params.set('latitude', center.latitude);
    params.set('longitude', center.longitude);
    params.set('radiusMeters', radius);
  }
  if (category) params.set('category', category);
  if (fee && fee !== 'ALL') params.set('fee', fee);
  return params;
}

export function eventsPath(date, filters) {
  const path = filters?.center ? '/api/events/nearby' : '/api/events';
  return `${path}?${searchParams({ date }, filters)}`;
}

export function calendarPath(month, filters) {
  return `/api/events/calendar?${searchParams({ month }, filters)}`;
}

export function eventPath(id) {
  return `/api/events/${encodeURIComponent(id)}`;
}
