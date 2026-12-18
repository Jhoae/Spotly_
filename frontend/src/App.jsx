import { useState } from 'react';
import { Routes, Route, Link, NavLink, Navigate, useLocation, useParams } from 'react-router';
import { Brand, VisitorAccountMenu, ScrollMemory } from './VisitorLayout.jsx';
import Explore from './Explore.jsx';
import EventPage from './EventPage.jsx';
import { MemberPage, OperatorPage, BookingBurstPage } from './AccountPages.jsx';
import './visitor.css';
import './official.css';

function LegacyLink() {
  const { '*': path } = useParams(),
    { search } = useLocation();
  const dest = { schedule: '/schedule', map: '/map', me: '/me', admin: '/operator/venues' }[path] || '/';
  return <Navigate replace to={dest + search} />;
}
function Detail() {
  const { eventId } = useParams();
  return <EventPage key={eventId} />;
}
export default function App() {
  const loc = useLocation();
  const [device, setDevice] = useState(() => {
    try {
      return JSON.parse(sessionStorage.getItem('spotly.location'));
    } catch {
      return null;
    }
  });
  function keepDevice(place) {
    setDevice(place);
    sessionStorage.setItem('spotly.location', JSON.stringify(place));
  }
  const explore = (view) => <Explore key={view} view={view} device={device} setDevice={keepDevice} />;
  const search = loc.pathname === '/' || ['/map', '/schedule'].includes(loc.pathname) ? loc.search : '';
  const homeQuery = new URLSearchParams(search);
  homeQuery.delete('date');
  return (
    <div className="visitor">
      <ScrollMemory />
      <a className="skip-link" href="#main">
        본문으로 이동
      </a>
      <header className="v-header">
        <div className="v-wrap">
          <Brand />
          <nav aria-label="방문자 메뉴">
            <NavLink end to={'/?' + homeQuery}>
              홈
            </NavLink>
            <NavLink to={'/schedule' + search}>날짜별 일정</NavLink>
            <NavLink to={'/map' + search}>내 주변 지도</NavLink>
            <NavLink to="/me">마이페이지</NavLink>
          </nav>
          <VisitorAccountMenu />
        </div>
      </header>
      <main id="main">
        <Routes>
          <Route
            path="/"
            element={
              new URLSearchParams(loc.search).has('date') ? (
                <Navigate replace to={'/schedule' + loc.search} />
              ) : (
                explore('home')
              )
            }
          />
          <Route path="/schedule" element={explore('schedule')} />
          <Route path="/map" element={explore('map')} />
          <Route path="/events/:eventId" element={<Detail />} />
          <Route path="/me" element={<MemberPage />} />
          <Route path="/operator/venues" element={<OperatorPage />} />
          <Route path="/operator/booking-bursts" element={<BookingBurstPage />} />
          <Route path="/demo/*" element={<LegacyLink />} />
          <Route
            path="*"
            element={
              <div className="v-wrap official">
                <h1>페이지를 찾을 수 없어요</h1>
                <Link to="/">홈으로</Link>
              </div>
            }
          />
        </Routes>
      </main>
      <footer className="v-footer">
        <div className="v-wrap">
          <Brand />
          <a
            href="https://data.seoul.go.kr/dataList/OA-15486/S/1/datasetView.do"
            target="_blank"
            rel="noreferrer"
          >
            행사 자료 · 서울특별시 열린데이터광장 ↗
          </a>
        </div>
      </footer>
    </div>
  );
}
