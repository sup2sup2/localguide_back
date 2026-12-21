-- 가이드 모집 참가비 결제(F602)입니다. (docs/database.md payments)
-- 결제 기록은 회원이 탈퇴하거나 모집 글이 지워져도 남깁니다. 그래서 FK는 모두 ON DELETE SET NULL이고,
-- 무엇을 결제했는지는 order_name(결제할 때의 모집 제목)으로 알 수 있습니다.
CREATE TABLE payments (
    payment_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    order_id VARCHAR(64) NOT NULL,
    user_id BIGINT NULL,
    recruit_id BIGINT NULL,
    application_id BIGINT NULL,
    order_name VARCHAR(100) NOT NULL,
    amount INT NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'READY',
    payment_key VARCHAR(200) NULL,
    method VARCHAR(30) NULL,
    receipt_url VARCHAR(500) NULL,
    cancel_reason VARCHAR(200) NULL,
    approved_at DATETIME NULL,
    refunded_at DATETIME NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_payments_order (order_id),
    INDEX idx_payments_user (user_id),
    INDEX idx_payments_recruit (recruit_id),
    INDEX idx_payments_application (application_id),
    INDEX idx_payments_status_updated (status, updated_at),
    CONSTRAINT fk_payments_user FOREIGN KEY (user_id) REFERENCES users (user_id) ON DELETE SET NULL,
    CONSTRAINT fk_payments_recruit FOREIGN KEY (recruit_id) REFERENCES guide_recruits (recruit_id) ON DELETE SET NULL,
    CONSTRAINT fk_payments_application FOREIGN KEY (application_id)
        REFERENCES guide_applications (application_id) ON DELETE SET NULL
) DEFAULT CHARSET = utf8mb4;
