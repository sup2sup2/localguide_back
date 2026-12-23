-- 장소 상세의 "근처 장소"가 유형과 좌표로 찾는 인덱스입니다(F1001). 없으면 상세를 열 때마다 관광지 전체를 두 번 읽습니다.
-- 표를 다시 만들지 않고 더하므로 만드는 동안에도 읽고 쓸 수 있습니다.
ALTER TABLE tour_spots
    ADD INDEX idx_tour_spots_nearby (content_type_id, mapy, mapx);
