# DB 설계

> 팀 기획서(1210 최종)를 기능 단위로 나눈 개발 기준 문서입니다. 기획이 바뀌면 이 문서를 고칩니다.

## 전체 ERD (18개 테이블, `payments`·`guide_recruit_images` 제외)

![Masil ERD](images/erd.png)

ERD는 테이블과 외래 키 관계를 요약합니다. 가입 동의 시각, 관광 정보 수정 시각, 좌표 타입과 파일 삭제 정책은 아래 "주요 테이블 상세 명세"에서 정의합니다.

## DB 설계 핵심 원칙

1. **MyBatis 매핑 친화 구조:** `tour_spots`와 `local_posts` 모두 동일한 **`region_code`(법정동)** 및 **`content_type_id`(8종)**를 보유하여 메인 화면의 통합 목록·필터링(F101·F102) 쿼리를 단일 `UNION ALL` + 동적 `<where>` 조건으로 깔끔하게 처리합니다.
2. **Redis 미사용 · MySQL 단일 저장:** Refresh Token 해시(`refresh_tokens`), 채팅방/참여자 읽음 커서(`chat_participants.last_read_message_id`), 메시지(`chat_messages`), 로컬 파일 경로(`files`)를 모두 MySQL에 저장해 운영 복잡도를 낮춥니다.
3. **법정동 지역 마스터(`regions`):** 내부 지역 코드의 형식은 `features/contents.md` "통합 목록 정렬·응답 및 지역 코드"에서 정의합니다. TourAPI와 TMAP의 응답은 확인한 매핑 규칙으로 내부 코드에 연결합니다.
4. **개인정보 및 탈퇴 보존 정합성:**
   - `local_verifications`에는 GPS 좌표를 두지 않고 `region_code`, `verified_at`, `expires_at`만 저장합니다.
   - 회원 삭제 시 사용자 보유 데이터는 `ON DELETE CASCADE`로 정리하고 남는 게시물의 `like_count`는 같은 트랜잭션에서 갱신합니다. `users` 행 삭제 시 `chat_messages.sender_id`, `files.uploader_id`, `payments.user_id`·`guide_id`는 `SET NULL`이 됩니다. 결제 기록은 지우지 않습니다. `guide_recruits` 행 삭제 시(탈퇴에 따른 연쇄 삭제 포함) `chat_rooms.recruit_id`가 `SET NULL`이 됩니다. 삭제 대상 파일은 `features/users.md` "회원 탈퇴 정책"의 파일 삭제 규칙으로 정리합니다.

## 전체 테이블 목록 요약 (20개 테이블)

| 도메인 | 테이블명 | 설명 | 비고 |
| --- | --- | --- | --- |
| **회원 · 인증** | `users` | 회원 기본 정보 및 소셜 제공자 식별·가입 동의 이력 | `UK(provider, provider_user_id)`, `UK(nickname)` |
| **회원 · 인증** | `refresh_tokens` | JWT Refresh Token 해시 및 만료 관리 | 회전(Rotation) 시 새 행을 넣고 기존 토큰은 유예 동안만 인정 |
| **회원 · 인증** | `local_verifications` | 현지인 동네 인증 상태 (90일 유효) | `UK(user_id)` (1인 1지역), 좌표 미저장 |
| **지역 · 관광** | `regions` | 법정동 시/도 · 시/군/구 코드 마스터 | 내부 지역 코드, 외부 응답 매핑 |
| **지역 · 관광** | `tour_spots` | TourAPI 전국 8종 관광 데이터 및 상세 캐시 | `show_flag = 0` 비노출 처리 |
| **지역 · 관광** | `tour_sync_logs` | TourAPI 최초 적재·03:00 배치·수동 실행 이력 | 관리자 이력 조회 연동 |
| **여행 코스** | `travel_courses` | TMAP 기반 여행 코스 출발·도착·전체 경로 | `route_polyline` JSON 저장 |
| **여행 코스** | `course_stops` | 코스 내 경유지 순서 및 구간 이동시간 | 코스당 최대 10개 경유지 |
| **추천 · 소통** | `local_posts` | 인증 현지인의 장소·코스 추천 콘텐츠 | `content_type_id` 8종 공통 체계 |
| **추천 · 소통** | `local_post_images` | 추천 콘텐츠 첨부 이미지 매핑 | 최대 10장 (`sort_order`) |
| **추천 · 소통** | `comments` | 추천 콘텐츠 댓글 및 1단계 대댓글 | `parent_comment_id` 자기 참조 |
| **추천 · 소통** | `likes` | 추천 콘텐츠 좋아요 | `UK(post_id, user_id)` 중복 방지 |
| **가이드 모집** | `guide_recruits` | 인증 현지인의 가이드 동행 모집 글 | `fee_amount`는 결제 금액 |
| **가이드 모집** | `guide_recruit_images` | 모집 글 첨부 사진 매핑 (V19에서 추가) | 최대 10장 (`sort_order`) |
| **가이드 모집** | `guide_applications` | 회원의 가이드 참여 신청 및 승인 상태 | `UK(recruit_id, user_id)` |
| **가이드 모집** | `payments` | 참가비 결제·환불·정산 기록 (V14·V15에서 추가) | 탈퇴·삭제 후에도 보존 (`SET NULL`) |
| **채팅 · 파일** | `chat_rooms` | 1:1 문의 및 모집 그룹 채팅방 | `is_read_only` (상대 탈퇴 1:1 방) |
| **채팅 · 파일** | `chat_participants` | 채팅방 참여자 및 마지막 읽은 메시지 ID | 미읽음 메시지 수 계산 |
| **채팅 · 파일** | `chat_messages` | 채팅 메시지 (텍스트·이미지·파일·시스템) | `sender_id NULL` → `"탈퇴한 회원"` |
| **채팅 · 파일** | `files` | 업로드 파일 메타데이터 및 로컬 저장 경로 | `FileStorageService` 인터페이스 연동 |

## 주요 테이블 상세 명세

### 회원 · 인증 도메인 (`users`, `refresh_tokens`, `local_verifications`)

- **`users`**

| 컬럼명 | 데이터 타입 | 제약 조건 | 설명 |
| --- | --- | --- | --- |
| `user_id` | `BIGINT` | `PK, AUTO_INCREMENT` | 회원 고유 번호 |
| `provider` | `VARCHAR(20)` | `NOT NULL, UK1` | OAuth 제공자 (`KAKAO`, `GOOGLE`) |
| `provider_user_id` | `VARCHAR(100)` | `NOT NULL, UK1` | 소셜 제공자 고유 사용자 ID |
| `nickname` | `VARCHAR(12)` | `NOT NULL, UNIQUE` | 한글·영문·숫자 2~12자. 자동 생성 시에만 `#숫자`를 허용하며 접미사를 포함해 최대 12자 |
| `role` | `VARCHAR(20)` | `NOT NULL, DEFAULT 'USER'` | 권한 (`USER`, `ADMIN`) |
| `terms_agreed_at` / `privacy_agreed_at` | `DATETIME` / `DATETIME` | `NOT NULL` | 이용약관 / 개인정보 수집·이용에 각각 동의한 시각(서버 기록) |
| `created_at` | `DATETIME` | `NOT NULL` | 가입 일시 |
| `updated_at` | `DATETIME` | `NOT NULL` | 수정 일시 |

- **`refresh_tokens`**

| 컬럼명 | 데이터 타입 | 제약 조건 | 설명 |
| --- | --- | --- | --- |
| `token_id` | `BIGINT` | `PK, AUTO_INCREMENT` | 토큰 고유 번호 |
| `user_id` | `BIGINT` | `NOT NULL, FK(users.user_id) CASCADE` | 소유 회원 ID |
| `token_hash` | `VARCHAR(255)` | `NOT NULL, UNIQUE` | Refresh Token SHA-256 해시 |
| `session_id` | `CHAR(36)` | `NOT NULL, INDEX` | 로그인 세션 ID (UUID). 회전해도 유지하며, 재사용 감지·로그아웃 시 이 세션의 토큰을 폐기. 한 세션에 유예 중인 토큰까지 여러 행이 있을 수 있음(V20에서 UNIQUE를 일반 인덱스로 바꿈) |
| `expires_at` | `DATETIME` | `NOT NULL` | 만료 일시 (14일) |
| `rotated_at` | `DATETIME(3)` | `NULL` | 새 토큰으로 회전한 일시. `NULL`이면 아직 회전하지 않은 토큰. 회전 뒤 10초까지만 다시 받음(`features/auth.md` 정책 8번). V20에서 추가 |
| `created_at` | `DATETIME` | `NOT NULL` | 발급 일시 |

- **`local_verifications`**

| 컬럼명 | 데이터 타입 | 제약 조건 | 설명 |
| --- | --- | --- | --- |
| `verification_id` | `BIGINT` | `PK, AUTO_INCREMENT` | 인증 고유 번호 |
| `user_id` | `BIGINT` | `NOT NULL, UNIQUE, FK(users.user_id) CASCADE` | 회원당 1개 지역만 인증 |
| `region_code` | `VARCHAR(10)` | `NOT NULL, FK(regions.region_code)` | 인증된 법정동 시/군/구 코드 |
| `verified_at` | `DATETIME` | `NOT NULL` | 인증 완료 일시 |
| `expires_at` | `DATETIME` | `NOT NULL` | 만료 일시 (`verified_at + 90일`) |

### 지역 · 관광(TourAPI) 도메인 (`regions`, `tour_spots`, `tour_sync_logs`)

- **`regions`**

| 컬럼명 | 데이터 타입 | 제약 조건 | 설명 |
| --- | --- | --- | --- |
| `region_code` | `VARCHAR(10)` | `PK` | 내부 조회 키. 시/도 행은 2자리 `sido_code`, 시/군/구 행은 5자리 `sigungu_code` |
| `sido_code` | `VARCHAR(5)` | `NOT NULL` | 내부 시/도 코드 2자리. 소속 시/군/구 행에도 저장 |
| `sido_name` | `VARCHAR(30)` | `NOT NULL` | 시/도 명칭 (예: 서울특별시) |
| `sigungu_code` | `VARCHAR(5)` | `NULL` | 5자리 전체 시/군/구 코드. 시/도 행에서는 `NULL` |
| `sigungu_name` | `VARCHAR(30)` | `NULL` | 시/군/구 명칭 (예: 종로구) |
| `level` | `TINYINT` | `NOT NULL` | 행정 계층 (`1`: 시/도, `2`: 시/군/구) |

- **`tour_spots`**

| 컬럼명 | 데이터 타입 | 제약 조건 | 설명 |
| --- | --- | --- | --- |
| `spot_id` | `BIGINT` | `PK, AUTO_INCREMENT` | 관광지 내부 PK |
| `content_id` | `VARCHAR(20)` | `NOT NULL, UNIQUE` | TourAPI `contentId` |
| `content_type_id` | `INT` | `NOT NULL` | 유형 코드 8종 (`12,14,15,25,28,32,38,39`) |
| `region_code` | `VARCHAR(10)` | `NOT NULL, FK(regions.region_code)` | 내부 시/군/구 코드. 시/군/구가 없는 관광 정보는 식별된 시/도 코드 사용 |
| `title` | `VARCHAR(200)` | `NOT NULL` | 관광지 제목 (`LIKE` 검색 대상) |
| `addr1` / `addr2` | `VARCHAR(255)` | `NULL` | 기본 주소 / 상세 주소 |
| `mapx` / `mapy` | `DECIMAL(11,7)` / `DECIMAL(10,7)` | `NULL` | WGS84 경도 / 위도 |
| `first_image` | `VARCHAR(500)` | `NULL` | 대표 이미지 URL |
| `photos` | `JSON` | `NULL` | 추가 사진 URL 배열, 최대 20장. 상세 화면 진입 시 조회 후 캐시하고 없는 곳은 빈 배열. V18에서 추가 |
| `overview` | `TEXT` | `NULL` | 상세 설명 (상세 화면 진입 시 조회 후 DB 캐시) |
| `ai_guide` | `JSON` | `NULL` | 상세 설명과 이용 정보를 AI가 정리한 소개 (`headline`, `highlights`, `recommendedFor`). 회원이 처음 요약할 때 만들고, 원본 수정시각이 바뀌면 비움. V17에서 추가 |
| `usage_info` | `JSON` | `NULL` | 유형마다 다른 이용 정보 (`startDate`, `endDate`, `items[{label, value}]`). 상세 화면 진입 시 조회 후 캐시하고, 원본 수정시각이 바뀌면 `photos`와 함께 비움. V18에서 추가 |
| `tel` / `homepage` | `VARCHAR(100)` / `VARCHAR(500)` | `NULL` | 전화번호 / 홈페이지 주소 (상세 설명과 함께 조회 후 캐시. 없는 곳은 빈 문자열) |
| `show_flag` | `TINYINT` | `NOT NULL, DEFAULT 1` | TourAPI 표출 여부 (`1`=표출, `0`=비노출) |
| `modified_time` | `VARCHAR(14)` | `NULL` | TourAPI 원본 수정시각 |
| `modified_at` | `DATETIME` | `NULL` | 원본을 날짜·시간으로 변환한 최신순 정렬 기준 |
| `synced_at` | `DATETIME` | `NOT NULL` | 동기화 반영 일시 |

- **`tour_sync_logs`**

| 컬럼명 | 데이터 타입 | 제약 조건 | 설명 |
| --- | --- | --- | --- |
| `sync_id` | `BIGINT` | `PK, AUTO_INCREMENT` | 동기화 로그 PK |
| `sync_type` | `VARCHAR(20)` | `NOT NULL` | `INITIAL` / `SCHEDULED` / `MANUAL` |
| `target_date` | `VARCHAR(8)` | `NULL` | 기준일 (`YYYYMMDD`) |
| `status` | `VARCHAR(20)` | `NOT NULL` | `RUNNING` / `SUCCESS` / `FAILED` |
| `inserted_count` / `updated_count` / `hidden_count` | `INT` | `NOT NULL, DEFAULT 0` | 신규 / 수정 / 비노출 처리 건수 |
| `error_message` | `TEXT` | `NULL` | 실패 시 오류 메시지 |
| `started_at` / `finished_at` | `DATETIME` | `NOT NULL` / `NULL` | 실행 시작 / 종료 일시 |

### 여행 코스(TMAP) 도메인 (`travel_courses`, `course_stops`)

- **`travel_courses`**

| 컬럼명 | 데이터 타입 | 제약 조건 | 설명 |
| --- | --- | --- | --- |
| `course_id` | `BIGINT` | `PK, AUTO_INCREMENT` | 여행 코스 PK |
| `user_id` | `BIGINT` | `NOT NULL, FK(users.user_id) CASCADE` | 작성 회원 ID |
| `title` | `VARCHAR(100)` | `NOT NULL` | 코스 제목 |
| `departure_name` / `departure_lat` / `departure_lng` | `VARCHAR(150)` / `DECIMAL(10,7)` / `DECIMAL(11,7)` | `NOT NULL` | 출발지 이름 / WGS84 위도 / 경도 |
| `arrival_name` / `arrival_lat` / `arrival_lng` | `VARCHAR(150)` / `DECIMAL(10,7)` / `DECIMAL(11,7)` | `NOT NULL` | 도착지 이름 / WGS84 위도 / 경도 |
| `departure_time` | `DATETIME` | `NOT NULL` | 출발 예정 시각 |
| `travel_mode` | `VARCHAR(10)` | `NOT NULL, DEFAULT 'CAR'` | 이동 수단 (`CAR` 자동차, `WALK` 도보). V16에서 추가 |
| `total_distance_m` / `total_duration_sec` | `INT` | `NOT NULL, DEFAULT 0` | 총 거리(m) 및 예상 이동시간(초) |
| `route_polyline` | `MEDIUMTEXT` | `NULL` | TMAP 경로 좌표 JSON |
| `created_at` / `updated_at` | `DATETIME` | `NOT NULL` | 생성 / 수정 일시 |

- **`course_stops`**

| 컬럼명 | 데이터 타입 | 제약 조건 | 설명 |
| --- | --- | --- | --- |
| `stop_id` | `BIGINT` | `PK, AUTO_INCREMENT` | 경유지 PK |
| `course_id` | `BIGINT` | `NOT NULL, FK(travel_courses.course_id) CASCADE` | 소속 코스 ID |
| `stop_order` | `INT` | `NOT NULL` | 방문 순서 (`1` ~ `10`, 최대 10개) |
| `source_type` | `VARCHAR(20)` | `NOT NULL` | 장소 출처 (`TOUR_API`, `TMAP`) |
| `external_place_id` | `VARCHAR(50)` | `NOT NULL` | TourAPI `contentId` 또는 TMAP POI ID |
| `place_name` / `address` | `VARCHAR(150)` / `VARCHAR(255)` | `NOT NULL` / `NULL` | 장소명 / 주소 |
| `lat` / `lng` | `DECIMAL(10,7)` / `DECIMAL(11,7)` | `NOT NULL` | 위도 / 경도 |
| `leg_distance_m` / `leg_duration_sec` | `INT` | `NULL` | 직전 지점→현 지점 구간 거리(m) / 시간(초) |

### 현지인 추천·소통 도메인 (`local_posts`, `local_post_images`, `comments`, `likes`)

- **`local_posts`**

| 컬럼명 | 데이터 타입 | 제약 조건 | 설명 |
| --- | --- | --- | --- |
| `post_id` | `BIGINT` | `PK, AUTO_INCREMENT` | 추천 콘텐츠 PK |
| `user_id` | `BIGINT` | `NOT NULL, FK(users.user_id) CASCADE` | 작성자 (인증 현지인) |
| `region_code` | `VARCHAR(10)` | `NOT NULL, FK(regions.region_code)` | 인증된 법정동 시/군/구 코드 |
| `post_type` | `VARCHAR(20)` | `NOT NULL` | `PLACE`(장소 추천) / `COURSE`(코스 추천) |
| `content_type_id` | `INT` | `NOT NULL` | 유형 코드 8종 (`12~39`, 코스 추천 시 `25`) |
| `course_id` | `BIGINT` | `NULL, FK(travel_courses.course_id) SET NULL` | 코스 추천 시 연결 코스 ID |
| `place_source` / `external_place_id` | `VARCHAR(20)` / `VARCHAR(50)` | `NULL` | 장소 추천 시 출처(`TOUR_API`/`TMAP`) 및 ID |
| `place_name` / `address` | `VARCHAR(150)` / `VARCHAR(255)` | `NULL` | 장소 추천 시 장소명 / 주소 |
| `lat` / `lng` | `DECIMAL(10,7)` / `DECIMAL(11,7)` | `NULL` | 장소 추천 시 WGS84 위도 / 경도 |
| `title` / `content` | `VARCHAR(150)` / `TEXT` | `NOT NULL` | 제목 / 본문 |
| `like_count` | `INT` | `NOT NULL, DEFAULT 0` | 좋아요 수 캐시. 좋아요 토글과 회원 탈퇴 시 `likes` 변경과 같은 트랜잭션에서 갱신 |
| `is_hidden` | `TINYINT` | `NOT NULL, DEFAULT 0` | 관리자 숨김 여부 |
| `created_at` / `updated_at` | `DATETIME` | `NOT NULL` | 작성 / 수정 일시 |

- **`local_post_images`**, **`comments`**, **`likes`**

| 테이블 | 주요 컬럼 및 제약 | 설명 |
| --- | --- | --- |
| `local_post_images` | `post_image_id`(PK), `post_id`(FK CASCADE), `file_id`(FK CASCADE), `sort_order`(INT, 1~10), `UK(post_id, sort_order)`, `UK(file_id)` | 추천 콘텐츠 첨부 사진 순서 관리 (최대 10장) |
| `comments` | `comment_id`(PK), `post_id`(FK CASCADE), `user_id`(FK CASCADE), `parent_comment_id`(FK self CASCADE NULL), `content`(TEXT), `is_hidden`(TINYINT) | 댓글 및 1단계 대댓글 (부모 댓글의 `parent_comment_id`가 `NULL`일 때만 대댓글 허용) |
| `likes` | `like_id`(PK), `post_id`(FK CASCADE), `user_id`(FK CASCADE), `UK(post_id, user_id)`, `created_at` | 회원당 1회 좋아요 중복 방지 |

### 가이드 모집 도메인 (`guide_recruits`, `guide_recruit_images`, `guide_applications`, `payments`)

- **`guide_recruits`**

| 컬럼명 | 데이터 타입 | 제약 조건 | 설명 |
| --- | --- | --- | --- |
| `recruit_id` | `BIGINT` | `PK, AUTO_INCREMENT` | 가이드 모집 글 PK |
| `user_id` | `BIGINT` | `NOT NULL, FK(users.user_id) CASCADE` | 작성자 (인증 현지인) |
| `region_code` | `VARCHAR(10)` | `NOT NULL, FK(regions.region_code)` | 인증된 지역 코드 |
| `course_id` | `BIGINT` | `NULL, FK(travel_courses.course_id) SET NULL` | 연결 여행 코스 ID |
| `title` / `description` | `VARCHAR(150)` / `TEXT` | `NOT NULL` | 모집 제목 / 소개 |
| `meeting_at` / `meeting_place` | `DATETIME` / `VARCHAR(200)` | `NOT NULL` | 모임 일시 / 집결 장소 |
| `max_participants` | `INT` | `NOT NULL` | 모집 정원 |
| `fee_amount` | `INT` | `NOT NULL, DEFAULT 0` | 참가비(원). 0이면 결제하지 않음 |
| `status` | `VARCHAR(20)` | `NOT NULL, DEFAULT 'OPEN'` | `OPEN`(모집중) / `CLOSED`(마감) / `CANCELED`(취소) |
| `is_hidden` | `TINYINT` | `NOT NULL, DEFAULT 0` | 관리자 숨김 여부 |
| `created_at` / `updated_at` | `DATETIME` | `NOT NULL` | 작성 / 수정 일시 |

- **`guide_recruit_images`** (V19에서 추가)

| 컬럼명 | 데이터 타입 | 제약 조건 | 설명 |
| --- | --- | --- | --- |
| `recruit_image_id` | `BIGINT` | `PK, AUTO_INCREMENT` | 모집 글 사진 PK |
| `recruit_id` | `BIGINT` | `NOT NULL, FK(guide_recruits.recruit_id) CASCADE, UK1` | 모집 글 ID |
| `file_id` | `BIGINT` | `NOT NULL, FK(files.file_id) CASCADE, UNIQUE` | 사진 파일 ID. 파일 하나는 글 하나에만 붙음 |
| `sort_order` | `INT` | `NOT NULL, UK1` | 보여 줄 순서 (1~10) |

- **`guide_applications`**

| 컬럼명 | 데이터 타입 | 제약 조건 | 설명 |
| --- | --- | --- | --- |
| `application_id` | `BIGINT` | `PK, AUTO_INCREMENT` | 참여 신청 PK |
| `recruit_id` | `BIGINT` | `NOT NULL, FK(guide_recruits.recruit_id) CASCADE, UK1` | 모집 글 ID |
| `user_id` | `BIGINT` | `NOT NULL, FK(users.user_id) CASCADE, UK1` | 신청 회원 ID (모집당 1회 신청) |
| `message` | `VARCHAR(500)` | `NULL` | 신청 한마디 |
| `status` | `VARCHAR(20)` | `NOT NULL, DEFAULT 'PENDING'` | `PENDING` / `APPROVED` / `REJECTED` / `CANCELED` |
| `created_at` / `updated_at` | `DATETIME` | `NOT NULL` | 신청(다시 신청하면 그때로 바뀜) / 상태 변경 일시 |

- **`payments`**

| 컬럼명 | 데이터 타입 | 제약 조건 | 설명 |
| --- | --- | --- | --- |
| `payment_id` | `BIGINT` | `PK, AUTO_INCREMENT` | 결제 PK |
| `order_id` | `VARCHAR(64)` | `NOT NULL, UNIQUE` | 토스에 보내는 주문번호 (`masil-UUID`) |
| `user_id` | `BIGINT` | `NULL, FK(users.user_id) SET NULL` | 결제한 회원 |
| `recruit_id` | `BIGINT` | `NULL, FK(guide_recruits.recruit_id) SET NULL` | 모집 글 |
| `application_id` | `BIGINT` | `NULL, FK(guide_applications.application_id) SET NULL` | 참여 신청. 취소 후 다시 신청하면 결제가 여러 건일 수 있음 |
| `guide_id` | `BIGINT` | `NULL, FK(users.user_id) SET NULL` | 정산받는 가이드 (모집 글 작성자) |
| `order_name` | `VARCHAR(100)` | `NOT NULL` | 결제할 때의 모집 제목(100자로 줄임) |
| `amount` | `INT` | `NOT NULL` | 결제 금액(원) |
| `platform_fee` | `INT` | `NULL` | 마실 수수료(원). 결제 승인 때 정함. 정산 금액은 `amount - platform_fee` |
| `status` | `VARCHAR(20)` | `NOT NULL, DEFAULT 'READY'` | `READY` / `CONFIRMING` / `PAID` / `SETTLED` / `FAILED` / `REFUNDING` / `REFUNDED` (`features/payments.md`) |
| `payment_key` | `VARCHAR(200)` | `NULL` | 토스 결제 키 |
| `method` / `receipt_url` | `VARCHAR(30)` / `VARCHAR(500)` | `NULL` | 결제 수단 / 영수증 주소 |
| `cancel_reason` | `VARCHAR(200)` | `NULL` | 환불 이유 |
| `approved_at` / `refunded_at` | `DATETIME` | `NULL` | 토스가 알려 준 승인 / 취소 시각(한국 시간) |
| `settle_due_at` / `settled_at` | `DATETIME` | `NULL` | 정산 예정(모임 일시 + 3일) / 정산 완료 일시 |
| `created_at` / `updated_at` | `DATETIME` | `NOT NULL` | 주문 / 상태 변경 일시 |

- 카드 번호 같은 결제 수단 정보는 저장하지 않습니다.
- 인덱스: `idx_payments_user(user_id)`, `idx_payments_recruit(recruit_id)`, `idx_payments_application(application_id)`, `idx_payments_guide(guide_id)`, `idx_payments_status_updated(status, updated_at)`

### 채팅 · 파일 도메인 (`chat_rooms`, `chat_participants`, `chat_messages`, `files`)

- **`chat_rooms`**, **`chat_participants`**, **`chat_messages`**

| 테이블 | 주요 컬럼 및 제약 | 설명 |
| --- | --- | --- |
| `chat_rooms` | `room_id`(PK), `room_type`(`DIRECT`/`GROUP`), `recruit_id`(BIGINT NULL, FK `guide_recruits` `SET NULL`, V13에서 추가), `title`(VARCHAR(100) NULL), `room_key`(VARCHAR(80) NULL, UK), `user_low_id`·`user_high_id`(BIGINT NULL, FK 없음), `last_message_id`(BIGINT NULL, FK 없음), `is_read_only`(TINYINT DEFAULT 0), `created_at` | 1:1 문의방 및 모집 승인자 그룹 채팅방. 모집 글이 삭제되어도 방은 유지(`recruit_id`만 NULL). 탈퇴 시 그룹방과 상대가 참여 중인 1:1 방은 유지(1:1 방은 읽기 전용), 상대가 참여 중이 아닌 1:1 방은 삭제 |
| `chat_participants` | `participant_id`(PK), `room_id`(FK CASCADE, UK1), `user_id`(FK CASCADE, UK1), `last_read_message_id`(BIGINT NULL), `joined_at` | 방 참여자 목록 및 미읽음 수 계산용 커서 |
| `chat_messages` | `message_id`(PK), `room_id`(FK CASCADE), `sender_id`(FK `users` `SET NULL`), `message_type`(`TEXT`/`IMAGE`/`FILE`/`SYSTEM`/`LEAVE`), `content`(VARCHAR(1000) NULL), `file_id`(FK `SET NULL`), `created_at` | 탈퇴 시 `sender_id`를 `NULL`로 설정해 메시지 보존 및 `"탈퇴한 회원"` 표기. `LEAVE`는 채팅방 나가기 안내(`"{닉네임}님이 나갔습니다."`)로, 미읽음 수와 채팅 목록의 마지막 메시지에서 제외하고 API·STOMP에는 `SYSTEM`으로 내보냄 |

- `chat_rooms` 보조 컬럼
  - `room_key`: 같은 방을 두 번 만들지 않게 하는 고유 키입니다. 1:1 방은 `direct:{작은 회원 ID}:{큰 회원 ID}:{recruitId, 없으면 0}`, 그룹방은 `group:{recruitId}`입니다.
  - `title`: 그룹방을 만들 때의 모집 제목입니다. 화면에는 모집 글의 현재 제목을 보여 주고, 글이 지워졌을 때만 이 값을 씁니다. 1:1 방은 `NULL`이고, 문의한 모집은 API 응답의 `recruitTitle`(모집 글의 현재 제목)로 구분합니다.
  - `user_low_id`·`user_high_id`: 1:1 방 두 회원의 ID(작은 쪽·큰 쪽)이고 그룹방은 `NULL`입니다. 탈퇴한 회원의 ID도 남깁니다.
  - `last_message_id`: 방의 마지막 메시지 ID입니다. 메시지를 저장하는 트랜잭션에서 갱신합니다.
- 인덱스: `idx_chat_rooms_recruit(recruit_id)`, `idx_chat_rooms_user_low(user_low_id)`, `idx_chat_rooms_user_high(user_high_id)`, `idx_chat_participants_user(user_id)`, `idx_chat_messages_room_message(room_id, message_id)`, `idx_chat_messages_sender(sender_id)`, `idx_chat_messages_file(file_id)`

- **`files`**

| 컬럼명 | 데이터 타입 | 제약 조건 | 설명 |
| --- | --- | --- | --- |
| `file_id` | `BIGINT` | `PK, AUTO_INCREMENT` | 파일 PK |
| `uploader_id` | `BIGINT` | `NULL, FK(users.user_id) SET NULL` | 업로드한 회원 ID. 회원 행 삭제 시 `NULL` |
| `domain_type` | `VARCHAR(20)` | `NOT NULL` | 사용 기능 (`LOCAL_POST`, `GUIDE_RECRUIT`, `CHAT`) |
| `original_name` | `VARCHAR(255)` | `NOT NULL` | 업로드한 원래 파일 이름 |
| `stored_name` | `VARCHAR(100)` | `NOT NULL, UNIQUE` | 저장 파일 이름 (`UUID.확장자`) |
| `storage_path` | `VARCHAR(500)` | `NOT NULL` | 업로드 폴더 기준 저장 위치 키 (예: `chat/2026/12/<uuid>.png`). 절대 경로는 저장하지 않음 |
| `content_type` | `VARCHAR(100)` | `NOT NULL` | 확장자로 정한 Content-Type |
| `file_size` | `BIGINT` | `NOT NULL` | 저장한 파일 크기(바이트). 이미지는 메타데이터를 지운 뒤의 크기 |
| `created_at` | `DATETIME` | `NOT NULL, DEFAULT CURRENT_TIMESTAMP` | 업로드 일시 |
| `pending_delete_at` | `DATETIME` | `NULL` | 삭제 대기 표시 일시. 값이 있으면 다운로드를 차단하고, 디스크 삭제가 끝나면 행을 삭제 |

- 인덱스: `idx_files_uploader(uploader_id, domain_type)`, `idx_files_pending_delete(pending_delete_at)`
