const tokenKey = 'spotly.visitor-access.v1';

export function storedAccess() {
  try {
    const saved = JSON.parse(sessionStorage.getItem(tokenKey));
    if (saved?.accessToken && Date.parse(saved.expiresAt) > Date.now()) return saved;
  } catch {
    // 오래되었거나 깨진 탭 데이터는 다시 인증한다.
  }
  clearAccess();
  return null;
}

export function saveAccess({ accessToken, expiresAt }) {
  sessionStorage.setItem(tokenKey, JSON.stringify({ accessToken, expiresAt }));
}

export function clearAccess() {
  sessionStorage.removeItem(tokenKey);
}

export async function visitorRequest(path, { input, token, signal } = {}) {
  const response = await fetch('/api/auth/' + path, {
    method: input ? 'POST' : 'GET',
    headers: {
      ...(input && { 'Content-Type': 'application/json' }),
      ...(token && { Authorization: 'Bearer ' + token }),
    },
    body: input ? JSON.stringify(input) : undefined,
    cache: 'no-store',
    credentials: 'omit',
    signal: signal ? AbortSignal.any([signal, AbortSignal.timeout(12000)]) : AbortSignal.timeout(12000),
  });
  if (!response.ok) {
    const messages = {
      400: '아이디와 비밀번호의 입력 조건을 확인해 주세요.',
      401: '아이디 또는 비밀번호를 확인해 주세요.',
      409: '이미 사용 중인 아이디예요.',
    };
    const error = new Error(messages[response.status] || '계정 서버에 연결하지 못했어요. 다시 시도해 주세요.');
    error.status = response.status;
    throw error;
  }
  return response.json();
}
