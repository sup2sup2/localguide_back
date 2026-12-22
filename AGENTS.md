# AGENTS.md — Masil 백엔드

개발 규칙의 시작점입니다. 사람과 에이전트 모두 이 파일부터 봅니다.
- 여기에는 매 작업마다 지켜야 하는 규칙만 둡니다. 자세한 절차와 이유는 아래 "문서 지도"의 문서에 있습니다.
- 저장소 루트의 CLAUDE.md에는 `@AGENTS.md` 한 줄만 두어 Claude Code도 이 파일을 읽게 합니다.
- 개인 지침은 각자 CLAUDE.local.md(git 추적 안 함)나 자기 도구 설정에 둡니다. 개인 지침이 이 파일과 충돌하면 이 파일을 따릅니다.

## 문서 지도
| 무엇을 찾을 때 | 문서 | 에이전트가 읽는 때 |
| --- | --- | --- |
| 꼭 지킬 규칙 (명령·완료 기준·Git·협업·금지) | 이 파일 | 항상 |
| 기능별 요구사항·정책·관련 화면·API | `docs/features/<기능>.md` (auth, users, contents, local-verification, courses, local-posts, guide-recruits, payments, chat-files, admin) | 기능을 만들거나 고치기 전에 해당 파일을 먼저 읽습니다 |
| 테이블 구조·ERD | `docs/database.md` | 마이그레이션·매퍼·엔티티를 만들거나 고치기 전 |
| 서비스 개요, 사용자 권한, 기능 목록·우선순위, 일정 | `docs/product.md` | 기능 ID·우선순위·마감일을 확인할 때 |
| 실행·테스트·STS 세팅, 겪었던 문제 | `docs/development.md` | 환경을 세팅할 때, 실행·테스트가 실패할 때 |
| API 규격, 코드 작성 규칙, 협업 절차 (담당 기능·MR·마이그레이션 번호·에러 코드 추가) | `docs/conventions.md` | API·클래스·SQL·마이그레이션·에러 코드를 만들거나 고치기 전, MR을 준비할 때 |
| 로컬 DB 실행, 구현 상태, API 주의 사항, 에러 코드 표 | `README.md` | 처음 세팅할 때, API 동작이나 에러 코드를 확인할 때 |

## 명령어
pom.xml이 있는 폴더에서 PowerShell로 실행합니다. 나머지 명령은 `docs/development.md`에 있습니다.

| 목적 | 명령 |
| --- | --- |
| 빌드 + 단위 테스트 | `.\mvnw.cmd verify` |
| 개발 서버 | `$env:SPRING_PROFILES_ACTIVE = 'local'; .\mvnw.cmd spring-boot:run` |
| 단일 테스트 | `.\mvnw.cmd test "-Dtest=클래스명#메서드명"` |
| 통합 테스트 포함 (테스트 DB 23306 필요) | `$env:MASIL_DB_PORT = '23306'; $env:MASIL_RUN_MYSQL_TESTS = 'true'; .\mvnw.cmd verify` |

## 완료 기준
- 작업 완료를 보고하기 전에 `.\mvnw.cmd verify`를 통과시킵니다.
- DB·매퍼·인증 코드를 바꿨다면 통합 테스트까지 실행합니다. 실행하지 못했다면 "통합 테스트 미실행"이라고 보고합니다.
- 보고에는 실행한 명령과 결과(통과·실패·건너뜀)를 적습니다. 돌려보지 않은 검증을 했다고 쓰지 않습니다.

## Git 규칙
- 브랜치: `<type>/<짧은-영문-설명>` (예: `feat/local-post-api`). main에 직접 커밋하지 않습니다.
- 커밋 메시지: `타입: 한국어 요약`. 타입은 feat, fix, refactor, test, docs, chore입니다.
- 커밋 하나에는 한 가지 목적만 담습니다. 리팩터링과 기능 변경을 섞지 않습니다.
- MR 단위: 기능 번호(F101 등) 하나, 또는 리팩터링 하나.
- 에이전트는 커밋·push·MR 생성을 기능 단위로 나눠 제안만 합니다. 실행은 사용자가 확인한 뒤에 합니다.
- merge는 에이전트가 하지 않습니다. 개발자가 MR을 확인한 뒤 직접 merge합니다.
- force push, main에 직접 push, 남의 브랜치 rebase는 하지 않습니다.
- 기획서의 Git Flow(`develop`, `feature/{이슈번호}-{기능명}`)와 커밋 타입 `style`은 쓰지 않고 위 규칙을 따릅니다.

## 협업
- 담당 영역: 이성희 — 로그인·가입 동의·JWT(`auth`), 현지인 인증(`verification`), 채팅(`chat`), 파일 저장 공통 모듈(`file`), 관리자(`admin`) / 박준섭 — DB 스키마·법정동 마스터, 회원·마이페이지(`user`), 통합 목록·관광 정보·TourAPI(`content`), 여행 코스, 추천 콘텐츠·댓글·좋아요, 가이드 모집, 참가비 결제(`payment`). 회원 탈퇴는 공동 구현입니다. 기능별 전체 목록은 `docs/conventions.md`에 있습니다.
- 남의 영역 코드는 읽기만 합니다. 바꿔야 하면 수정하지 말고 어떤 변경이 왜 필요한지 사용자에게 알립니다.
- 다음 공유 파일은 변경하기 전에 사용자에게 확인받습니다. `ErrorCode`에 항목을 추가하는 것만은 예외이고, 방법은 `docs/conventions.md` "에러 코드 추가"를 따릅니다.
  - `pom.xml`: 의존성 추가·버전 변경 포함
  - `src/main/resources/db/migration/`
  - `application.yaml`, `application-local.yaml`
  - `global/` 전체
  - 다른 도메인 테이블을 건드리는 매퍼 SQL
  - `.gitignore`, `.gitattributes`, `AGENTS.md`, `CLAUDE.md`, `docs/`

## 핵심 코드 규칙
- 들여쓰기는 4칸 공백입니다(탭 금지). 고치는 부분만 바꿉니다.
- 도메인 코드는 `com.masil.<도메인>/{controller,service,dao,dto,domain}`, 공용 코드는 `com.masil.global`에 둡니다.
- DAO는 MyBatis `@Mapper` 인터페이스, SQL은 `resources/mapper/<도메인>/<Dao이름>.xml`에 둡니다. JdbcTemplate·어노테이션 SQL은 쓰지 않습니다.
- 의존성 주입은 Lombok `@RequiredArgsConstructor`, 로그는 `@Slf4j`를 씁니다.
- DTO·엔티티는 Lombok 어노테이션을 붙인 class로 만듭니다. `record`는 쓰지 않습니다. 어노테이션 조합은 `docs/conventions.md` "DTO·엔티티"를 따릅니다.
- API는 기능 문서(`docs/features/`)의 API 표를 따릅니다. 경로는 `/api/v1/...`, 응답은 공통 형식 `{ success, code, message, data }`입니다. 자세한 규격은 `docs/conventions.md` "API 규격"에 있습니다.
- 회원은 `user`로 부르고(패키지 `user`, 테이블 `users`, API `/users`), 테이블 이름은 `docs/database.md`를 따릅니다.
- 오류는 `throw new BusinessException(ErrorCode.XXX)`로 던집니다. 응답은 `GlobalExceptionHandler`가 만듭니다. `ResponseStatusException`을 쓰거나 try-catch로 오류 응답을 직접 만들지 않습니다.

## 금지·주의
- 에이전트는 `.env`, `.env.*`, 실제 키가 들어간 설정 파일을 읽거나 수정하지 않습니다. 비밀값은 코드·커밋·로그에 남기지 않고 환경 변수나 프로젝트 루트의 `.env`(git 추적 안 함)로만 받습니다.
- 통합 테스트는 데이터를 쓰고 지웁니다. `MASIL_DB_PORT`는 테스트 DB(23306)에만 연결하고, 개발 DB(13306)에는 절대 연결하지 않습니다.
- 스키마는 Flyway 마이그레이션으로만 바꿉니다(기획서의 `schema.sql`은 쓰지 않습니다). 이미 적용된 마이그레이션 파일은 고치지 않고, 변경은 새 버전으로 추가합니다.
- 공용 마이그레이션은 V4부터, main의 최신 번호 +1로 만듭니다. (V3은 로컬 샘플이 씁니다.)
- `target/`, `uploads/` 같은 생성물은 직접 수정하지 않습니다. `mvnw`, `mvnw.cmd`의 줄바꿈도 바꾸지 않습니다.
- 파괴적 명령 금지: `flyway clean`, DROP·TRUNCATE·조건 없는 DELETE, `docker rm -v`, 볼륨 삭제, `rm -rf`, `git reset --hard`, force push.
