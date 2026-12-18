import { useEffect, useState } from 'react';
import { storedAccess } from './visitor-auth.js';

export async function callApi(url, method = 'GET', input, signal, headers) {
  const token = storedAccess()?.accessToken;
  const personal = url.startsWith('/api/member/') || url.startsWith('/api/operator/');
  const response = await fetch(url, {
    method,
    signal,
    cache: 'no-store',
    headers: {
      ...headers,
      ...(personal && token && { Authorization: 'Bearer ' + token }),
      ...(input && { 'Content-Type': 'application/json' }),
    },
    body: input ? JSON.stringify(input) : undefined,
  });
  if (!response.ok) {
    const error = new Error(
      {
        401: '로그인이 필요해요.',
        403: '운영자 권한이 필요해요.',
        404: '정보를 찾을 수 없어요.',
        409: '다른 신청 또는 변경이 먼저 반영됐어요. 최신 상태를 확인해 주세요.',
        400: '입력한 내용을 확인해 주세요.',
      }[response.status] || '서버에 연결하지 못했어요.',
    );
    error.status = response.status;
    throw error;
  }
  const text = await response.text();
  return text ? JSON.parse(text) : null;
}

export function useResource(url, scope = '') {
  const [revision, setRevision] = useState(0);
  const [state, setState] = useState(null);
  const key = [url, scope, revision].join('|');
  useEffect(() => {
    if (!url) return;
    const controller = new AbortController();
    callApi(url, 'GET', null, controller.signal).then(
      (data) => {
        if (!controller.signal.aborted) setState({ key, data });
      },
      (error) => {
        if (!controller.signal.aborted) setState({ key, error });
      },
    );
    return () => controller.abort();
  }, [url, key]);
  return { ...(state?.key === key ? state : {}), retry: () => setRevision((n) => n + 1) };
}

export const feeName = (fee) => ({ FREE: '무료', PAID: '유료' })[fee] || '요금 확인 필요';
export function eventFee(fee, description) {
  const category = feeName(fee);
  const text = description?.trim();
  return text && text !== category ? category + ' · ' + text : category;
}
export const safeLink = (value) => {
  try {
    const url = new URL(value);
    return ['http:', 'https:'].includes(url.protocol) && !url.username && !url.password ? url.href : undefined;
  } catch {
    return undefined;
  }
};
export const instant = (value) => new Date(value.replace(' ', 'T').replace(/([+-]\d{2})$/, '$1:00'));
export const timeLabel = (value) =>
  new Intl.DateTimeFormat('ko-KR', { timeZone: 'Asia/Seoul', dateStyle: 'medium', timeStyle: 'short' }).format(
    instant(value),
  );
