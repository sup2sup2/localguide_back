# 개발 환경과 실행

실행·테스트·환경 세팅을 다룹니다. 꼭 지킬 규칙은 AGENTS.md에 있고, 이 문서에는 절차와 이유만 둡니다.

## 환경 준비
- JDK 21이 필요합니다. `.\mvnw.cmd -v`에서 Java 21이 아니면 `JAVA_HOME`을 JDK 21 경로로 바꿉니다.
- 의존성 설치 명령은 따로 없습니다. mvnw가 첫 실행 때 내려받습니다.
- 개발 DB(MySQL 8.4, 포트 13306) 생성과 STS에서 프로젝트를 여는 방법은 README "로컬 실행"을 따릅니다.

### API 키와 `.env`
- API 키와 비밀값은 OS 환경 변수나 프로젝트 루트의 `.env`(git 추적 안 함)에 둡니다. 둘 다 있으면 환경 변수가 우선합니다.
- 형식과 주의 사항(따옴표·백슬래시·작업 폴더)은 README "API 키와 `.env`"에 있습니다.
- 에이전트는 `.env`를 읽거나 고치지 않습니다(AGENTS.md › 금지·주의).

### STS에 Lombok 설치
- Maven 빌드는 Lombok을 자동으로 처리하지만, STS는 Lombok을 따로 설치해야 합니다. 설치하지 않으면 `@RequiredArgsConstructor`로 만든 생성자나 `log` 변수를 찾지 못해 STS에서만 오류가 납니다.
- Maven 저장소의 `lombok-*.jar`를 실행(`java -jar lombok-버전.jar`)해 STS 설치 경로를 지정한 뒤 STS를 재시작합니다.

## 그 밖의 명령
| 목적 | 명령 |
| --- | --- |
| Java 버전 확인 | `.\mvnw.cmd -v` |
| 개발 DB 시작 (이미 만든 경우) | `docker start masil-backend-mysql` |
| 컴파일만 확인 | `.\mvnw.cmd -q compile` |
| 서버 동작 확인 | `GET http://127.0.0.1:8080/api/health` → `UP` |
| 테스트 DB 종료 | `docker stop masil-backend-test-db` |

macOS·Linux에서는 `.\mvnw.cmd`를 `./mvnw`로 바꾸고, 환경 변수는 `VAR=값 ./mvnw ...` 형태로 줍니다.

## 통합 테스트 (AGENTS.md › 완료 기준, 금지·주의)
- 테스트 DB는 README "백엔드 검증"의 `docker run ... masil-backend-test-db` 명령으로 띄웁니다. 포트는 23306이고, `--rm`이라 종료하면 데이터가 사라집니다.
- `RequiredFeaturesTest`는 `MASIL_RUN_MYSQL_TESTS=true`와 숫자 `MASIL_DB_PORT`가 둘 다 있어야 실행됩니다. 없으면 실패가 아니라 **조용히 건너뜁니다**. 그래서 `verify`가 통과했다고 통합 테스트까지 통과한 것은 아닙니다. 결과에서 Skipped 수를 확인합니다.
- 이렇게 막아 둔 이유: 테스트가 데이터를 쓰고 지우기 때문입니다. 실수로 개발 DB에서 돌면 개발 데이터가 사라집니다.
- 확인하는 범위는 README "백엔드 검증"에 있습니다.

## 알려진 문제
- **로컬 샘플이 V3을 쓰는 이유**: `local` 프로필은 `db/migration`과 `db/local`을 함께 읽습니다. 샘플(`V3__local_samples.sql`)이 버전 번호를 하나 차지하므로, 공용 마이그레이션은 V4부터 씁니다.
- **refresh 동시 요청**: `POST /api/v1/auth/refresh`는 회전한 토큰을 10초 동안만 더 받습니다. 그 뒤에 옛 토큰을 보내면 재사용으로 판정되어 세션 전체가 폐기되므로, 프런트에서 갱신 요청을 하나로 묶어야 합니다. 자세한 내용은 README에 있습니다.
- **리버스 프록시**: 프록시 뒤에서 실행할 때는 `X-Forwarded-*` 헤더 조건을 맞춰야 Origin 검사와 OAuth `redirect_uri`가 동작합니다. 조건은 README에 있습니다.
- **mvnw 줄바꿈**: `.gitattributes`가 `mvnw`는 LF, `mvnw.cmd`는 CRLF로 고정합니다. 바뀌면 macOS·Linux 또는 Windows에서 스크립트가 실행되지 않습니다.
- **구·군 필터 누락**: 이전 `tour_place` 데이터는 `district_name`이 비어 있으면 구·군 필터에 나오지 않습니다.
- 새 문제를 겪으면 증상·원인·해결을 한 항목으로 여기에 추가합니다.
