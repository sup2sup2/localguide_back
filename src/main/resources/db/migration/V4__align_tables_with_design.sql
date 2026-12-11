-- docs/database.md 기준으로 기존 테이블 이름·컬럼을 맞춥니다.
-- 기존 테이블은 지우지 않고 이름을 바꿔 데이터를 옮깁니다. (member → users, refresh_token → refresh_tokens,
-- local_post → local_posts, tour_place → tour_spots, tour_place_detail은 tour_spots.overview로 합칩니다.)

-- 1. 법정동 지역 마스터
-- 출처: 공공데이터포털 '국토교통부_전국 법정동'(15063424), 파일 국토교통부_전국_법정동_20260729.csv
-- 시/도 16개(2026-06-30 광주광역시·전라남도 → 전남광주통합특별시 12 반영)와 시/군/구 256개입니다.
-- 구가 있는 시(수원시 등 13개)는 목록에서 빼고 그 아래 구를 '수원시 장안구'처럼 넣습니다.
CREATE TABLE regions (
    region_code VARCHAR(10) NOT NULL PRIMARY KEY,
    sido_code VARCHAR(5) NOT NULL,
    sido_name VARCHAR(30) NOT NULL,
    sigungu_code VARCHAR(5),
    sigungu_name VARCHAR(30),
    level TINYINT NOT NULL,
    INDEX idx_regions_sido (sido_code, level)
) DEFAULT CHARSET = utf8mb4;

INSERT INTO regions (region_code, sido_code, sido_name, sigungu_code, sigungu_name, level)
VALUES ('11', '11', '서울특별시', NULL, NULL, 1),
       ('12', '12', '전남광주통합특별시', NULL, NULL, 1),
       ('26', '26', '부산광역시', NULL, NULL, 1),
       ('27', '27', '대구광역시', NULL, NULL, 1),
       ('28', '28', '인천광역시', NULL, NULL, 1),
       ('30', '30', '대전광역시', NULL, NULL, 1),
       ('31', '31', '울산광역시', NULL, NULL, 1),
       ('36', '36', '세종특별자치시', NULL, NULL, 1),
       ('41', '41', '경기도', NULL, NULL, 1),
       ('43', '43', '충청북도', NULL, NULL, 1),
       ('44', '44', '충청남도', NULL, NULL, 1),
       ('47', '47', '경상북도', NULL, NULL, 1),
       ('48', '48', '경상남도', NULL, NULL, 1),
       ('50', '50', '제주특별자치도', NULL, NULL, 1),
       ('51', '51', '강원특별자치도', NULL, NULL, 1),
       ('52', '52', '전북특별자치도', NULL, NULL, 1),
       ('11110', '11', '서울특별시', '11110', '종로구', 2),
       ('11140', '11', '서울특별시', '11140', '중구', 2),
       ('11170', '11', '서울특별시', '11170', '용산구', 2),
       ('11200', '11', '서울특별시', '11200', '성동구', 2),
       ('11215', '11', '서울특별시', '11215', '광진구', 2),
       ('11230', '11', '서울특별시', '11230', '동대문구', 2),
       ('11260', '11', '서울특별시', '11260', '중랑구', 2),
       ('11290', '11', '서울특별시', '11290', '성북구', 2),
       ('11305', '11', '서울특별시', '11305', '강북구', 2),
       ('11320', '11', '서울특별시', '11320', '도봉구', 2),
       ('11350', '11', '서울특별시', '11350', '노원구', 2),
       ('11380', '11', '서울특별시', '11380', '은평구', 2),
       ('11410', '11', '서울특별시', '11410', '서대문구', 2),
       ('11440', '11', '서울특별시', '11440', '마포구', 2),
       ('11470', '11', '서울특별시', '11470', '양천구', 2),
       ('11500', '11', '서울특별시', '11500', '강서구', 2),
       ('11530', '11', '서울특별시', '11530', '구로구', 2),
       ('11545', '11', '서울특별시', '11545', '금천구', 2),
       ('11560', '11', '서울특별시', '11560', '영등포구', 2),
       ('11590', '11', '서울특별시', '11590', '동작구', 2),
       ('11620', '11', '서울특별시', '11620', '관악구', 2),
       ('11650', '11', '서울특별시', '11650', '서초구', 2),
       ('11680', '11', '서울특별시', '11680', '강남구', 2),
       ('11710', '11', '서울특별시', '11710', '송파구', 2),
       ('11740', '11', '서울특별시', '11740', '강동구', 2),
       ('12110', '12', '전남광주통합특별시', '12110', '목포시', 2),
       ('12130', '12', '전남광주통합특별시', '12130', '여수시', 2),
       ('12150', '12', '전남광주통합특별시', '12150', '순천시', 2),
       ('12170', '12', '전남광주통합특별시', '12170', '나주시', 2),
       ('12190', '12', '전남광주통합특별시', '12190', '광양시', 2),
       ('12210', '12', '전남광주통합특별시', '12210', '동구', 2),
       ('12240', '12', '전남광주통합특별시', '12240', '서구', 2),
       ('12270', '12', '전남광주통합특별시', '12270', '남구', 2),
       ('12300', '12', '전남광주통합특별시', '12300', '북구', 2),
       ('12330', '12', '전남광주통합특별시', '12330', '광산구', 2),
       ('12710', '12', '전남광주통합특별시', '12710', '담양군', 2),
       ('12720', '12', '전남광주통합특별시', '12720', '곡성군', 2),
       ('12730', '12', '전남광주통합특별시', '12730', '구례군', 2),
       ('12740', '12', '전남광주통합특별시', '12740', '고흥군', 2),
       ('12750', '12', '전남광주통합특별시', '12750', '보성군', 2),
       ('12760', '12', '전남광주통합특별시', '12760', '화순군', 2),
       ('12770', '12', '전남광주통합특별시', '12770', '장흥군', 2),
       ('12780', '12', '전남광주통합특별시', '12780', '강진군', 2),
       ('12790', '12', '전남광주통합특별시', '12790', '해남군', 2),
       ('12800', '12', '전남광주통합특별시', '12800', '영암군', 2),
       ('12810', '12', '전남광주통합특별시', '12810', '무안군', 2),
       ('12820', '12', '전남광주통합특별시', '12820', '함평군', 2),
       ('12830', '12', '전남광주통합특별시', '12830', '영광군', 2),
       ('12840', '12', '전남광주통합특별시', '12840', '장성군', 2),
       ('12850', '12', '전남광주통합특별시', '12850', '완도군', 2),
       ('12860', '12', '전남광주통합특별시', '12860', '진도군', 2),
       ('12870', '12', '전남광주통합특별시', '12870', '신안군', 2),
       ('26110', '26', '부산광역시', '26110', '중구', 2),
       ('26140', '26', '부산광역시', '26140', '서구', 2),
       ('26170', '26', '부산광역시', '26170', '동구', 2),
       ('26200', '26', '부산광역시', '26200', '영도구', 2),
       ('26230', '26', '부산광역시', '26230', '부산진구', 2),
       ('26260', '26', '부산광역시', '26260', '동래구', 2),
       ('26290', '26', '부산광역시', '26290', '남구', 2),
       ('26320', '26', '부산광역시', '26320', '북구', 2),
       ('26350', '26', '부산광역시', '26350', '해운대구', 2),
       ('26380', '26', '부산광역시', '26380', '사하구', 2),
       ('26410', '26', '부산광역시', '26410', '금정구', 2),
       ('26440', '26', '부산광역시', '26440', '강서구', 2),
       ('26470', '26', '부산광역시', '26470', '연제구', 2),
       ('26500', '26', '부산광역시', '26500', '수영구', 2),
       ('26530', '26', '부산광역시', '26530', '사상구', 2),
       ('26710', '26', '부산광역시', '26710', '기장군', 2),
       ('27110', '27', '대구광역시', '27110', '중구', 2),
       ('27140', '27', '대구광역시', '27140', '동구', 2),
       ('27170', '27', '대구광역시', '27170', '서구', 2),
       ('27200', '27', '대구광역시', '27200', '남구', 2),
       ('27230', '27', '대구광역시', '27230', '북구', 2),
       ('27260', '27', '대구광역시', '27260', '수성구', 2),
       ('27290', '27', '대구광역시', '27290', '달서구', 2),
       ('27710', '27', '대구광역시', '27710', '달성군', 2),
       ('27720', '27', '대구광역시', '27720', '군위군', 2),
       ('28125', '28', '인천광역시', '28125', '제물포구', 2),
       ('28155', '28', '인천광역시', '28155', '영종구', 2),
       ('28177', '28', '인천광역시', '28177', '미추홀구', 2),
       ('28185', '28', '인천광역시', '28185', '연수구', 2),
       ('28200', '28', '인천광역시', '28200', '남동구', 2),
       ('28237', '28', '인천광역시', '28237', '부평구', 2),
       ('28245', '28', '인천광역시', '28245', '계양구', 2),
       ('28275', '28', '인천광역시', '28275', '서해구', 2),
       ('28290', '28', '인천광역시', '28290', '검단구', 2),
       ('28710', '28', '인천광역시', '28710', '강화군', 2),
       ('28720', '28', '인천광역시', '28720', '옹진군', 2),
       ('30110', '30', '대전광역시', '30110', '동구', 2),
       ('30140', '30', '대전광역시', '30140', '중구', 2),
       ('30170', '30', '대전광역시', '30170', '서구', 2),
       ('30200', '30', '대전광역시', '30200', '유성구', 2),
       ('30230', '30', '대전광역시', '30230', '대덕구', 2),
       ('31110', '31', '울산광역시', '31110', '중구', 2),
       ('31140', '31', '울산광역시', '31140', '남구', 2),
       ('31170', '31', '울산광역시', '31170', '동구', 2),
       ('31200', '31', '울산광역시', '31200', '북구', 2),
       ('31710', '31', '울산광역시', '31710', '울주군', 2),
       ('36110', '36', '세종특별자치시', '36110', '세종시', 2),
       ('41111', '41', '경기도', '41111', '수원시 장안구', 2),
       ('41113', '41', '경기도', '41113', '수원시 권선구', 2),
       ('41115', '41', '경기도', '41115', '수원시 팔달구', 2),
       ('41117', '41', '경기도', '41117', '수원시 영통구', 2),
       ('41131', '41', '경기도', '41131', '성남시 수정구', 2),
       ('41133', '41', '경기도', '41133', '성남시 중원구', 2),
       ('41135', '41', '경기도', '41135', '성남시 분당구', 2),
       ('41150', '41', '경기도', '41150', '의정부시', 2),
       ('41171', '41', '경기도', '41171', '안양시 만안구', 2),
       ('41173', '41', '경기도', '41173', '안양시 동안구', 2),
       ('41192', '41', '경기도', '41192', '부천시 원미구', 2),
       ('41194', '41', '경기도', '41194', '부천시 소사구', 2),
       ('41196', '41', '경기도', '41196', '부천시 오정구', 2),
       ('41210', '41', '경기도', '41210', '광명시', 2),
       ('41220', '41', '경기도', '41220', '평택시', 2),
       ('41250', '41', '경기도', '41250', '동두천시', 2),
       ('41271', '41', '경기도', '41271', '안산시 상록구', 2),
       ('41273', '41', '경기도', '41273', '안산시 단원구', 2),
       ('41281', '41', '경기도', '41281', '고양시 덕양구', 2),
       ('41285', '41', '경기도', '41285', '고양시 일산동구', 2),
       ('41287', '41', '경기도', '41287', '고양시 일산서구', 2),
       ('41290', '41', '경기도', '41290', '과천시', 2),
       ('41310', '41', '경기도', '41310', '구리시', 2),
       ('41360', '41', '경기도', '41360', '남양주시', 2),
       ('41370', '41', '경기도', '41370', '오산시', 2),
       ('41390', '41', '경기도', '41390', '시흥시', 2),
       ('41410', '41', '경기도', '41410', '군포시', 2),
       ('41430', '41', '경기도', '41430', '의왕시', 2),
       ('41450', '41', '경기도', '41450', '하남시', 2),
       ('41461', '41', '경기도', '41461', '용인시 처인구', 2),
       ('41463', '41', '경기도', '41463', '용인시 기흥구', 2),
       ('41465', '41', '경기도', '41465', '용인시 수지구', 2),
       ('41480', '41', '경기도', '41480', '파주시', 2),
       ('41500', '41', '경기도', '41500', '이천시', 2),
       ('41550', '41', '경기도', '41550', '안성시', 2),
       ('41570', '41', '경기도', '41570', '김포시', 2),
       ('41591', '41', '경기도', '41591', '화성시 만세구', 2),
       ('41593', '41', '경기도', '41593', '화성시 효행구', 2),
       ('41595', '41', '경기도', '41595', '화성시 병점구', 2),
       ('41597', '41', '경기도', '41597', '화성시 동탄구', 2),
       ('41610', '41', '경기도', '41610', '광주시', 2),
       ('41630', '41', '경기도', '41630', '양주시', 2),
       ('41650', '41', '경기도', '41650', '포천시', 2),
       ('41670', '41', '경기도', '41670', '여주시', 2),
       ('41800', '41', '경기도', '41800', '연천군', 2),
       ('41820', '41', '경기도', '41820', '가평군', 2),
       ('41830', '41', '경기도', '41830', '양평군', 2),
       ('43111', '43', '충청북도', '43111', '청주시 상당구', 2),
       ('43112', '43', '충청북도', '43112', '청주시 서원구', 2),
       ('43113', '43', '충청북도', '43113', '청주시 흥덕구', 2),
       ('43114', '43', '충청북도', '43114', '청주시 청원구', 2),
       ('43130', '43', '충청북도', '43130', '충주시', 2),
       ('43150', '43', '충청북도', '43150', '제천시', 2),
       ('43720', '43', '충청북도', '43720', '보은군', 2),
       ('43730', '43', '충청북도', '43730', '옥천군', 2),
       ('43740', '43', '충청북도', '43740', '영동군', 2),
       ('43745', '43', '충청북도', '43745', '증평군', 2),
       ('43750', '43', '충청북도', '43750', '진천군', 2),
       ('43760', '43', '충청북도', '43760', '괴산군', 2),
       ('43770', '43', '충청북도', '43770', '음성군', 2),
       ('43800', '43', '충청북도', '43800', '단양군', 2),
       ('44131', '44', '충청남도', '44131', '천안시 동남구', 2),
       ('44133', '44', '충청남도', '44133', '천안시 서북구', 2),
       ('44150', '44', '충청남도', '44150', '공주시', 2),
       ('44180', '44', '충청남도', '44180', '보령시', 2),
       ('44200', '44', '충청남도', '44200', '아산시', 2),
       ('44210', '44', '충청남도', '44210', '서산시', 2),
       ('44230', '44', '충청남도', '44230', '논산시', 2),
       ('44250', '44', '충청남도', '44250', '계룡시', 2),
       ('44270', '44', '충청남도', '44270', '당진시', 2),
       ('44710', '44', '충청남도', '44710', '금산군', 2),
       ('44760', '44', '충청남도', '44760', '부여군', 2),
       ('44770', '44', '충청남도', '44770', '서천군', 2),
       ('44790', '44', '충청남도', '44790', '청양군', 2),
       ('44800', '44', '충청남도', '44800', '홍성군', 2),
       ('44810', '44', '충청남도', '44810', '예산군', 2),
       ('44825', '44', '충청남도', '44825', '태안군', 2),
       ('47111', '47', '경상북도', '47111', '포항시 남구', 2),
       ('47113', '47', '경상북도', '47113', '포항시 북구', 2),
       ('47130', '47', '경상북도', '47130', '경주시', 2),
       ('47150', '47', '경상북도', '47150', '김천시', 2),
       ('47170', '47', '경상북도', '47170', '안동시', 2),
       ('47190', '47', '경상북도', '47190', '구미시', 2),
       ('47210', '47', '경상북도', '47210', '영주시', 2),
       ('47230', '47', '경상북도', '47230', '영천시', 2),
       ('47250', '47', '경상북도', '47250', '상주시', 2),
       ('47280', '47', '경상북도', '47280', '문경시', 2),
       ('47290', '47', '경상북도', '47290', '경산시', 2),
       ('47730', '47', '경상북도', '47730', '의성군', 2),
       ('47750', '47', '경상북도', '47750', '청송군', 2),
       ('47760', '47', '경상북도', '47760', '영양군', 2),
       ('47770', '47', '경상북도', '47770', '영덕군', 2),
       ('47820', '47', '경상북도', '47820', '청도군', 2),
       ('47830', '47', '경상북도', '47830', '고령군', 2),
       ('47840', '47', '경상북도', '47840', '성주군', 2),
       ('47850', '47', '경상북도', '47850', '칠곡군', 2),
       ('47900', '47', '경상북도', '47900', '예천군', 2),
       ('47920', '47', '경상북도', '47920', '봉화군', 2),
       ('47930', '47', '경상북도', '47930', '울진군', 2),
       ('47940', '47', '경상북도', '47940', '울릉군', 2),
       ('48121', '48', '경상남도', '48121', '창원시 의창구', 2),
       ('48123', '48', '경상남도', '48123', '창원시 성산구', 2),
       ('48125', '48', '경상남도', '48125', '창원시 마산합포구', 2),
       ('48127', '48', '경상남도', '48127', '창원시 마산회원구', 2),
       ('48129', '48', '경상남도', '48129', '창원시 진해구', 2),
       ('48170', '48', '경상남도', '48170', '진주시', 2),
       ('48220', '48', '경상남도', '48220', '통영시', 2),
       ('48240', '48', '경상남도', '48240', '사천시', 2),
       ('48250', '48', '경상남도', '48250', '김해시', 2),
       ('48270', '48', '경상남도', '48270', '밀양시', 2),
       ('48310', '48', '경상남도', '48310', '거제시', 2),
       ('48330', '48', '경상남도', '48330', '양산시', 2),
       ('48720', '48', '경상남도', '48720', '의령군', 2),
       ('48730', '48', '경상남도', '48730', '함안군', 2),
       ('48740', '48', '경상남도', '48740', '창녕군', 2),
       ('48820', '48', '경상남도', '48820', '고성군', 2),
       ('48840', '48', '경상남도', '48840', '남해군', 2),
       ('48850', '48', '경상남도', '48850', '하동군', 2),
       ('48860', '48', '경상남도', '48860', '산청군', 2),
       ('48870', '48', '경상남도', '48870', '함양군', 2),
       ('48880', '48', '경상남도', '48880', '거창군', 2),
       ('48890', '48', '경상남도', '48890', '합천군', 2),
       ('50110', '50', '제주특별자치도', '50110', '제주시', 2),
       ('50130', '50', '제주특별자치도', '50130', '서귀포시', 2),
       ('51110', '51', '강원특별자치도', '51110', '춘천시', 2),
       ('51130', '51', '강원특별자치도', '51130', '원주시', 2),
       ('51150', '51', '강원특별자치도', '51150', '강릉시', 2),
       ('51170', '51', '강원특별자치도', '51170', '동해시', 2),
       ('51190', '51', '강원특별자치도', '51190', '태백시', 2),
       ('51210', '51', '강원특별자치도', '51210', '속초시', 2),
       ('51230', '51', '강원특별자치도', '51230', '삼척시', 2),
       ('51720', '51', '강원특별자치도', '51720', '홍천군', 2),
       ('51730', '51', '강원특별자치도', '51730', '횡성군', 2),
       ('51750', '51', '강원특별자치도', '51750', '영월군', 2),
       ('51760', '51', '강원특별자치도', '51760', '평창군', 2),
       ('51770', '51', '강원특별자치도', '51770', '정선군', 2),
       ('51780', '51', '강원특별자치도', '51780', '철원군', 2),
       ('51790', '51', '강원특별자치도', '51790', '화천군', 2),
       ('51800', '51', '강원특별자치도', '51800', '양구군', 2),
       ('51810', '51', '강원특별자치도', '51810', '인제군', 2),
       ('51820', '51', '강원특별자치도', '51820', '고성군', 2),
       ('51830', '51', '강원특별자치도', '51830', '양양군', 2),
       ('52111', '52', '전북특별자치도', '52111', '전주시 완산구', 2),
       ('52113', '52', '전북특별자치도', '52113', '전주시 덕진구', 2),
       ('52130', '52', '전북특별자치도', '52130', '군산시', 2),
       ('52140', '52', '전북특별자치도', '52140', '익산시', 2),
       ('52180', '52', '전북특별자치도', '52180', '정읍시', 2),
       ('52190', '52', '전북특별자치도', '52190', '남원시', 2),
       ('52210', '52', '전북특별자치도', '52210', '김제시', 2),
       ('52710', '52', '전북특별자치도', '52710', '완주군', 2),
       ('52720', '52', '전북특별자치도', '52720', '진안군', 2),
       ('52730', '52', '전북특별자치도', '52730', '무주군', 2),
       ('52740', '52', '전북특별자치도', '52740', '장수군', 2),
       ('52750', '52', '전북특별자치도', '52750', '임실군', 2),
       ('52770', '52', '전북특별자치도', '52770', '순창군', 2),
       ('52790', '52', '전북특별자치도', '52790', '고창군', 2),
       ('52800', '52', '전북특별자치도', '52800', '부안군', 2);

-- 2. 기존 데이터의 지역 이름(region_name, district_name)을 지역 코드로 바꾸는 임시 표입니다. 8번에서 지웁니다.
CREATE TABLE v4_sido_alias (
    alias_name VARCHAR(100) NOT NULL PRIMARY KEY,
    sido_code VARCHAR(5) NOT NULL
) DEFAULT CHARSET = utf8mb4;
INSERT INTO v4_sido_alias (alias_name, sido_code)
SELECT sido_name, sido_code FROM regions WHERE level = 1;
-- 바뀌기 전 공식 이름과 줄인 이름
INSERT INTO v4_sido_alias (alias_name, sido_code)
VALUES ('광주광역시', '12'), ('전라남도', '12'), ('강원도', '51'), ('전라북도', '52'),
       ('서울', '11'), ('부산', '26'), ('대구', '27'), ('인천', '28'), ('광주', '12'), ('대전', '30'),
       ('울산', '31'), ('세종', '36'), ('경기', '41'), ('강원', '51'), ('충북', '43'), ('충남', '44'),
       ('전북', '52'), ('전남', '12'), ('경북', '47'), ('경남', '48'), ('제주', '50');

CREATE TABLE v4_region_map (
    region_name VARCHAR(100) NOT NULL,
    district_name VARCHAR(100),
    sido_code VARCHAR(5),
    region_code VARCHAR(10)
) DEFAULT CHARSET = utf8mb4;
INSERT INTO v4_region_map (region_name, district_name)
SELECT region_name, district_name FROM tour_place
UNION
SELECT region_name, district_name FROM local_post;

-- 시/도를 먼저 정하고, 시/군/구를 찾지 못하면 시/도 코드로 연결합니다. (docs/features/contents.md 지역 코드 규칙)
UPDATE v4_region_map m
    JOIN v4_sido_alias a ON a.alias_name = TRIM(m.region_name)
SET m.sido_code = a.sido_code,
    m.region_code = a.sido_code;
-- 시/군/구 이름이 같으면 연결합니다. 띄어쓰기는 무시합니다. (예: 수원시장안구 = 수원시 장안구)
UPDATE v4_region_map m
    JOIN regions r ON r.level = 2 AND r.sido_code = m.sido_code
        AND REPLACE(r.sigungu_name, ' ', '') = REPLACE(m.district_name, ' ', '')
SET m.region_code = r.region_code;
-- 구 이름만 있으면 시/도 안에서 하나로 정해질 때만 연결합니다. (예: 장안구 → 수원시 장안구)
UPDATE v4_region_map m
    JOIN (SELECT sido_code, SUBSTRING_INDEX(sigungu_name, ' ', -1) AS gu_name, MIN(region_code) AS region_code
          FROM regions
          WHERE level = 2 AND sigungu_name LIKE '% %'
          GROUP BY sido_code, gu_name
          HAVING COUNT(*) = 1) g ON g.sido_code = m.sido_code AND g.gu_name = TRIM(m.district_name)
SET m.region_code = g.region_code
WHERE m.region_code = m.sido_code;
-- 행정구역 개편 전 이름 (2023-07 군위군 경상북도 → 대구광역시, 2018-07 인천 남구 → 미추홀구)
UPDATE v4_region_map m
    JOIN (SELECT '47' AS sido_code, '군위군' AS district_name, '27720' AS region_code
          UNION ALL
          SELECT '28', '남구', '28177') o ON o.sido_code = m.sido_code AND o.district_name = TRIM(m.district_name)
SET m.region_code = o.region_code
WHERE m.region_code = m.sido_code;

-- 3. 이름을 바꿀 테이블의 기존 외래 키를 먼저 풉니다. (V2에서 이름 없이 만든 키)
ALTER TABLE refresh_token DROP FOREIGN KEY refresh_token_ibfk_1;
ALTER TABLE local_post DROP FOREIGN KEY local_post_ibfk_1;
ALTER TABLE tour_place_detail DROP FOREIGN KEY tour_place_detail_ibfk_1;

-- 4. users
RENAME TABLE member TO users;
ALTER TABLE users
    CHANGE COLUMN id user_id BIGINT NOT NULL AUTO_INCREMENT,
    MODIFY COLUMN provider VARCHAR(20) NOT NULL,
    MODIFY COLUMN provider_user_id VARCHAR(100) COLLATE utf8mb4_bin NOT NULL,
    MODIFY COLUMN role VARCHAR(20) NOT NULL DEFAULT 'USER',
    -- 기존 회원은 동의 시각 기록이 없어 마이그레이션 시각으로 채웁니다.
    ADD COLUMN terms_agreed_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP AFTER role,
    ADD COLUMN privacy_agreed_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP AFTER terms_agreed_at,
    ADD COLUMN created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP AFTER privacy_agreed_at,
    ADD COLUMN updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP AFTER created_at,
    RENAME INDEX uk_member_provider TO uk_users_provider,
    RENAME INDEX uk_member_nickname TO uk_users_nickname;
ALTER TABLE users
    ALTER COLUMN terms_agreed_at DROP DEFAULT,
    ALTER COLUMN privacy_agreed_at DROP DEFAULT;
UPDATE users SET provider = UPPER(provider) WHERE provider IN ('kakao', 'google');

-- 5. refresh_tokens (session_id는 재사용 감지 때 세션 전체를 폐기하는 데 씁니다.)
RENAME TABLE refresh_token TO refresh_tokens;
ALTER TABLE refresh_tokens
    DROP PRIMARY KEY,
    ADD COLUMN token_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY FIRST,
    CHANGE COLUMN member_id user_id BIGINT NOT NULL AFTER token_id,
    MODIFY COLUMN token_hash VARCHAR(255) CHARACTER SET ascii NOT NULL,
    MODIFY COLUMN expires_at DATETIME NOT NULL,
    ADD COLUMN created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    ADD UNIQUE KEY uk_refresh_tokens_hash (token_hash),
    RENAME INDEX session_id TO uk_refresh_tokens_session,
    RENAME INDEX idx_refresh_token_member_expiry TO idx_refresh_tokens_user_expiry;
ALTER TABLE refresh_tokens
    ADD CONSTRAINT fk_refresh_tokens_user FOREIGN KEY (user_id) REFERENCES users (user_id) ON DELETE CASCADE;

-- 6. local_posts
-- 작성자 없는 행은 users FK(NOT NULL)를 만족할 수 없어 지웁니다. (V3 로컬 샘플뿐이며 R__local_samples가 다시 넣습니다.)
DELETE FROM local_post WHERE member_id IS NULL;
RENAME TABLE local_post TO local_posts;
ALTER TABLE local_posts
    DROP INDEX idx_local_post_visibility,
    DROP INDEX idx_local_post_region,
    CHANGE COLUMN id post_id BIGINT NOT NULL AUTO_INCREMENT,
    CHANGE COLUMN member_id user_id BIGINT NOT NULL,
    ADD COLUMN region_code VARCHAR(10) AFTER user_id,
    ADD COLUMN post_type VARCHAR(20) NOT NULL DEFAULT 'PLACE' AFTER region_code,
    CHANGE COLUMN content_type content_type_id INT NOT NULL AFTER post_type,
    -- travel_courses 테이블을 만들 때 FK(SET NULL)를 추가합니다.
    ADD COLUMN course_id BIGINT AFTER content_type_id,
    ADD COLUMN place_source VARCHAR(20) AFTER course_id,
    ADD COLUMN external_place_id VARCHAR(50) AFTER place_source,
    ADD COLUMN place_name VARCHAR(150) AFTER external_place_id,
    MODIFY COLUMN address VARCHAR(255) AFTER place_name,
    ADD COLUMN lat DECIMAL(10, 7) AFTER address,
    ADD COLUMN lng DECIMAL(11, 7) AFTER lat,
    MODIFY COLUMN title VARCHAR(150) NOT NULL AFTER lng,
    ADD COLUMN content TEXT AFTER title,
    MODIFY COLUMN like_count INT NOT NULL DEFAULT 0 AFTER content,
    ADD COLUMN is_hidden TINYINT NOT NULL DEFAULT 0 AFTER like_count,
    MODIFY COLUMN created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP AFTER is_hidden,
    ADD COLUMN updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP AFTER created_at;

UPDATE local_posts p
    JOIN v4_region_map m ON m.region_name = p.region_name AND m.district_name <=> p.district_name
SET p.region_code = m.region_code,
    p.is_hidden = IF(p.visible, 0, 1),
    p.post_type = IF(p.content_type_id = 25, 'COURSE', 'PLACE'),
    p.content = '';
-- 시/도를 식별할 수 없는 행은 region_code(NOT NULL, FK)를 채울 수 없어 지웁니다.
DELETE FROM local_posts WHERE region_code IS NULL;

ALTER TABLE local_posts
    MODIFY COLUMN region_code VARCHAR(10) NOT NULL,
    MODIFY COLUMN content TEXT NOT NULL,
    DROP COLUMN region_name,
    DROP COLUMN district_name,
    DROP COLUMN image_url,
    DROP COLUMN visible,
    ADD INDEX idx_local_posts_list (is_hidden, created_at, post_id),
    ADD INDEX idx_local_posts_user (user_id, created_at),
    ADD INDEX idx_local_posts_region (region_code);
ALTER TABLE local_posts
    ADD CONSTRAINT fk_local_posts_user FOREIGN KEY (user_id) REFERENCES users (user_id) ON DELETE CASCADE,
    ADD CONSTRAINT fk_local_posts_region FOREIGN KEY (region_code) REFERENCES regions (region_code);

-- 7. tour_spots (기존 content_id를 spot_id로 유지하고, TourAPI contentId는 문자열 content_id에 둡니다.)
RENAME TABLE tour_place TO tour_spots;
ALTER TABLE tour_spots
    DROP INDEX idx_tour_place_visible_created,
    DROP INDEX idx_tour_place_region,
    CHANGE COLUMN content_id spot_id BIGINT NOT NULL AUTO_INCREMENT,
    ADD COLUMN content_id VARCHAR(20) AFTER spot_id,
    CHANGE COLUMN content_type content_type_id INT NOT NULL AFTER content_id,
    ADD COLUMN region_code VARCHAR(10) AFTER content_type_id,
    MODIFY COLUMN title VARCHAR(200) NOT NULL AFTER region_code,
    CHANGE COLUMN address addr1 VARCHAR(255) AFTER title,
    ADD COLUMN addr2 VARCHAR(255) AFTER addr1,
    ADD COLUMN mapx DECIMAL(11, 7) AFTER addr2,
    ADD COLUMN mapy DECIMAL(10, 7) AFTER mapx,
    CHANGE COLUMN image_url first_image VARCHAR(500) AFTER mapy,
    ADD COLUMN overview TEXT AFTER first_image,
    ADD COLUMN tel VARCHAR(100) AFTER overview,
    ADD COLUMN homepage VARCHAR(500) AFTER tel,
    ADD COLUMN show_flag TINYINT NOT NULL DEFAULT 1 AFTER homepage,
    ADD COLUMN modified_time VARCHAR(14) AFTER show_flag,
    ADD COLUMN modified_at DATETIME AFTER modified_time,
    CHANGE COLUMN created_at synced_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP AFTER modified_at;

UPDATE tour_spots s
    LEFT JOIN tour_place_detail d ON d.content_id = s.spot_id
    LEFT JOIN v4_region_map m ON m.region_name = s.region_name AND m.district_name <=> s.district_name
SET s.content_id = CAST(s.spot_id AS CHAR),
    s.region_code = m.region_code,
    s.overview = d.overview,
    s.show_flag = IF(s.visible, 1, 0);
-- 시/도를 식별할 수 없는 관광 정보는 region_code(NOT NULL, FK)를 채울 수 없어 지웁니다. 다음 TourAPI 적재 때 다시 들어옵니다.
DELETE FROM tour_spots WHERE region_code IS NULL;

ALTER TABLE tour_spots
    MODIFY COLUMN content_id VARCHAR(20) NOT NULL,
    MODIFY COLUMN region_code VARCHAR(10) NOT NULL,
    DROP COLUMN region_name,
    DROP COLUMN district_name,
    DROP COLUMN visible,
    ADD UNIQUE KEY uk_tour_spots_content (content_id),
    ADD INDEX idx_tour_spots_list (show_flag, modified_at, spot_id),
    ADD INDEX idx_tour_spots_region (region_code);
ALTER TABLE tour_spots
    ADD CONSTRAINT fk_tour_spots_region FOREIGN KEY (region_code) REFERENCES regions (region_code);

-- 8. 정리: overview를 tour_spots로 옮긴 캐시 테이블과 2번의 임시 표를 지웁니다.
DROP TABLE tour_place_detail;
DROP TABLE v4_region_map;
DROP TABLE v4_sido_alias;
