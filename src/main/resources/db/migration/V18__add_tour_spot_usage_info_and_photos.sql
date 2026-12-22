-- TourAPI 이용 정보(detailIntro2)와 추가 사진(detailImage2). NULL이면 아직 받지 않은 것이고, 받았는데 없으면 빈 값을 넣습니다.
ALTER TABLE tour_spots
    ADD COLUMN photos JSON NULL AFTER first_image,
    ADD COLUMN usage_info JSON NULL AFTER ai_guide;
