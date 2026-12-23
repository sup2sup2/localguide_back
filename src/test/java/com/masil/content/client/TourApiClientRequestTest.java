package com.masil.content.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestClient;

import com.sun.net.httpserver.HttpServer;

/** 실제 요청 주소를 가짜 서버로 확인합니다. TourAPI의 날짜·표출 조건 해석까지 확인하는 테스트는 아닙니다. */
class TourApiClientRequestTest {
    private static final String KEY = "a+b/c==";
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private volatile int status = 200;
    private volatile String resultCode = "0000";
    /** null이면 한 건짜리 답입니다. */
    private volatile String emptyBody;
    private HttpServer server;
    private TourApiClient client;

    @BeforeEach
    void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requests.add(exchange.getRequestURI().getRawPath() + "?" + exchange.getRequestURI().getRawQuery());
            byte[] body = """
                    {"response":{"header":{"resultCode":"%s"},"body":{"totalCount":1,"items":{"item":[
                     {"contentid":"1","title":"하나","showflag":"0","parking":"가능",
                      "originimgurl":"https://a.kr/1_image2_1.jpg","overview":"설명<br>둘째 줄",
                      "homepage":"<a href=\\"https://example.com/?a=1&amp;b=2\\" target=\\"_blank\\">홈페이지</a>"}]}}}}
                    """.formatted(resultCode).getBytes(StandardCharsets.UTF_8);
            if (emptyBody != null) {
                body = "{\"response\":{\"header\":{\"resultCode\":\"%s\"},\"body\":%s}}".formatted(resultCode, emptyBody)
                        .getBytes(StandardCharsets.UTF_8);
            }
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        client = new TourApiClient(KEY);
        ReflectionTestUtils.setField(client, "client",
                RestClient.create("http://127.0.0.1:" + server.getAddress().getPort()));
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    @Test
    void sendsFiltersAndEncodedKey() {
        assertThat(client.syncList("20261221", false, 2, 1000).getItems()).extracting("showFlag").containsExactly("0");
        client.syncList("20261221", true, 1, 1000);
        client.areaBasedList(12, 1, 1000);

        assertThat(requests.get(0)).startsWith("/areaBasedSyncList2?").contains("modifiedtime=20261221", "showflag=0",
                "pageNo=2", "numOfRows=1000", "serviceKey=a%2Bb%2Fc%3D%3D");
        assertThat(requests.get(1)).contains("showflag=1");
        assertThat(requests.get(2)).startsWith("/areaBasedList2?").contains("contentTypeId=12",
                "serviceKey=a%2Bb%2Fc%3D%3D").doesNotContain("modifiedtime");
    }

    @Test
    void readsTheOverviewAndHomepageOfOnePlace() {
        assertThat(client.detail("126508")).get().satisfies(detail -> {
            assertThat(detail.getOverview()).isEqualTo("설명<br>둘째 줄");
            assertThat(detail.getHomepage()).isEqualTo("https://example.com/?a=1&b=2");
        });
        assertThat(requests.getFirst()).startsWith("/detailCommon2?").contains("contentId=126508");
        assertThat(client.detail("sample-1")).isEmpty();
        assertThat(requests).hasSize(1);
        status = 500;
        assertThat(client.detail("126508")).isEmpty();
    }

    @Test
    void readsUsageAndPhotosAndTellsFailureFromNothing() {
        assertThat(client.usage("126508", 12)).get().extracting(usage -> usage.getItems().getFirst().getValue())
                .isEqualTo("가능");
        assertThat(client.photos("126508")).contains(List.of("https://a.kr/1_image2_1.jpg"));
        assertThat(requests.get(0)).startsWith("/detailIntro2?").contains("contentId=126508", "contentTypeId=12");
        assertThat(requests.get(1)).startsWith("/detailImage2?").contains("contentId=126508", "imageYN=Y");
        // 하루 호출 한도를 넘어도 HTTP 200으로 옵니다. 없는 것으로 저장하면 안 됩니다.
        resultCode = "22";
        assertThat(client.usage("126508", 12)).isEmpty();
        assertThat(client.photos("126508")).isEmpty();
        assertThat(client.detail("126508")).isEmpty();
    }

    /** 0건이라고 분명히 답한 곳만 없는 것으로 저장합니다. 건수와 내용이 맞지 않는 답은 받지 못한 것으로 보고 다음에 다시 묻습니다. */
    @Test
    void noItemsMeansNoDetailOnlyWhenTheCountIsZero() {
        emptyBody = "{\"items\":\"\",\"numOfRows\":0,\"pageNo\":1,\"totalCount\":0}";
        assertThat(client.detail("126508")).get().satisfies(detail -> {
            assertThat(detail.getOverview()).isNull();
            assertThat(detail.getHomepage()).isEmpty();
        });
        for (String broken : List.of("{\"items\":\"\",\"totalCount\":1}", "{\"items\":\"\"}", "{}", "\"\"")) {
            emptyBody = broken;
            assertThat(client.detail("126508")).as(broken).isEmpty();
        }
        emptyBody = "{\"items\":\"\",\"totalCount\":0}";
        resultCode = "22";
        assertThat(client.detail("126508")).isEmpty();
    }

    @Test
    void takesOnlyTheFirstWebAddressOfTheHomepage() {
        assertThat(TourApiClient.firstUrl("공식 www.masil.kr / https://b.kr")).isEqualTo("http://www.masil.kr");
        assertThat(TourApiClient.firstUrl("<a href='HTTPS://a.kr/x'>a</a><a href='https://b.kr'>b</a>"))
                .isEqualTo("HTTPS://a.kr/x");
        assertThat(TourApiClient.firstUrl("https://a.kr/" + "x".repeat(500))).isEmpty();
        assertThat(TourApiClient.firstUrl("javascript:alert(1)")).isEmpty();
        assertThat(TourApiClient.firstUrl("")).isEmpty();
    }

    @Test
    void retriesThenFailsWithoutLeakingTheKey() {
        status = 500;

        assertThatThrownBy(() -> client.syncList("20261221", true, 1, 1000)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("modifiedtime=20261221").hasMessageNotContaining(KEY)
                .hasMessageNotContaining("serviceKey");
        assertThat(requests).hasSize(3);
    }
}
