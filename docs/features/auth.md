# 인증 — 소셜 로그인·가입 동의·JWT

| 기능 ID | 담당 | 우선순위 |
| --- | --- | --- |
| F105, F103(가입 동의) | 이성희 | 필수 |

## 요구사항

| 기능 ID | 분류 | 요구사항명 | 상세 요구사항 | 담당자 | 우선순위 |
| --- | --- | --- | --- | --- | --- |
| **F105** | **인증** | **소셜 로그인·로그아웃·JWT** | 카카오·구글 OAuth 2.0 로그인, `(provider, provider_user_id)` 식별, 신규 가입 동의 화면·확인, Access Token(1h·메모리) 및 Refresh Token(14d·HttpOnly 쿠키/DB 회전) 발급·재발급·로그아웃을 제공한다. | 이성희 | **필수** |

## 정책

1. **회원 식별:** `(provider, provider_user_id)` 조합으로 식별합니다. 같은 이메일이어도 카카오와 구글 계정은 서로 다른 회원으로 취급합니다.
2. **신규 가입 동의:** 소셜 인증을 마친 신규 사용자는 이용약관과 개인정보 수집·이용을 각각 확인하고 동의합니다. 화면에는 수집 항목(소셜 제공자·제공자 회원 ID·닉네임), 목적(회원 식별·서비스 제공), 보유 기간(탈퇴 시까지), 거부 시 가입할 수 없다는 점을 안내합니다. 개인정보처리방침은 별도 링크로 제공합니다.
3. **닉네임 생성 및 변경 규칙**
   - 최초 가입 시 소셜 프로필 닉네임에서 한글·영문·숫자만 남깁니다. 이름이 없거나 정규화 결과가 2자 미만이면 `마실회원`을 기본 이름으로 사용합니다. 12자가 넘으면 앞 12자를 사용합니다.
   - 기본 이름이 중복되면 `#1`, `#2`처럼 사용 가능한 접미사를 붙입니다. 접미사 길이만큼 기본 이름의 뒷부분을 줄여 **`#`과 숫자를 포함한 전체 길이를 12자 이내**로 맞춥니다. `#`은 자동 생성 접미사에만 사용합니다.
   - 회원이 직접 새 닉네임을 입력할 때는 **한글·영문·숫자 2~12자**를 허용합니다. 한글은 완성된 글자와 낱자(`ㅋ`, `ㅠ`)를 받고, 눈에 보이지 않는 글자(U+3164)와 조합용 자모는 받지 않습니다. 자동 생성과 직접 변경 모두 중복을 허용하지 않으며 변경 횟수 제한은 없습니다.
4. **로그인 흐름:** 로그인 버튼 클릭 → OAuth 제공자 인증 → 서버가 인가 코드를 교환하고 회원을 조회합니다. 기존 회원은 바로 로그인하고 `303 /?login=success`로 이동합니다. 신규 사용자는 HTTP 세션에 가입 임시 정보(소셜 제공자, 제공자 회원 ID, 프로필 이름, 만료 시각)를 10분 동안 저장하고 `303 /signup/agreements`(동의 화면)로 이동합니다. 그동안 회원 행과 서비스 토큰은 생성하지 않습니다. 소셜 로그인이 실패하면 `303 /login?error=oauth`로 이동합니다.
5. **가입 완료 및 취소:** 두 필수 항목에 모두 동의하면 서버가 동의 시각 두 개와 함께 회원을 생성하고 임시 세션을 종료합니다. 거부하거나 세션이 만료되면 임시 데이터를 폐기하고, 재시도 시 소셜 인증부터 진행합니다. 세션 확인 및 소비는 서버에서 한 번만 처리합니다(이미 사용한 임시 세션은 만료와 같이 `401 SIGNUP_SESSION_EXPIRED`). 한쪽만 동의하거나 값이 없으면 `400 INVALID_REQUEST`를 반환하고 임시 세션은 유지합니다.
6. **토큰 전달:** 기존 회원 로그인 시 서버가 Refresh 쿠키를 설정합니다. 프론트는 로그인 완료 화면의 초기화 단계에서 `POST /api/v1/auth/refresh`를 호출해 Access Token을 받고 메인으로 이동합니다. 신규 가입은 `POST /api/v1/auth/agreements` 응답에서 Refresh 쿠키와 함께 Access Token을 바로 받습니다(응답 형태는 refresh와 같음). 리다이렉트 URL에는 서비스 토큰을 넣지 않습니다.
7. **요청 출처 확인:** 쿠키를 쓰는 `refresh`, `logout`, `agreements`는 요청의 `Origin` 헤더가 서버 주소(스킴·호스트·포트)와 같아야 합니다. 없거나 다르면 `403 INVALID_ORIGIN`을 반환합니다.
8. **Refresh Token 재사용 감지:** 서명이 유효한 Refresh Token인데 DB에 유효한 행이 없으면(회전하고 유예가 지났거나 로그아웃한 토큰) 그 토큰이 속한 로그인 세션 전체를 폐기하고 `401 REFRESH_TOKEN_REUSED`를 반환합니다.
   - **유예 10초:** 회전한 토큰도 회전한 때부터 10초 동안은 다시 받아 새 토큰을 발급합니다. 응답을 받기 전에 새로고침하거나 다른 주소로 가면 브라우저가 새 쿠키를 받지 못하고 옛 토큰을 다시 보내기 때문입니다. 다시 보낸다고 유예가 늘어나지 않습니다.
   - 유예는 바로 앞 토큰에만 있습니다. 새 토큰이 쓰여 한 번 더 회전하면 그보다 앞선 토큰은 10초 안이어도 재사용입니다.
   - 유예로 토큰이 여러 개 발급되면 어느 것이든 쓸 수 있습니다. 그중 하나가 쓰이면 나머지도 그때 회전한 것으로 보아 10초 뒤에는 재사용입니다.
   - 로그아웃하거나 탈퇴하면 세션의 토큰 행을 모두 지우므로 유예 안의 토큰도 쓸 수 없습니다.

| 항목 | 정책 |
| --- | --- |
| **Access Token** | 유효기간 **1시간**, 프론트엔드 메모리(Pinia/JS 변수)에 보관 (XSS/Storage 노출 최소화) |
| **Refresh Token** | 유효기간 **14일**, `HttpOnly · Secure · SameSite=Lax`, `Path=/api/v1/auth` 쿠키로 전달, MySQL `refresh_tokens` 테이블에 해시 저장, **재발급마다 토큰 회전(Rotation)**. 회전할 때마다 만료가 14일로 다시 늘어나며(슬라이딩) 절대 만료는 없음 |
| **로그아웃** | 현재 기기(해당 로그인 세션)의 서버 DB Refresh Token만 삭제 및 쿠키 만료 후 메인 화면 이동. 다른 기기의 로그인 세션은 유지 |
| **역할(Role)** | `USER`, `ADMIN` (관리자는 보안을 위해 DB에서 직접 지정) |

## 관련 화면

| 구분 | 화면명 | 주요 구성 요소 | 관련 기능 |
| --- | --- | --- | --- |
| **인증** | **로그인** | 카카오·구글 소셜 로그인 버튼, 이용약관·개인정보처리방침 링크 | F105 |
| **인증** | **가입 동의** | 이용약관·개인정보 수집 및 이용 별도 동의, 수집 항목·목적·보유 기간·거부 시 안내, 가입 또는 취소 | F103, F105 |

## API

OAuth 진입(`/oauth2/authorization/{provider}`)·콜백(`/login/oauth2/code/{provider}`)은 Spring Security 기본 경로를 써서 `/api/v1` 밖에 있습니다.

| Method | URL | 권한 | 기능 설명 |
| --- | --- | --- | --- |
| `GET` | `/api/v1/auth/providers` | 비회원 | 서버에 설정된 OAuth 제공자 ID 목록(`kakao`, `google` 중 설정된 것)을 `data`로 반환 |
| `GET` | `/oauth2/authorization/{provider}` | 비회원 | 카카오(`kakao`)·구글(`google`) 인가 페이지로 리다이렉트(Spring Security 기본 경로). 생성한 OAuth `state`를 가입 전 세션에서 관리하고 콜백에서 확인 |
| `GET` | `/login/oauth2/code/{provider}` | 비회원 | 인가 코드 교환(Spring Security 기본 콜백 경로). 기존 회원은 Refresh 쿠키를 설정하고 `303 /?login=success`, 신규 사용자는 임시 세션을 만들고 `303 /signup/agreements`, 실패 시 `303 /login?error=oauth` |
| `POST` | `/api/v1/auth/agreements` | 신규 가입 임시 세션 | 요청 `{ termsAgreed, privacyAgreed }`. 둘 다 `true`이면 회원과 동의 시각을 저장하고 Refresh 쿠키 발급, `data: { userId, accessToken }`. 가입 취소 시 두 값을 `false`로 보내 임시 세션을 폐기, `data: null`. 한쪽만 `true`이거나 값이 없으면 `400 INVALID_REQUEST`(임시 세션 유지). 세션 없음·만료·이미 사용 시 `401 SIGNUP_SESSION_EXPIRED`. Origin 검사(`403 INVALID_ORIGIN`), `Cache-Control: no-store` |
| `POST` | `/api/v1/auth/refresh` | 쿠키 보유자 | Refresh Token 쿠키 검증 후 새 Access Token + 회전된 Refresh Token 발급, `data: { userId, accessToken }`. 쿠키가 없거나 유효하지 않으면 `401 INVALID_REFRESH_TOKEN`, 직전 토큰은 회전 뒤 10초까지 허용(정책 8번), 재사용 감지 시 해당 로그인 세션 전체 폐기 후 `401 REFRESH_TOKEN_REUSED`. Origin 검사(`403 INVALID_ORIGIN`), `Cache-Control: no-store` |
| `POST` | `/api/v1/auth/logout` | 쿠키 보유자 | 현재 로그인 세션의 `refresh_tokens` 행만 삭제 및 Refresh 쿠키 만료. 쿠키가 없거나 유효하지 않으면 삭제 없이 쿠키만 만료. `X-Masil-Member` 헤더를 보내면 토큰의 회원 ID와 비교해 다를 때 `409 MEMBER_MISMATCH`(삭제·쿠키 만료 안 함). Origin 검사(`403 INVALID_ORIGIN`) |

## 사용 테이블

`docs/database.md`에서 `users`, `refresh_tokens` 테이블을 봅니다.
