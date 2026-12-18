import { useLayoutEffect, useRef, useState } from 'react';
import { Link, useLocation, useNavigationType } from 'react-router';
import { useVisitor } from './VisitorSession.jsx';

const scrollStorage = 'spotly.scroll-positions.v1';
const historyLimit = 50;

function readScrollPositions() {
  const navigation = performance.getEntriesByType('navigation')[0]?.type;
  if (navigation === 'reload' || navigation === 'back_forward') {
    try {
      const entries = JSON.parse(sessionStorage.getItem(scrollStorage) || '[]');
      return new Map(entries.slice(-historyLimit).filter(([key, y]) => typeof key === 'string' && Number.isFinite(y) && y >= 0));
    } catch { /* 저장할 수 없는 탭에서도 현재 문서 안에서 위치를 기억한다. */ }
  }
  return new Map();
}

export function ScrollMemory() {
  const loc = useLocation(),
    type = useNavigationType();
  const [positions] = useState(readScrollPositions);
  const previous = useRef(null);
  useLayoutEffect(() => {
    const key = loc.key,
      old = previous.current;
    previous.current = { key, path: loc.pathname };
    history.scrollRestoration = 'manual';
    let target = type === 'POP' ? positions.get(key) : undefined;
    if (target == null && loc.state?.restoreKey) target = positions.get(loc.state.restoreKey);
    if (target == null) target = old?.path === loc.pathname ? window.scrollY : 0;
    let pending = target > 0;
    function restore() {
      window.scrollTo(0, target);
      if (window.scrollY >= target - 1) pending = false;
    }
    restore();
    const observer = new ResizeObserver(() => {
      if (pending) restore();
    });
    observer.observe(document.body);
    function stop() {
      pending = false;
    }
    function save() {
      if (pending) return;
      positions.delete(key);
      positions.set(key, window.scrollY);
      if (positions.size > historyLimit) positions.delete(positions.keys().next().value);
    }
    function persist() {
      save();
      try {
        sessionStorage.setItem(scrollStorage, JSON.stringify([...positions]));
      } catch { /* 탭 저장소가 차 있어도 화면 이동은 계속한다. */ }
    }
    window.addEventListener('pagehide', persist);
    window.addEventListener('scroll', save, { passive: true });
    window.addEventListener('wheel', stop, { passive: true });
    window.addEventListener('touchstart', stop, { passive: true });
    return () => {
      observer.disconnect();
      window.removeEventListener('pagehide', persist);
      window.removeEventListener('scroll', save);
      window.removeEventListener('wheel', stop);
      window.removeEventListener('touchstart', stop);
    };
  }, [loc.key, loc.pathname, type, positions]);
  return null;
}
export function Brand({ to = '/' }) {
  return (
    <Link className="v-brand" to={to} aria-label="Spotly 홈">
      <i />
      Spotly
    </Link>
  );
}
export function VisitorAccountMenu() {
  const { member, identify } = useVisitor();
  return member ? (
    <Link className="v-btn" to="/me">
      {member.name}님
    </Link>
  ) : (
    <div className="v-actions">
      <button className="v-text" onClick={() => identify('', () => {})}>
        로그인
      </button>
      <button
        className="v-btn green"
        onClick={() => identify('', () => {}, true)}
      >
        회원가입
      </button>
    </div>
  );
}
