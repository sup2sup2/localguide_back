-- TourAPI 최초 적재(F1001-A)·03:00 변경분 동기화(F1001-B)·수동 실행 이력입니다. (docs/database.md tour_sync_logs)
CREATE TABLE tour_sync_logs (
    sync_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    sync_type VARCHAR(20) NOT NULL,
    target_date VARCHAR(8),
    status VARCHAR(20) NOT NULL,
    inserted_count INT NOT NULL DEFAULT 0,
    updated_count INT NOT NULL DEFAULT 0,
    hidden_count INT NOT NULL DEFAULT 0,
    error_message TEXT,
    started_at DATETIME NOT NULL,
    finished_at DATETIME,
    INDEX idx_tour_sync_logs_type_status (sync_type, status, started_at)
) DEFAULT CHARSET = utf8mb4;
