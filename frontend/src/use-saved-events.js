import { useState } from 'react';
import { callApi, useResource } from './activity.js';
import { useVisitor } from './VisitorSession.jsx';

export function useSavedEvents(onChange) {
  const { member, identify, notify } = useVisitor();
  const saved = useResource(member ? '/api/member/saved' : null, member?.id);
  const [pending, setPending] = useState(null);
  const contains = (id) => saved.data?.some((r) => String(r.id) === String(id)) ?? false;
  function toggle(id) {
    const removing = contains(id);
    identify(
      removing ? '로그인하면 저장한 행사를 관리할 수 있어요.' : '로그인하면 이 행사를 저장해요.',
      async () => {
        setPending(id);
        try {
          await callApi('/api/member/saved/' + id, removing ? 'DELETE' : 'PUT');
          saved.retry();
          onChange?.();
          notify(removing ? '저장을 해제했어요.' : '행사를 저장했어요.');
        } catch (error) {
          notify(error.message);
        } finally {
          setPending(null);
        }
      },
    );
  }
  return { saved, contains, toggle, disabled: pending != null || Boolean(member && !saved.data) };
}
