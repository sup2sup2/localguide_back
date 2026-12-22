-- 코스의 이동 수단(CAR 자동차, WALK 도보)입니다. 거리·시간·경로가 이 이동 수단으로 계산한 값입니다. (F201)
-- 지금까지 저장한 코스는 모두 자동차 경로로 계산했으므로 기본값을 CAR로 둡니다.
ALTER TABLE travel_courses
    ADD COLUMN travel_mode VARCHAR(10) NOT NULL DEFAULT 'CAR' AFTER departure_time;
