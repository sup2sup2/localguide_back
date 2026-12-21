-- chat_rooms.recruit_id에 모집 글 FK를 겁니다(V10·V12에서 미뤄 둔 제약).
-- 모집 글이 지워지면(작성자 탈퇴 CASCADE) 방은 남고 recruit_id만 NULL이 됩니다. room_key는 그대로입니다.
-- 탈퇴에서는 users 행 삭제 때 이 SET NULL이 그 회원 모집 글의 방 행을 배타 잠금합니다. 모임 전 글의 방은 앞서
-- 취소 알림으로 이미 잠갔고, 지난·취소된 글의 방만 이때 처음 잠급니다. 그 방에 동시에 메시지를 보내는 트랜잭션이
-- 탈퇴가 쥔 잠금(회원 행, 메시지·파일 잠금)을 기다리면 드물게 교착하며 InnoDB가 한쪽을 롤백합니다.

-- FK 전에 저장된 값 중 없는 모집 글을 가리키는 값(채팅 테스트의 임의 ID 등)은 NULL로 바꿉니다.
UPDATE chat_rooms
SET recruit_id = NULL
WHERE recruit_id IS NOT NULL
  AND recruit_id NOT IN (SELECT recruit_id FROM guide_recruits);

ALTER TABLE chat_rooms
    ADD CONSTRAINT fk_chat_rooms_recruit FOREIGN KEY (recruit_id)
        REFERENCES guide_recruits (recruit_id) ON DELETE SET NULL;
