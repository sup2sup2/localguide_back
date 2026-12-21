-- 추천 글(F401) 첨부 사진과 순서입니다. (docs/database.md local_post_images)
-- 사진 파일 하나는 글 하나에만 붙습니다. 글을 고치거나 지울 때 파일도 함께 정리하기 때문입니다.
CREATE TABLE local_post_images (
    post_image_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    post_id BIGINT NOT NULL,
    file_id BIGINT NOT NULL,
    sort_order INT NOT NULL,
    UNIQUE KEY uk_local_post_images_order (post_id, sort_order),
    UNIQUE KEY uk_local_post_images_file (file_id),
    CONSTRAINT fk_local_post_images_post FOREIGN KEY (post_id) REFERENCES local_posts (post_id) ON DELETE CASCADE,
    CONSTRAINT fk_local_post_images_file FOREIGN KEY (file_id) REFERENCES files (file_id) ON DELETE CASCADE
) DEFAULT CHARSET = utf8mb4;
