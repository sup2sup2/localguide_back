-- 가이드에게 참가비를 정산한 기록입니다(F602 모의 정산). 실제 송금은 하지 않습니다. (docs/database.md payments)
-- 모집 글이 지워져도 가이드가 정산 내역을 볼 수 있도록 받는 사람을 결제에 직접 적습니다.
-- 수수료와 정산 예정일은 결제가 승인될 때 정합니다. 나중에 수수료율이 바뀌어도 이미 받은 결제는 그대로입니다.
ALTER TABLE payments
    ADD COLUMN guide_id BIGINT NULL AFTER application_id,
    ADD COLUMN platform_fee INT NULL AFTER amount,
    ADD COLUMN settle_due_at DATETIME NULL AFTER refunded_at,
    ADD COLUMN settled_at DATETIME NULL AFTER settle_due_at,
    ADD INDEX idx_payments_guide (guide_id),
    ADD CONSTRAINT fk_payments_guide FOREIGN KEY (guide_id) REFERENCES users (user_id) ON DELETE SET NULL;
