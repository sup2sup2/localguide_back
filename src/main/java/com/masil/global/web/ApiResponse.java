package com.masil.global.web;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.masil.global.exception.ErrorCode;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;

/** 모든 API 응답의 공통 형식 { success, code, message, data }입니다. */
@Getter
@JsonPropertyOrder({"success", "code", "message", "data"})
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ApiResponse<T> {
    private static final String OK_CODE = "OK";
    private static final String OK_MESSAGE = "요청이 처리되었습니다.";

    private final boolean success;
    private final String code;
    private final String message;
    private final T data;

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(true, OK_CODE, OK_MESSAGE, data);
    }

    public static ApiResponse<Void> ok() {
        return ok(null);
    }

    public static ApiResponse<Void> error(ErrorCode errorCode) {
        return new ApiResponse<>(false, errorCode.getCode(), errorCode.getMessage(), null);
    }
}
