ALTER TABLE tour_place
    ADD COLUMN district_name VARCHAR(100),
    ADD COLUMN image_url VARCHAR(1024),
    ADD INDEX idx_tour_place_region (visible, region_name, district_name);

CREATE TABLE tour_place_detail (
    content_id BIGINT PRIMARY KEY,
    overview TEXT NOT NULL,
    FOREIGN KEY (content_id) REFERENCES tour_place (content_id) ON DELETE CASCADE
) DEFAULT CHARSET = utf8mb4;

CREATE TABLE member (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    provider VARCHAR(16) NOT NULL,
    provider_user_id VARCHAR(191) COLLATE utf8mb4_bin NOT NULL,
    nickname VARCHAR(12) COLLATE utf8mb4_0900_as_ci NOT NULL,
    role VARCHAR(16) NOT NULL DEFAULT 'USER',
    UNIQUE KEY uk_member_provider (provider, provider_user_id),
    UNIQUE KEY uk_member_nickname (nickname)
) DEFAULT CHARSET = utf8mb4;

CREATE TABLE refresh_token (
    token_hash CHAR(64) CHARACTER SET ascii PRIMARY KEY,
    session_id CHAR(36) CHARACTER SET ascii NOT NULL UNIQUE,
    member_id BIGINT NOT NULL,
    expires_at TIMESTAMP NOT NULL,
    INDEX idx_refresh_token_member_expiry (member_id, expires_at),
    FOREIGN KEY (member_id) REFERENCES member (id) ON DELETE CASCADE
) DEFAULT CHARSET = utf8mb4;

CREATE TABLE local_post (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    member_id BIGINT,
    title VARCHAR(200) NOT NULL,
    region_name VARCHAR(100) NOT NULL,
    district_name VARCHAR(100),
    address VARCHAR(255),
    content_type SMALLINT NOT NULL,
    image_url VARCHAR(1024),
    like_count INT UNSIGNED NOT NULL DEFAULT 0,
    visible BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (member_id) REFERENCES member (id) ON DELETE CASCADE,
    INDEX idx_local_post_visibility (visible, created_at DESC, id DESC),
    INDEX idx_local_post_region (visible, region_name, district_name)
) DEFAULT CHARSET = utf8mb4;
