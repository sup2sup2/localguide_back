-- 회전한 Refresh Token을 잠깐 더 받아 주기 위한 변경입니다(F105, docs/features/auth.md 정책 8번).
-- 회전한 행을 지우지 않고 rotated_at을 적어 두므로, 한 세션에 여러 행이 있을 수 있어 session_id의 UNIQUE를 일반 인덱스로 바꿉니다.
-- 유예를 초보다 자세히 재도록 밀리초까지 적습니다. NULL이면 아직 회전하지 않은 토큰입니다.
ALTER TABLE refresh_tokens
    ADD COLUMN rotated_at DATETIME(3) NULL AFTER expires_at,
    ADD INDEX idx_refresh_tokens_session (session_id),
    DROP INDEX uk_refresh_tokens_session;
