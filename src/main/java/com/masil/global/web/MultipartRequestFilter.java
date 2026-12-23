package com.masil.global.web;

import java.io.IOException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterProperties;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.masil.global.exception.ErrorCode;
import com.masil.global.exception.ErrorResponseWriter;

import lombok.RequiredArgsConstructor;
import tools.jackson.databind.ObjectMapper;

/**
 * 파일 업로드 API가 아닌 곳에 온 multipart 요청을 본문을 읽지 않고 415로 거부합니다.
 * 톰캣과 Spring은 주소와 메서드를 가리지 않고 multipart 본문을 임시 파일로 저장하므로, 이 필터가 없으면 로그인하지 않은
 * 요청도 공개 API로 디스크를 채울 수 있습니다.
 * 소셜 로그인 필터가 요청 파라미터를 읽는 순간에도 저장되므로 Spring Security보다 먼저 돌아야 합니다.
 */
@Component
@Order(SecurityFilterProperties.DEFAULT_FILTER_ORDER - 1)
@RequiredArgsConstructor
class MultipartRequestFilter extends OncePerRequestFilter {
    private static final String UPLOAD_PATH = "/api/v1/files";
    private static final String MULTIPART = "multipart/";

    private final ObjectMapper json;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (isMultipart(request) && !isUpload(request)) {
            ErrorResponseWriter.write(response, json, ErrorCode.UNSUPPORTED_MEDIA_TYPE);
            return;
        }
        chain.doFilter(request, response);
    }

    private static boolean isMultipart(HttpServletRequest request) {
        String type = request.getContentType();
        return type != null && type.strip().regionMatches(true, 0, MULTIPART, 0, MULTIPART.length());
    }

    private static boolean isUpload(HttpServletRequest request) {
        return HttpMethod.POST.matches(request.getMethod())
                && request.getRequestURI().equals(request.getContextPath() + UPLOAD_PATH);
    }
}
