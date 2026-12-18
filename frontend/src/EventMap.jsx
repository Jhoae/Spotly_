import { useEffect, useMemo, useRef, useState } from 'react';
import { Link } from 'react-router';
import L from 'leaflet';
import 'leaflet/dist/leaflet.css';
import './event-map.css';

function groupByPoint(rows) {
  const groups = new Map();
  for (const row of rows) {
    if (!Number.isFinite(row.latitude) || !Number.isFinite(row.longitude)) continue;
    const key = row.latitude + ',' + row.longitude;
    if (!groups.has(key)) groups.set(key, { key, point: [row.latitude, row.longitude], events: [] });
    groups.get(key).events.push(row);
  }
  return [...groups.values()];
}

function venueLabel(group) {
  const venues = [...new Set(group.events.map((row) => row.venue).filter(Boolean))];
  return venues.join(' · ') || '행사장';
}

function StreetMap({ groups, center, radius, active, chosen, select }) {
  const host = useRef(null);
  const layers = useRef(null);
  const [tileError, setTileError] = useState(false);
  const lat = center?.latitude;
  const lng = center?.longitude;
  const centerLabel = center?.label;
  useEffect(() => {
    const map = L.map(host.current, { scrollWheelZoom: false, zoomControl: false, minZoom: 2, maxZoom: 19 });
    map.attributionControl.setPrefix(false);
    L.control.zoom({ position: 'bottomright', zoomInTitle: '확대', zoomOutTitle: '축소' }).addTo(map);
    L.control.scale({ imperial: false, position: 'bottomleft' }).addTo(map);
    const tiles = L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
      maxZoom: 19,
      referrerPolicy: 'strict-origin-when-cross-origin',
      attribution: '&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap contributors</a>',
    })
      .on('tileerror', () => setTileError(true))
      .addTo(map);
    setTileError(false);
    const markers = new Map();
    let bounds = L.latLngBounds(groups.map((group) => group.point));
    if (lat != null && lng != null) {
      const origin = [lat, lng];
      L.circle(origin, {
        radius,
        color: '#287a63',
        weight: 1.5,
        dashArray: '5 6',
        fillOpacity: 0.04,
        interactive: false,
      }).addTo(map);
      bounds = L.latLng(origin).toBounds(radius * 2);
      const label = document.createElement('span');
      label.textContent = centerLabel || '검색 중심';
      L.circleMarker(origin, { radius: 6, color: 'white', weight: 3, fillColor: '#276fba', fillOpacity: 1 })
        .bindTooltip(label)
        .addTo(map);
    }
    function fit() {
      map.fitBounds(bounds, { padding: [30, 36], maxZoom: 16, animate: false });
    }
    fit();
    groups.forEach((group, i) => {
      const label = venueLabel(group);
      const face = document.createElement('span');
      face.className = 'venue-pin-face';
      face.textContent = String(i + 1);
      const marker = L.marker(group.point, {
        icon: L.divIcon({ html: face, className: 'venue-pin', iconSize: [32, 36], iconAnchor: [16, 36] }),
        title: label + ' · 행사 ' + group.events.length + '건',
        alt: label,
      }).addTo(map);
      const el = marker.getElement();
      el.dataset.pin = group.events.map((e) => e.id).join(' ');
      el.setAttribute('aria-label', marker.options.title);
      const tip = document.createElement('span');
      tip.textContent = label;
      marker.bindTooltip(tip, { direction: 'top', offset: [0, -36] });
      const choose = () => select(group.events[0].id);
      marker.on('click', choose);
      el.addEventListener('keydown', (event) => {
        if (event.key === 'Enter' || event.key === ' ') {
          event.preventDefault();
          event.stopPropagation();
          choose();
        }
      });
      markers.set(group.key, marker);
    });
    layers.current = { map, markers, fit, tiles };
    const observer = new ResizeObserver(() => map.invalidateSize());
    observer.observe(host.current);
    return () => {
      observer.disconnect();
      layers.current = null;
      map.remove();
    };
  }, [groups, lat, lng, centerLabel, radius, select]);

  useEffect(() => {
    const { map, markers } = layers.current;
    for (const [key, marker] of markers) {
      const selected = key === active?.key;
      marker.getElement().setAttribute('aria-pressed', String(selected));
      marker.setZIndexOffset(selected ? 500 : 0);
      if (selected && chosen != null) {
        map.panInside(marker.getLatLng(), { padding: [40, 55], animate: false });
        marker.openTooltip();
      } else marker.closeTooltip();
    }
  }, [active, chosen, groups, lat, lng, centerLabel, radius]);

  return (
    <div className="street-shell">
      <div ref={host} role="region" aria-label="행사장 거리 지도" className="street-map" />
      <button className="map-fit" onClick={() => layers.current.fit()}>
        전체 보기
      </button>
      {center && <span className="map-origin">{center.key === 'device' ? '내 위치' : '검색 중심'}</span>}
      {tileError && (
        <div className="map-error" role="status">
          배경 지도를 불러오지 못했어요.{' '}
          <button
            onClick={() => {
              setTileError(false);
              layers.current.tiles.redraw();
            }}
          >
            다시 시도
          </button>
        </div>
      )}
    </div>
  );
}

export default function EventMap({ rows, center, radius, back }) {
  const groups = useMemo(() => groupByPoint(rows), [rows]);
  const [chosen, select] = useState(null);
  const list = useRef(null);
  const item = rows.find((r) => r.id === chosen) || groups[0]?.events[0];
  const active = groups.find((g) => g.events.some((e) => e.id === item?.id));
  useEffect(() => {
    if (chosen == null || !list.current) return;
    const box = list.current;
    const button = box.querySelector('[aria-pressed="true"]');
    if (!button) return;
    const row = button.getBoundingClientRect();
    const frame = box.getBoundingClientRect();
    if (row.top < frame.top) box.scrollTop += row.top - frame.top;
    if (row.bottom > frame.bottom) box.scrollTop += row.bottom - frame.bottom;
  }, [chosen]);
  if (!groups.length && !center) return rows.length ? <p>위치가 확인된 행사장이 없어요.</p> : null;
  const groupNumbers = new Map(groups.map((g, i) => [g.key, i + 1]));
  return (
    <div className="venue-explorer">
      <aside className="venue-sidebar">
        <div className="venue-summary">
          <strong>행사장 {groups.length}곳</strong>
          <span>{center ? '반경 ' + radius / 1000 + 'km' : '전체 지역'}</span>
        </div>
        <div className="venue-list" ref={list} aria-label="지도 행사 목록">
          {rows.map((r) => (
            <button
              key={r.id}
              data-map-card={r.id}
              aria-pressed={item?.id === r.id}
              onClick={() => select(r.id)}
            >
              <span className="venue-number">{groupNumbers.get(r.latitude + ',' + r.longitude) || '–'}</span>
              <span>
                <strong>{r.title}</strong>
                <small>
                  {r.venue || '장소 확인 필요'}
                  {r.meters != null && ' · ' + Math.round(r.meters).toLocaleString() + 'm'}
                </small>
              </span>
            </button>
          ))}
        </div>
      </aside>
      <div className="venue-canvas">
        <StreetMap {...{ groups, center, radius, active, chosen, select }} />
        {item && (
          <div className="venue-detail">
            <div>
              <strong>{item.venue || '장소 확인 필요'}</strong>
              {active?.events.length > 1 && <small> · 행사 {active.events.length}건</small>}
              {active?.events.length > 1 ? (
                <select
                  value={item.id}
                  aria-label="이 위치의 행사 선택"
                  onChange={(e) => select(active.events[e.target.selectedIndex].id)}
                >
                  {active.events.map((r) => (
                    <option key={r.id} value={r.id}>
                      {r.title}
                    </option>
                  ))}
                </select>
              ) : (
                <p>
                  {item.title}
                  {!active && ' · 좌표 미제공'}
                </p>
              )}
            </div>
            <Link to={'/events/' + item.id + (back.date ? '?date=' + back.date : '')} state={back}>
              상세 보기 →
            </Link>
          </div>
        )}
      </div>
    </div>
  );
}
