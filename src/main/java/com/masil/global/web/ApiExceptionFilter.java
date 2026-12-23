package com.masil.global.web;

import java.io.IOException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterProperties;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * API 요청이 컨트롤러에 닿기 전에 필터에서 실패하면(예: 인증 필터가 회원을 읽다가 DB가 끊김) 공통 오류 형식으로 답합니다.
 * 컨트롤러의 예외와 같은 곳(GlobalExceptionHandler)에서 처리하므로 로그와 응답이 같습니다.
 * 401·403은 Spring Security가 안에서 직접 답하므로 여기까지 오지 않습니다.
 */
@Component
@Order(SecurityFilterProperties.DEFAULT_FILTER_ORDER - 2)
class ApiExceptionFilter extends OncePerRequestFilter {
    private final HandlerExceptionResolver resolver;

    ApiExceptionFilter(@Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver) {
        this.resolver = resolver;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getServletPath().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            chain.doFilter(request, response);
        } catch (IOException | ServletException | RuntimeException ex) {
            // 이미 보내기 시작한 응답은 바꿀 수 없습니다.
            if (response.isCommitted() || resolver.resolveException(request, response, null, ex) == null) {
                throw ex;
            }
        }
    }
}
