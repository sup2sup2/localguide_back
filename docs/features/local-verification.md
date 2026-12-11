# 현지인 동네 인증

| 기능 ID | 담당 | 우선순위 |
| --- | --- | --- |
| F301 | 이성희 | 선택 |

## 요구사항

| 기능 ID | 분류 | 요구사항명 | 상세 요구사항 | 담당자 | 우선순위 |
| --- | --- | --- | --- | --- | --- |
| **F301** | **현지인 인증** | **GPS 동네 인증** | 브라우저 GPS 좌표를 서버에서 TMAP ReverseGeocoding으로 시/군/구 변환 후 선택 지역 일치 시 인증한다. 회원당 1개 지역·90일 유효하며 좌표는 서버에 저장하지 않는다. | 이성희 | **선택** |

## 정책

1. 회원이 인증 신청 시 브라우저 Geolocation API로 현재 좌표를 취득합니다.
2. 백엔드가 TMAP `ReverseGeocoding`으로 좌표를 법정동 시/군/구 코드로 변환합니다.
3. 사용자가 선택한 인증 대상 지역과 일치하면 인증 성공 처리합니다.
4. 서버 DB(`local_verifications`)에는 **`region_code`, `verified_at`, `expires_at`만 저장하고 GPS 위도·경도는 절대 저장하지 않습니다.**
5. 회원당 **1개 지역**만 인증 가능하며 **90일마다 재인증**이 필요합니다. 만료 시 기존 작성 콘텐츠와 진행 중 모집 글은 유지되고 신규 작성만 차단됩니다.

## 외부 API

| 제공처 및 API | 필요한 항목 | 활용 화면 및 기능 |
| --- | --- | --- |
| TMAP · [ReverseGeocoding](https://tmap-skopenapi.readme.io/reference/reversegeocoding) | 위도(`lat`), 경도(`lon`), 주소 유형(`addressType`) | 현지인 동네 인증 시 브라우저 GPS 좌표를 법정동 시/군/구로 변환 |

## 관련 화면

| 구분 | 화면명 | 주요 구성 요소 | 관련 기능 |
| --- | --- | --- | --- |
| **현지인 인증** | **현지인 인증** | GPS 위치 권한 안내, 인증 지역 선택, 결과(성공·지역 불일치·만료) 및 좌표 미저장 안내 | F301 |

## API

| Method | URL | 권한 | 기능 설명 |
| --- | --- | --- | --- |
| `GET` | `/api/v1/local-verifications/me` | 회원 | 현재 현지인 인증 상태·인증 지역·만료일(90일) 조회 |
| `POST` | `/api/v1/local-verifications` | 회원 | GPS 좌표(`lat`, `lng`)와 선택 지역(`regionCode`) 전송 → TMAP 역지오코딩 매칭 후 인증 저장(좌표 미저장) |

## 사용 테이블

`docs/database.md`에서 `local_verifications`, `regions` 테이블을 봅니다.

## 다른 기능과의 연동

추천 글(`local-posts.md`)과 모집 글(`guide-recruits.md`)의 지역 권한 확인은 `LocalVerificationQueryService`로 제공합니다(`docs/conventions.md` "담당 기능").
