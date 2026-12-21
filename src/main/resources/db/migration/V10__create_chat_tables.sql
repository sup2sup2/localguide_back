-- ============================================================
-- F701 실시간 1:1·그룹 채팅 (docs/database.md chat_rooms, chat_participants, chat_messages)
-- ============================================================
-- 1:1 문의방(DIRECT)과 모집 승인자 그룹방(GROUP)입니다. 모집 글이 지워지거나 회원이 탈퇴해도 방은 남습니다.
-- recruit_id의 FK(guide_recruits.recruit_id ON DELETE SET NULL)는 guide_recruits가 아직 없어 걸지 않았습니다.
-- F601이 guide_recruits를 만드는 마이그레이션에서 아래 제약을 추가합니다.
--   ALTER TABLE chat_rooms ADD CONSTRAINT fk_chat_rooms_recruit
--       FOREIGN KEY (recruit_id) REFERENCES guide_recruits (recruit_id) ON DELETE SET NULL;
-- room_key는 같은 방을 두 번 만들지 않도록 하는 고유 키입니다(docs/database.md에 없는 보조 컬럼).
--   DIRECT: direct:{작은 회원 ID}:{큰 회원 ID}:{recruitId, 없으면 0}
--   GROUP:  group:{recruitId}
-- user_low_id·user_high_id는 DIRECT 방의 두 회원 ID(작은 쪽·큰 쪽, room_key와 같은 값)이고 GROUP 방은 NULL입니다
-- (docs/database.md에 없는 보조 컬럼). 1:1 상대 표시와 탈퇴 시 그 회원의 1:1 방을 인덱스로 찾아 잠그는 데 씁니다.
--   users FK를 걸지 않습니다. room_key처럼 탈퇴한 회원의 ID도 그대로 남기고(users 행이 없어 닉네임은 NULL),
--   회원 행을 지울 때 이 테이블까지 연쇄 갱신·잠금이 생기지 않게 하기 위해서입니다.
-- last_message_id는 이 방의 마지막 메시지 ID입니다(docs/database.md에 없는 보조 컬럼). 메시지를 저장하는 트랜잭션이
--   방 행을 배타 잠금한 채 갱신하므로, 참여자를 넣을 때 방 행 잠금 읽기만으로 최신 값을 얻어 읽음 위치로 씁니다
--   (chat_messages를 잠그지 않아 간격 잠금으로 인한 교착을 피합니다).
-- is_read_only는 상대가 탈퇴한 1:1 방에서 1이 됩니다.
CREATE TABLE chat_rooms (
    room_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    room_type VARCHAR(20) NOT NULL,
    recruit_id BIGINT NULL,
    title VARCHAR(100) NULL,
    room_key VARCHAR(80) NULL,
    user_low_id BIGINT NULL,
    user_high_id BIGINT NULL,
    last_message_id BIGINT NULL,
    is_read_only TINYINT NOT NULL DEFAULT 0,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_chat_rooms_room_key (room_key),
    INDEX idx_chat_rooms_recruit (recruit_id),
    INDEX idx_chat_rooms_user_low (user_low_id),
    INDEX idx_chat_rooms_user_high (user_high_id)
) DEFAULT CHARSET = utf8mb4;

-- 방 참여자와 마지막으로 읽은 메시지 ID(미읽음 수 계산 커서)입니다. 회원·방이 지워지면 함께 지워집니다.
CREATE TABLE chat_participants (
    participant_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    room_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    last_read_message_id BIGINT NULL,
    joined_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_chat_participants_room_user (room_id, user_id),
    INDEX idx_chat_participants_user (user_id),
    CONSTRAINT fk_chat_participants_room FOREIGN KEY (room_id) REFERENCES chat_rooms (room_id) ON DELETE CASCADE,
    CONSTRAINT fk_chat_participants_user FOREIGN KEY (user_id) REFERENCES users (user_id) ON DELETE CASCADE
) DEFAULT CHARSET = utf8mb4;

-- 채팅 메시지입니다. 보낸 회원이 탈퇴하면 sender_id가 NULL이 되고 화면에는 "탈퇴한 회원"으로 보입니다.
-- SYSTEM 메시지는 처음부터 sender_id가 NULL입니다. 첨부 파일 행이 지워지면 file_id가 NULL이 됩니다.
-- (room_id, message_id)는 이력 조회(커서)·마지막 메시지·미읽음 수 계산에 씁니다.
CREATE TABLE chat_messages (
    message_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    room_id BIGINT NOT NULL,
    sender_id BIGINT NULL,
    message_type VARCHAR(20) NOT NULL,
    content VARCHAR(1000) NULL,
    file_id BIGINT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_chat_messages_room_message (room_id, message_id),
    INDEX idx_chat_messages_sender (sender_id),
    INDEX idx_chat_messages_file (file_id),
    CONSTRAINT fk_chat_messages_room FOREIGN KEY (room_id) REFERENCES chat_rooms (room_id) ON DELETE CASCADE,
    CONSTRAINT fk_chat_messages_sender FOREIGN KEY (sender_id) REFERENCES users (user_id) ON DELETE SET NULL,
    CONSTRAINT fk_chat_messages_file FOREIGN KEY (file_id) REFERENCES files (file_id) ON DELETE SET NULL
) DEFAULT CHARSET = utf8mb4;
