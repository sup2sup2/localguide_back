package com.masil.course.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import com.masil.course.dto.VideoPlaceCandidate;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 실제 Gemini와 유튜브 대신 같은 모양으로 답하는 가짜 서버에 요청을 보냅니다. */
@ExtendWith(OutputCaptureExtension.class)
class GeminiClientTest {
    private static final String VIDEO_ID = "Rs6KqKhL_7k";
    private static final String WATCHED = "{\"promptTokensDetails\":[{\"modality\":\"TEXT\",\"tokenCount\":300},"
            + "{\"modality\":\"VIDEO\",\"tokenCount\":70000}],\"totalTokenCount\":71000}";
    private final JsonMapper json = JsonMapper.builder().build();
    private HttpServer server;
    private String baseUrl;
    private GeminiClient client;
    private int status = 200;
    private String response = "";
    private String requestedUri;
    private String requestedKey;
    private String requestBody;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            requestedUri = exchange.getRequestURI().toString();
            requestedKey = exchange.getRequestHeaders().getFirst("x-goog-api-key");
            requestBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            byte[] body = response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json;charset=utf-8");
            exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
            if (body.length > 0) {
                exchange.getResponseBody().write(body);
            }
            exchange.close();
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        client = new GeminiClient("test-key", baseUrl + "/gmsapi/generativelanguage.googleapis.com", "gemini-test");
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void sendsOnlyTheVideoAddressAndReadsPlacesInOrder() {
        response = answer("STOP", WATCHED, """
                {"places":[{"name":" 청령포 ","region":"강원 영월군","time":"15:32"},
                  {"name":"서부\\n시장","region":"","time":"1:02:03"},{"name":"","region":"","time":"00:01"},
                  {"name":"장릉","region":"강원 영월군","time":"모름"}]}""");
        List<VideoPlaceCandidate> places = client.findPlaces(VIDEO_ID);

        assertThat(places).extracting(VideoPlaceCandidate::getName).containsExactly("청령포", "서부 시장", "장릉");
        assertThat(places).extracting(VideoPlaceCandidate::getSeconds).containsExactly(932, 3723, null);
        assertThat(requestedKey).isEqualTo("test-key");
        assertThat(requestedUri)
                .isEqualTo("/gmsapi/generativelanguage.googleapis.com/v1beta/models/gemini-test:generateContent");
        JsonNode video = json.readTree(requestBody).path("contents").path(0).path("parts").path(0);
        assertThat(video.path("fileData").path("fileUri").asString())
                .isEqualTo("https://www.youtube.com/watch?v=" + VIDEO_ID);
        assertThat(video.path("videoMetadata").path("endOffset").asString()).isEqualTo("1200s");
    }

    @Test
    void longAnswersAreCut() {
        String place = "{\"name\":\"" + "가".repeat(200) + "\",\"region\":\"" + "나".repeat(200) + "\",\"time\":\"\"}";
        response = answer("STOP", WATCHED,
                "{\"places\":[" + String.join(",", java.util.Collections.nCopies(40, place)) + "]}");
        List<VideoPlaceCandidate> places = client.findPlaces(VIDEO_ID);
        assertThat(places).hasSize(GeminiClient.MAX_PLACES);
        assertThat(places.getFirst().getName()).hasSize(60);
        assertThat(places.getFirst().getRegion()).hasSize(40);
    }

    @Test
    void answersWithoutWatchingTheVideoAreThrownAway() {
        String made = "{\"places\":[{\"name\":\"지어낸 곳\",\"region\":\"\",\"time\":\"00:10\"}]}";
        for (String usage : new String[] {"{}", "{\"promptTokensDetails\":[{\"modality\":\"TEXT\",\"tokenCount\":300}]}",
                "{\"promptTokensDetails\":[{\"modality\":\"VIDEO\",\"tokenCount\":0}]}"}) {
            response = answer("STOP", usage, made);
            assertCode(() -> client.findPlaces(VIDEO_ID), ErrorCode.VIDEO_ANALYSIS_UNAVAILABLE);
        }
    }

    @Test
    void refusedVideosAndFailuresAreDifferentErrors() {
        response = answer("SAFETY", WATCHED, "");
        assertCode(() -> client.findPlaces(VIDEO_ID), ErrorCode.VIDEO_NOT_AVAILABLE);
        response = "{\"promptFeedback\":{\"blockReason\":\"PROHIBITED_CONTENT\"}}";
        assertCode(() -> client.findPlaces(VIDEO_ID), ErrorCode.VIDEO_NOT_AVAILABLE);

        for (String broken : new String[] {answer("MAX_TOKENS", WATCHED, "{\"places\":["),
                answer("STOP", WATCHED, "장소가 없어요"), answer("STOP", WATCHED, "{}"), "{}", "", "not json"}) {
            response = broken;
            assertCode(() -> client.findPlaces(VIDEO_ID), ErrorCode.VIDEO_ANALYSIS_UNAVAILABLE);
        }
        response = "{\"message\":\"limit\"}";
        for (int code : new int[] {400, 401, 403, 429, 500, 504}) {
            status = code;
            assertCode(() -> client.findPlaces(VIDEO_ID), ErrorCode.VIDEO_ANALYSIS_UNAVAILABLE);
        }
    }

    @Test
    void missingKeyNeverReachesGemini() {
        GeminiClient noKey = new GeminiClient(" ", baseUrl, "gemini-test");
        assertThat(noKey.isConfigured()).isFalse();
        assertCode(() -> noKey.findPlaces(VIDEO_ID), ErrorCode.VIDEO_ANALYSIS_UNAVAILABLE);
        assertThat(requestedUri).isNull();
    }

    @Test
    void brokenKeysAreNotUsedAndNeverLogged(CapturedOutput output) {
        for (String key : new String[] {"발급받은-GMS-키", "secret\u200Bkey", "secret\nkey", "secret key"}) {
            GeminiClient broken = new GeminiClient(key, baseUrl, "gemini-test");
            assertThat(broken.isConfigured()).as(key).isFalse();
            assertCode(() -> broken.findPlaces(VIDEO_ID), ErrorCode.VIDEO_ANALYSIS_UNAVAILABLE);
        }
        assertThat(requestedUri).isNull();
        assertThat(output).contains("GEMINI_API_KEY").doesNotContain("발급받은", "secret");

        response = answer("STOP", WATCHED, "{\"places\":[]}");
        new GeminiClient(" test-key\r\n", baseUrl, "gemini-test").findPlaces(VIDEO_ID);
        assertThat(requestedKey).isEqualTo("test-key");
    }

    @Test
    void oembedTellsPublicVideosFromMissingOnes() {
        YoutubeClient youtube = new YoutubeClient(baseUrl);
        response = "{\"title\":\"영월 여행\"}";
        assertThat(youtube.title(VIDEO_ID)).isEqualTo("영월 여행");
        assertThat(requestedUri).isEqualTo(
                "/oembed?format=json&url=https%3A%2F%2Fwww.youtube.com%2Fwatch%3Fv%3D" + VIDEO_ID);
        response = "Not Found";
        for (int code : new int[] {400, 401, 403, 404}) {
            status = code;
            assertCode(() -> youtube.title(VIDEO_ID), ErrorCode.VIDEO_NOT_AVAILABLE);
        }
        for (int code : new int[] {429, 500}) {
            status = code;
            assertCode(() -> youtube.title(VIDEO_ID), ErrorCode.VIDEO_ANALYSIS_UNAVAILABLE);
        }
    }

    private String answer(String finishReason, String usage, String text) {
        return "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"생각\",\"thought\":true},{\"text\":"
                + json.writeValueAsString(text) + "}]},\"finishReason\":\"" + finishReason + "\"}],\"usageMetadata\":"
                + usage + "}";
    }

    private static void assertCode(ThrowingCallable call, ErrorCode expected) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getErrorCode()).isEqualTo(expected));
    }
}
