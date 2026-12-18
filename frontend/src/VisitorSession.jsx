import { createContext, useContext, useEffect, useRef, useState } from 'react';

import { clearAccess, saveAccess, storedAccess, visitorRequest } from './visitor-auth.js';
const Session = createContext(null);
export const useVisitor = () => useContext(Session);

export function VisitorSession({ children }) {
  const [member, setMember] = useState(null);
  const [checking, setChecking] = useState(() => Boolean(storedAccess()));
  const [expiresAt, setExpiresAt] = useState(null);
  const [auth, setAuth] = useState(null);
  const [notice, setNotice] = useState('');

  useEffect(() => {
    const access = storedAccess();
    if (!access) {
      setChecking(false);
      return;
    }
    const controller = new AbortController();
    visitorRequest('me', { token: access.accessToken, signal: controller.signal })
      .then((user) => {
        if (controller.signal.aborted) return;
        setMember(user);
        setExpiresAt(access.expiresAt);
      })
      .catch((error) => {
        if (controller.signal.aborted) return;
        if (error.status === 401) clearAccess();
        setNotice(
          error.status === 401
            ? '로그인이 만료됐어요. 다시 로그인해 주세요.'
            : '계정 정보를 확인하지 못했어요. 다시 로그인하거나 새로고침해 주세요.',
        );
      })
      .finally(() => {
        if (!controller.signal.aborted) setChecking(false);
      });
    return () => controller.abort();
  }, []);

  function logout() {
    clearAccess();
    setMember(null);
    setExpiresAt(null);
  }

  useEffect(() => {
    if (!expiresAt) return;
    function expire() {
      if (Date.now() >= Date.parse(expiresAt)) {
        logout();
        setNotice('로그인이 만료됐어요. 다시 로그인해 주세요.');
      }
    }
    const timer = setTimeout(expire, Math.max(0, Date.parse(expiresAt) - Date.now()));
    window.addEventListener('focus', expire);
    return () => {
      clearTimeout(timer);
      window.removeEventListener('focus', expire);
    };
  }, [expiresAt]);

  function identify(reason, action, signup = false) {
    if (member && storedAccess()) action(member.id);
    else setAuth({ reason, action, signup });
  }
  useEffect(() => {
    if (!notice) return;
    const timer = setTimeout(() => setNotice(''), 3500);
    return () => clearTimeout(timer);
  }, [notice]);
  const session = { member, identify, logout, notify: setNotice };
  return (
    <Session.Provider value={session}>
      {checking ? (
        <p className="v-wrap" role="status">
          로그인 정보를 확인하고 있어요.
        </p>
      ) : (
        children
      )}
      {auth && (
        <AuthDialog
          auth={auth}
          close={() => setAuth(null)}
          finish={(session) => {
            saveAccess(session);
            setMember(session.user);
            setExpiresAt(session.expiresAt);
            setAuth(null);
            auth.action(session.user.id);
          }}
        />
      )}
      {notice && (
        <div className="v-toast" role="status">
          {notice}
        </div>
      )}
    </Session.Provider>
  );
}

function AuthDialog({ auth, close, finish }) {
  const ref = useRef(null);
  const request = useRef(null);
  const [busy, setBusy] = useState(false);
  const [signup, setSignup] = useState(auth.signup);
  const [loginId, setLoginId] = useState('');
  const [secret, setSecret] = useState('');
  const [error, setError] = useState('');
  useEffect(() => {
    const dialog = ref.current;
    dialog.showModal();
    const old = document.body.style.overflow;
    document.body.style.overflow = 'hidden';
    return () => {
      request.current?.abort();
      dialog.close();
      document.body.style.overflow = old;
    };
  }, []);
  async function submit(e) {
    e.preventDefault();
    if (request.current) return;
    const controller = new AbortController();
    request.current = controller;
    setBusy(true);
    setError('');
    try {
      const input = { loginId: loginId.trim(), password: secret };
      const session = await visitorRequest(signup ? 'signup' : 'login', { input, signal: controller.signal });
      if (!controller.signal.aborted) finish(session);
    } catch (failure) {
      if (!controller.signal.aborted)
        setError(
          failure.status ? failure.message : '계정 서버에 연결할 수 없어요. 잠시 후 다시 시도해 주세요.',
        );
    } finally {
      request.current = null;
      if (!controller.signal.aborted) setBusy(false);
    }
  }
  return (
    <dialog
      ref={ref}
      className="visitor v-dialog"
      aria-labelledby="auth-title"
      onCancel={(e) => {
        e.preventDefault();
        close();
      }}
      onClick={(e) => {
        if (e.target === ref.current) close();
      }}
    >
      <div className="v-auth">
        <section>
          <button className="v-close" aria-label="닫기" onClick={close}>
            ×
          </button>
          <h2 id="auth-title">{signup ? '회원가입' : '로그인'}</h2>
          {auth.reason && <p className="auth-reason">{auth.reason}</p>}
          <form onSubmit={submit}>
            <label>
              아이디
              <input
                required
                type="text"
                maxLength={40}
                pattern="[a-zA-Z0-9_\-]{3,40}"
                title="영문, 숫자, 밑줄 또는 하이픈 3~40자"
                aria-describedby={signup ? 'login-id-rule' : undefined}
                autoComplete="username"
                autoCapitalize="none"
                spellCheck={false}
                value={loginId}
                onChange={(e) => setLoginId(e.target.value)}
              />
            </label>
            {signup && <small id="login-id-rule">영문, 숫자, 밑줄 또는 하이픈 3~40자 · 대소문자 구분 없음</small>}
            <label>
              비밀번호
              <input
                required
                type="password"
                aria-describedby={signup ? 'password-rule' : undefined}
                minLength={signup ? 8 : undefined}
                autoComplete={signup ? 'new-password' : 'current-password'}
                value={secret}
                onChange={(e) => setSecret(e.target.value)}
              />
            </label>
            {signup && <small id="password-rule">8자 이상, 최대 72바이트</small>}
            {error && <p role="alert">{error}</p>}
            <button disabled={busy} className="v-btn green">
              {busy ? '확인 중…' : signup ? '가입하고 계속하기' : '로그인하고 계속하기'}
            </button>
          </form>
          <p className="auth-switch">
            {signup ? '이미 계정이 있나요?' : '처음 오셨나요?'}{' '}
            <button
              type="button"
              disabled={busy}
              onClick={() => {
                setSignup(!signup);
                setError('');
              }}
            >
              {signup ? '로그인' : '회원가입'}
            </button>
          </p>
        </section>
      </div>
    </dialog>
  );
}
