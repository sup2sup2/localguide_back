-- ============================================================
-- F301 현지인 동네 인증 (docs/database.md local_verifications)
-- ============================================================
-- 회원당 1개 지역(user_id UNIQUE)만 저장하고, 다시 인증하면 같은 행을 바꿉니다.
-- GPS 위도·경도는 저장하지 않습니다. expires_at은 verified_at + 90일입니다.
CREATE TABLE local_verifications (
    verification_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    region_code VARCHAR(10) NOT NULL,
    verified_at DATETIME NOT NULL,
    expires_at DATETIME NOT NULL,
    UNIQUE KEY uk_local_verifications_user (user_id),
    INDEX idx_local_verifications_region (region_code),
    CONSTRAINT fk_local_verifications_user FOREIGN KEY (user_id) REFERENCES users (user_id) ON DELETE CASCADE,
    CONSTRAINT fk_local_verifications_region FOREIGN KEY (region_code) REFERENCES regions (region_code)
) DEFAULT CHARSET = utf8mb4;
