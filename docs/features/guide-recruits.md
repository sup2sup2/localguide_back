# 가이드 모집·참여 신청

| 기능 ID | 담당 | 우선순위 |
| --- | --- | --- |
| F601 | 박준섭 | 선택 |

## 요구사항

| 기능 ID | 분류 | 요구사항명 | 상세 요구사항 | 담당자 | 우선순위 |
| --- | --- | --- | --- | --- | --- |
| **F601** | **가이드 모집** | **가이드 모집·신청·승인 관리** | 인증 현지인이 모집 글 작성·수정·마감·취소를 수행하며(참가비는 표시 전용), 일반 회원이 참여 신청·취소를 하고 가이드는 신청자 승인·거절을 처리한다. | 박준섭 | **선택** |

## 정책

- 작성 권한: 유효한 현지인 인증을 가진 회원이 인증받은 지역에 대해서만 작성합니다(`local-verification.md`). 인증이 만료되어도 진행 중인 모집은 유지됩니다.
- 참가비는 표시 전용이며 결제 기능은 없습니다.
- 연결 코스의 공개 범위와 삭제 제한은 `courses.md` "코스 조회 권한"을 따릅니다.
- 승인 시 그룹 채팅방 초대, 모집 취소 시 시스템 메시지는 `chat-files.md`와 연동합니다.
- 회원 탈퇴 시 모집 취소 알림은 `users.md` "회원 탈퇴 정책"을 따릅니다.

## 관련 화면

| 구분 | 화면명 | 주요 구성 요소 | 관련 기능 |
| --- | --- | --- | --- |
| **가이드 모집** | **모집 글 목록** | 지역·모집 상태(`OPEN`/`CLOSED`/`CANCELED`) 필터, 모집 현황 카드 목록 | F601 |
| **가이드 모집** | **모집 글 상세** | 제목, 지역, 일시, 인원(승인/정원), 소개, 연결 코스, 참가비(표시만), 참여 신청, 가이드에게 문의 | F601 |
| **가이드 모집** | **모집 글 작성·수정** | 모집 정보 및 연결 코스 입력 항목, 승인자 존재 시 수정 제한 안내 | F601 |
| **가이드 모집** | **신청자 관리** | 신청자 목록, 승인·거절 처리, 모집 마감, 모집 취소 | F601 |

## API

| Method | URL | 권한 | 기능 설명 |
| --- | --- | --- | --- |
| `GET` | `/api/v1/guide-recruits` | 비회원 | 가이드 모집 글 목록 조회 (`regionCode`, `status`, `page`, `size`) |
| `GET` | `/api/v1/guide-recruits/{recruitId}` | 비회원 | 가이드 모집 글 상세 조회 (일시, 인원, 참가비 표시, 연결 코스, 내 신청 상태) |
| `POST` | `/api/v1/guide-recruits` | 인증 현지인 | 가이드 모집 글 등록 (인증 지역 한정) |
| `PUT` | `/api/v1/guide-recruits/{recruitId}` | 작성자 | 가이드 모집 글 수정 (승인자 존재 시 제한 항목 검증) |
| `PATCH` | `/api/v1/guide-recruits/{recruitId}/close` | 작성자 | 가이드 모집 조기 마감 (`status = CLOSED`) |
| `PATCH` | `/api/v1/guide-recruits/{recruitId}/cancel` | 작성자 | 가이드 모집 취소 (연결 채팅방에 `"모집이 취소되었습니다"` 시스템 메시지 발송) |
| `POST` | `/api/v1/guide-recruits/{recruitId}/applications` | 회원 | 가이드 참여 신청 (`message`) |
| `DELETE` | `/api/v1/guide-recruits/{recruitId}/applications/me` | 신청자 | 내 가이드 참여 신청 취소 |
| `GET` | `/api/v1/guide-recruits/{recruitId}/applications` | 작성자 | 모집 글 신청자 목록 조회 |
| `PATCH` | `/api/v1/guide-applications/{applicationId}/approve` | 작성자 | 신청 승인 (정원 확인 후 모집 그룹 채팅방 자동 초대 + 시스템 메시지) |
| `PATCH` | `/api/v1/guide-applications/{applicationId}/reject` | 작성자 | 신청 거절 |

## 사용 테이블

`docs/database.md`에서 `guide_recruits`, `guide_applications` 테이블을 봅니다.
