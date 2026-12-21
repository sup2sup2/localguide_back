-- 가이드 모집 글과 참여 신청(F601)입니다. (docs/database.md guide_recruits, guide_applications)
-- 참가비(fee_amount)는 화면 표시용이고 결제 기능은 없습니다.
-- chat_rooms.recruit_id의 FK는 여기서 걸지 않습니다. 채팅 쪽이 recruitId가 있는지 확인하게 된 뒤 새 버전에서 추가합니다.
CREATE TABLE guide_recruits (
    recruit_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    region_code VARCHAR(10) NOT NULL,
    course_id BIGINT NULL,
    title VARCHAR(150) NOT NULL,
    description TEXT NOT NULL,
    meeting_at DATETIME NOT NULL,
    meeting_place VARCHAR(200) NOT NULL,
    max_participants INT NOT NULL,
    fee_amount INT NOT NULL DEFAULT 0,
    status VARCHAR(20) NOT NULL DEFAULT 'OPEN',
    is_hidden TINYINT NOT NULL DEFAULT 0,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_guide_recruits_user (user_id),
    INDEX idx_guide_recruits_region (region_code),
    INDEX idx_guide_recruits_course (course_id),
    CONSTRAINT fk_guide_recruits_user FOREIGN KEY (user_id) REFERENCES users (user_id) ON DELETE CASCADE,
    CONSTRAINT fk_guide_recruits_region FOREIGN KEY (region_code) REFERENCES regions (region_code),
    CONSTRAINT fk_guide_recruits_course FOREIGN KEY (course_id) REFERENCES travel_courses (course_id) ON DELETE SET NULL
) DEFAULT CHARSET = utf8mb4;

-- 회원마다 모집 글 하나에 한 행입니다. 취소한 뒤 다시 신청하면 같은 행을 PENDING으로 되돌립니다.
CREATE TABLE guide_applications (
    application_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    recruit_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    message VARCHAR(500) NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_guide_applications_recruit_user (recruit_id, user_id),
    INDEX idx_guide_applications_user (user_id),
    CONSTRAINT fk_guide_applications_recruit FOREIGN KEY (recruit_id) REFERENCES guide_recruits (recruit_id) ON DELETE CASCADE,
    CONSTRAINT fk_guide_applications_user FOREIGN KEY (user_id) REFERENCES users (user_id) ON DELETE CASCADE
) DEFAULT CHARSET = utf8mb4;
