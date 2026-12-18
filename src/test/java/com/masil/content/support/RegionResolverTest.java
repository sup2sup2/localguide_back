package com.masil.content.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.masil.content.dto.RegionRow;

class RegionResolverTest {
    private final RegionResolver resolver = new RegionResolver(List.of(
            sido("11", "서울특별시"), sigungu("11620", "11", "관악구"), sigungu("11140", "11", "중구"),
            sido("12", "전남광주통합특별시"), sigungu("12300", "12", "북구"),
            sido("36", "세종특별자치시"), sigungu("36110", "36", "세종시"),
            sido("41", "경기도"), sigungu("41111", "41", "수원시 장안구"), sigungu("41597", "41", "화성시 동탄구"),
            sido("48", "경상남도"), sigungu("48270", "48", "밀양시")));

    @Test
    void joinsTwoDigitSidoAndThreeDigitSigungu() {
        assertThat(resolver.resolve("11", "620", "")).isEqualTo("11620");
        assertThat(resolver.resolve("41", "111", null)).isEqualTo("41111");
    }

    @Test
    void acceptsFiveDigitCodeSentAsSido() {
        // 세종은 lDongRegnCd·lDongSignguCd가 둘 다 36110으로 옵니다.
        assertThat(resolver.resolve("36110", "36110", "")).isEqualTo("36110");
    }

    @Test
    void fallsBackToAddressThenSidoWhenSigunguIsNotInMaster() {
        // 화성시(41590)는 구가 생겨 지역 마스터에 없습니다.
        assertThat(resolver.resolve("41", "590", "경기도 화성시 동탄구 동탄대로 1")).isEqualTo("41597");
        assertThat(resolver.resolve("41", "590", "경기도 화성시 남양읍")).isEqualTo("41");
        assertThat(resolver.resolve("11", "", "")).isEqualTo("11");
    }

    @Test
    void usesAddressWhenCodesAreMissing() {
        assertThat(resolver.resolve("", "", "경남 밀양시 내이동 879-1")).isEqualTo("48270");
        assertThat(resolver.resolve("", "", "광주 북구 우치로 677")).isEqualTo("12300");
        assertThat(resolver.resolve("", "", "경기도 수원시 장안구 영화동")).isEqualTo("41111");
        assertThat(resolver.resolve("", "", "서울특별시 어딘가구")).isEqualTo("11");
    }

    @Test
    void returnsNullWhenSidoCannotBeIdentified() {
        assertThat(resolver.resolve("", "", "")).isNull();
        assertThat(resolver.resolve(null, null, null)).isNull();
        assertThat(resolver.resolve("99", "110", "")).isNull();
        assertThat(resolver.resolve("", "", "없는도 어딘가")).isNull();
    }

    private static RegionRow sido(String code, String name) {
        return row(code, code, name, null, 1);
    }

    private static RegionRow sigungu(String code, String sidoCode, String name) {
        return row(code, sidoCode, "", name, 2);
    }

    private static RegionRow row(String code, String sidoCode, String sidoName, String sigunguName, int level) {
        RegionRow row = new RegionRow();
        ReflectionTestUtils.setField(row, "regionCode", code);
        ReflectionTestUtils.setField(row, "sidoCode", sidoCode);
        ReflectionTestUtils.setField(row, "sidoName", sidoName);
        ReflectionTestUtils.setField(row, "sigunguName", sigunguName);
        ReflectionTestUtils.setField(row, "level", level);
        return row;
    }
}
