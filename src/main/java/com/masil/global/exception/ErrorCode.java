package com.masil.global.exception;

import org.springframework.http.HttpStatus;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum ErrorCode {
    INVALID_REQUEST(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "요청 형식을 확인해 주세요."),
    INVALID_PAGE_REQUEST(HttpStatus.BAD_REQUEST, "INVALID_PAGE_REQUEST", "목록 조회 조건을 확인해 주세요."),
    KEYWORD_TOO_LONG(HttpStatus.BAD_REQUEST, "KEYWORD_TOO_LONG", "지역과 검색어는 100자까지 입력할 수 있습니다."),
    INVALID_NICKNAME(HttpStatus.BAD_REQUEST, "INVALID_NICKNAME", "닉네임은 한글·영문·숫자 2~12자로 입력해 주세요."),
    EMPTY_FILE(HttpStatus.BAD_REQUEST, "EMPTY_FILE", "빈 파일은 올릴 수 없습니다."),
    UNSUPPORTED_FILE_TYPE(HttpStatus.BAD_REQUEST, "UNSUPPORTED_FILE_TYPE", "올릴 수 없는 파일 형식입니다. 허용된 확장자를 확인해 주세요."),
    PLACE_REGION_MISMATCH(HttpStatus.BAD_REQUEST, "PLACE_REGION_MISMATCH", "글의 지역 안에 있는 장소만 추천할 수 있습니다."),
    REGION_MISMATCH(HttpStatus.BAD_REQUEST, "REGION_MISMATCH", "현재 위치가 선택한 인증 지역과 다릅니다."),
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "인증이 필요합니다."),
    INVALID_REFRESH_TOKEN(HttpStatus.UNAUTHORIZED, "INVALID_REFRESH_TOKEN", "리프레시 토큰이 없거나 유효하지 않습니다."),
    REFRESH_TOKEN_REUSED(HttpStatus.UNAUTHORIZED, "REFRESH_TOKEN_REUSED", "이미 사용된 리프레시 토큰입니다. 세션이 종료되었으니 다시 로그인해 주세요."),
    SIGNUP_SESSION_EXPIRED(HttpStatus.UNAUTHORIZED, "SIGNUP_SESSION_EXPIRED", "가입 확인 시간이 지났습니다. 소셜 로그인부터 다시 진행해 주세요."),
    FORBIDDEN(HttpStatus.FORBIDDEN, "FORBIDDEN", "접근 권한이 없습니다."),
    INVALID_ORIGIN(HttpStatus.FORBIDDEN, "INVALID_ORIGIN", "허용되지 않은 요청 출처입니다."),
    LOCAL_VERIFICATION_REQUIRED(HttpStatus.FORBIDDEN, "LOCAL_VERIFICATION_REQUIRED", "해당 지역의 현지인 인증이 필요합니다."),
    PLACE_NOT_FOUND(HttpStatus.NOT_FOUND, "PLACE_NOT_FOUND", "장소를 찾을 수 없습니다."),
    WALK_ROUTE_NOT_FOUND(HttpStatus.NOT_FOUND, "WALK_ROUTE_NOT_FOUND", "걸어서 갈 수 있는 경로를 찾지 못했습니다. 장소나 이동 수단을 바꿔 다시 시도해 주세요."),
    ROUTE_NOT_FOUND(HttpStatus.NOT_FOUND, "ROUTE_NOT_FOUND", "자동차로 갈 수 있는 경로를 찾지 못했습니다. 장소를 바꿔 다시 시도해 주세요."),
    NOT_FOUND(HttpStatus.NOT_FOUND, "NOT_FOUND", "요청한 리소스를 찾을 수 없습니다."),
    FILE_NOT_FOUND(HttpStatus.NOT_FOUND, "FILE_NOT_FOUND", "파일을 찾을 수 없습니다."),
    VIDEO_NOT_AVAILABLE(HttpStatus.NOT_FOUND, "VIDEO_NOT_AVAILABLE", "분석할 수 없는 영상입니다. 공개된 유튜브 영상인지 확인해 주세요."),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "METHOD_NOT_ALLOWED", "지원하지 않는 요청 방식입니다."),
    NOT_ACCEPTABLE(HttpStatus.NOT_ACCEPTABLE, "NOT_ACCEPTABLE", "요청한 응답 형식을 제공할 수 없습니다."),
    PAYLOAD_TOO_LARGE(HttpStatus.CONTENT_TOO_LARGE, "PAYLOAD_TOO_LARGE", "요청 본문이 허용 크기를 초과했습니다."),
    UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_MEDIA_TYPE", "지원하지 않는 요청 본문 형식입니다."),
    MEMBER_MISMATCH(HttpStatus.CONFLICT, "MEMBER_MISMATCH", "로그인한 회원이 요청한 회원과 다릅니다."),
    DUPLICATE_NICKNAME(HttpStatus.CONFLICT, "DUPLICATE_NICKNAME", "이미 사용 중인 닉네임입니다."),
    NICKNAME_GENERATION_FAILED(HttpStatus.CONFLICT, "NICKNAME_GENERATION_FAILED", "사용 가능한 닉네임을 만들지 못했습니다."),
    COURSE_IN_USE(HttpStatus.CONFLICT, "COURSE_IN_USE", "글에 연결된 코스는 삭제할 수 없습니다. 글에서 코스 연결을 바꾸거나 글을 삭제한 뒤 다시 시도해 주세요."),
    RECRUIT_NOT_OPEN(HttpStatus.CONFLICT, "RECRUIT_NOT_OPEN", "마감되었거나 취소된 모집입니다."),
    RECRUIT_FULL(HttpStatus.CONFLICT, "RECRUIT_FULL", "모집 정원이 가득 찼습니다."),
    RECRUIT_EDIT_RESTRICTED(HttpStatus.CONFLICT, "RECRUIT_EDIT_RESTRICTED", "승인된 참여자가 있어 모임 일시·장소·참가비를 바꾸거나 정원을 승인 인원보다 줄일 수 없습니다."),
    ALREADY_APPLIED(HttpStatus.CONFLICT, "ALREADY_APPLIED", "이미 신청한 모집입니다."),
    APPLICATION_NOT_PENDING(HttpStatus.CONFLICT, "APPLICATION_NOT_PENDING", "이미 처리되었거나 취소된 신청입니다."),
    PAYMENT_NOT_ALLOWED(HttpStatus.CONFLICT, "PAYMENT_NOT_ALLOWED", "결제할 수 있는 신청이 아닙니다. 승인된 신청인지, 참가비가 있는 모집인지 확인해 주세요."),
    ALREADY_PAID(HttpStatus.CONFLICT, "ALREADY_PAID", "이미 결제한 신청입니다."),
    PAYMENT_IN_PROGRESS(HttpStatus.CONFLICT, "PAYMENT_IN_PROGRESS", "결제 결과를 확인하고 있습니다. 잠시 후 결제 내역을 확인해 주세요."),
    PAYMENT_REJECTED(HttpStatus.CONFLICT, "PAYMENT_REJECTED", "결제가 승인되지 않았습니다. 카드 상태를 확인하거나 다른 결제 수단으로 다시 시도해 주세요."),
    CHAT_ROOM_READ_ONLY(HttpStatus.CONFLICT, "CHAT_ROOM_READ_ONLY", "읽기 전용 채팅방에는 메시지를 보낼 수 없습니다."),
    CHAT_PARTNER_LEFT(HttpStatus.CONFLICT, "CHAT_PARTNER_LEFT", "상대방이 채팅방을 나가 메시지를 보낼 수 없습니다."),
    ADMIN_ACCOUNT_PROTECTED(HttpStatus.CONFLICT, "ADMIN_ACCOUNT_PROTECTED", "관리자 계정은 강제 탈퇴할 수 없습니다."),
    TOUR_SYNC_UNAVAILABLE(HttpStatus.CONFLICT, "TOUR_SYNC_UNAVAILABLE", "지금은 관광 정보 동기화를 실행할 수 없습니다. API 키 설정과 최초 적재 여부를 확인하거나, 진행 중인 동기화가 끝난 뒤 다시 시도해 주세요."),
    VIDEO_ANALYSIS_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "VIDEO_ANALYSIS_LIMITED", "지금은 영상을 더 분석할 수 없습니다. 하루에 분석할 수 있는 횟수를 넘었거나 다른 영상을 분석하고 있습니다."),
    CHAT_SUMMARY_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "CHAT_SUMMARY_LIMITED", "지금은 대화를 더 요약할 수 없습니다. 하루에 요약할 수 있는 횟수를 넘었거나 다른 요약을 만들고 있습니다."),
    TMAP_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "TMAP_UNAVAILABLE", "지도 서비스를 지금 사용할 수 없습니다. 잠시 후 다시 시도해 주세요."),
    PAYMENT_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "PAYMENT_UNAVAILABLE", "결제 서비스를 지금 사용할 수 없습니다. 이미 결제했다면 잠시 후 결제 내역을 확인해 주세요."),
    VIDEO_ANALYSIS_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "VIDEO_ANALYSIS_UNAVAILABLE", "영상 분석을 지금 사용할 수 없습니다. 잠시 후 다시 시도해 주세요."),
    CHAT_SUMMARY_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "CHAT_SUMMARY_UNAVAILABLE", "대화 요약을 지금 사용할 수 없습니다. 잠시 후 다시 시도해 주세요."),
    PLACE_GUIDE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "PLACE_GUIDE_UNAVAILABLE", "AI 소개를 지금 만들 수 없습니다. 잠시 후 다시 시도해 주세요."),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "서버 오류가 발생했습니다.");

    private final HttpStatus status;
    private final String code;
    private final String message;
}
