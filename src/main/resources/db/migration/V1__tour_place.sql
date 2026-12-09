CREATE TABLE IF NOT EXISTS tour_place (
    content_id BIGINT NOT NULL PRIMARY KEY,
    title VARCHAR(200) NOT NULL,
    region_name VARCHAR(100) NOT NULL,
    address VARCHAR(255),
    content_type SMALLINT NOT NULL,
    visible BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_tour_place_visible_created (visible, created_at DESC, content_id DESC)
) DEFAULT CHARSET = utf8mb4;
