package com.masil.content.client;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.masil.content.dto.TourApiDetail;
import com.masil.content.dto.TourApiItem;
import com.masil.content.dto.TourApiPage;
import com.masil.content.dto.TourSpotUsage;

import lombok.extern.slf4j.Slf4j;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.MissingNode;

@Slf4j
@Component
public class TourApiClient {
    private static final int LIST_ATTEMPTS = 3;
    private static final int MAX_URL_LENGTH = 500;
    private static final int MAX_PHOTOS = 20;
    private static final Pattern URL = Pattern.compile("(?i)(?:https?://|\\bwww\\.)[^\\s\"'<>]+");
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
        return list("/areaBasedList2", "contentTypeId=" + contentTypeId, pageNo, numOfRows);
    }

    /**
     * 관광정보 동기화 목록(areaBasedSyncList2)에서 그날(yyyyMMdd) 수정된 항목의 한 페이지를 받습니다.
     * visible이 true면 표출 중인 항목(showflag=1), false면 비표출로 바뀐 항목(showflag=0)입니다. 오류 처리는 {@link #areaBasedList}와 같습니다.
     */
    public TourApiPage syncList(String modifiedDate, boolean visible, int pageNo, int numOfRows) {
        return list("/areaBasedSyncList2", "modifiedtime=" + modifiedDate + "&showflag=" + (visible ? 1 : 0), pageNo,
                numOfRows);
    }

    /** filter는 "이름=값" 형식의 검색 조건입니다. 로그와 예외 메시지에 그대로 남으므로 비밀값을 넣지 않습니다. */
    private TourApiPage list(String path, String filter, int pageNo, int numOfRows) {
        if (!isConfigured()) {
            throw new IllegalStateException("TOUR_API_KEY가 설정되지 않았습니다.");
        }
        RuntimeException last = null;
        for (int attempt = 1; attempt <= LIST_ATTEMPTS; attempt++) {
            try {
                JsonNode result = client.get().uri(uri -> uri.path(path)
                                .query(filter).queryParam("serviceKey", "{key}")
                                .queryParam("pageNo", pageNo).queryParam("numOfRows", numOfRows)
                                .queryParam("arrange", "C")
                                .queryParam("MobileOS", "ETC").queryParam("MobileApp", "Masil")
                                .queryParam("_type", "json").build(Map.of("key", key)))
                        .retrieve().body(JsonNode.class);
                return parsePage(result);
            } catch (RestClientException | IllegalStateException ex) {
                last = ex;
                log.warn("TourAPI list request failed: {}, page {}, attempt {} ({})", filter, pageNo, attempt,
                        ex instanceof IllegalStateException ? ex.getMessage() : ex.getClass().getSimpleName());
            }
        }
        throw new IllegalStateException("TourAPI 목록 요청 실패: " + filter + ", 페이지 " + pageNo + " ("
                + (last instanceof IllegalStateException ? last.getMessage() : last.getClass().getSimpleName()) + ")");
    }

    /** 목록 JSON 응답을 읽습니다. 결과 코드가 0000이 아니면 IllegalStateException입니다. */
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
                .showFlag(text(node, "showflag"))
                .build();
    }

    private static String text(JsonNode node, String field) {
        return node.path(field).asString("").strip();
    }

    /**
     * 받지 못했으면 빈 값입니다. 결과가 0건이면 설명과 홈페이지가 없는 값을 돌려주어, 저장한 뒤 다시 묻지 않게 합니다.
     * 관광공사가 원본을 고치면 동기화가 저장한 값을 비워 다시 받습니다.
     */
    public Optional<TourApiDetail> detail(String contentId) {
        return items("/detailCommon2", contentId, Map.of()).map(items -> {
            JsonNode item = items.isEmpty() ? MissingNode.getInstance() : items.getFirst();
            String overview = item.path("overview").asString("");
            return new TourApiDetail(overview.isBlank() ? null : overview, firstUrl(item.path("homepage").asString("")));
        });
    }

    /** 이용시간, 쉬는 날처럼 콘텐츠 유형마다 다른 이용 정보입니다. 받지 못했으면 빈 값입니다. */
    public Optional<TourSpotUsage> usage(String contentId, int contentTypeId) {
        return items("/detailIntro2", contentId, Map.of("contentTypeId", contentTypeId))
                .map(items -> TourUsageReader.read(items.isEmpty() ? MissingNode.getInstance() : items.getFirst()));
    }

    /** 대표 사진 말고 더 있는 사진의 주소입니다. 받지 못했으면 빈 값, 사진이 없으면 빈 목록입니다. */
    public Optional<List<String>> photos(String contentId) {
        return items("/detailImage2", contentId, Map.of("imageYN", "Y", "numOfRows", MAX_PHOTOS))
                .map(items -> items.stream().map(item -> text(item, "originimgurl"))
                        .filter(url -> url.matches("(?i)https?://\\S+") && url.length() <= MAX_URL_LENGTH).toList());
    }

    /** contentId는 TourAPI contentId입니다. 숫자가 아니면(개발용 샘플 등) 호출하지 않습니다. */
    private Optional<List<JsonNode>> items(String path, String contentId, Map<String, Object> params) {
        if (key.isBlank() || contentId == null || !contentId.matches("[1-9]\\d{0,19}")) {
            return Optional.empty();
        }
        try {
            JsonNode result = client.get().uri(uri -> {
                uri.path(path).queryParam("serviceKey", "{key}").queryParam("contentId", contentId)
                        .queryParam("MobileOS", "ETC").queryParam("MobileApp", "Masil").queryParam("_type", "json");
                params.forEach(uri::queryParam);
                return uri.build(Map.of("key", key));
            }).retrieve().body(JsonNode.class);
            JsonNode response = result == null ? MissingNode.getInstance() : result.path("response");
            String resultCode = response.path("header").path("resultCode").asString("");
            if (!"0000".equals(resultCode)) {
                log.warn("TourAPI {} request failed for {}: result code {}", path, contentId, resultCode);
                return Optional.empty();
            }
            JsonNode item = response.path("body").path("items").path("item");
            if (item.isEmpty() && response.path("body").path("totalCount").asInt(-1) != 0) {
                // 건수가 0이 아닌데 내용이 없으면 잘못된 답입니다. "없음"으로 저장하면 원본이 바뀔 때까지 남으므로 버립니다.
                log.warn("TourAPI {} request failed for {}: no items without a zero count", path, contentId);
                return Optional.empty();
            }
            return Optional.of(item.isArray() ? List.copyOf(item.values()) : item.isObject() ? List.of(item) : List.of());
        } catch (RestClientException ex) {
            // The exception message can contain the request URL with the service key, so log only the type.
            log.warn("TourAPI {} request failed for {} ({})", path, contentId, ex.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    /** 홈페이지는 {@code <a href="...">} 모양의 HTML로 옵니다. 첫 주소만 꺼내고, 없거나 너무 길면 빈 문자열입니다. */
    static String firstUrl(String html) {
        Matcher matcher = URL.matcher(html.replace("&amp;", "&"));
        if (!matcher.find()) {
            return "";
        }
        String url = matcher.group().toLowerCase().startsWith("www.") ? "http://" + matcher.group() : matcher.group();
        return url.length() <= MAX_URL_LENGTH ? url : "";
    }
}
