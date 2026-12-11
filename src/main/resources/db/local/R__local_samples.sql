-- local 프로필 전용 개발 샘플입니다. 내용을 바꾸면 Flyway가 다시 실행하므로 모든 문장은 여러 번 실행해도 같은 결과가 되게 씁니다.
-- 지역 코드(11110 종로구, 26200 영도구)는 V4의 법정동 지역 마스터에 있습니다.

INSERT INTO users (user_id, provider, provider_user_id, nickname, terms_agreed_at, privacy_agreed_at)
VALUES (-1, 'KAKAO', 'masil-local-sample', '샘플현지인', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
ON DUPLICATE KEY UPDATE user_id = users.user_id;

INSERT INTO tour_spots (spot_id, content_id, content_type_id, region_code, title, addr1, overview, synced_at)
VALUES (-1, '-1', 12, '11110', '[샘플] 마실 숲길', '서울특별시 종로구',
        '관광 정보 상세 화면을 확인할 수 있는 개발용 샘플입니다.', CURRENT_TIMESTAMP)
ON DUPLICATE KEY UPDATE region_code = '11110';

INSERT INTO local_posts (post_id, user_id, region_code, post_type, content_type_id, address, title, content, like_count)
VALUES (-1, -1, '11110', 'PLACE', 39, '서울특별시 종로구', '[샘플] 골목 끝 작은 식탁', '동네 사람들이 즐겨 찾는 작은 식당입니다.', 3),
       (-2, -1, '26200', 'COURSE', 25, '부산광역시 영도구', '[샘플] 동네 한 바퀴 산책', '바다를 따라 걷는 산책 코스입니다.', 1)
ON DUPLICATE KEY UPDATE post_id = local_posts.post_id;
