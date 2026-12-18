import { useEffect, useRef, useState } from 'react';
import { useEventQuery } from './use-event-query.js';

export const defaultFilters = { center: null, radius: 1000, category: '', fee: 'ALL' };

export const neighborhoods = [
  { key: 'seocho', label: '서초동 · 한전아트센터', latitude: 37.4856046634033, longitude: 127.028078834421 },
  { key: 'seocho-station', label: '서초동 · 서초역', latitude: 37.4919, longitude: 127.0078 },
  { key: 'bangbae', label: '방배동 · 방배역', latitude: 37.481469, longitude: 126.997627 },
];

export default function EventFilters({ filters, onChange, onLocation, venues = [] }) {
  const { center, radius, category, fee } = filters;
  const categories = useEventQuery('/api/events/categories');
  const [message, setMessage] = useState('');
  const requestId = useRef(0);
  useEffect(
    () => () => {
      requestId.current += 1;
    },
    [],
  );

  function choose(key) {
    requestId.current += 1;
    setMessage('');
    onChange({ center: [...neighborhoods, ...venues].find((place) => place.key === key) ?? null });
  }

  function reset(event) {
    event.preventDefault();
    requestId.current += 1;
    setMessage('');
    onChange(defaultFilters);
  }

  function locate() {
    const id = ++requestId.current;
    if (!navigator.geolocation) {
      setMessage('이 브라우저에서는 위치를 찾을 수 없어요. 동네를 선택해 주세요.');
      return;
    }
    setMessage('현재 위치를 확인하고 있어요.');
    navigator.geolocation.getCurrentPosition(
      ({ coords }) => {
        if (id !== requestId.current) return;
        onLocation(coords);
        onChange({
          center: {
            key: 'device',
            label: '내 현재 위치',
            latitude: coords.latitude,
            longitude: coords.longitude,
          },
        });
        setMessage('');
      },
      (error) => {
        if (id !== requestId.current) return;
        onLocation(null);
        if (error.code === 1) {
          setMessage('위치 권한이 꺼져 있어요. 동네를 선택해 주세요.');
        } else if (error.code === 3) {
          setMessage('위치 확인 시간이 초과됐어요. 다시 시도하거나 동네를 선택해 주세요.');
        } else {
          setMessage('브라우저에서 현재 위치를 가져올 수 없어요. 동네를 선택해 주세요.');
        }
      },
      { timeout: 15000, maximumAge: 0 },
    );
  }

  return (
    <form id="location-search" onReset={reset}>
      <fieldset className="location-filter">
        <legend>행사 검색 조건</legend>
        <div className="location-controls">
          <button className="button button-outline" type="button" onClick={locate}>
            내 현재 위치 사용
          </button>
          <div className="location-field">
            <label htmlFor="location-center">동네 선택</label>
            <select id="location-center" value={center?.key ?? ''} onChange={(e) => choose(e.target.value)}>
              <option value="">전체 지역</option>
              {center?.key === 'device' && <option value="device">내 현재 위치</option>}
              <optgroup label="동네 기준점">
                {neighborhoods.map((place) => (
                  <option key={place.key} value={place.key}>
                    {place.label}
                  </option>
                ))}
              </optgroup>
              {venues.length > 0 && (
                <optgroup label="검수된 행사장 주변">
                  {venues.map((place) => (
                    <option key={place.key} value={place.key}>
                      {place.label}
                    </option>
                  ))}
                </optgroup>
              )}
            </select>
          </div>
          <div className="location-field">
            <label htmlFor="location-radius">반경</label>
            <select
              id="location-radius"
              disabled={!center}
              value={radius}
              onChange={(e) => onChange({ radius: Number(e.target.value) })}
            >
              {[1000, 3000, 5000].map((m) => (
                <option key={m} value={m}>
                  {m / 1000}km
                </option>
              ))}
            </select>
          </div>
          <div className="location-field">
            <label htmlFor="event-category">카테고리</label>
            <select
              id="event-category"
              value={category}
              onChange={(e) => onChange({ category: e.target.value })}
            >
              <option value="">전체 카테고리</option>
              {category && !categories.result?.data?.includes(category) && <option>{category}</option>}
              {categories.result?.data?.map((name) => (
                <option key={name}>{name}</option>
              ))}
            </select>
          </div>
          <div className="location-field">
            <label htmlFor="event-fee">요금</label>
            <select id="event-fee" value={fee} onChange={(e) => onChange({ fee: e.target.value })}>
              <option value="ALL">전체 요금</option>
              <option value="FREE">무료</option>
              <option value="PAID">유료</option>
            </select>
          </div>
        </div>
        {categories.result?.error && (
          <p role="alert">
            카테고리를 불러오지 못했어요.{' '}
            <button type="button" onClick={categories.retry}>
              다시 불러오기
            </button>
          </p>
        )}
        {message && <p role="status">{message}</p>}
      </fieldset>
    </form>
  );
}
