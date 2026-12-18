ALTER TABLE visitor_accounts
    ADD COLUMN login_id varchar(40),
    ALTER COLUMN email DROP NOT NULL,
    ALTER COLUMN display_name DROP NOT NULL;

-- 기존 회원은 이메일 앞부분을 사용한다. 겹치거나 사용할 수 없으면 UUID로 독립된 아이디를 만든다.
WITH candidates AS (
    SELECT id, split_part(email, '@', 1) AS candidate,
           count(*) OVER (PARTITION BY split_part(email, '@', 1)) AS matches
    FROM visitor_accounts
)
UPDATE visitor_accounts AS account
SET login_id = CASE
    WHEN matches = 1 AND candidate COLLATE "C" ~ '^[a-z0-9_-]{3,40}$'
         AND candidate NOT LIKE 'member-%' THEN candidate
    ELSE 'member-' || replace(account.id::text, '-', '') END
FROM candidates WHERE account.id = candidates.id;

ALTER TABLE visitor_accounts
    ALTER COLUMN login_id SET NOT NULL,
    ADD UNIQUE (login_id),
    ADD CHECK (login_id COLLATE "C" ~ '^[a-z0-9_-]{3,40}$');
