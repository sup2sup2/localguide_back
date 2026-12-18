package com.masil.content.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import com.masil.content.dto.TourApiPage;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class TourApiClientParseTest {
    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void readsItemArrayAndTotalCount() {
        TourApiPage page = TourApiClient.parsePage(read("""
                {"response":{"header":{"resultCode":"0000","resultMsg":"OK"},
                 "body":{"items":{"item":[
                   {"contentid":"126917","contenttypeid":"12","title":"자운암(서울)","addr1":"서울특별시 관악구 관악로 1",
                    "addr2":"","mapx":"126.9538530000","mapy":"37.4490170000","firstimage":"https://img/1.jpg",
                    "tel":"","modifiedtime":"20261214174653","lDongRegnCd":"11","lDongSignguCd":"620"},
                   {"contentid":"129130","contenttypeid":"12","title":" 선미도 등대 ","lDongRegnCd":"28","lDongSignguCd":"720"}
                 ]},"numOfRows":2,"pageNo":1,"totalCount":12655}}}
                """));

        assertThat(page.getTotalCount()).isEqualTo(12655);
        assertThat(page.getItems()).hasSize(2);
        var first = page.getItems().get(0);
        assertThat(first.getContentId()).isEqualTo("126917");
        assertThat(first.getLDongRegnCd()).isEqualTo("11");
        assertThat(first.getLDongSignguCd()).isEqualTo("620");
        assertThat(first.getModifiedTime()).isEqualTo("20261214174653");
        // 없는 필드는 빈 문자열, 앞뒤 공백은 지웁니다.
        assertThat(page.getItems().get(1).getAddr1()).isEmpty();
        assertThat(page.getItems().get(1).getTitle()).isEqualTo("선미도 등대");
    }

    @Test
    void readsSingleItemObjectAndEmptyItems() {
        TourApiPage single = TourApiClient.parsePage(read("""
                {"response":{"header":{"resultCode":"0000"},"body":{"items":{"item":{"contentid":"1","title":"하나"}},
                 "totalCount":1}}}
                """));
        TourApiPage empty = TourApiClient.parsePage(read("""
                {"response":{"header":{"resultCode":"0000"},"body":{"items":"","totalCount":0}}}
                """));

        assertThat(single.getItems()).extracting("contentId").containsExactly("1");
        assertThat(empty.getItems()).isEmpty();
        assertThat(empty.getTotalCount()).isZero();
    }

    @Test
    void failsWhenResultCodeIsNotOk() {
        assertThatThrownBy(() -> TourApiClient.parsePage(read("""
                {"response":{"header":{"resultCode":"22","resultMsg":"LIMITED_NUMBER_OF_SERVICE_REQUESTS_EXCEEDS_ERROR"}}}
                """))).isInstanceOf(IllegalStateException.class).hasMessageContaining("22");
        assertThatThrownBy(() -> TourApiClient.parsePage(null)).isInstanceOf(IllegalStateException.class);
    }

    private JsonNode read(String text) {
        return json.readTree(text);
    }
}
