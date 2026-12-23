package com.masil.global.exception;

import java.sql.SQLException;

import org.apache.catalina.connector.ClientAbortException;
import org.apache.tomcat.util.http.InvalidParameterException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import com.masil.global.web.ApiResponse;
import com.masil.user.dao.UserDao;

import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@RestControllerAdvice
@RequiredArgsConstructor
public class GlobalExceptionHandler {
    private static final int MYSQL_NO_REFERENCED_ROW = 1452;

    private final UserDao users;

    @ExceptionHandler(BusinessException.class)
    ResponseEntity<ApiResponse<Void>> business(BusinessException ex) {
        return respond(ex.getErrorCode());
    }

    @ExceptionHandler({MethodArgumentTypeMismatchException.class, ServletRequestBindingException.class,
            HttpMessageNotReadableException.class, HandlerMethodValidationException.class})
    ResponseEntity<ApiResponse<Void>> badRequest() {
        return respond(ErrorCode.INVALID_REQUEST);
    }

    /** 톰캣이 요청 파라미터를 읽지 못했을 때입니다(예: 잘못된 퍼센트 인코딩 %zz). */
    @ExceptionHandler(InvalidParameterException.class)
    ResponseEntity<ApiResponse<Void>> invalidParameter(InvalidParameterException ex) {
        return respond(ex.getErrorCode() == HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE
                ? ErrorCode.PAYLOAD_TOO_LARGE : ErrorCode.INVALID_REQUEST);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<ApiResponse<Void>> methodNotAllowed(HttpRequestMethodNotSupportedException ex) {
        return respond(ErrorCode.METHOD_NOT_ALLOWED, ex.getHeaders());
    }

    @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class})
    ResponseEntity<ApiResponse<Void>> notFound() {
        return respond(ErrorCode.NOT_FOUND);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<ApiResponse<Void>> unsupportedMediaType(HttpMediaTypeNotSupportedException ex) {
        return respond(ErrorCode.UNSUPPORTED_MEDIA_TYPE, ex.getHeaders());
    }

    // Multipart parsing runs for any endpoint, so an oversized upload must stay 413 instead of the 500 fallback.
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<ApiResponse<Void>> payloadTooLarge() {
        return respond(ErrorCode.PAYLOAD_TOO_LARGE);
    }

    /** 깨진 multipart입니다. 임시 파일을 쓰지 못한 서버 문제(디스크 부족 등)도 이 예외로 올 수 있어 원인을 남깁니다. */
    @ExceptionHandler(MultipartException.class)
    ResponseEntity<ApiResponse<Void>> multipart(MultipartException ex) {
        log.warn("Multipart request could not be read. cause={}", ex.getMostSpecificCause().toString());
        return respond(ErrorCode.INVALID_REQUEST);
    }

    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    ResponseEntity<ApiResponse<Void>> notAcceptable() {
        return respond(ErrorCode.NOT_ACCEPTABLE);
    }

    // Security exceptions thrown inside controllers (e.g. method security) would otherwise fall into the 500 fallback.
    @ExceptionHandler(AuthenticationException.class)
    ResponseEntity<ApiResponse<Void>> unauthenticated() {
        return respond(ErrorCode.UNAUTHORIZED);
    }

    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<ApiResponse<Void>> accessDenied() {
        return respond(ErrorCode.FORBIDDEN);
    }

    /**
     * 쓰는 순간 회원이 탈퇴해, 저장하려던 행이 가리키는 회원이 없는 경우입니다. 요청한 회원이 탈퇴했으면 401,
     * 다른 회원(예: 승인하려던 신청자)이면 404입니다. 회원과 관계없는 제약 조건 오류는 서버 오류입니다.
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<ApiResponse<Void>> dataIntegrity(DataIntegrityViolationException ex) {
        if (!isMissingUser(ex)) {
            return unexpected(ex);
        }
        boolean callerExists = SecurityContextHolder.getContext().getAuthentication() instanceof JwtAuthenticationToken jwt
                && users.findById(Long.parseLong(jwt.getName())).isPresent();
        return respond(callerExists ? ErrorCode.NOT_FOUND : ErrorCode.UNAUTHORIZED);
    }

    /** MySQL은 어긋난 외래키의 정의를 메시지에 담아 줍니다. */
    private static boolean isMissingUser(DataIntegrityViolationException ex) {
        return ex.getMostSpecificCause() instanceof SQLException sql && sql.getErrorCode() == MYSQL_NO_REFERENCED_ROW
                && sql.getMessage().contains("REFERENCES `users`");
    }

    /**
     * 받는 쪽이 먼저 연결을 끊은 것은 서버 오류가 아니므로 답도 오류 로그도 남기지 않습니다. 나머지는 모두 500과 오류 로그입니다.
     */
    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiResponse<Void>> unexpected(Exception ex) {
        if (isClientGone(ex)) {
            log.debug("Client disconnected. cause={}", ex.toString());
            return null;
        }
        log.error("Unhandled exception", ex);
        return respond(ErrorCode.INTERNAL_ERROR);
    }

    /**
     * 이 요청의 소켓에서만 나는 예외(톰캣의 ClientAbortException, 그것을 감싼 Spring의 AsyncRequestNotUsableException)가
     * 원인에 있을 때만 받는 쪽이 끊은 것으로 봅니다. "Broken pipe"나 EOF 같은 원인으로 짐작하면 DB나 외부 API와의 연결이
     * 끊긴 것까지 빈 200으로 답하게 됩니다.
     */
    private static boolean isClientGone(Throwable ex) {
        for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
            if (cause instanceof ClientAbortException || cause instanceof AsyncRequestNotUsableException) {
                return true;
            }
        }
        return false;
    }

    private static ResponseEntity<ApiResponse<Void>> respond(ErrorCode errorCode) {
        return respond(errorCode, HttpHeaders.EMPTY);
    }

    private static ResponseEntity<ApiResponse<Void>> respond(ErrorCode errorCode, HttpHeaders headers) {
        return ResponseEntity.status(errorCode.getStatus()).headers(headers)
                .contentType(ErrorResponseWriter.JSON_UTF8).body(ApiResponse.error(errorCode));
    }
}
