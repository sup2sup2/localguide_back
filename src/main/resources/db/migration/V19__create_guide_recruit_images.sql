-- 가이드 모집 글(F601) 사진과 순서입니다. (docs/database.md guide_recruit_images)
-- 사진 파일 하나는 글 하나에만 붙습니다. 글을 고칠 때 빠진 사진은 파일도 함께 정리하기 때문입니다.
CREATE TABLE guide_recruit_images (
    recruit_image_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    recruit_id BIGINT NOT NULL,
    file_id BIGINT NOT NULL,
    sort_order INT NOT NULL,
    UNIQUE KEY uk_guide_recruit_images_order (recruit_id, sort_order),
    UNIQUE KEY uk_guide_recruit_images_file (file_id),
    CONSTRAINT fk_guide_recruit_images_recruit FOREIGN KEY (recruit_id) REFERENCES guide_recruits (recruit_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_guide_recruit_images_file FOREIGN KEY (file_id) REFERENCES files (file_id) ON DELETE CASCADE
) DEFAULT CHARSET = utf8mb4;
