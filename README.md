# Masil 백엔드

Masil의 관광 정보·현지인 추천 조회와 회원 API를 제공하는 Spring Boot 프로젝트입니다. JDK 21, Spring Boot 4.1.0, Maven Wrapper, MySQL 8.4를 사용합니다.

## 구현 상태

| 기능 | 현재 확인할 수 있는 범위 |
| --- | --- |
| F101 관광 정보·추천 조회 | 통합 목록(12건 고정, `page` 1~1000), 최신순·이름순·좋아요순, 관광지 상세 조회(설명·홈페이지·이용 정보·사진 캐시, 근처 관광지와 음식점), 소개글을 정리한 AI 소개와 내 기록으로 계산한 추천도(회원) |
| F102 검색·필터 | 출처(`ALL`·`TOUR`·`LOCAL`), 법정동 시/도·시/군/구 코드, 콘텐츠 유형 8종, 제목·주소 키워드 검색 |
| F103 회원 관리 | 소셜 로그인 후 가입, 닉네임 중복 확인·변경, 탈퇴 전 삭제 건수 조회, 회원·추천 글·로그인 세션 삭제 |
| F104 마이페이지 API | 내 정보, 내 추천 콘텐츠, 내 여행 코스, 내 모집 글, 내 참여 신청, 내 결제 내역, 내 정산 내역 조회. 현지인 인증과 그 밖의 활동 목록은 각 기능과 연동 예정 |
| F105 로그인 작업본 | 카카오·구글 OAuth 진입과 콜백, 신규 사용자 가입 동의(`POST /api/v1/auth/agreements`), JWT 발급·갱신·로그아웃. 모의 OAuth로 검증했으며 실제 제공자 연동은 검증하지 않음 |
| F201 여행 코스 | 코스·경유지(최대 10개) 저장·상세·수정·삭제, 작성자·공개 연결 기준 조회 권한, 연결 글이 있으면 삭제 거부. TMAP 장소 검색, 방문 순서 추천, 경로·구간별 이동시간 조회 |
| F301 현지인 동네 인증 | GPS 좌표를 TMAP 역지오코딩으로 시/군/구에 맞춰 인증(회원당 1개 지역, 90일), 좌표는 저장하지 않음. `GET /api/v1/local-verifications/me`, `POST /api/v1/local-verifications`. 다른 기능은 `LocalVerificationQueryService`로 인증 여부를 확인 |
| F401 현지인 추천 글 | 인증한 지역의 장소·코스 추천 등록, 상세 조회, 작성자의 수정(사진 최대 10장)·삭제 |
| F501 댓글·좋아요 | 추천 글의 댓글·1단계 대댓글 작성·목록·삭제, 좋아요 토글과 좋아요 수 동기화 |
| F601 가이드 모집 | 인증한 지역의 모집 글 등록·목록·상세·수정(사진 최대 10장)·마감·취소, 참여 신청·취소, 신청 승인(정원 확인)·거절. 승인하면 그룹 채팅방에 초대하고, 취소·탈퇴하면 연결된 채팅방에 알림 |
| F602 참가비 결제 | 승인된 신청의 참가비를 토스페이먼츠 테스트 결제로 결제, 신청·모집 취소와 탈퇴 시 전액 환불, 응답을 받지 못한 결제·환불의 자동 마무리, 모임 3일 뒤 수수료 10%를 뺀 모의 정산(송금 없음). 가짜 토스 서버로 검증했으며 실제 토스 테스트 키로는 검증하지 않음 |
| F701 실시간 채팅 | 1:1 문의방 생성·재사용(두 회원·모집 글당 하나), 그룹방·시스템 메시지(가이드 모집 연동용 `ChatRoomCommandService`), 메시지 이력(최신순 커서), 미읽음 수·읽음 위치, 나가기, STOMP(`/ws-stomp`) 실시간 전송·이미지/파일 첨부, 탈퇴 시 1:1 방 읽기 전용(`ChatWithdrawalService`), 최근 대화 AI 요약 |
| F801 파일 저장 | 이미지·파일 업로드(`domainType`별 확장자, 파일당 10MB, 이미지는 촬영 위치 같은 메타데이터를 지우고 저장), 업로더 본인·채팅방 참여자(`CHAT`)·공개 추천 글의 사진(`LOCAL_POST`)과 공개 모집 글의 사진(`GUIDE_RECRUIT`, 둘 다 비회원 포함) 다운로드, 삭제 대기 표시 후 디스크·행 정리 |
| F901 관리자 대시보드 | 관리자(`role = 'ADMIN'`) 전용 회원 목록·닉네임·인증 상태 검색, 강제 탈퇴(일반 탈퇴와 같은 정리, 관리자 계정 제외), 현지인 인증 해제, 추천 글·모집 글·댓글 숨김·공개·영구 삭제(모임 전 모집 글은 환불·취소 알림), TourAPI 동기화 이력 조회·수동 실행. API와 응답 형식은 `docs/features/admin.md` |
| F1001-A TourAPI 최초 적재 | 전국 8개 콘텐츠 유형 목록을 `tour_spots`에 한 번 적재(실행 방법은 아래 TourAPI 항목), 실행 이력은 `tour_sync_logs`. 테스트 DB에서 약 5만 건 적재를 확인함 |
| F1001-B TourAPI 변경분 동기화 | 매일 03:00(한국 시간)에 바뀐 관광 정보만 반영하고, 비표출로 바뀐 항목은 `show_flag = 0`으로 숨김. 실행 이력은 `tour_sync_logs`. 테스트 DB에서 실제 TourAPI로 닷새 치(약 6,760건) 반영을 확인함 |

## 로컬 실행

이미 `127.0.0.1:13306`에서 Masil 개발 DB를 사용 중이면 해당 DB를 그대로 연결할 수 있습니다. 새 DB가 필요하면 Docker Desktop을 실행하고 MySQL 8.4를 시작합니다. 아래 비밀번호는 로컬 개발 예시입니다.

```powershell
docker run -d --name masil-backend-mysql `
  -p 127.0.0.1:13306:3306 `
  -e MYSQL_DATABASE=masil `
  -e MYSQL_USER=masil `
  -e MYSQL_PASSWORD=masil-local-only `
  -e MYSQL_RANDOM_ROOT_PASSWORD=yes `
  --mount type=volume,source=masil-backend-mysql-data,target=/var/lib/mysql `
  mysql:8.4
```

다음부터는 `docker start masil-backend-mysql`로 시작할 수 있습니다. MySQL이 준비되면 `pom.xml`이 있는 폴더에서 백엔드를 실행합니다.

```powershell
.\mvnw.cmd -v
$env:SPRING_PROFILES_ACTIVE = 'local'
.\mvnw.cmd spring-boot:run
```

- `mvnw.cmd -v`에서 Maven이 Java 21을 사용하는지 확인합니다. 다른 버전이면 `JAVA_HOME`을 JDK 21 설치 경로로 설정합니다. macOS와 Linux에서는 `SPRING_PROFILES_ACTIVE=local ./mvnw spring-boot:run`으로 실행합니다.
- STS에서는 **File → Import → Maven → Existing Maven Projects**에서 `pom.xml`이 있는 폴더를 선택합니다. `MasilApplication` 실행 구성에서 JDK 21을 선택하고 **Program arguments**에 `--spring.profiles.active=local`을 추가합니다.
- 설치형 MySQL을 쓴다면 `masil` DB와 접근 계정을 만든 뒤 `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`를 설정합니다. Docker에서 호스트 포트를 바꿨다면 `MASIL_DB_PORT`도 같은 값으로 설정합니다.
- `local` 프로필은 DB 연결의 시간대를 한국 시간(`+09:00`)으로 맞춥니다. `SPRING_DATASOURCE_URL`을 직접 설정할 때는 주소 끝에 `?connectionTimeZone=%2B09:00&forceConnectionTimeZoneToSession=true`를 붙입니다. 빠뜨리면 DB 시간대가 UTC일 때 작성 시각이 9시간 이르게 저장됩니다.
- 업로드 파일은 `MASIL_FILE_UPLOAD_DIR`(기본 `./uploads`) 폴더 아래에 저장합니다.
- `local` 프로필을 시작하면 Flyway가 테이블을 만들고 개발용 샘플을 넣습니다. 외부 API 키 없이 샘플을 확인할 수 있습니다.

### API 키와 `.env`

`TMAP_APP_KEY`, `TOUR_API_KEY`, `GEMINI_API_KEY`, `CLAUDE_API_KEY`, `KAKAO_CLIENT_ID`·`KAKAO_CLIENT_SECRET`, `GOOGLE_CLIENT_ID`·`GOOGLE_CLIENT_SECRET`, `TOSS_CLIENT_KEY`·`TOSS_SECRET_KEY`, `MASIL_JWT_SECRET` 같은 키는 OS 환경 변수로 설정하거나, 프로젝트 루트(`pom.xml`이 있는 폴더)의 `.env`에 `KEY=value` 형식으로 한 줄씩 적습니다.

```properties
TMAP_APP_KEY=발급받은-앱키
TOUR_API_KEY=발급받은-디코딩-키
GEMINI_API_KEY=발급받은-GMS-키
CLAUDE_API_KEY=발급받은-Claude-키
```

- `.env`는 git이 추적하지 않습니다. `application.yaml`의 `spring.config.import: optional:file:.env[.properties]`로 읽고, 파일이 없으면 건너뜁니다.
- 같은 키가 OS 환경 변수에도 있으면 환경 변수 값을 씁니다.
- properties 형식이라 값에 따옴표를 쓰지 않습니다(따옴표도 값이 됩니다). 백슬래시는 이스케이프 문자이므로 Windows 경로는 `/`나 `\\`로 씁니다. 앞에 `export `를 붙이지 않습니다.
- `.env`는 실행한 작업 폴더에서 찾습니다. 프로젝트 루트에서 실행하고, STS 실행 구성의 작업 폴더도 프로젝트 루트로 둡니다.
- `@SpringBootTest` 통합 테스트도 같은 `.env`를 읽습니다.
- `.env` 값은 `application*.yaml`에 `${KEY}`로 적힌 키(`TMAP_APP_KEY`, `TOUR_API_KEY`, `GEMINI_*`, `CLAUDE_*`, `KAKAO_*`, `GOOGLE_*`, `TOSS_*`, `MASIL_JWT_SECRET`, `MASIL_FILE_UPLOAD_DIR`, `MASIL_DB_PORT`, `MASIL_DB_PASSWORD`)에만 쓰입니다. `SPRING_PROFILES_ACTIVE`, `MASIL_TOURAPI_INITIALLOAD`, `MASIL_RUN_MYSQL_TESTS`는 `.env`에 넣으면 무시되므로 OS 환경 변수(`$env:...`)로 설정합니다. 통합 테스트는 OS 환경 변수 `MASIL_DB_PORT`와 `MASIL_RUN_MYSQL_TESTS`가 있을 때만 실행되므로, `MASIL_DB_PORT`를 `.env`에만 넣으면 통합 테스트는 건너뜁니다.

| 확인할 API | 설명 |
| --- | --- |
| [`GET /api/health`](http://127.0.0.1:8080/api/health) | `UP` 반환 시 백엔드와 MySQL 연결 확인 |
| [`GET /api/v1/contents?source=ALL&sort=latest&page=1`](http://127.0.0.1:8080/api/v1/contents?source=ALL&sort=latest&page=1) | 통합 목록과 페이지 정보 |
| [`GET /api/v1/regions/sido`](http://127.0.0.1:8080/api/v1/regions/sido) | 법정동 시/도 목록 |
| [`GET /api/v1/regions/sigungu?sidoCode=11`](http://127.0.0.1:8080/api/v1/regions/sigungu?sidoCode=11) | 선택한 시/도의 시/군/구 목록 |
| [`GET /api/v1/tour-spots/-1`](http://127.0.0.1:8080/api/v1/tour-spots/-1) | 개발용 관광지 샘플의 상세 정보 |

- 모든 `/api/v1/**` 응답은 `{ "success", "code", "message", "data" }` 형식입니다. 성공하면 `success: true`, `code: "OK"`이고 결과는 `data`에 있습니다. 응답의 ID는 문자열입니다.
- 목록의 `size`는 생략하거나 `12`만 허용하고, `page`는 1~1000입니다. 범위를 벗어나거나 지역 마스터에 없는 `sidoCode`·`sigunguCode`, 서로 다른 지역 조합을 보내면 400을 반환합니다.
- 회원 API는 `/api/v1/users/me`(내 정보), `/api/v1/users/check-nickname`(닉네임 확인), `/api/v1/users/me/nickname`(변경), `/api/v1/users/me/posts`(내 추천 글), `/api/v1/users/me/courses`(내 여행 코스), `/api/v1/users/me/recruits`(내 모집 글), `/api/v1/users/me/applications`(내 참여 신청)입니다.
- 여행 코스는 `POST /api/v1/courses`로 저장하고 `GET`·`PUT`·`DELETE /api/v1/courses/{courseId}`로 조회·수정·삭제합니다. 경유지는 배열 순서가 방문 순서이고, 수정하면 경유지를 통째로 바꿉니다. 거리·시간·경로 좌표(`routePolyline`, `[경도, 위도]` 쌍 배열)는 프런트가 경로 조회 결과를 그대로 보냅니다.
- 코스 상세는 작성자에게 전체를 보여 줍니다. 남(비회원 포함)에게는 숨김이 아닌 추천 글이나 모집 글에 연결된 코스만 출발 시각을 빼고 보여 주고, 아니면 `404`입니다. 남이 공개 코스를 수정·삭제하면 `403`, 추천 글이나 취소하지 않은 모집 글(숨김 글 포함)에 연결된 코스를 지우면 `409 COURSE_IN_USE`입니다.
- 추천 글은 `POST /api/v1/local-posts`로 등록하고 `postId`를 받습니다. 수정과 같은 값에 `postType`(`PLACE`·`COURSE`)과 `regionCode`(시/군/구 5자리)를 더해 보내며, 그 지역의 현지인 인증이 없거나 만료되면 `LOCAL_VERIFICATION_REQUIRED`(403)입니다. 지역과 `postType`은 등록한 뒤 바꿀 수 없습니다.
- 추천 글은 `GET`·`PUT`·`DELETE /api/v1/local-posts/{postId}`로 조회·수정·삭제합니다. 수정은 글 전체를 바꾸며, 장소 추천은 `title`·`content`·`contentTypeId`·`place`·`fileIds`를, 코스 추천은 `title`·`content`·`courseId`를 보냅니다. `fileIds`에서 빠진 사진은 파일까지 지워지고, 사진이 없으면 빈 배열을 보냅니다(생략하면 `400`). 글에 붙은 사진은 비회원도 받을 수 있고, 숨김 글의 사진은 작성자만 받을 수 있습니다.
- 댓글은 `GET`·`POST /api/v1/local-posts/{postId}/comments`로 조회·작성하고 `DELETE /api/v1/comments/{commentId}`로 지웁니다. 내용은 1,000자까지이고, `parentCommentId`를 보내면 대댓글입니다. 대댓글에는 답글을 달 수 없습니다(`INVALID_REQUEST`). 목록은 작성 순서이고 대댓글은 각 댓글의 `replies`에 담습니다. 댓글을 지우면 대댓글도 함께 지워지고, 숨김 댓글은 작성자에게만 보입니다.
- 좋아요는 `POST /api/v1/local-posts/{postId}/likes`를 부를 때마다 누르기와 취소가 바뀌며, 바뀐 `liked`와 `likeCount`를 돌려줍니다. 추천 글 상세의 `liked`는 보는 회원이 눌렀는지입니다.
- 가이드 모집 글은 `POST /api/v1/guide-recruits`로 등록하고 `recruitId`를 받습니다. `regionCode`(시/군/구 5자리, 그 지역의 현지인 인증 필요), `title`, `description`, `meetingAt`(한국 시간, 지금부터 1년 안의 미래 시각이고 `Z` 같은 시간대는 붙이지 않음), `meetingPlace`, `maxParticipants`(1~100), `feeAmount`(참가비 정수, 생략하면 0), `courseId`(내 코스, 생략 가능), `fileIds`(먼저 `domainType=GUIDE_RECRUIT`으로 올린 내 사진을 보여 줄 순서대로 10장까지, 생략 가능)를 보냅니다. `PUT /api/v1/guide-recruits/{recruitId}`는 지역을 뺀 전체를 바꿉니다. 이때 `fileIds`에서 뺀 사진은 파일까지 지우고, `fileIds`를 생략하면 사진을 그대로 둡니다. 목록과 상세 응답의 `images`는 `[{ fileId, url }]`이고 사진이 없으면 빈 배열입니다. 취소했거나 모임 일시가 지난 글은 수정할 수 없습니다(`RECRUIT_NOT_OPEN`). 승인된 참여자가 있으면 일시·장소·참가비를 바꾸거나 정원을 승인 인원보다 줄일 수 없습니다(`RECRUIT_EDIT_RESTRICTED`).
- 모집 글 목록은 `GET /api/v1/guide-recruits?regionCode=&status=&page=&size=`입니다. `regionCode`는 시/도 2자리나 시/군/구 5자리, `size`는 기본 12·최대 50이고 최신순입니다. `status`는 `OPEN`·`CLOSED`·`CANCELED`이며, 모임 일시가 지난 글은 저장된 값과 관계없이 `CLOSED`로 보입니다. 마감은 `PATCH .../{recruitId}/close`, 취소는 `PATCH .../{recruitId}/cancel`이고 되돌릴 수 없습니다.
- 참여 신청은 `POST /api/v1/guide-recruits/{recruitId}/applications`(`message` 500자까지, 생략 가능), 내 신청 취소는 `DELETE .../applications/me`, 작성자의 신청자 목록은 `GET .../applications`입니다. 스스로 취소한 신청은 다시 신청할 수 있고, 거절된 신청은 다시 할 수 없습니다(`ALREADY_APPLIED`).
- 작성자는 `PATCH /api/v1/guide-applications/{applicationId}/approve`·`reject`로 신청을 처리합니다. 마감한 뒤에도 모임 전까지 처리할 수 있습니다. 첫 승인 때 그룹 채팅방을 만들고, 승인된 회원이 신청을 취소하면 그 방에서도 나갑니다. 정원이 차도 글은 자동으로 마감되지 않고, 새 신청과 승인이 `RECRUIT_FULL`(409)이 됩니다.
- 참가비 결제는 승인된 신청의 `applicationId`를 `POST /api/v1/payments`로 보내 `orderId`·`orderName`·`amount`·`clientKey`를 받고, 토스 결제창이 끝난 뒤 받은 `paymentKey`·`orderId`·`amount`를 `POST /api/v1/payments/confirm`으로 보내면 끝납니다. 같은 승인 요청을 다시 보내도 한 번만 결제됩니다. 환불은 신청 취소·모집 취소·탈퇴가 함께 합니다. 가이드의 정산 내역은 `GET /api/v1/users/me/settlements`입니다. 순서와 상태는 `docs/features/payments.md`에 있습니다.
- 회원 탈퇴(`DELETE /api/v1/users/me`)는 회원의 추천 글, 댓글, 좋아요(남는 글의 좋아요 수도 줄임), 여행 코스, 가이드 모집 글과 참여 신청, 로그인 세션(refresh token)과 추천 글용 업로드 사진(글에 붙이지 않은 것 포함)을 함께 삭제합니다. 모임 전인 모집 글에 연결된 채팅방에는 지우기 전에 "모집이 취소되었습니다"를 남깁니다. 채팅방과 메시지는 남기고 1:1 방은 읽기 전용으로 바꾸며, 참여 중인 그룹 채팅방(본인이 작성한 모집 글의 방 제외)에는 "{닉네임}님이 탈퇴했습니다."를 남기고, 채팅 첨부(`CHAT`)는 남는 메시지에 붙지 않은 것만 지웁니다. 삭제 건수는 `GET /api/v1/users/me/withdrawal-preview`로 미리 확인합니다. (기능 문서에는 없는 보조 API입니다.)
- `POST /api/v1/auth/refresh`는 한 번에 하나만 보내야 합니다. 회전한 refresh token은 10초 동안만 더 받으므로(새 쿠키를 받기 전에 새로고침한 경우를 위한 유예), 여러 탭을 포함해 갱신 요청을 직렬화하지 않으면 늦게 도착한 옛 토큰이 재사용으로 판정되어 해당 로그인 세션 전체가 폐기되고 401이 반환될 수 있습니다.
- 리버스 프록시 뒤에서 실행할 때는 프록시가 내부 주소(사설 대역·루프백)에서 접속하고 `X-Forwarded-Proto`, `X-Forwarded-Host`, `X-Forwarded-Port`를 보내야 합니다. 프록시는 클라이언트가 보낸 같은 이름의 헤더를 지우고 자기 값으로 덮어써야 합니다. 이 값으로 refresh·logout·agreements의 Origin 검사와 OAuth `redirect_uri`가 공개 주소를 기준으로 동작합니다.

## 외부 연동과 남은 작업

아래 키는 OS 환경 변수나 `.env`에 설정합니다(위 "API 키와 `.env`").

- **TourAPI** — `TOUR_API_KEY`에 공공데이터포털 '한국관광공사_국문 관광정보 서비스_GW' 디코딩 키를 설정합니다. 이 키로 캐시되지 않은 관광지 설명, 홈페이지 주소, 이용 정보, 사진을 조회합니다.
  - **최초 적재(F1001-A)**: `TOUR_API_KEY`와 함께 `$env:MASIL_TOURAPI_INITIALLOAD = 'true'`를 설정하고 서버를 시작하면, 시작 직후 8개 유형 목록을 1,000건씩 받아 `content_id` 기준으로 넣거나 갱신합니다. API 호출은 약 55회이고 1분 안에 끝납니다.
  - 결과는 서버 로그(`TourAPI initial load finished`)와 `tour_sync_logs`(`sync_type = 'INITIAL'`)에서 확인합니다. 성공 이력이 있으면 변수를 켜 두어도 다시 실행하지 않습니다. 적재가 실패해도 서버는 계속 동작하고, 이력에 `FAILED`와 원인이 남습니다. 받은 페이지까지는 저장되어 있으므로 다시 시작하면 이어서 갱신합니다.
  - 지역은 TourAPI 법정동 코드(`lDongRegnCd` + `lDongSignguCd`)로 연결하고, 지역 마스터에 없으면 주소로 찾습니다. 시/도도 알 수 없는 항목(주로 주소가 없는 여행코스)은 저장하지 않고 이력에 건수만 남깁니다.
  - 목록 응답에는 표출 중인 항목만 오므로 최초 적재는 숨김(`show_flag = 0`) 처리를 하지 않습니다. 숨김은 아래 변경분 동기화가 처리합니다.
  - **변경분 동기화(F1001-B)**: 서버가 켜져 있으면 매일 03:00(한국 시간)에 자동으로 실행합니다. `TOUR_API_KEY`가 없거나 최초 적재에 성공한 이력이 없으면 건너뜁니다.
    - 마지막으로 성공한 날짜(`target_date`)의 전날부터 오늘까지 하루씩 받습니다. TourAPI가 당일 변경분을 늦게 공개하기 때문에 겹쳐서 받습니다. 서버가 꺼져 있었거나 실패한 날의 변경분도 다음 실행에서 반영하고, 이미 반영한 항목은 건너뜁니다.
    - 결과는 `tour_sync_logs`(`sync_type = 'SCHEDULED'`)에서 확인합니다. 실행 시각은 환경 변수 `MASIL_TOURAPI_SYNCCRON`(예: `0 30 4 * * *`)으로 바꾸고, `-`로 두면 실행하지 않습니다.
    - 관리자 수동 실행(F901)은 `POST /api/v1/admin/tour-sync/run`입니다. 끝날 때까지 기다려 결과 건수를 돌려주고, 이력은 `sync_type = 'MANUAL'`로 남습니다. 키가 없거나, 최초 적재 전이거나, 이미 실행 중이면 시작하지 않고 `TOUR_SYNC_UNAVAILABLE`(409)입니다. 중복 실행 방지는 서버 한 대를 기준으로 합니다.
- **관광지 AI 소개(F1001-A)** — `CLAUDE_API_KEY`에 Claude API 키를 설정합니다. 없으면 이 API만 `PLACE_GUIDE_UNAVAILABLE`(503)이고, 화면은 관광공사 원문을 보여 줍니다. 대화 요약도 같은 키를 쓰고, 유튜브 영상 분석만 Gemini를 씁니다.
  - `GET /api/v1/tour-spots/{spotId}/guide`(회원): 관광공사 소개글과 이용 정보를 Claude Sonnet 5.5에 보내 한 줄 소개(`headline`), 즐길 거리(`highlights`), 추천 대상(`recommendedFor`)으로 정리합니다. 자료에 없는 내용은 쓰지 않도록 요청하지만 틀릴 수 있으므로 화면에 AI가 정리했다고 알리고 원문도 함께 보여 줍니다.
  - 화면에서 회원이 "AI로 한눈에 보기"를 누르거나 전에 펼쳐 본 장소에 다시 들어오면 부릅니다. 관광지마다 처음 한 번만 만들어 `tour_spots.ai_guide`에 저장합니다. 한 곳에 입력 약 1,700토큰, 출력 약 350토큰(약 0.7센트)을 쓰고 3~6초 걸렸습니다. 관광공사가 원본을 바꾸면 동기화할 때 비우고 다음에 누를 때 다시 만듭니다.
  - 응답의 `taste`는 이 장소가 회원에게 맞는지 알려 주는 추천도입니다. AI를 쓰지 않고, 회원이 저장한 코스의 장소와 좋아요를 누른 추천 글의 장소를 서버가 볼 때마다 비교합니다. 결과는 저장하지 않고, 검색이나 조회 기록은 모으지 않습니다. `level`은 `GOOD`·`SIMILAR`·`DIFFERENT`·`UNKNOWN`(비교할 장소가 3곳 미만이거나 이 장소의 특징을 알 수 없음)이고, 계산하지 못하면 `taste`가 `null`입니다.
  - 새로 만드는 횟수는 회원마다 하루 50번, 서버 전체는 하루 300번으로 제한합니다. 한 회원은 동시에 3개, 서버 전체는 5개까지 만듭니다. 서버 전체 횟수는 환경 변수 `MASIL_CLAUDE_GUIDEDAILYLIMIT`로 바꿉니다. 저장된 소개를 보는 것은 횟수에 넣지 않습니다. 소개글이 50자보다 짧으면 만들지 않습니다.
  - 모델을 바꾸려면 `CLAUDE_MODEL`을 설정합니다. 대화 요약의 모델도 함께 바뀝니다. 자동 테스트는 실제 Claude를 부르지 않습니다.
- **소셜 로그인** — 카카오는 `KAKAO_CLIENT_ID`와 `KAKAO_CLIENT_SECRET`, 구글은 `GOOGLE_CLIENT_ID`와 `GOOGLE_CLIENT_SECRET`을 설정합니다. 제공자를 켜려면 무작위 32바이트 이상을 Base64로 인코딩한 `MASIL_JWT_SECRET`이 필요합니다. 기존 Vue 프록시를 쓰는 경우 제공자 콘솔에 `http://localhost:5173/login/oauth2/code/kakao` 또는 `http://localhost:5173/login/oauth2/code/google`을 등록합니다. 카카오는 콘솔에서 닉네임 동의항목을 켜야 닉네임을 받을 수 있고, 켜지 않으면 닉네임이 기본값 `마실회원`(중복이면 `마실회원#1`처럼 접미사)으로 만들어집니다. 회원·토큰 스키마, 콜백 주소, 쿠키 규칙은 로그인 담당 브랜치와 맞춰야 합니다.
- **여행 코스(F201)** — `TMAP_APP_KEY`에 SK open API(openapi.sk.com) 앱키를 설정합니다. 없으면 장소 검색·순서 추천·경로 조회만 `TMAP_UNAVAILABLE`(503)이고, 코스 저장·조회는 그대로 됩니다.
  - `GET /api/v1/tmap/places?keyword=&page=`: 한 페이지 20건(`page` 1~200). 결과의 필드 이름은 코스 저장 요청의 `stops`와 같고, 좌표는 자동차로 들어가는 입구 기준입니다.
  - `POST /api/v1/courses/optimize`(경유지 2~10개), `POST /api/v1/courses/route`(0~10개): `departure`, `arrival`, `departureTime`, `travelMode`, `stops`를 코스 저장 요청과 같은 모양으로 보냅니다. 장소는 `lat`, `lng`만 씁니다.
  - 이동 수단 `travelMode`는 코스마다 하나이고 `CAR`(자동차)나 `WALK`(도보)입니다. 보내지 않으면 `CAR`입니다. 도보는 TMAP 보행자 경로를 쓰고 출발 시각을 보지 않습니다. 보행자 경로는 한 번에 경유지를 5곳까지 받으므로 6곳 이상이면 두 번 나눠 부릅니다. TMAP에 도보용 순서 추천이 없어서, 도보 순서는 직선거리 합이 가장 짧은 순서로 서버가 계산합니다.
  - 순서 추천 응답은 `stopOrder`(보낸 `stops`의 0부터 시작하는 위치를 추천 순서로 나열)와 그 순서의 `route`입니다. 경로를 따로 조회하지 않아도 됩니다.
  - 경로의 `legs`는 방문 순서대로 경유지 수 + 1개이고 마지막이 도착지까지의 구간입니다. `routePolyline`은 `[경도, 위도]` 쌍이며 최대 5,000개로 솎아 줍니다. 긴 코스는 응답에 20초 가까이 걸릴 수 있습니다.
  - 무료 한도는 하루에 순서 추천 50건, 경로 100건(경유지가 없는 경로와 장소 검색은 별도)이고 넘으면 차단됩니다. 이 숫자는 자동차 기준입니다. 보행자 경로의 한도는 확인하지 못했으므로 SK open API 콘솔에서 확인합니다. 그래서 같은 요청의 결과를 서버 메모리에 10분 보관합니다. 자동 테스트는 실제 TMAP을 부르지 않습니다.
- **유튜브 영상으로 코스 만들기(F201)** — `GEMINI_API_KEY`에 SSAFY GMS 키를 설정합니다. 장소를 지도에서 찾으므로 `TMAP_APP_KEY`도 필요합니다. Gemini 키가 없으면 이 API만 `VIDEO_ANALYSIS_UNAVAILABLE`(503)이고, TMAP 키가 없으면 Gemini를 부르지 않고 `TMAP_UNAVAILABLE`(503)입니다. 키에 한글이나 보이지 않는 글자가 섞여 있으면 없는 것으로 보고, 시작할 때 키 이름만 로그에 남깁니다.
  - `POST /api/v1/courses/video-places`(회원, 본문 `{"videoUrl": "https://youtu.be/..."}`): 유튜브 oEmbed로 공개 영상인지 확인한 뒤 Gemini에 영상 주소를 보내 장소 이름을 받고, TMAP에서 이름과 지역이 맞는 장소를 찾습니다. 영상을 내려받지 않고, 결과를 DB에 저장하지 않습니다.
  - 응답은 `videoId`, `title`, `places`(영상에 나온 순서, 최대 15곳)입니다. `place`는 TMAP 장소 검색 결과와 같은 모양이고, 지도에서 찾지 못했으면 `null`입니다. AI가 틀릴 수 있으므로 화면에서 사용자가 확인한 뒤 코스로 저장합니다.
  - 긴 영상은 앞 20분까지 봅니다. 15분 영상 하나에 약 10만 토큰을 쓰고 15~30초 걸렸습니다. 그래서 회원마다 하루 10번, 서버 전체는 하루 50번으로 제한하고, 같은 영상의 결과는 서버 메모리에 24시간 보관합니다. Gemini에 보낸 요청은 실패해도 횟수에 넣습니다. 서버를 다시 켜면 횟수와 결과가 모두 비워집니다. 서버 전체 횟수는 OS 환경 변수 `MASIL_GEMINI_DAILYLIMIT`로 바꿉니다(`.env`에 넣으면 무시됩니다).
  - Google AI Studio 키를 쓰려면 `GEMINI_BASE_URL=https://generativelanguage.googleapis.com`을, 모델을 바꾸려면 `GEMINI_MODEL`을 함께 설정합니다. 자동 테스트는 실제 Gemini를 부르지 않습니다.
- **참가비 결제(F602)** — 토스페이먼츠 개발자센터의 "API 개별 연동 키" 중 테스트 키 두 개를 `TOSS_CLIENT_KEY`(`test_ck_...`)와 `TOSS_SECRET_KEY`(`test_sk_...`)에 설정합니다. 사업자 등록이나 계약 없이 가입만 하면 받을 수 있습니다. 없거나 실결제 키(`live_...`)면 주문과 승인이 `PAYMENT_UNAVAILABLE`(503)이고, 모집·신청은 그대로 됩니다. 결제위젯용 키(`test_gck_...`, `test_gsk_...`)는 주문번호 조회를 할 수 없어 쓰지 않습니다. 자동 테스트는 실제 토스를 부르지 않습니다.
- **현지인 동네 인증(F301)** — `TMAP_APP_KEY`가 필요합니다. 없으면 `POST /api/v1/local-verifications`가 `TMAP_UNAVAILABLE`(503)이고, 인증 상태 조회는 그대로 됩니다. 실제 키로 서울 중구, 수원시 장안구, 광주 서구(`12240`), 세종 좌표가 맞는 시/군/구로 바뀌는 것을 확인했습니다. 현재 위치가 선택한 지역과 다르면 `REGION_MISMATCH`(400), 다른 기능이 쓸 `LocalVerificationQueryService.requireVerified`는 그 지역의 인증이 없거나 만료되면 `LOCAL_VERIFICATION_REQUIRED`(403)를 던집니다. 추천 글(F401)과 모집 글(F601) 등록에 연동했습니다.
- **실시간 채팅(F701)** — 외부 키는 필요 없습니다(대화 요약만 `CLAUDE_API_KEY` 필요). 서버 한 대의 메모리 브로커(simple broker)를 씁니다.
  - REST: `GET /api/v1/chat/rooms`(내 방 목록, 최근 활동순), `POST /api/v1/chat/rooms/direct`(`targetUserId`, `recruitId` 모두 필수), `GET /api/v1/chat/rooms/{roomId}/messages?cursor=&size=`(최신순, `size` 기본 30·최대 100, 다음 페이지는 `nextCursor`), `PATCH /api/v1/chat/rooms/{roomId}/read`(`lastReadMessageId`, 앞으로만 이동), `DELETE /api/v1/chat/rooms/{roomId}/leave`. 방이 없거나 참여자가 아니면 `404 NOT_FOUND`입니다. 나가면 읽기 전용이 아닌 방(1:1·그룹)에 "{닉네임}님이 나갔습니다." 안내를 남기고 방 구독자에게만 실시간으로 보냅니다. 이 안내는 `messageType`이 `SYSTEM`으로 보이며(DB에는 `LEAVE`), 미읽음 수와 목록의 마지막 메시지에는 들어가지 않습니다. 새로 참여한 회원도 참여 전 메시지를 이력으로 봅니다.
  - 대화 요약: `POST /api/v1/chat/rooms/{roomId}/summary`(참여자, 본문 없음). 최근 메시지 300개를 Claude에 보내 `summary`, `decisions`, `openQuestions`를 받습니다. 관광지 AI 소개와 같은 `CLAUDE_API_KEY`(`CLAUDE_BASE_URL`, `CLAUDE_MODEL` 포함)를 쓰므로 키를 따로 받지 않아도 되고, 키가 없으면 이 API만 `CHAT_SUMMARY_UNAVAILABLE`(503)입니다. 닉네임과 파일 이름은 보내지 않지만 메시지 내용은 외부로 나갑니다. 회원마다 하루 10번, 서버 전체 하루 100번이며 관광지 AI 소개 횟수와 따로 셉니다. 자동 테스트는 실제 Claude를 부르지 않습니다.
  - 1:1 방은 모집 글의 가이드에게만 엽니다. `recruitId`가 없으면 `400 INVALID_REQUEST`, 없는 모집 글이면 `404 NOT_FOUND`(숨김·취소된 글은 열 수 있음), `targetUserId`가 그 글의 작성자가 아니면 `403 FORBIDDEN`입니다. 전에 `recruitId` 없이 만든 방은 이력 조회와 전송이 그대로 되지만 다시 열 수는 없습니다. 상대가 나간 1:1 방에는 보낼 수 없고(`CHAT_PARTNER_LEFT`), 문의한 회원이 방을 다시 열면 둘 다 다시 참여해 보낼 수 있습니다.
  - 방 요약(`roomId`, `roomType`, `title`, `recruitId`, `recruitTitle`, `readOnly`, `otherUser`, `lastMessage`, `lastMessageAt`, `lastReadMessageId`, `unreadCount`)은 목록·방 생성·읽음 응답과 실시간 갱신에 같은 모양입니다. `title`은 그룹방이면 모집 글의 현재 제목(글이 지워졌으면 방을 만들 때의 제목), 1:1 방이면 `null`입니다. `recruitTitle`은 방 종류와 상관없이 연결된 모집 글의 현재 제목(숨긴 글 포함)이고, 모집 글이 없거나 지워졌으면 `null`입니다. 미읽음 수는 내 읽음 위치 뒤의 메시지 중 내가 보내지 않은 것(시스템 메시지 포함, 나가기 안내 제외)입니다. 탈퇴한 회원은 `senderId`·`otherUser.userId`가 `null`이고 이름은 `"탈퇴한 회원"`입니다.
  - WebSocket: `/ws-stomp`(SockJS 없음, 같은 출처만). STOMP `CONNECT`에 `Authorization: Bearer {accessToken}`을 넣습니다. 구독은 `/sub/chat/rooms/{roomId}`(참여자), `/sub/users/{userId}/chat-updates`(본인), `/user/queue/errors`(내 전송 오류)이고, 보내기는 `SEND /pub/chat/messages` 본문 `{ roomId, messageType(TEXT/IMAGE/FILE), content, fileId }`입니다. TEXT는 1~1000자, IMAGE·FILE은 먼저 `domainType=CHAT`으로 올린 내 파일의 `fileId`만 붙이고 `content`는 비웁니다. `CONNECT`에 `heart-beat:10000,10000`을 보내면 서버와 클라이언트가 10초마다 신호를 주고받고, 서버는 30초 동안 아무것도 받지 못한 연결을 닫습니다.
  - 메시지는 DB 트랜잭션이 커밋된 뒤에만 방 구독자와 참여자의 `chat-updates`로 보냅니다. 전송 오류(형식 `400 INVALID_REQUEST`, 방 없음·비참여 `NOT_FOUND`, 읽기 전용 `CHAT_ROOM_READ_ONLY`, 1:1 상대가 나감 `CHAT_PARTNER_LEFT`, 첨부 `FILE_NOT_FOUND`·`UNSUPPORTED_FILE_TYPE`)는 보낸 연결의 `/user/queue/errors`로 공통 응답 형식으로 오고 연결은 유지됩니다.
  - 연결 인증 실패·허용하지 않은 구독·`/pub/chat/messages` 밖으로의 SEND는 STOMP `ERROR` 프레임(`message` 헤더에 `UNAUTHORIZED`·`NOT_FOUND`·`FORBIDDEN`, 본문은 공통 응답 형식) 뒤 연결이 끊깁니다. 액세스 토큰이 만료되면 서버가 연결을 끊으므로 토큰을 갱신하고 다시 연결합니다. 방을 나가면 이미 한 구독으로도 그 방 메시지를 받지 않습니다.
  - 가이드 모집(F601)은 `ChatRoomCommandService`의 `createGroupRoom`·`addParticipant`·`sendSystemMessage`·`findRoomIdsByRecruitId`를 씁니다. 참여 신청 취소로 그룹방에서 나가게 할 때는 `leaveGroupRoom(recruitId, userId)`를 씁니다(사용자의 나가기와 같은 나가기 안내를 남김). `createGroupRoom`은 모집 글이 없으면 `404 NOT_FOUND`입니다. `chat_rooms.recruit_id`는 `V13`에서 `guide_recruits` FK(`ON DELETE SET NULL`)를 걸어, 탈퇴로 모집 글이 지워지면 방은 남고 `recruitId`가 `null`이 됩니다.
  - 한 연결에서 아주 빠르게 연달아 보낸 메시지는 저장 순서가 바뀔 수 있습니다(수신 순서 보장 옵션을 켜지 않음).
- **관리자 대시보드(F901)** — 외부 키는 필요 없습니다(수동 동기화만 `TOUR_API_KEY` 필요). 관리자 계정은 DB에서 `role = 'ADMIN'`으로 직접 지정하고, `/api/v1/admin/**`는 ADMIN만 호출할 수 있습니다(그 밖의 회원은 `403 FORBIDDEN`).
  - `GET /api/v1/admin/users`(`nickname`, `verificationStatus`, `page`, `size`), `DELETE /api/v1/admin/users/{userId}`, `DELETE /api/v1/admin/users/{userId}/local-verification`, `PATCH /api/v1/admin/contents/{contentType}/{id}/hide`(본문 `{ "hidden": true }`면 숨김, `false`면 공개. 없으면 `400`), `DELETE /api/v1/admin/contents/{contentType}/{id}`(`contentType`은 `post`·`recruit`·`comment`), `GET /api/v1/admin/contents/{contentType}/hidden`(`page`, `size`), `GET /api/v1/admin/tour-sync/logs`(`page`, `size`), `POST /api/v1/admin/tour-sync/run`
  - 숨긴 콘텐츠 목록은 ID 내림차순이고, 항목은 `contentType`, `id`, `postId`(댓글만), `title`(추천 글·모집 글만), `content`(댓글만), `authorId`, `authorNickname`, `createdAt`입니다. 해당하지 않는 값은 `null`입니다. `size`는 기본 12·최대 50입니다.
  - 강제 탈퇴는 `UserService.withdraw`를 그대로 불러 일반 탈퇴와 같은 정리 규칙을 적용합니다. 관리자 본인과 다른 관리자는 `ADMIN_ACCOUNT_PROTECTED`(409)입니다.
  - 숨김·삭제 SQL 중 각 기능의 매퍼에 없는 것(회원 목록, 숨긴 콘텐츠 목록, 댓글 행 잠금 읽기, 숨김 UPDATE, 모집 글 DELETE, 동기화 이력 조회)은 `mapper/admin/AdminDao.xml`에 둡니다. 추천 글·모집 글은 그 행을, 댓글은 소속 글을 먼저 잠급니다.
- **회원·마이페이지** — 내 정보 응답에 현지인 인증 상태를 연결해야 합니다. 모집 취소 시스템 메시지처럼 채팅방을 잠그는 작업은 `UserService.withdraw`에서 `ChatWithdrawalService.handleWithdrawal(userId)`보다 먼저 부릅니다.
- **지역 데이터·DB 변경** — `V4`가 기존 테이블을 `docs/database.md`의 이름(`users`, `refresh_tokens`, `tour_spots`, `local_posts`, `regions`)으로 바꿉니다. `regions`에는 공공데이터포털 '국토교통부_전국 법정동'(2026-07-29 파일) 기준 시/도 16개와 시/군/구 256개가 들어 있습니다. 2026-06-30 광주광역시·전라남도 통합으로 두 지역은 `12`(전남광주통합특별시)입니다. 구가 있는 시(수원시 등)는 구 단위(`수원시 장안구`)로만 고릅니다. 이전 데이터는 지역 이름으로 시/군/구에 연결하고, 찾지 못하면 시/도에 연결합니다. 로컬 샘플은 `db/local/R__local_samples.sql`(반복 실행 마이그레이션)에 있습니다.

## 백엔드 검증

`mvnw.cmd verify`로 빌드합니다. 통합 테스트도 실행하려면 별도 테스트용 MySQL 8.4를 준비합니다. 테스트가 데이터를 쓰고 지우므로 아래 포트는 테스트 DB에만 연결합니다.

```powershell
docker run --rm -d --name masil-backend-test-db `
  -p 127.0.0.1:23306:3306 `
  -e MYSQL_DATABASE=masil `
  -e MYSQL_USER=masil `
  -e MYSQL_PASSWORD=masil-local-only `
  -e MYSQL_RANDOM_ROOT_PASSWORD=yes `
  mysql:8.4
```

MySQL이 준비되면 다음을 실행합니다.

```powershell
$env:MASIL_DB_PORT = '23306'
$env:MASIL_RUN_MYSQL_TESTS = 'true'
.\mvnw.cmd verify
```

개발 DB를 건드리지 않도록 `MASIL_DB_PORT`를 설정하지 않으면 통합 테스트는 실행되지 않습니다. 통합 테스트는 목록 필터·페이지 범위와 숨김 항목, 모의 OAuth 가입, JWT 갱신·회전 유예·재사용 감지·로그아웃·탈퇴, 연결 풀보다 많은 회원의 동시 탈퇴, 프록시 헤더 기준 Origin 검사, TourAPI 적재의 저장·이력 SQL, 현지인 인증의 저장·교체·만료, 채팅 REST(방 생성·재사용·이력(참여 전 메시지 포함)·미읽음·읽음·나가기 안내)와 STOMP(연결 인증·출처 검사·구독 권한·실시간 전송·전송 오류·읽기 전용 거부·토큰 만료 시 연결 종료·heartbeat), 탈퇴 시 채팅 보존·첨부 정리·그룹방 탈퇴 안내, 채팅방 참여자의 첨부 다운로드, 관리자 API(회원 검색·인증 상태 필터·페이지, 강제 탈퇴와 관리자 계정 보호, 인증 해제, 숨김·공개와 추천 글 수정 시각 유지, 댓글·글·모집 글 영구 삭제와 취소 알림, 동기화 이력 정렬, 키 없을 때 수동 동기화 409)를 확인합니다. 끝나면 `docker stop masil-backend-test-db`로 테스트 컨테이너를 종료합니다.

## 에러 응답

모든 `/api/**` 오류 응답은 `application/json; charset=UTF-8`로 공통 응답 형식을 사용합니다. HTTP 상태 코드는 아래 표의 `status`와 같습니다.

```json
{ "success": false, "code": "INVALID_PAGE_REQUEST", "message": "목록 조회 조건을 확인해 주세요.", "data": null }
```

| code | status | 발생 상황 |
| --- | --- | --- |
| `INVALID_REQUEST` | 400 | 파라미터 타입 오류, 필수 값 누락, 읽을 수 없는 요청 본문, 코스 입력값(길이·좌표 범위·경유지 10개 초과 등) 오류, 현지인 인증의 좌표 범위·시/군/구가 아닌 지역 코드 |
| `INVALID_PAGE_REQUEST` | 400 | 목록 조회의 page·size·source·sort·contentTypeId·지역 코드 조건 오류 |
| `KEYWORD_TOO_LONG` | 400 | 검색어가 100자 초과 |
| `INVALID_NICKNAME` | 400 | 닉네임이 한글·영문·숫자 2~12자 형식이 아님 |
| `EMPTY_FILE` | 400 | 업로드한 파일이 비어 있음 |
| `UNSUPPORTED_FILE_TYPE` | 400 | 확장자가 없거나 `domainType`에서 허용하지 않는 확장자, 깨졌거나 이미지가 아닌 내용의 이미지 파일 |
| `PLACE_REGION_MISMATCH` | 400 | 추천 글의 장소가 글의 지역 밖이거나 주소로 지역을 찾을 수 없음 |
| `REGION_MISMATCH` | 400 | 현지인 인증 시 TMAP으로 확인한 현재 위치의 시/군/구가 선택한 지역과 다르거나 확인할 수 없음 |
| `UNAUTHORIZED` | 401 | 액세스 토큰이 없거나 유효하지 않음, 회원 없음 |
| `INVALID_REFRESH_TOKEN` | 401 | 리프레시 쿠키가 없거나 유효하지 않음 |
| `REFRESH_TOKEN_REUSED` | 401 | 이미 사용된 리프레시 토큰 재사용(회전 뒤 10초 유예가 지났거나 로그아웃한 토큰), 해당 세션 폐기 |
| `SIGNUP_SESSION_EXPIRED` | 401 | 가입 동의 임시 세션이 없거나 만료됐거나 이미 사용됨 |
| `FORBIDDEN` | 403 | 권한 없음, 모집 글의 작성자가 아닌 회원에게 1:1 채팅방 열기 |
| `INVALID_ORIGIN` | 403 | 쿠키 엔드포인트의 Origin 불일치 |
| `LOCAL_VERIFICATION_REQUIRED` | 403 | 해당 지역의 현지인 인증이 없거나 만료됨(추천 글·모집 글 등록) |
| `PLACE_NOT_FOUND` | 404 | 없거나 비공개인 장소, 추천 글에 보낸 TourAPI `contentId`가 저장된 관광 정보에 없음 |
| `ROUTE_NOT_FOUND` | 404 | 바다 건너처럼 자동차로 갈 수 있는 경로가 없음 |
| `WALK_ROUTE_NOT_FOUND` | 404 | 섬이나 바다 건너처럼 걸어서 갈 수 있는 경로가 없음 |
| `NOT_FOUND` | 404 | 존재하지 않는 경로, 없거나 볼 수 없는(공개 연결이 없는 남의) 여행 코스, 없거나 숨김 처리된 남의 추천 글·모집 글, 취소할 내 참여 신청 없음, 없거나 참여하지 않은 채팅방, 1:1 채팅방을 열 모집 글이 없거나 상대가 탈퇴함 |
| `FILE_NOT_FOUND` | 404 | 없거나 삭제 대기이거나 다운로드 권한이 없는 파일, DB 행은 있으나 디스크에 파일이 없는 파일 |
| `VIDEO_NOT_AVAILABLE` | 404 | 없거나 비공개이거나 AI가 분석을 거절한 유튜브 영상 |
| `METHOD_NOT_ALLOWED` | 405 | 지원하지 않는 HTTP 메서드 |
| `NOT_ACCEPTABLE` | 406 | 요청한 Accept 형식을 제공할 수 없음 |
| `PAYLOAD_TOO_LARGE` | 413 | 요청 본문(멀티파트 업로드)이 허용 크기 초과 |
| `UNSUPPORTED_MEDIA_TYPE` | 415 | 지원하지 않는 요청 본문 Content-Type |
| `MEMBER_MISMATCH` | 409 | 로그아웃 `X-Masil-Member`와 토큰의 회원이 다름 |
| `DUPLICATE_NICKNAME` | 409 | 이미 사용 중인 닉네임 |
| `NICKNAME_GENERATION_FAILED` | 409 | 가입 시 사용 가능한 닉네임을 만들지 못함 |
| `COURSE_IN_USE` | 409 | 추천 글이나 취소하지 않은 모집 글(숨김 글 포함)에 연결된 코스 삭제 시도 |
| `RECRUIT_NOT_OPEN` | 409 | 마감·취소했거나 모임 일시가 지난 모집에 신청·마감·취소·승인·거절·결제, 취소했거나 모임 일시가 지난 모집 글 수정 |
| `RECRUIT_FULL` | 409 | 승인 인원이 정원에 도달한 모집에 신청하거나 승인 |
| `RECRUIT_EDIT_RESTRICTED` | 409 | 승인된 참여자가 있는 모집의 일시·장소·참가비를 바꾸거나 정원을 승인 인원보다 줄임 |
| `ALREADY_APPLIED` | 409 | 이미 신청했거나 거절된 모집에 다시 신청 |
| `APPLICATION_NOT_PENDING` | 409 | 이미 승인·거절되었거나 신청자가 취소한 신청을 승인·거절 |
| `PAYMENT_NOT_ALLOWED` | 409 | 승인되지 않은 신청이나 참가비가 없는 모집을 결제, 주문을 만든 뒤 참가비가 바뀐 결제 승인 |
| `ALREADY_PAID` | 409 | 이미 결제한 신청의 주문을 다시 만듦 |
| `PAYMENT_IN_PROGRESS` | 409 | 앞선 결제의 결과를 확인하는 중 |
| `PAYMENT_REJECTED` | 409 | 토스가 승인하지 않음(한도 초과, 인증 만료 등). 돈은 나가지 않았고 새 주문으로 다시 결제 |
| `CHAT_ROOM_READ_ONLY` | 409 | 상대가 탈퇴해 읽기 전용이 된 1:1 채팅방에 메시지 전송(STOMP `/user/queue/errors`로 받음) |
| `CHAT_PARTNER_LEFT` | 409 | 상대가 나간 1:1 채팅방에 메시지 전송(STOMP `/user/queue/errors`로 받음) |
| `ADMIN_ACCOUNT_PROTECTED` | 409 | 관리자가 자기 계정이나 다른 관리자 계정을 강제 탈퇴 |
| `TOUR_SYNC_UNAVAILABLE` | 409 | TourAPI 키 없음·최초 적재 전·다른 동기화 실행 중이라 수동 동기화를 시작하지 못함 |
| `VIDEO_ANALYSIS_LIMITED` | 429 | 영상 분석 하루 횟수(회원마다 10번, 서버 전체 50번)를 넘었거나, 내 다른 분석이 진행 중이거나, 서버에서 3개를 분석하는 중 |
| `CHAT_SUMMARY_LIMITED` | 429 | 대화 요약 하루 횟수(회원마다 10번, 서버 전체 100번)를 넘었거나, 내 다른 요약이 진행 중이거나, 서버에서 3개를 요약하는 중 |
| `TMAP_UNAVAILABLE` | 503 | TMAP 키 없음·한도 초과·시간 초과·알 수 없는 응답 |
| `PAYMENT_UNAVAILABLE` | 503 | 토스 테스트 키 없음·시간 초과·알 수 없는 응답. 승인 요청이었다면 결과는 서버가 나중에 확정 |
| `VIDEO_ANALYSIS_UNAVAILABLE` | 503 | Gemini 키 없음·한도 초과·시간 초과·알 수 없는 응답, 유튜브 응답 없음 |
| `CHAT_SUMMARY_UNAVAILABLE` | 503 | Claude 키 없음·한도 초과·시간 초과·알 수 없는 응답·답변 거절로 대화를 요약하지 못함 |
| `PLACE_GUIDE_UNAVAILABLE` | 503 | Claude 키 없음·응답 없음·답변 거절, 하루 횟수나 동시 실행 수를 넘음, 정리할 소개글이 없거나 너무 짧음 |
| `INTERNAL_ERROR` | 500 | 처리되지 않은 서버 오류 |

## 커밋 메시지

`타입: 작업 내용 요약` 형식을 사용합니다. 예를 들면 `feat: 관광지 목록 조회 구현`, `fix: 구군 필터 수정`, `docs: 백엔드 실행 방법 정리`입니다.
