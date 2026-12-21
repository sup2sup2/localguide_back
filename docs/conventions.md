# 코드 작성 규칙과 협업 절차

API·코드를 만들거나 고치기 전, MR을 준비할 때 봅니다. 꼭 지킬 규칙은 AGENTS.md에 있고, 이 문서에는 세부 규칙과 절차를 둡니다.

## API 규격 (AGENTS.md › 핵심 코드 규칙)
엔드포인트별 경로·권한·파라미터는 기능 문서(`docs/features/<기능>.md`)의 "API" 표를 따르고, 여기에는 모든 API에 공통인 규칙만 둡니다.

- 기본 경로는 `/api/v1`입니다. Refresh Token 쿠키의 Path도 `/api/v1/auth`입니다.
- 예외: OAuth 진입(`/oauth2/authorization/{provider}`)·콜백(`/login/oauth2/code/{provider}`)은 Spring Security 기본 경로를 써서 `/api/v1` 밖에 있습니다.
- 인증은 `Authorization: Bearer {accessToken}` 헤더로 받습니다. Refresh Token은 `HttpOnly · Secure · SameSite=Lax` 쿠키로만 주고받습니다.
- 모든 응답은 아래 공통 형식으로 감쌉니다. 성공은 `success: true`, `code: "OK"`이고 결과는 `data`에 담습니다.

  ```json
  { "success": true, "code": "OK", "message": "요청이 처리되었습니다.", "data": {} }
  ```

- 실패도 같은 형식으로 응답합니다. `success: false`, `code`는 `ErrorCode` 이름, `data`는 `null`이고, HTTP 상태 코드는 `ErrorCode`의 상태와 같습니다.
- 페이징
  - `page`는 1부터 시작합니다.
  - 응답 `data`는 `content`, `page`, `size`, `totalElements`, `totalPages`를 담습니다.
  - 메인 통합 목록(`GET /api/v1/contents`)은 12건 고정입니다. `size`는 생략하거나 `12`만 허용하고, 다른 값은 `400`입니다. 다른 목록의 `size`는 기능 문서의 각 API 설명을 따릅니다.
- 쿼리 값은 기능 문서의 표기를 그대로 씁니다. 예: `source`는 `ALL`·`TOUR`·`LOCAL`, `sort`는 `latest`·`title`·`likes`
- 지역 필터는 이름이 아니라 코드로 받습니다. `sidoCode`(2자리), `sigunguCode`(5자리 전체 코드)를 쓰고, 목록은 `/regions/sido`, `/regions/sigungu`로 나눕니다.
- 경로·필드 이름은 기능 문서와 같게 씁니다(예: `/users/me`, `/tour-spots/{spotId}`, `spotId`). 기능 문서와 다르게 만들어야 하면 먼저 알립니다.
- 응답의 ID는 문자열로 내보냅니다(`Long.toString(id)`). 프런트(JavaScript)에서 큰 숫자의 정밀도가 깨지지 않게 하려는 것입니다.

## DB 이름 (AGENTS.md › 핵심 코드 규칙)
- 테이블·컬럼 이름은 `docs/database.md`를 따릅니다. 테이블은 복수형 snake_case(`users`, `tour_spots`, `local_posts`, `refresh_tokens`, `regions` …), PK는 `<단수형>_id`(`user_id`, `spot_id` …)입니다.
- 회원은 `user`로 부릅니다. 패키지 `com.masil.user`, 테이블 `users`, API `/api/v1/users`를 씁니다.
- 스키마 변경은 Flyway 마이그레이션으로만 합니다. 기획서의 `schema.sql`은 쓰지 않습니다.

## 패키지 구조 (AGENTS.md › 핵심 코드 규칙)
- `com.masil.<도메인>` 아래 역할별 하위 패키지
  - `controller`: REST 컨트롤러
  - `service`: 비즈니스 로직과 트랜잭션
  - `dao`: MyBatis `@Mapper` 인터페이스
  - `dto`: 요청·응답·조회 결과 객체
  - `domain`: 엔티티(테이블과 대응하는 도메인 모델)
  - `client`: 외부 API 호출 (예: TourAPI, TMAP)
  - `oauth`, `support`: 그 도메인 안에서만 쓰는 보조 클래스
- `com.masil.global`: 여러 도메인이 같이 쓰는 코드
  - `config`: 설정 (예: SecurityConfig)
  - `security`: 인증·토큰 (예: JwtTokens)
  - `exception`: 에러 코드·예외·공통 핸들러
  - `web`: 웹 공통 유틸, 공통 응답
- 매퍼 XML은 `resources/mapper/<도메인>/<Dao이름>.xml`에 두고, `namespace`를 DAO 인터페이스 전체 이름(예: `com.masil.user.dao.UserDao`)과 맞춥니다. 컬럼은 snake_case로 쓰면 camelCase로 자동 매핑됩니다.

## DTO·엔티티 (AGENTS.md › 핵심 코드 규칙)
- DTO·엔티티는 Lombok 어노테이션을 붙인 class로 만듭니다. `record` 타입은 쓰지 않습니다.
- 기본 조합
  | 종류 | 어노테이션 | 이유 |
  | --- | --- | --- |
  | 엔티티 (`domain`) | `@Getter`, `@NoArgsConstructor(access = AccessLevel.PROTECTED)`, `@AllArgsConstructor` | MyBatis가 기본 생성자로 객체를 만들고 필드를 채웁니다. 외부에서 빈 객체를 만들지 못하게 막습니다. |
  | 요청 DTO | `@Getter`, `@NoArgsConstructor` | Jackson이 기본 생성자로 만든 뒤 필드를 채웁니다. |
  | 응답 DTO | `@Getter`, `@AllArgsConstructor` | 서비스·컨트롤러에서 생성자로 한 번에 만듭니다. 필드가 많으면 `@Builder`를 씁니다. |
  | 조회 결과 DTO (매퍼 결과) | `@Getter`, `@NoArgsConstructor` | MyBatis가 컬럼을 필드에 채웁니다. |
- `@Setter`, `@Data`는 쓰지 않습니다. 값 변경이 필요하면 의미 있는 이름의 메서드(예: `changeNickname`)를 만듭니다.
- 엔티티에는 `@ToString`, `@EqualsAndHashCode`를 붙이지 않습니다. 토큰처럼 민감한 필드가 로그에 찍히거나, 비교 기준이 모호해지는 것을 막기 위해서입니다.
- 응답 DTO를 엔티티에서 만들 때는 정적 메서드 `from(엔티티)`를 둡니다.

## 작성 규칙
- 의존성은 `final` 필드 + `@RequiredArgsConstructor`로 주입합니다. 아래 경우에만 생성자를 직접 씁니다.
  - 생성자에서 값을 계산해야 할 때 (예: AuthService)
  - `@Value`로 설정값을 받을 때 (예: TourApiClient, OAuthProviders)
- 로그는 `@Slf4j`의 `log`를 씁니다.
- 위 "DTO·엔티티"와 이 섹션에 나온 것 외의 Lombok 어노테이션을 쓰려면 먼저 알립니다.
- 데이터를 쓰는 서비스 메서드에는 `@Transactional`을 붙입니다.
- 외부 API(TourAPI, TMAP 등)나 캐시 저장이 실패해도 요청 전체를 실패시키지 않습니다. 로그를 남기고 대체 응답을 돌려줍니다.

## 에러 처리 (AGENTS.md › 핵심 코드 규칙)
- 구조
  - `ErrorCode`(enum): HTTP 상태, 코드 문자열, 사용자용 한국어 메시지
  - `BusinessException`: `ErrorCode`를 담아 던지는 예외
  - `GlobalExceptionHandler`(`@RestControllerAdvice`): `BusinessException`과 Spring 표준 예외를 공통 응답 형식의 실패 응답으로 바꿉니다. 처리되지 않은 예외는 `INTERNAL_ERROR`(500)로 바꾸고 로그를 남깁니다.
  - `ErrorResponseWriter`: Security 필터·핸들러처럼 advice까지 오지 않는 곳에서 같은 형식으로 응답을 씁니다.
- 응답 형식은 위 "API 규격"의 공통 형식입니다. 전체 에러 코드 목록은 README "에러 응답"에 있습니다.
- 컨트롤러·서비스에서는 `throw new BusinessException(ErrorCode.XXX)`만 씁니다. `ResponseEntity`로 오류 응답을 직접 만들지 않습니다.

### 에러 코드 추가 (AGENTS.md › 협업)
1. 기존 코드로 표현할 수 있으면 새로 만들지 않습니다(예: 찾을 수 없음은 `NOT_FOUND`, 도메인별로 구분이 필요할 때만 `PLACE_NOT_FOUND`처럼 추가).
2. `ErrorCode`에 항목을 추가합니다. 코드 문자열은 enum 이름과 같게, 메시지는 사용자에게 보여줄 한국어 문장으로 씁니다. 같은 HTTP 상태끼리 모아 둡니다.
3. README "에러 응답" 표에 같은 MR에서 한 줄을 추가합니다.
4. 기존 항목의 이름·상태·메시지를 바꾸거나 지우는 것은 프런트와 상대 팀원에게 영향이 있으므로 먼저 확인받습니다.

## 담당 기능 (AGENTS.md › 협업)
| 이름 | 역할 | 담당 기능 | 패키지 |
| --- | --- | --- | --- |
| 이성희 | 팀장 (프론트엔드·백엔드) | 카카오·구글 소셜 로그인·가입 동의, 로그아웃·JWT 인증/재발급(회전), 현지인 동네 인증, 실시간 채팅(1:1·그룹·시스템 메시지·파일 첨부), 파일 저장 공통 모듈(`FileStorageService`), 관리자 대시보드 | `auth`, `verification`, `chat`, `file`, `admin` |
| 박준섭 | 팀원 (프론트엔드·백엔드) | DB 스키마·법정동 마스터, 회원 정보·닉네임·마이페이지, 핵심 데이터 통합 목록 조회·필터링, 관광지 상세 캐시, TourAPI 최초 적재·03:00 동기화 스케줄러, 여행 코스(TMAP), 현지인 추천 콘텐츠·댓글·좋아요, 가이드 모집·참여 신청, 참가비 결제·환불·모의 정산 | `user`, `content`, `payment` |

- **회원 탈퇴는 공동 구현입니다.** 박준섭은 기본 탈퇴와 각 기능이 보유한 데이터 삭제를 구현합니다. 이성희는 채팅을 제공할 때 메시지 작성자 익명화, 시스템 알림, 1:1 방 읽기 전용 처리를 연동합니다.
- **DB 스키마는 박준섭 담당입니다.** 다른 사람이 마이그레이션을 추가할 때는 박준섭과 테이블·번호를 먼저 맞춥니다.
- **공통 컴포넌트는 이성희가 만들고 두 사람이 같이 씁니다.**
  - `FileService`(`com.masil.file.service`): 추천 사진·채팅 첨부·회원 탈퇴에서 `findFile`, `requireUsable`(단건·목록), `markForDeletion`, `markForDeletionByUploader`를 부름. `FileStorageService`는 저장소 교체(S3 등)용 내부 인터페이스라 다른 기능에서 직접 쓰지 않음
  - `LocalVerificationQueryService`: 추천 글·모집 글 작성 시 지역 권한 확인에 사용
  - 시그니처를 바꿀 때는 사용하는 쪽과 먼저 맞춥니다.
- 새 기능의 도메인 패키지는 그 기능 담당자의 영역이 됩니다. 패키지를 새로 만들면 이 표와 AGENTS.md "협업"의 한 줄 요약을 함께 고칩니다.
- 남의 영역을 바꿔야 할 때는 담당자에게 바꿀 파일, 변경 내용, 이유를 전달합니다. 담당자가 직접 고치거나 허락한 뒤에 고칩니다.

## MR 절차 (AGENTS.md › Git 규칙)
1. 작업 브랜치에서 `.\mvnw.cmd verify`를 통과시킵니다. 해당되면 통합 테스트도 실행합니다.
2. main의 최신 변경을 받아 충돌과 마이그레이션 번호를 확인합니다.
3. MR 설명에 기능 번호, 바뀐 API, 추가한 에러 코드, 공유 파일 변경 여부, 실행한 테스트를 적습니다.
4. merge 전에 상대 팀원이 코드 리뷰를 합니다. 리뷰가 끝나면 개발자가 직접 merge하고, merge한 작업 브랜치는 삭제합니다.

## 마이그레이션 번호 (AGENTS.md › 금지·주의)
- 새 마이그레이션은 main에 있는 최신 번호 +1로 만들고, 파일명은 `V{n}__설명.sql`로 씁니다(밑줄 2개).
- MR 전에 main을 다시 확인합니다. 상대가 같은 번호를 먼저 merge했다면, 아직 merge하지 않은 쪽이 번호를 올립니다.
- 번호를 올릴 파일이 이미 자기 로컬 DB에 적용되었다면, Flyway 이력이 어긋납니다. DB를 직접 지우거나 고치지 말고 사용자에게 알립니다.
