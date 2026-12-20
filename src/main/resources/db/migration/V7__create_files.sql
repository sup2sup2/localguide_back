-- 업로드 파일 메타데이터와 저장 위치(F801)입니다. (docs/database.md files)
-- storage_path는 업로드 폴더 기준의 저장 위치 키(예: chat/2026/12/<uuid>.png)이고, 절대 경로는 저장하지 않습니다.
-- pending_delete_at이 있으면 삭제 대기 파일로 다운로드를 막고, 디스크 삭제가 끝나면 행을 지웁니다.
CREATE TABLE files (
    file_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    uploader_id BIGINT,
    domain_type VARCHAR(20) NOT NULL,
    original_name VARCHAR(255) NOT NULL,
    stored_name VARCHAR(100) NOT NULL,
    storage_path VARCHAR(500) NOT NULL,
    content_type VARCHAR(100) NOT NULL,
    file_size BIGINT NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    pending_delete_at DATETIME NULL,
    UNIQUE KEY uk_files_stored_name (stored_name),
    INDEX idx_files_uploader (uploader_id, domain_type),
    INDEX idx_files_pending_delete (pending_delete_at),
    CONSTRAINT fk_files_uploader FOREIGN KEY (uploader_id) REFERENCES users (user_id) ON DELETE SET NULL
) DEFAULT CHARSET = utf8mb4;
