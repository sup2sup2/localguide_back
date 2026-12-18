package com.masil.content.client;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.masil.content.dto.TourApiItem;
import com.masil.content.dto.TourApiPage;

import lombok.extern.slf4j.Slf4j;
import tools.jackson.databind.JsonNode;

@Slf4j
@Component
public class TourApiClient {
    private static final int LIST_ATTEMPTS = 3;
    private final RestClient client;
    private final String key;

    public TourApiClient(@Value("${masil.tour-api.key}") String key) {
        this.key = key;
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(5));
        client = RestClient.builder().requestFactory(factory)
                .baseUrl("https://apis.data.go.kr/B551011/KorService2").build();
    }

    public boolean isConfigured() {
        return !key.isBlank();
    }

    /**
     * 지역기반 관광정보 목록(areaBasedList2)의 한 페이지를 받습니다. 일시 오류는 두 번 더 시도합니다.
     * 키가 없거나 끝내 실패하면 IllegalStateException을 던집니다. 예외 메시지에는 서비스 키가 든 URL을 넣지 않습니다.
     */
    public TourApiPage areaBasedList(int contentTypeId, int pageNo, int numOfRows) {
        if (!isConfigured()) {
            throw new IllegalStateException("TOUR_API_KEY가 설정되지 않았습니다.");
        }
        RuntimeException last = null;
        for (int attempt = 1; attempt <= LIST_ATTEMPTS; attempt++) {
            try {
                JsonNode result = client.get().uri(uri -> uri.path("/areaBasedList2")
                                .queryParam("serviceKey", "{key}").queryParam("contentTypeId", contentTypeId)
                                .queryParam("pageNo", pageNo).queryParam("numOfRows", numOfRows)
                                .queryParam("arrange", "C")
                                .queryParam("MobileOS", "ETC").queryParam("MobileApp", "Masil")
                                .queryParam("_type", "json").build(Map.of("key", key)))
                        .retrieve().body(JsonNode.class);
                return parsePage(result);
            } catch (RestClientException | IllegalStateException ex) {
                last = ex;
                log.warn("TourAPI list request failed: type {}, page {}, attempt {} ({})", contentTypeId, pageNo,
                        attempt, ex instanceof IllegalStateException ? ex.getMessage() : ex.getClass().getSimpleName());
            }
        }
        throw new IllegalStateException("TourAPI 목록 요청 실패: 유형 " + contentTypeId + ", 페이지 " + pageNo + " ("
                + (last instanceof IllegalStateException ? last.getMessage() : last.getClass().getSimpleName()) + ")");
    }

    /** areaBasedList2 JSON 응답을 읽습니다. 결과 코드가 0000이 아니면 IllegalStateException입니다. */
    static TourApiPage parsePage(JsonNode result) {
        if (result == null) {
            throw new IllegalStateException("빈 응답");
        }
        JsonNode header = result.path("response").path("header");
        String resultCode = header.path("resultCode").asString("");
        if (!"0000".equals(resultCode)) {
            throw new IllegalStateException("결과 코드 " + resultCode + " " + header.path("resultMsg").asString(""));
        }
        JsonNode body = result.path("response").path("body");
        // 결과가 없으면 items가 빈 문자열로 오고, 한 건이면 item이 배열이 아닌 객체로 올 수 있습니다.
        JsonNode item = body.path("items").path("item");
        List<TourApiItem> items = new ArrayList<>();
        if (item.isArray()) {
            item.forEach(node -> items.add(toItem(node)));
        } else if (item.isObject()) {
            items.add(toItem(item));
        }
        return new TourApiPage(body.path("totalCount").asInt(0), items);
    }

    private static TourApiItem toItem(JsonNode node) {
        return TourApiItem.builder()
                .contentId(text(node, "contentid"))
                .contentTypeId(text(node, "contenttypeid"))
                .title(text(node, "title"))
                .addr1(text(node, "addr1"))
                .addr2(text(node, "addr2"))
                .mapx(text(node, "mapx"))
                .mapy(text(node, "mapy"))
                .firstImage(text(node, "firstimage"))
                .tel(text(node, "tel"))
                .modifiedTime(text(node, "modifiedtime"))
                .lDongRegnCd(text(node, "lDongRegnCd"))
                .lDongSignguCd(text(node, "lDongSignguCd"))
                .build();
    }

    private static String text(JsonNode node, String field) {
        return node.path(field).asString("").strip();
    }

    /** contentId는 TourAPI contentId입니다. 숫자가 아니면(개발용 샘플 등) 호출하지 않습니다. */
    public Optional<String> overview(String contentId) {
        if (key.isBlank() || contentId == null || !contentId.matches("[1-9]\\d{0,19}")) {
            return Optional.empty();
        }
        try {
            JsonNode result = client.get().uri(uri -> uri.path("/detailCommon2")
                            .queryParam("serviceKey", "{key}").queryParam("contentId", contentId)
                            .queryParam("MobileOS", "ETC").queryParam("MobileApp", "Masil")
                            .queryParam("_type", "json").build(Map.of("key", key)))
                    .retrieve().body(JsonNode.class);
            if (result == null) {
                return Optional.empty();
            }
            JsonNode items = result.path("response").path("body").path("items").path("item");
            JsonNode item = items.isArray() ? items.path(0) : items;
            String overview = item.path("overview").asString("");
            return overview.isBlank() ? Optional.empty() : Optional.of(overview);
        } catch (RestClientException ex) {
            // The exception message can contain the request URL with the service key, so log only the type.
            log.warn("TourAPI overview request failed for {} ({})", contentId, ex.getClass().getSimpleName());
            return Optional.empty();
        }
    }
}
