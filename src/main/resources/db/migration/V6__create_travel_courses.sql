-- 여행 코스(F201)와 경유지입니다. (docs/database.md travel_courses, course_stops)
CREATE TABLE travel_courses (
    course_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    title VARCHAR(100) NOT NULL,
    departure_name VARCHAR(150) NOT NULL,
    departure_lat DECIMAL(10, 7) NOT NULL,
    departure_lng DECIMAL(11, 7) NOT NULL,
    arrival_name VARCHAR(150) NOT NULL,
    arrival_lat DECIMAL(10, 7) NOT NULL,
    arrival_lng DECIMAL(11, 7) NOT NULL,
    departure_time DATETIME NOT NULL,
    total_distance_m INT NOT NULL DEFAULT 0,
    total_duration_sec INT NOT NULL DEFAULT 0,
    route_polyline MEDIUMTEXT,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_travel_courses_user (user_id, created_at),
    CONSTRAINT fk_travel_courses_user FOREIGN KEY (user_id) REFERENCES users (user_id) ON DELETE CASCADE
) DEFAULT CHARSET = utf8mb4;

CREATE TABLE course_stops (
    stop_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    course_id BIGINT NOT NULL,
    stop_order INT NOT NULL,
    source_type VARCHAR(20) NOT NULL,
    external_place_id VARCHAR(50) NOT NULL,
    place_name VARCHAR(150) NOT NULL,
    address VARCHAR(255),
    lat DECIMAL(10, 7) NOT NULL,
    lng DECIMAL(11, 7) NOT NULL,
    leg_distance_m INT,
    leg_duration_sec INT,
    UNIQUE KEY uk_course_stops_order (course_id, stop_order),
    CONSTRAINT fk_course_stops_course FOREIGN KEY (course_id) REFERENCES travel_courses (course_id) ON DELETE CASCADE
) DEFAULT CHARSET = utf8mb4;

-- V4에서 미뤄 둔 추천 글의 코스 연결 FK입니다. 코스를 직접 지울 때는 서비스가 연결 글이 있으면 막고(409),
-- 회원 탈퇴처럼 함께 지워지는 경우에만 SET NULL이 동작합니다.
ALTER TABLE local_posts
    ADD INDEX idx_local_posts_course (course_id),
    ADD CONSTRAINT fk_local_posts_course FOREIGN KEY (course_id) REFERENCES travel_courses (course_id)
        ON DELETE SET NULL;
