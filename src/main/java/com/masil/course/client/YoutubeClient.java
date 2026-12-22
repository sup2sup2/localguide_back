package com.masil.course.client;

import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import com.masil.course.support.YoutubeLink;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;

import lombok.extern.slf4j.Slf4j;
import tools.jackson.databind.JsonNode;

/**
 * 유튜브 공식 oEmbed로 공개 영상인지 확인하고 제목을 가져옵니다. 키가 필요 없습니다.
 * 없는 영상을 AI에 보내면 내용을 지어낼 수 있어 분석하기 전에 먼저 확인합니다.
 */
@Slf4j
@Component
public class YoutubeClient {
    private final RestClient client;

    public YoutubeClient(@Value("${masil.youtube.base-url:https://www.youtube.com}") String baseUrl) {
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(5));
        client = RestClient.builder().requestFactory(factory).baseUrl(baseUrl).build();
    }

    /** 없거나 비공개인 영상은 VIDEO_NOT_AVAILABLE입니다. */
    public String title(String videoId) {
        try {
            JsonNode body = client.get().uri(uri -> uri.path("/oembed").queryParam("format", "json")
                            .queryParam("url", "{url}").build(YoutubeLink.watchUrl(videoId)))
                    .accept(MediaType.APPLICATION_JSON).retrieve().body(JsonNode.class);
            return body == null ? "" : body.path("title").asString("");
        } catch (RestClientResponseException ex) {
            int status = ex.getStatusCode().value();
            log.warn("YouTube oembed failed: HTTP {}", status);
            throw new BusinessException(status >= 400 && status < 500 && status != 429
                    ? ErrorCode.VIDEO_NOT_AVAILABLE : ErrorCode.VIDEO_ANALYSIS_UNAVAILABLE);
        } catch (RestClientException ex) {
            log.warn("YouTube oembed failed: {}", ex.getClass().getSimpleName());
            throw new BusinessException(ErrorCode.VIDEO_ANALYSIS_UNAVAILABLE);
        }
    }
}
