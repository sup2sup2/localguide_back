package com.masil.content.client;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.masil.content.dto.TourSpotUsage;

import tools.jackson.databind.json.JsonMapper;

class TourUsageReaderTest {
    @Test
    void namesUsefulValuesInScreenOrderAndSkipsBlanks() {
        TourSpotUsage usage = read("""
                {"contentid":"1","heritage1":"0","parking":" 가능 ","restdate":"연중무휴※ 기상에 따라 변동","usetime":"- 09:00~18:00<br />- 입장 마감 17:00\\n",
                 "expguide":"","infocenter":"관리소 <a href='tel:1'>033-1</a> &amp; 안내"}""");
        assertThat(usage.getItems()).extracting(item -> item.getLabel() + "=" + item.getValue()).containsExactly(
                "이용시간=- 09:00~18:00\n- 입장 마감 17:00", "쉬는 날=연중무휴\n※ 기상에 따라 변동", "주차=가능", "문의=관리소 033-1 & 안내");
        assertThat(usage.getStartDate()).isNull();
    }

    @Test
    void readsFestivalDates() {
        TourSpotUsage usage = read("""
                {"eventstartdate":"20260828","eventenddate":"2026년","eventplace":"공원","agelimit":"선택안함","program":"%s"}"""
                .formatted("가".repeat(3000)));
        assertThat(usage.getStartDate()).isEqualTo("2026-08-28");
        assertThat(usage.getEndDate()).isNull();
        assertThat(usage.getItems()).extracting("label").containsExactly("장소", "프로그램");
        assertThat(usage.getItems().getLast().getValue()).hasSize(2001).endsWith("…");
    }

    private static TourSpotUsage read(String item) {
        return TourUsageReader.read(JsonMapper.builder().build().readTree(item));
    }
}
