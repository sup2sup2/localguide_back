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
- 관리자 본인과 다른 관리자(`role = 'ADMIN'`) 계정은 강제 탈퇴할 수 없습니다(`409 ADMIN_ACCOUNT_PROTECTED`). 없는 회원은 `404 NOT_FOUND`입니다.
- 현지인 인증 해제는 대상 회원의 인증 기록을 지웁니다. 인증 기록이 없으면(없는 회원 포함) `404 NOT_FOUND`입니다. 이미 쓴 추천 글·모집 글은 그대로 두고, 다시 인증하기 전까지 새 글 작성만 막힙니다.
- 숨김은 요청에 적은 상태(`hidden`)로 맞춥니다. 이미 그 상태면 그대로 성공이라, 두 관리자가 같은 글을 함께 숨겨도 다시 공개되지 않습니다. 추천 글의 수정 시각(`updated_at`)은 바꾸지 않습니다. 숨긴 콘텐츠는 작성자에게만 보이고 다른 사람에게는 없는 것처럼 `404`입니다(각 기능 문서의 숨김 규칙).
- 숨긴 콘텐츠는 종류별 목록에서 찾아 복구하거나 삭제합니다. 목록은 ID 내림차순입니다.
- 영구 삭제는 작성자 삭제와 같은 데이터를 함께 지웁니다. 추천 글은 사진 파일을 삭제 대기로 표시하고 댓글·좋아요·사진 연결을 지웁니다. 댓글은 대댓글도 지웁니다.
- 모임 전이고 취소하지 않은 모집 글을 삭제하면 받은 참가비를 전액 환불하고(환불 이유 `관리자의 모집 글 삭제`), 연결된 채팅방에 시스템 메시지 **`"모집이 취소되었습니다"`**를 남긴 뒤 지웁니다. 참여 신청은 함께 지워지고, 결제 기록과 채팅방은 남으며 모집 글과의 연결만 끊깁니다. 모집 글의 사진 파일은 추천 글과 같이 삭제 대기로 표시하고 지웁니다. 모임이 지났거나 취소한 글은 환불·알림 없이 지웁니다.
- 수동 동기화는 끝날 때까지 기다려 결과 건수를 돌려주고, 이력은 `sync_type = 'MANUAL'`로 남습니다. API 키가 없거나, 최초 적재에 성공한 이력이 없거나, 다른 동기화가 실행 중이면 시작하지 않고 `409 TOUR_SYNC_UNAVAILABLE`입니다. 실행 중에 실패하면 이력을 `FAILED`로 남기고 `500 INTERNAL_ERROR`입니다.
- 모르는 `contentType`은 `400 INVALID_REQUEST`, 없는 콘텐츠는 `404 NOT_FOUND`, 목록 조건이 틀리면 `400 INVALID_PAGE_REQUEST`입니다.

## 관련 화면

| 구분 | 화면명 | 주요 구성 요소 | 관련 기능 |
| --- | --- | --- | --- |
| **관리자** | **관리자 대시보드** | 회원 관리(강제 탈퇴·인증 해제), 콘텐츠·댓글 관리(숨김·삭제), F1001-B 제공 시 TourAPI 변경분 동기화 이력 조회 및 수동 실행 | F901, F1001-B |

## API

| Method | URL | 권한 | 기능 설명 |
| --- | --- | --- | --- |
| `GET` | `/api/v1/admin/users` | ADMIN | 전체 회원 목록 및 닉네임·인증 상태 검색. `nickname`(부분 일치, 12자 이하), `verificationStatus`(`NONE`·`VERIFIED`·`EXPIRED`), `page`(1부터, 최대 1000), `size`(기본 12, 최대 50). 가입 최신순 |
| `DELETE` | `/api/v1/admin/users/{userId}` | ADMIN | 회원 강제 탈퇴 (일반 탈퇴와 동일한 삭제·채팅 보존 규칙 적용) |
| `DELETE` | `/api/v1/admin/users/{userId}/local-verification` | ADMIN | 회원의 현지인 동네 인증 강제 해제. 인증 기록이 없으면 `404` |
| `GET` | `/api/v1/admin/contents/{contentType}/hidden` | ADMIN | 숨긴 콘텐츠 목록 조회(`contentType`은 `post`·`recruit`·`comment`). `page`(1부터, 최대 1000), `size`(기본 12, 최대 50) |
| `PATCH` | `/api/v1/admin/contents/{contentType}/{id}/hide` | ADMIN | 추천 콘텐츠(`post`)·모집 글(`recruit`)·댓글(`comment`) 숨김 또는 복구. 요청 `{ "hidden": true }`면 숨김, `{ "hidden": false }`면 공개이고 이미 그 상태여도 `200`. 본문이나 값이 없으면 `400 INVALID_REQUEST`. 처리한 뒤의 숨김 여부를 돌려줌 |
| `DELETE` | `/api/v1/admin/contents/{contentType}/{id}` | ADMIN | 추천 콘텐츠·모집 글·댓글 영구 삭제. 모임 전 모집 글은 환불·취소 알림 후 삭제 |
| `GET` | `/api/v1/admin/tour-sync/logs` | ADMIN | F1001-B 제공 시 TourAPI 변경분 동기화 실행 이력(신규/수정/비노출 건수, 상태) 조회. 최초 적재 이력 포함, 시작 최신순. `page`(1부터, 최대 1000), `size`(기본 12, 최대 50) |
| `POST` | `/api/v1/admin/tour-sync/run` | ADMIN | F1001-B 제공 시 TourAPI 변경분 동기화 수동 즉시 실행. 끝날 때까지 기다려 결과 건수를 돌려줌 |

### 응답 `data`

ID는 문자열입니다. 삭제·강제 탈퇴·인증 해제는 `data`가 `null`입니다.

| API | `data` |
| --- | --- |
| 회원 목록 | `content`, `page`, `size`, `totalElements`, `totalPages`. `content`의 각 항목은 `userId`, `nickname`, `provider`(`KAKAO`·`GOOGLE`), `role`(`USER`·`ADMIN`), `createdAt`, `verificationStatus`(`NONE`·`VERIFIED`·`EXPIRED`), `verification`(인증 기록이 없으면 `null`: `regionCode`, `regionName`, `verifiedAt`, `expiresAt`, `status`). 만료 시각이 지금과 같거나 지났으면 `EXPIRED`입니다. |
| 숨긴 콘텐츠 목록 | `content`, `page`, `size`, `totalElements`, `totalPages`. `content`의 각 항목은 `contentType`, `id`, `postId`(댓글만), `title`(추천 글·모집 글만), `content`(댓글만), `authorId`, `authorNickname`, `createdAt`. 해당하지 않는 값은 `null`입니다. |
| 숨김·공개 | `contentType`(`post`·`recruit`·`comment`), `id`, `hidden`(처리한 뒤의 값) |
| 동기화 이력 | `content`, `page`, `size`, `totalElements`, `totalPages`. `content`의 각 항목은 `syncId`, `syncType`(`INITIAL`·`SCHEDULED`·`MANUAL`), `targetDate`(`yyyyMMdd`, 최초 적재는 `null`), `status`(`RUNNING`·`SUCCESS`·`FAILED`), `insertedCount`, `updatedCount`, `hiddenCount`, `errorMessage`, `startedAt`, `finishedAt` |
| 수동 동기화 | `insertedCount`, `updatedCount`, `hiddenCount`, `skippedCount`(지역을 식별할 수 없어 저장하지 않은 항목 수) |

## 사용 테이블

`docs/database.md`에서 `users`, `local_verifications`, `local_posts`, `guide_recruits`, `comments`, `tour_sync_logs` 테이블을 봅니다.
