package com.masil.global.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import tools.jackson.databind.json.JsonMapper;

class MultipartRequestFilterTest {
    private final MultipartRequestFilter filter = new MultipartRequestFilter(JsonMapper.builder().build());

    @ParameterizedTest
    @CsvSource({"POST, /api/v1/auth/refresh, multipart/form-data; boundary=x", "GET, /api/v1/contents, multipart/form-data",
            "GET, /api/v1/files, multipart/form-data", "PUT, /api/v1/files, multipart/form-data",
            "POST, /api/v1/files/1/download, Multipart/Mixed", "POST, /ws-stomp, multipart/form-data"})
    void multipartIsRefusedOutsideTheUploadApi(String method, String path, String type) throws Exception {
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();

        filter.doFilter(request(method, path, type), response, chain);

        assertThat(chain.getRequest()).isNull();
        assertThat(response.getStatus()).isEqualTo(415);
        assertThat(response.getContentAsString()).contains("\"code\":\"UNSUPPORTED_MEDIA_TYPE\"");
    }

    @ParameterizedTest
    @CsvSource({"POST, /api/v1/files, multipart/form-data; boundary=x", "POST, /api/v1/auth/refresh, application/json",
            "POST, /api/v1/auth/refresh,", "GET, /api/v1/contents,"})
    void otherRequestsPass(String method, String path, String type) throws Exception {
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();

        filter.doFilter(request(method, path, type), response, chain);

        assertThat(chain.getRequest()).isNotNull();
        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void contextPathIsNotPartOfTheUploadAddress() throws Exception {
        var request = request("POST", "/app/api/v1/files", "multipart/form-data");
        request.setContextPath("/app");
        var chain = new MockFilterChain();

        filter.doFilter(request, new MockHttpServletResponse(), chain);

        assertThat(chain.getRequest()).isNotNull();
    }

    private static MockHttpServletRequest request(String method, String path, String type) {
        var request = new MockHttpServletRequest(method, path);
        request.setContentType(type);
        return request;
    }
}
