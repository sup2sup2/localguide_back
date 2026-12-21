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
    private HttpServer server;
    private TourApiClient client;

    @BeforeEach
    void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requests.add(exchange.getRequestURI().getRawPath() + "?" + exchange.getRequestURI().getRawQuery());
            byte[] body = """
                    {"response":{"header":{"resultCode":"0000"},"body":{"totalCount":1,"items":{"item":[
                     {"contentid":"1","title":"하나","showflag":"0"}]}}}}
                    """.getBytes(StandardCharsets.UTF_8);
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
    void retriesThenFailsWithoutLeakingTheKey() {
        status = 500;

        assertThatThrownBy(() -> client.syncList("20261221", true, 1, 1000)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("modifiedtime=20261221").hasMessageNotContaining(KEY)
                .hasMessageNotContaining("serviceKey");
        assertThat(requests).hasSize(3);
    }
}
