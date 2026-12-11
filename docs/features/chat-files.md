# 실시간 채팅·파일 저장

| 기능 ID | 담당 | 우선순위 |
| --- | --- | --- |
| F701, F801 | 이성희 | 선택 |

## 요구사항

| 기능 ID | 분류 | 요구사항명 | 상세 요구사항 | 담당자 | 우선순위 |
| --- | --- | --- | --- | --- | --- |
| **F701** | **채팅** | **실시간 1:1 · 그룹 채팅** | WebSocket+STOMP 기반 가이드 문의 1:1 채팅 및 모집 승인자 그룹 채팅, 시스템 메시지, 읽지 않은 메시지 수 카운트, 파일·이미지 첨부, 탈퇴 시 읽기 전용 처리를 제공한다. | 이성희 | **선택** |
| **F801** | **파일 저장** | **파일 업로드·권한 다운로드** | 확장자·크기 검증 후 서버 로컬 디스크에 저장하고 경로를 MySQL에 기록한다. 인터페이스 분리를 통해 향후 S3 확장을 대비하며 권한 검증 다운로드를 제공한다. | 이성희 | **선택** |

## 정책

- 파일 저장은 `FileStorageService` 인터페이스로 분리해 나중에 S3 등으로 바꿀 수 있게 합니다. 추천 사진(`local-posts.md`)과 채팅 첨부에서 같이 씁니다.
- 회원 탈퇴 시 채팅 보존 예외(작성자 익명화, 1:1 방 읽기 전용)와 파일 삭제 규칙은 `users.md` "회원 탈퇴 정책"을 따릅니다.

## 관련 화면

| 구분 | 화면명 | 주요 구성 요소 | 관련 기능 |
| --- | --- | --- | --- |
| **채팅** | **채팅 목록** | 1:1·그룹 방 목록, 마지막 메시지, 읽지 않은 메시지 수 배지 | F701 |
| **채팅** | **채팅방** | 실시간 텍스트, 시스템 메시지, 이미지·파일 첨부 및 다운로드, 읽기 전용 상태 바 | F701, F801 |

## REST API

| Method | URL | 권한 | 기능 설명 |
| --- | --- | --- | --- |
| `GET` | `/api/v1/chat/rooms` | 회원 | F701 제공 시 마이페이지에서도 내 채팅방 목록 조회 (방 유형, 마지막 메시지, 읽지 않은 메시지 수, 읽기 전용 여부) |
| `POST` | `/api/v1/chat/rooms/direct` | 회원 | 가이드에게 1:1 문의 채팅방 생성 또는 기존 방 조회 (`targetUserId`, `recruitId`) |
| `GET` | `/api/v1/chat/rooms/{roomId}/messages` | 참여자 | 채팅방 메시지 이력 조회 (`cursor`, `size`) |
| `PATCH` | `/api/v1/chat/rooms/{roomId}/read` | 참여자 | 마지막 읽은 메시지 위치(`lastReadMessageId`) 갱신 |
| `DELETE` | `/api/v1/chat/rooms/{roomId}/leave` | 참여자 | 채팅방 나가기 (남은 회원이 없는 1:1 읽기전용 방이면 방·메시지 최종 삭제) |
| `POST` | `/api/v1/files` | 회원 | 이미지·파일 업로드 (`domainType`: `LOCAL_POST`/`CHAT`, 확장자·용량 검증 후 로컬 저장) |
| `GET` | `/api/v1/files/{fileId}/download` | 권한 보유자 | 삭제 대기 파일은 접근을 차단. 공개 추천 이미지 여부 또는 채팅방 참여 권한 검증 후 스트리밍 |

## WebSocket (STOMP)

| 구분 | Destination / Endpoint | 권한 | 설명 |
| --- | --- | --- | --- |
| **Connect** | `wss://{host}/ws-stomp` | 회원 (JWT) | STOMP `CONNECT` 프레임의 `Authorization: Bearer {accessToken}`으로 인증. 서버는 토큰 만료 시 연결을 종료하며 클라이언트는 토큰 갱신 후 재연결 |
| **SUBSCRIBE** | `/sub/chat/rooms/{roomId}` | 방 참여자 | 특정 채팅방의 실시간 텍스트·이미지·파일·시스템 메시지 구독 |
| **SUBSCRIBE** | `/sub/users/{userId}/chat-updates` | 본인 | 채팅 목록 화면의 최신 메시지·미읽음 수 실시간 배지 갱신 구독 |
| **PUBLISH** | `/pub/chat/messages` | 방 참여자 | 채팅방 메시지 전송 (`roomId`, `messageType`, `content`, `fileId`; 읽기 전용 방은 서버에서 거부) |

## 사용 테이블

`docs/database.md`에서 `chat_rooms`, `chat_participants`, `chat_messages`, `files` 테이블을 봅니다.
