import { useEffect, useRef, useState } from 'react';
import { neighborhoods } from './EventFilters.jsx';

function nearbyLabel(coords, venues) {
  const { latitude, longitude, accuracy } = coords;
  function distance(point) {
    const north = (point.latitude - latitude) * 111320;
    const east = (point.longitude - longitude) * 111320 * Math.cos((latitude * Math.PI) / 180);
    return Math.hypot(north, east);
  }
  // 지명은 위치 오차를 포함해 기준점에서 도보 몇 분 거리인 경우에만 사용한다.
  function nearest(points) {
    let best,
      limit = 500 - accuracy;
    for (const point of points) {
      const meters = distance(point);
      if (meters <= limit) {
        best = point;
        limit = meters;
      }
    }
    return best;
  }
  const anchor = nearest(neighborhoods);
  if (anchor) return anchor.label.split(' · ').at(-1) + ' 근처';
  const district = nearest(venues)?.label.split(' · ')[0];
  return district && /^[가-힣]+구$/.test(district) ? district : '현재 위치 주변';
}

export function useHomeLocation(memberId, venues) {
  const [reading, setReading] = useState(null);
  const sequence = useRef(0);
  useEffect(() => {
    if (!memberId || !navigator.geolocation) return;
    let active = true,
      status;
    function refresh() {
      const current = ++sequence.current;
      setReading(null);
      if (status?.state !== 'granted') return;
      navigator.geolocation.getCurrentPosition(
        ({ coords }) => {
          if (active && sequence.current === current) setReading({ memberId, coords });
        },
        () => {
          if (active && sequence.current === current) setReading(null);
        },
        { maximumAge: 0, timeout: 12000 },
      );
    }
    navigator.permissions
      ?.query({ name: 'geolocation' })
      .then((permission) => {
        if (!active) return;
        status = permission;
        status.addEventListener('change', refresh);
        refresh();
      })
      .catch(() => {});
    return () => {
      active = false;
      status?.removeEventListener('change', refresh);
      setReading(null);
    };
  }, [memberId]);
  function onLocation(coords) {
    ++sequence.current;
    setReading(memberId && coords ? { memberId, coords } : null);
  }
  return {
    area: memberId && reading?.memberId === memberId ? nearbyLabel(reading.coords, venues) : null,
    onLocation,
  };
}
