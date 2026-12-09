INSERT INTO tour_place (content_id, title, region_name, district_name, content_type)
VALUES (-1, '[샘플] 마실 숲길', '서울특별시', '종로구', 12)
ON DUPLICATE KEY UPDATE district_name = COALESCE(tour_place.district_name, '종로구');

INSERT INTO tour_place_detail (content_id, overview)
VALUES (-1, '관광 정보 상세 화면을 확인할 수 있는 개발용 샘플입니다.')
ON DUPLICATE KEY UPDATE content_id = tour_place_detail.content_id;

INSERT INTO local_post (id, title, region_name, district_name, address, content_type, like_count)
VALUES (-1, '[샘플] 골목 끝 작은 식탁', '서울특별시', '종로구', '서울특별시 종로구', 39, 3),
       (-2, '[샘플] 동네 한 바퀴 산책', '부산광역시', '영도구', '부산광역시 영도구', 25, 1)
ON DUPLICATE KEY UPDATE id = local_post.id;
