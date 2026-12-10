# Masil 백엔드

Masil의 관광 정보·현지인 추천 조회와 회원 API를 제공하는 Spring Boot 프로젝트입니다. JDK 21, Spring Boot 4.1.0, Maven Wrapper, MySQL 8.4를 사용합니다.

## 구현 상태

| 기능 | 현재 확인할 수 있는 범위 |
| --- | --- |
| F101 관광 정보·추천 조회 | 공개 목록(`size` 1~50, 기본 12건, `page` 1~1000), 최신순·이름순·좋아요순, 관광지 상세 조회와 설명 캐시 |
| F102 검색·필터 | 출처, 시·도와 구·군, 콘텐츠 유형 8종, 제목·주소 키워드 검색 |
| F103 회원 관리 | 소셜 로그인 후 가입, 닉네임 변경, 탈퇴 전 삭제 건수 조회, 회원·추천 글·로그인 세션 삭제 |
| F104 마이페이지 API | 내 정보와 내 추천 콘텐츠 조회. 현지인 인증과 그 밖의 활동 목록은 각 기능과 연동 예정 |
| F105 로그인 작업본 | 카카오·구글 OAuth 진입과 콜백, JWT 발급·갱신·로그아웃. 모의 OAuth로 검증했으며 실제 제공자 연동과 팀 인증 규약 합의가 필요함 |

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
- `local` 프로필을 시작하면 Flyway가 테이블을 만들고 개발용 샘플을 넣습니다. 외부 API 키 없이 샘플을 확인할 수 있습니다.

| 확인할 API | 설명 |
| --- | --- |
| [`GET /api/health`](http://127.0.0.1:8080/api/health) | `UP` 반환 시 백엔드와 MySQL 연결 확인 |
| [`GET /api/contents?source=all&sort=latest&page=1`](http://127.0.0.1:8080/api/contents?source=all&sort=latest&page=1) | 통합 목록과 페이지 정보 |
| [`GET /api/regions`](http://127.0.0.1:8080/api/regions) | 공개 콘텐츠의 시·도, 구·군 목록 |
| [`GET /api/places/-1`](http://127.0.0.1:8080/api/places/-1) | 개발용 관광지 샘플의 상세 정보 |

- 목록의 `size`는 1~50(기본 12), `page`는 1~1000이며 범위를 벗어나면 400을 반환합니다. 응답의 `size`는 실제 적용된 페이지 크기입니다.
- 회원 탈퇴(`DELETE /api/members/me`)는 회원의 추천 글과 로그인 세션(refresh token)을 함께 삭제합니다. 삭제 건수는 `GET /api/members/me/withdrawal-preview`로 미리 확인합니다.
- `POST /api/auth/refresh`는 한 번에 하나만 보내야 합니다. 여러 탭을 포함해 갱신 요청을 직렬화하지 않으면 동시 갱신이 refresh token 재사용으로 판정되어 해당 로그인 세션 전체가 폐기되고 401이 반환됩니다.
- 리버스 프록시 뒤에서 실행할 때는 프록시가 내부 주소(사설 대역·루프백)에서 접속하고 `X-Forwarded-Proto`, `X-Forwarded-Host`, `X-Forwarded-Port`를 보내야 합니다. 프록시는 클라이언트가 보낸 같은 이름의 헤더를 지우고 자기 값으로 덮어써야 합니다. 이 값으로 refresh·logout의 Origin 검사와 OAuth `redirect_uri`가 공개 주소를 기준으로 동작합니다.

## 외부 연동과 남은 작업

- **TourAPI** — 캐시되지 않은 실제 관광지 설명을 조회하려면 `TOUR_API_KEY`에 공공데이터포털 디코딩 키를 설정합니다. 목록에 실제 데이터를 넣는 초기 적재와 동기화 배치(F1001)는 별도 작업입니다.
- **소셜 로그인** — 카카오는 `KAKAO_CLIENT_ID`와 `KAKAO_CLIENT_SECRET`, 구글은 `GOOGLE_CLIENT_ID`와 `GOOGLE_CLIENT_SECRET`을 실행 환경에 설정합니다. 제공자를 켜려면 무작위 32바이트 이상을 Base64로 인코딩한 `MASIL_JWT_SECRET`이 필요합니다. 기존 Vue 프록시를 쓰는 경우 제공자 콘솔에 `http://localhost:5173/login/oauth2/code/kakao` 또는 `http://localhost:5173/login/oauth2/code/google`을 등록합니다. 회원·토큰 스키마, 콜백 주소, 쿠키 규칙은 로그인 담당 브랜치와 맞춰야 합니다.
- **회원·마이페이지** — 추천 목록의 현재 경로는 `GET /api/members/me/recommendations`이고 기능명세서의 경로는 `GET /api/local-posts/me`입니다. 경로를 합의하고, 현지인 인증 상태와 나머지 활동 목록을 각 기능 API에 연결해야 합니다. 탈퇴 시 진행 중 모집 취소와 채팅 데이터 보존은 관련 기능과 연동해야 합니다.
- **지역 데이터·DB 변경** — 이전 `tour_place` 데이터의 `district_name`을 채워야 구·군 필터에 포함됩니다. 로컬 샘플이 Flyway `V3`를 사용하므로 팀 공용 마이그레이션에 새 버전을 붙일 때 로컬 이력과 함께 확인합니다.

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

개발 DB를 건드리지 않도록 `MASIL_DB_PORT`를 설정하지 않으면 통합 테스트는 실행되지 않습니다. 통합 테스트는 목록 필터·페이지 범위와 숨김 항목, 모의 OAuth 가입, JWT 갱신·재사용 감지·로그아웃·탈퇴, 프록시 헤더 기준 Origin 검사를 확인합니다. 끝나면 `docker stop masil-backend-test-db`로 테스트 컨테이너를 종료합니다.

## 에러 응답

모든 `/api/**` 오류 응답은 `application/json; charset=UTF-8`로 아래 형식을 사용합니다. HTTP 상태 코드는 `status`와 같습니다.

```json
{ "status": 400, "code": "INVALID_PAGE_REQUEST", "message": "목록 조회 조건을 확인해 주세요." }
```

| code | status | 발생 상황 |
| --- | --- | --- |
| `INVALID_REQUEST` | 400 | 파라미터 타입 오류, 필수 값 누락, 읽을 수 없는 요청 본문 |
| `INVALID_PAGE_REQUEST` | 400 | 목록 조회의 page·size·source·sort·type·지역 조건 오류 |
| `KEYWORD_TOO_LONG` | 400 | 지역·검색어가 100자 초과 |
| `INVALID_NICKNAME` | 400 | 닉네임이 한글·영문·숫자 2~12자 형식이 아님 |
| `UNAUTHORIZED` | 401 | 액세스 토큰이 없거나 유효하지 않음, 회원 없음 |
| `INVALID_REFRESH_TOKEN` | 401 | 리프레시 쿠키가 없거나 유효하지 않음 |
| `REFRESH_TOKEN_REUSED` | 401 | 이미 사용된 리프레시 토큰 재사용, 해당 세션 폐기 |
| `FORBIDDEN` | 403 | 권한 없음 |
| `INVALID_ORIGIN` | 403 | 쿠키 엔드포인트의 Origin 불일치 |
| `PLACE_NOT_FOUND` | 404 | 없거나 비공개인 장소 |
| `NOT_FOUND` | 404 | 존재하지 않는 경로 |
| `METHOD_NOT_ALLOWED` | 405 | 지원하지 않는 HTTP 메서드 |
| `NOT_ACCEPTABLE` | 406 | 요청한 Accept 형식을 제공할 수 없음 |
| `PAYLOAD_TOO_LARGE` | 413 | 요청 본문(멀티파트 업로드)이 허용 크기 초과 |
| `UNSUPPORTED_MEDIA_TYPE` | 415 | 지원하지 않는 요청 본문 Content-Type |
| `MEMBER_MISMATCH` | 409 | 로그아웃 `X-Masil-Member`와 토큰의 회원이 다름 |
| `DUPLICATE_NICKNAME` | 409 | 이미 사용 중인 닉네임 |
| `NICKNAME_GENERATION_FAILED` | 409 | 가입 시 사용 가능한 닉네임을 만들지 못함 |
| `INTERNAL_ERROR` | 500 | 처리되지 않은 서버 오류 |

## 커밋 메시지

`타입: 작업 내용 요약` 형식을 사용합니다. 예를 들면 `feat: 관광지 목록 조회 구현`, `fix: 구군 필터 수정`, `docs: 백엔드 실행 방법 정리`입니다.
