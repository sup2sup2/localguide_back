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

- 파일 저장은 `FileStorageService` 인터페이스로 분리해 나중에 S3 등으로 바꿀 수 있게 합니다. 이 인터페이스는 `file` 패키지 내부용입니다.
- 다른 기능(추천 사진 `local-posts.md`, 모집 글 사진 `guide-recruits.md`, 채팅, 회원 탈퇴)은 `FileService`(`com.masil.file.service`)의 아래 공개 메서드를 부릅니다.
  - `findFile(fileId)`: 메타데이터 조회. 삭제 대기 파일도 돌려주므로 필요하면 `isPendingDelete()`를 봅니다.
  - `requireUsable(fileId, ownerId, domainType)`, `requireUsable(fileIds, ownerId, domainType)`: 글·메시지에 붙이기 전에 쓸 수 있는 파일인지 확인하고, 호출한 트랜잭션이 끝날 때까지 행을 잠급니다. 업로더 본인이 아니거나, `domainType`이 다르거나, 삭제 대기이거나, 없으면 `404 FILE_NOT_FOUND`입니다. 목록은 요청 순서대로 돌려주고, 빈 목록은 빈 목록, 같은 `fileId`가 두 번 있으면 `400 INVALID_REQUEST`입니다.
  - `markForDeletion(fileIds)`: 삭제 대기로 표시하고 커밋되면 디스크 파일과 행을 지웁니다(아래 "파일 삭제 흐름"). 없는 `fileId`는 건너뜁니다.
  - `markForDeletionByUploader(uploaderId, domainType)`: 그 회원이 올린 `domainType` 파일을 모두 `markForDeletion`과 같은 방식으로 처리합니다. 회원 탈퇴에서 회원 행을 지우기 전에 같은 트랜잭션 안에서 부릅니다.
- **F801 업로드 검증**
  - 허용 확장자는 `domainType`마다 다릅니다. `LOCAL_POST`와 `GUIDE_RECRUIT`(가이드 모집 글 사진)은 `jpg`, `jpeg`, `png`, `gif`, `webp`이고, `CHAT`은 여기에 `pdf`, `txt`, `zip`을 더합니다.
  - 확장자는 파일 이름의 마지막 점 뒤를 소문자로 바꿔 비교합니다. 확장자가 없거나 허용하지 않으면 `UNSUPPORTED_FILE_TYPE`입니다.
  - 저장하는 Content-Type은 클라이언트가 보낸 값이 아니라 확장자로 정합니다.
  - 크기는 파일당 10MB, 요청당 100MB까지입니다.
- **F801 이미지 메타데이터 삭제**
  - 이미지(`jpg`, `jpeg`, `png`, `gif`, `webp`)는 `domainType`과 상관없이 촬영 위치(GPS), 기종, 설명 같은 메타데이터(EXIF·XMP·IPTC·주석 등)를 지우고 저장합니다. 화면에 필요한 부분만 남기고 이미지 끝 뒤에 붙은 데이터도 버립니다. 그래서 스마트폰 사진의 HDR 보조 이미지나 함께 붙은 짧은 영상도 없어집니다.
  - 화소를 다시 압축하지 않으므로 화질은 그대로입니다. 색 프로필과 움직임(GIF·APNG·WebP)은 남기고, 사진이 돌아가 보이지 않게 회전값만 든 EXIF를 다시 넣습니다.
  - 형식은 확장자가 아니라 내용으로 알아냅니다. 깨졌거나 이미지가 아니어서 지울 수 없으면 저장하지 않고 `400 UNSUPPORTED_FILE_TYPE`입니다.
  - 응답과 `files.file_size`의 크기는 지운 뒤의 크기입니다.
  - `pdf`·`txt`·`zip`은 바꾸지 않습니다. 이 규칙 전에 올라간 사진도 그대로입니다.
- **F801 파일 이름**
  - 원래 파일 이름은 경로 부분(마지막 `/`, `\` 앞)과 제어 문자를 빼고 앞뒤 공백을 지운 뒤 기록합니다. 255자를 넘으면 255자로 자르고, 이때 확장자(점 포함 16자 이하)는 남깁니다. 정리한 뒤 이름이 비면 `UNSUPPORTED_FILE_TYPE`입니다. 긴 한글 이름도 받을 수 있게 업로드 파트의 헤더 크기를 4KB까지 허용합니다(`application.yaml`).
- **F801 저장 방식**
  - 저장 파일 이름은 `UUID.확장자`입니다. 저장 위치 키 `<domainType 소문자>/<yyyy>/<MM>/<UUID.확장자>`(예: `chat/2026/12/<uuid>.png`)를 `files.storage_path`에 기록합니다. 키는 업로드 폴더 기준 상대 경로이고 절대 경로는 저장하지 않습니다.
  - 업로드 폴더는 `masil.file.upload-dir`(환경 변수 `MASIL_FILE_UPLOAD_DIR`, 기본 `./uploads`)입니다.
- **F801 다운로드 권한**
  - 다운로드 API는 비회원도 호출할 수 있고, 권한은 서버가 `domainType`별로 확인합니다.
  - `CHAT`은 업로더 본인과, 그 파일을 첨부한 메시지가 있는 채팅방의 참여자가 받을 수 있습니다. 방을 나간 회원은 받을 수 없고, 업로더가 탈퇴해도 남은 참여자는 계속 받을 수 있습니다.
  - `LOCAL_POST`는 숨김이 아닌 추천 글에 붙은 사진이면 비회원도 받을 수 있습니다. 아직 글에 붙지 않은 사진과 숨김 글의 사진은 업로더 본인만 받을 수 있습니다.
  - `GUIDE_RECRUIT`도 `LOCAL_POST`와 같습니다. 숨김이 아닌 모집 글에 붙은 사진이면 비회원도 받을 수 있고, 나머지는 업로더 본인만 받을 수 있습니다.
  - 남의 파일, 비회원 요청, 삭제 대기 파일, 없는 파일은 파일이 있는지 알리지 않도록 모두 `404 FILE_NOT_FOUND`입니다. `files` 행은 있으나 디스크에 파일이 없을 때도 `404 FILE_NOT_FOUND`입니다(서버 로그에 경고를 남김).
- **F801 파일 삭제 흐름**
  - 삭제할 파일에 삭제 대기(`pending_delete_at`)를 표시해 바로 다운로드를 막습니다.
  - 트랜잭션이 커밋되면 전용 스레드가 곧바로 디스크 파일을 지우고 `files` 행을 삭제합니다. 요청은 이를 기다리지 않습니다(한 요청이 DB 연결을 두 개 쓰지 않게 함). 롤백되면 표시도 취소되고 아무것도 지우지 않습니다.
  - 디스크 삭제가 실패하면 행과 삭제 대기 표시를 남깁니다. 서버가 10분마다(시작하고 5분 뒤부터) 오래된 순으로 100개씩 다시 정리하며(`FileCleanupScheduler`), 이때 디스크에 파일이 없으면 삭제된 것으로 봅니다. 계속 실패하는 파일이 있어도 다음 회차는 그다음 파일부터 이어서 봅니다.
- **F701 1:1 문의방**
  - 모집 글의 가이드에게만 엽니다. `recruitId`는 필수이고, `targetUserId`가 그 글의 작성자가 아니면 `403 FORBIDDEN`입니다. 회원과 모집 글마다 방은 하나이고, 이미 있으면 그 방을 돌려줍니다.
  - 상대가 나간 방에는 메시지를 보낼 수 없습니다(`409 CHAT_PARTNER_LEFT`). 문의한 회원이 방을 다시 열면 둘 다 다시 참여해 보낼 수 있습니다.
  - 전에 `recruitId` 없이 만든 방은 이력 조회와 전송이 그대로 되지만 다시 열 수는 없습니다.
- **F701 그룹방 제목**: 모집 글의 현재 제목을 보여 줍니다. 글이 지워졌으면 방을 만들 때의 제목을 씁니다.
- **F701 연결된 모집 제목**: 방 요약의 `recruitTitle`은 1:1·그룹 모두 연결된 모집 글의 현재 제목입니다. 같은 가이드에게 문의한 방이 여러 개일 때 구분하는 데 씁니다. 그룹방 제목과 같이 숨긴 글의 제목도 보이고, 모집 글이 없거나 지워졌으면 `null`입니다.
- **F701 나가기 안내**
  - 채팅방(1:1·그룹)을 나가면 `"{닉네임}님이 나갔습니다."` 안내를 메시지 종류 `LEAVE`로 저장합니다. 사용자 API(`DELETE .../leave`)와 참여 신청 취소(`ChatRoomCommandService.leaveGroupRoom`) 모두 같습니다.
  - `LEAVE`는 미읽음 수에 세지 않고, 채팅 목록의 마지막 메시지 미리보기와 정렬에도 쓰지 않습니다.
  - 실시간으로는 방 채널(`/sub/chat/rooms/{roomId}`)로만 보내고, 목록 갱신 채널(`/sub/users/{userId}/chat-updates`)로는 보내지 않습니다. 이력 조회와 실시간 메시지의 `messageType`은 `SYSTEM`으로 보입니다.
  - 상대가 탈퇴해 읽기 전용이 된 1:1 방에서 나갈 때는 남기지 않습니다. 상대도 이미 나간 1:1 방에서는 남기지만 받는 사람이 없습니다.
- **F701 대화 요약**
  - 참여자가 요청하면 최근 대화를 외부 AI(Claude API)로 요약해 요청한 사람에게만 돌려줍니다. 1:1·그룹·읽기 전용 방 모두 됩니다. DB에 저장하지 않습니다.
  - 최근 메시지 300개까지 씁니다. 시스템 메시지와 나가기 안내는 빼고, 사진과 파일은 `[사진]`·`[파일]`로만 보냅니다(파일 이름은 보내지 않음). 참여 전 메시지도 들어갑니다.
  - 보낸 사람은 닉네임 대신 `참여자1`, `참여자2`로, 탈퇴한 회원은 `탈퇴한 회원`으로 보내고, 답에 나온 별칭은 서버가 지금 닉네임으로 되돌립니다. 본문에 적힌 이름이나 연락처는 가려지지 않습니다. 본문에 직접 쓴 `참여자2`는 별칭과 헷갈리지 않게 `참여자 2`로 띄어 보냅니다.
  - 회원마다 하루 10번, 서버 전체 하루 100번, 동시에 3개, 회원마다 한 번에 하나로 제한합니다. AI에 보낸 요청은 실패해도 셉니다.
  - 방마다 마지막 요약 하나를 서버 메모리에 보관합니다(최대 200방). 그 뒤로 대화가 바뀌지 않았으면 다시 쓰고 횟수에 넣지 않습니다. 서버를 다시 켜면 횟수와 요약이 비워집니다.
  - 답을 기다리는 동안 요청한 회원이 방을 나갔으면 `404 NOT_FOUND`입니다.
- 새로 참여한 회원도 참여 전 메시지를 이력으로 볼 수 있습니다. 참여 전 메시지는 미읽음으로 세지 않습니다.
- **F701 그룹방 탈퇴 안내**: 그룹방 회원이 탈퇴하면 남은 참여자에게 `"{닉네임}님이 탈퇴했습니다."` 시스템 메시지(`SYSTEM`)를 남기고 미읽음 수와 채팅 목록에 반영합니다. 탈퇴 회원이 작성한 모집 글의 그룹방은 제외합니다(`users.md` "회원 탈퇴 정책" 4번).
- 회원 탈퇴 시 채팅 보존 예외(작성자 익명화, 1:1 방 읽기 전용)와 파일 삭제 규칙은 `users.md` "회원 탈퇴 정책"을 따릅니다.
  - 탈퇴 시 `markForDeletionByUploader`에는 `LOCAL_POST`와 `GUIDE_RECRUIT`을 넘깁니다. 탈퇴 회원의 `CHAT` 업로드는 `ChatWithdrawalService.handleWithdrawal`이 어떤 메시지에도 붙지 않은 파일만 골라 삭제 대기로 표시하고, 남는 메시지가 참조하는 첨부는 보존합니다.

## 관련 화면

| 구분 | 화면명 | 주요 구성 요소 | 관련 기능 |
| --- | --- | --- | --- |
| **채팅** | **채팅 목록** | 1:1·그룹 방 목록, 마지막 메시지, 읽지 않은 메시지 수 배지 | F701 |
| **채팅** | **채팅방** | 실시간 텍스트, 시스템 메시지, 이미지·파일 첨부 및 다운로드, 읽기 전용 상태 바 | F701, F801 |

## REST API

| Method | URL | 권한 | 기능 설명 |
| --- | --- | --- | --- |
| `GET` | `/api/v1/chat/rooms` | 회원 | F701 제공 시 마이페이지에서도 내 채팅방 목록 조회 (방 유형, 마지막 메시지, 읽지 않은 메시지 수, 읽기 전용 여부) |
| `POST` | `/api/v1/chat/rooms/direct` | 회원 | 가이드에게 1:1 문의 채팅방 생성 또는 기존 방 조회 (`targetUserId`, `recruitId` 모두 필수). 값이 없거나 자기 자신이면 `400 INVALID_REQUEST`, 없는 모집 글(숨김·취소된 글은 허용)이거나 가이드가 탈퇴했으면 `404 NOT_FOUND`, `targetUserId`가 그 글의 작성자가 아니면 `403 FORBIDDEN` |
| `GET` | `/api/v1/chat/rooms/{roomId}/messages` | 참여자 | 채팅방 메시지 이력 조회 (`cursor`, `size`) |
| `POST` | `/api/v1/chat/rooms/{roomId}/summary` | 참여자 | 최근 대화를 AI로 요약. 요청 본문 없음. 응답 `data`: `{ summary, decisions, openQuestions, messageCount, hasOlder, createdAt }`. `messageCount`는 요약에 쓴 메시지 수, `hasOlder`는 더 오래된 메시지가 있어 요약에서 빠졌는지, `createdAt`은 요약을 만든 시각. 글로 쓴 메시지가 없으면 AI를 부르지 않고 `summary`는 `null`, 목록은 비어 있고 `messageCount`는 0. 오류: 없는 방·비참여 `404 NOT_FOUND`, 횟수 초과·이미 요약 중 `429 CHAT_SUMMARY_LIMITED`, AI 사용 불가 `503 CHAT_SUMMARY_UNAVAILABLE` |
| `PATCH` | `/api/v1/chat/rooms/{roomId}/read` | 참여자 | 마지막 읽은 메시지 위치(`lastReadMessageId`) 갱신 |
| `DELETE` | `/api/v1/chat/rooms/{roomId}/leave` | 참여자 | 채팅방 나가기. 읽기 전용이 아닌 방이면 `"{닉네임}님이 나갔습니다."` 안내를 남김(미읽음 수·목록 마지막 메시지에서 제외, 방 구독자에게만 실시간 전송, `messageType`은 `SYSTEM`). 남은 회원이 없는 1:1 읽기전용 방이면 방·메시지 최종 삭제 |
| `POST` | `/api/v1/files` | 회원 | 이미지·파일 업로드. `multipart/form-data`로 `file`과 `domainType`(`LOCAL_POST`/`GUIDE_RECRUIT`/`CHAT`)을 보냄. 확장자·용량 검증 후 로컬 저장. 응답 `data`: `{ fileId(문자열), domainType, originalName, contentType, fileSize }`. 오류: 빈 파일 `400 EMPTY_FILE`, 허용하지 않는 확장자나 읽을 수 없는 이미지 `400 UNSUPPORTED_FILE_TYPE`, 크기 초과 `413 PAYLOAD_TOO_LARGE`, `file` 파트 없음 `400 INVALID_REQUEST`, `domainType`이 없거나 잘못된 값 `400 INVALID_REQUEST`, `multipart/form-data`가 아님 `415 UNSUPPORTED_MEDIA_TYPE` |
| `GET` | `/api/v1/files/{fileId}/download` | 권한 보유자 (비회원 호출 가능) | 권한 확인 후 파일 내용을 `Content-Disposition: attachment`(UTF-8 파일 이름)로 응답. `CHAT`은 업로더 본인과 첨부 메시지가 있는 방의 참여자, `LOCAL_POST`는 업로더 본인과, 숨김이 아닌 추천 글에 붙은 사진이면 누구나 받을 수 있음(`GUIDE_RECRUIT`은 모집 글 기준으로 같음). 남의 파일·비회원·삭제 대기·없는 파일, DB 행은 있으나 디스크에 파일이 없음은 `404 FILE_NOT_FOUND` |

## WebSocket (STOMP)

| 구분 | Destination / Endpoint | 권한 | 설명 |
| --- | --- | --- | --- |
| **Connect** | `wss://{host}/ws-stomp` | 회원 (JWT) | STOMP `CONNECT` 프레임의 `Authorization: Bearer {accessToken}`으로 인증. 서버는 토큰 만료 시 연결을 종료하며 클라이언트는 토큰 갱신 후 재연결. heartbeat는 양쪽 10초(`heart-beat:10000,10000`)이고, 서버는 30초 동안 아무것도 받지 못하면 연결을 닫음 |
| **SUBSCRIBE** | `/sub/chat/rooms/{roomId}` | 방 참여자 | 특정 채팅방의 실시간 텍스트·이미지·파일·시스템 메시지 구독 |
| **SUBSCRIBE** | `/sub/users/{userId}/chat-updates` | 본인 | 채팅 목록 화면의 최신 메시지·미읽음 수 실시간 배지 갱신 구독 |
| **PUBLISH** | `/pub/chat/messages` | 방 참여자 | 채팅방 메시지 전송 (`roomId`, `messageType`, `content`, `fileId`; 읽기 전용 방과 상대가 나간 1:1 방은 서버에서 거부) |

## 사용 테이블

`docs/database.md`에서 `chat_rooms`, `chat_participants`, `chat_messages`, `files` 테이블을 봅니다.
