package com.masil.content.client;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.web.util.HtmlUtils;

import com.masil.content.dto.TourSpotUsage;
import com.masil.content.dto.TourSpotUsage.Item;

import tools.jackson.databind.JsonNode;

/** 소개정보(detailIntro2) 응답에서 방문자에게 필요한 값만 골라 이름을 붙입니다. */
final class TourUsageReader {
    /** 필드 이름은 콘텐츠 유형마다 달라 겹치지 않으므로, 한 목록에 화면 순서대로 둡니다. */
    private static final List<Map.Entry<String, String>> FIELDS = List.of(
            // 관광지(12)
            Map.entry("usetime", "이용시간"), Map.entry("restdate", "쉬는 날"), Map.entry("useseason", "이용 시기"),
            Map.entry("parking", "주차"), Map.entry("expguide", "체험"), Map.entry("infocenter", "문의"),
            // 문화시설(14)
            Map.entry("usetimeculture", "이용시간"), Map.entry("restdateculture", "쉬는 날"),
            Map.entry("usefee", "요금"), Map.entry("discountinfo", "할인"), Map.entry("spendtime", "관람 시간"),
            Map.entry("parkingculture", "주차"), Map.entry("parkingfee", "주차 요금"),
            Map.entry("infocenterculture", "문의"),
            // 축제공연행사(15)
            Map.entry("eventplace", "장소"), Map.entry("playtime", "시간"), Map.entry("usetimefestival", "요금"),
            Map.entry("discountinfofestival", "할인"), Map.entry("agelimit", "관람 나이"),
            Map.entry("bookingplace", "예매"), Map.entry("program", "프로그램"), Map.entry("sponsor1tel", "문의"),
            // 여행코스(25)
            Map.entry("distance", "거리"), Map.entry("taketime", "걸리는 시간"), Map.entry("schedule", "일정"),
            Map.entry("theme", "테마"), Map.entry("infocentertourcourse", "문의"),
            // 레포츠(28)
            Map.entry("usetimeleports", "이용시간"), Map.entry("restdateleports", "쉬는 날"),
            Map.entry("openperiod", "여는 기간"), Map.entry("usefeeleports", "요금"),
            Map.entry("reservation", "예약"), Map.entry("parkingleports", "주차"),
            Map.entry("parkingfeeleports", "주차 요금"), Map.entry("infocenterleports", "문의"),
            // 숙박(32)
            Map.entry("checkintime", "입실"), Map.entry("checkouttime", "퇴실"), Map.entry("roomtype", "객실"),
            Map.entry("subfacility", "부대시설"), Map.entry("chkcooking", "취사"),
            Map.entry("reservationlodging", "예약"), Map.entry("refundregulation", "환불"),
            Map.entry("parkinglodging", "주차"), Map.entry("infocenterlodging", "문의"),
            // 쇼핑(38)
            Map.entry("opentime", "영업시간"), Map.entry("restdateshopping", "쉬는 날"),
            Map.entry("fairday", "여는 날"), Map.entry("saleitem", "파는 것"),
            Map.entry("parkingshopping", "주차"), Map.entry("infocentershopping", "문의"),
            // 음식점(39)
            Map.entry("firstmenu", "대표 메뉴"), Map.entry("treatmenu", "메뉴"), Map.entry("opentimefood", "영업시간"),
            Map.entry("restdatefood", "쉬는 날"), Map.entry("packing", "포장"), Map.entry("reservationfood", "예약"),
            Map.entry("parkingfood", "주차"), Map.entry("infocenterfood", "문의"));
    /** 관광공사가 값이 없을 때 넣는 말입니다. */
    private static final Set<String> BLANKS = Set.of("", "0", "-", "선택안함");
    private static final int MAX_LENGTH = 2000;

    private TourUsageReader() {
    }

    static TourSpotUsage read(JsonNode item) {
        List<Item> items = new ArrayList<>();
        for (Map.Entry<String, String> field : FIELDS) {
            String value = clean(item.path(field.getKey()).asString(""));
            if (!BLANKS.contains(value)) {
                items.add(new Item(field.getValue(), value));
            }
        }
        return new TourSpotUsage(date(item.path("eventstartdate")), date(item.path("eventenddate")), items);
    }

    /** 줄바꿈(br)은 남기고 나머지 HTML은 지웁니다. */
    private static String clean(String value) {
        String text = HtmlUtils.htmlUnescape(value.replaceAll("(?i)<br\\s*/?>", "\n").replaceAll("<[^>]*>", ""));
        text = text.replaceAll("[^\\S\\n]+", " ").replace("※", "\n※").replaceAll(" ?\\n[ \\n]*", "\n").strip();
        return text.length() <= MAX_LENGTH ? text : text.substring(0, MAX_LENGTH) + "…";
    }

    private static String date(JsonNode node) {
        try {
            return LocalDate.parse(node.asString("").strip(), DateTimeFormatter.BASIC_ISO_DATE).toString();
        } catch (DateTimeParseException ex) {
            return null;
        }
    }
}
