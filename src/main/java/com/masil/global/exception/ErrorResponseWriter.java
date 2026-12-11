package com.masil.global.exception;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.MediaType;

import com.masil.global.web.ApiResponse;

import tools.jackson.databind.ObjectMapper;

/** Writes the common failure response from servlet-level code (Spring Security handlers) that never reaches the advice. */
public final class ErrorResponseWriter {
    public static final MediaType JSON_UTF8 = new MediaType("application", "json", StandardCharsets.UTF_8);

    private ErrorResponseWriter() {
    }

    public static void write(HttpServletResponse response, ObjectMapper json, ErrorCode errorCode)
            throws IOException {
        response.setStatus(errorCode.getStatus().value());
        response.setContentType(JSON_UTF8.toString());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getOutputStream().write(json.writeValueAsBytes(ApiResponse.error(errorCode)));
    }
}
