package com.masil.content.client;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import com.masil.content.dto.SpotGuide;
import com.masil.content.dto.SpotGuide.Highlight;
import com.masil.content.dto.TourSpotUsage;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Claude 라이브러리가 보내는 요청과 답을 읽는 방식을 가짜 서버로 확인합니다. */
@ExtendWith(OutputCaptureExtension.class)
class SpotGuideWriterTest {
    private static final String KEY = "sk-ant-test-key";
    private static final TourSpotUsage USAGE = new TourSpotUsage(null, null,
            List.of(new TourSpotUsage.Item("체험", "유리 다리 걷기")));
    private final JsonMapper json = JsonMapper.builder().build();
    private final List<JsonNode> requests = new CopyOnWriteArrayList<>();
    private final List<String> keys = new CopyOnWriteArrayList<>();
    private volatile int status = 200;
    private volatile String body;
    private HttpServer server;
    private SpotGuideWriter writer;

    @BeforeEach
    void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/messages", exchange -> {
            keys.add(exchange.getRequestHeaders().getFirst("Authorization"));
            requests.add(json.readTree(exchange.getRequestBody().readAllBytes()));
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        writer = writer(KEY);
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    @Test
    void sendsThePlaceApartFromTheInstructions() {
        answer("end_turn", """
                {"headline":"섬을 내려다봐요","highlights":[{"title":"가","description":"나"}],"recommendedFor":["다"]}""");
        assertThat(writer.write("일출공원", "100% 유리로 만든 다리가 있다.", USAGE)).isPresent();

        JsonNode request = requests.getFirst();
        assertThat(keys).containsExactly("Bearer " + KEY);
        assertThat(request.path("model").asString()).isEqualTo("claude-sonnet-5-5");
        assertThat(request.path("system").asString()).contains("자료에 있는 사실만").doesNotContain("일출공원");
        assertThat(request.path("messages").path(0).path("content").asString())
                .isEqualTo("장소 이름: 일출공원\n소개글:\n100% 유리로 만든 다리가 있다.\n이용 정보:\n- 체험: 유리 다리 걷기");
        JsonNode schema = request.path("output_config").path("format").path("schema");
        assertThat(schema.path("properties").propertyNames())
                .containsExactlyInAnyOrder("headline", "highlights", "recommendedFor");
        assertThat(schema.path("required")).hasSize(3);
    }

    @Test
    void anUnusuallyLongOverviewIsCut() {
        answer("refusal", "{}");
        writer.write("일출공원", "가".repeat(100) + "😀".repeat(50_000), USAGE);
        String sent = requests.getFirst().path("messages").path(0).path("content").asString();
        assertThat(sent.length()).isBetween(19_999, 20_000);
        assertThat(sent).startsWith("장소 이름: 일출공원\n소개글:\n가").endsWith("😀");
    }

    @Test
    void dropsEmptyOrOverlongItems() {
        answer("end_turn", """
                {"headline":" 섬을\\n내려다봐요. ","highlights":[{"title":"스카이워크","description":"유리 바닥을 걸어요"},
                  {"title":"","description":"제목이 없어요"},{"title":"너무 긴 설명","description":"%s"}],
                 "recommendedFor":["사진을 찍고 싶은 분",""," 1 ","2","3","4"]}""".formatted("가".repeat(201)));
        SpotGuide guide = writer.write("일출공원", "소개", null).orElseThrow();
        assertThat(guide.getHeadline()).isEqualTo("섬을 내려다봐요");
        assertThat(guide.getHighlights()).extracting(Highlight::getTitle).containsExactly("스카이워크");
        assertThat(guide.getRecommendedFor()).containsExactly("사진을 찍고 싶은 분", "1", "2", "3");
    }

    @Test
    void answersWithoutTheMainPartsAreNotUsed() {
        String highlights = "[{\"title\":\"가\",\"description\":\"나\"}]";
        for (String text : List.of(
                "{\"headline\":\"\",\"highlights\":%s,\"recommendedFor\":[\"다\"]}".formatted(highlights),
                "{\"headline\":\"가\",\"highlights\":[],\"recommendedFor\":[\"다\"]}",
                "{\"headline\":\"가\",\"highlights\":%s,\"recommendedFor\":[]}".formatted(highlights),
                "{\"highlights\":%s,\"recommendedFor\":[\"다\"]}".formatted(highlights),
                "{\"headline\":\"가\",\"recommendedFor\":[\"다\"]}",
                "{\"headline\":\"가\",\"highlights\":%s}".formatted(highlights),
                "{\"headline\":\"가\",\"highlights\":[{\"title\":\"가\"},{\"description\":\"나\"},{}],\"recommendedFor\":[\"다\"]}",
                "{}",
                "{\"headline\":\"가\"")) {
            answer("end_turn", text);
            assertThat(writer.write("일출공원", "소개", null)).as(text).isEmpty();
        }
        String complete = "{\"headline\":\"가\",\"highlights\":%s,\"recommendedFor\":[\"다\"]}".formatted(highlights);
        for (String stop : List.of("max_tokens", "refusal")) {
            answer(stop, complete);
            assertThat(writer.write("일출공원", "소개", null)).as(stop).isEmpty();
        }
    }

    @Test
    void failuresAreEmptyAndDoNotLeakTheKeyOrTheAnswer(CapturedOutput output) {
        status = 401;
        body = "{\"type\":\"error\",\"error\":{\"type\":\"authentication_error\",\"message\":\"비밀 응답\"}}";
        assertThat(writer.write("일출공원", "소개", null)).isEmpty();
        assertThat(requests).hasSize(1);
        status = 529;
        assertThat(writer.write("일출공원", "소개", null)).isEmpty();
        assertThat(requests).as("일시 오류는 한 번만 다시 시도합니다").hasSize(3);
        assertThat(output).contains("HTTP 401", "HTTP 529").doesNotContain(KEY, "비밀 응답");
    }

    @Test
    void keysThatCannotBeSentAreTreatedAsMissing(CapturedOutput output) {
        assertThat(writer.isConfigured()).isTrue();
        assertThat(writer(" ").isConfigured()).isFalse();
        assertThat(writer("sk-ant-한글").isConfigured()).isFalse();
        assertThat(output).contains("CLAUDE_API_KEY").doesNotContain("sk-ant-한글");
    }

    private SpotGuideWriter writer(String key) {
        return new SpotGuideWriter(key, "http://127.0.0.1:" + server.getAddress().getPort(), "claude-sonnet-5-5");
    }

    private void answer(String stopReason, String text) {
        status = 200;
        body = json.writeValueAsString(Map.of("id", "msg_1", "type", "message", "role", "assistant", "model", "m",
                "content", List.of(Map.of("type", "thinking", "thinking", "", "signature", "s"),
                        Map.of("type", "text", "text", text)),
                "stop_reason", stopReason, "usage", Map.of("input_tokens", 10, "output_tokens", 5)));
    }
}
