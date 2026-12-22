-- 관광공사 소개글을 AI가 정리한 결과(JSON)입니다. (F1001-A)
-- 회원이 상세를 처음 볼 때 한 번 만들고, 관광공사가 원본을 바꾸면 overview와 함께 비웁니다.
ALTER TABLE tour_spots
    ADD COLUMN ai_guide JSON NULL AFTER overview;
