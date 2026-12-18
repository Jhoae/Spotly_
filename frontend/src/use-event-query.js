import { useEffect, useState } from 'react';
import { request } from './api.js';

export function useEventQuery(path) {
  const [revision, setRevision] = useState(0);
  const [result, setResult] = useState(null);
  const key = `${path}:${revision}`;

  useEffect(() => {
    const controller = new AbortController();

    request(path, controller.signal).then(
      (data) => {
        if (!controller.signal.aborted) setResult({ key, data });
      },
      (error) => {
        if (!controller.signal.aborted) setResult({ key, error });
      },
    );

    return () => controller.abort();
  }, [key, path]);

  return {
    result: result?.key === key ? result : null,
    retry: () => setRevision((current) => current + 1),
  };
}
