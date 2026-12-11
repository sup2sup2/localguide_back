# 관리자

| 기능 ID | 담당 | 우선순위 |
| --- | --- | --- |
| F901 (F1001-B 동기화 관리 포함) | 이성희 | 선택 |

## 요구사항

| 기능 ID | 분류 | 요구사항명 | 상세 요구사항 | 담당자 | 우선순위 |
| --- | --- | --- | --- | --- | --- |
| **F901** | **관리자** | **운영 관리 대시보드** | 관리자(`ADMIN`) 전용 회원 목록·검색, 강제 탈퇴, 현지인 인증 해제, 추천·모집·댓글 숨김/삭제, F1001-B 제공 시에만 TourAPI 변경분 동기화 이력 조회 및 수동 즉시 실행을 제공한다. | 이성희 | **선택** |

## 정책

- 관리자 계정은 DB에서 `role = 'ADMIN'`으로 직접 지정합니다.
- 강제 탈퇴에도 일반 탈퇴와 같은 데이터 정리 규칙을 적용합니다(`users.md` "회원 탈퇴 정책").
- TourAPI 동기화 이력·수동 실행은 F1001-B를 제공할 때만 만듭니다(`contents.md`).

## 관련 화면

| 구분 | 화면명 | 주요 구성 요소 | 관련 기능 |
| --- | --- | --- | --- |
| **관리자** | **관리자 대시보드** | 회원 관리(강제 탈퇴·인증 해제), 콘텐츠·댓글 관리(숨김·삭제), F1001-B 제공 시 TourAPI 변경분 동기화 이력 조회 및 수동 실행 | F901, F1001-B |

## API

| Method | URL | 권한 | 기능 설명 |
| --- | --- | --- | --- |
| `GET` | `/api/v1/admin/users` | ADMIN | 전체 회원 목록 및 닉네임·인증 상태 검색 |
| `DELETE` | `/api/v1/admin/users/{userId}` | ADMIN | 회원 강제 탈퇴 (일반 탈퇴와 동일한 삭제·채팅 보존 규칙 적용) |
| `DELETE` | `/api/v1/admin/users/{userId}/local-verification` | ADMIN | 회원의 현지인 동네 인증 강제 해제 |
| `PATCH` | `/api/v1/admin/contents/{contentType}/{id}/hide` | ADMIN | 추천 콘텐츠(`post`)·모집 글(`recruit`)·댓글(`comment`) 숨김 또는 복구 토글 |
| `DELETE` | `/api/v1/admin/contents/{contentType}/{id}` | ADMIN | 추천 콘텐츠·모집 글·댓글 영구 삭제 |
| `GET` | `/api/v1/admin/tour-sync/logs` | ADMIN | F1001-B 제공 시 TourAPI 변경분 동기화 실행 이력(신규/수정/비노출 건수, 상태) 조회 |
| `POST` | `/api/v1/admin/tour-sync/run` | ADMIN | F1001-B 제공 시 TourAPI 변경분 동기화 수동 즉시 실행 |

## 사용 테이블

`docs/database.md`에서 `users`, `local_verifications`, `local_posts`, `guide_recruits`, `comments`, `tour_sync_logs` 테이블을 봅니다.
