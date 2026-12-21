package com.masil.verification.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.masil.verification.dao.LocalVerificationDao;
import com.masil.verification.dto.ReverseGeocodeResult;
import com.masil.verification.dto.VerificationRegion;

class VerificationRegionResolverTest {
    private LocalVerificationDao dao;
    private VerificationRegionResolver resolver;

    @BeforeEach
    void setUp() {
        dao = mock(LocalVerificationDao.class);
        resolver = new VerificationRegionResolver(dao);
        when(dao.findSigungu(anyString())).thenReturn(Optional.empty());
    }

    @Test
    void legalDongCodePrefixWins() {
        when(dao.findSigungu("11140")).thenReturn(Optional.of(region("11140", "11", "중구")));

        assertThat(resolver.resolve(geo("서울특별시", "중구", "1114010100", "서울특별시 중구 명동1가")))
                .contains("11140");
        verify(dao, never()).findSigungusBySido(anyString());
    }

    @Test
    void oldGwangjuCodeFallsBackToMergedSidoByName() {
        // 통합 전 광주광역시 동구 코드(29110)는 regions에 없고, 이름으로 전남광주통합특별시 동구(12210)를 찾습니다.
        when(dao.findSigungusBySido("12")).thenReturn(List.of(region("12110", "12", "목포시"),
                region("12210", "12", "동구"), region("12240", "12", "서구")));

        assertThat(resolver.resolve(geo("광주광역시", "동구", "2911010100", "광주광역시 동구 충장로1가")))
                .contains("12210");
        verify(dao, never()).findSidoCodeByName(anyString());
    }

    @Test
    void oldJeonnamNameMapsToMergedSido() {
        when(dao.findSigungusBySido("12")).thenReturn(List.of(region("12110", "12", "목포시"),
                region("12130", "12", "여수시")));

        assertThat(resolver.resolve(geo("전라남도", "여수시", "4613010100", ""))).contains("12130");
    }

    @Test
    void cityWithDistrictsMatchesIgnoringSpaces() {
        when(dao.findSidoCodeByName("경기도")).thenReturn("41");
        when(dao.findSigungusBySido("41")).thenReturn(List.of(region("41111", "41", "수원시 장안구"),
                region("41113", "41", "수원시 권선구")));

        assertThat(resolver.resolve(geo("경기도", "수원시 장안구", "4111012900", ""))).contains("41111");
        assertThat(resolver.resolve(geo("경기도", "수원시", "", "경기도 수원시 권선구 세류동"))).contains("41113");
    }

    @Test
    void singleSigunguSidoWithoutGuGun() {
        when(dao.findSidoCodeByName("세종특별자치시")).thenReturn("36");
        when(dao.findSigungusBySido("36")).thenReturn(List.of(region("36110", "36", "세종시")));

        assertThat(resolver.resolve(geo("세종특별자치시", "", "", "세종특별자치시 한솔동"))).contains("36110");
    }

    @Test
    void unknownSidoOrSigunguIsEmpty() {
        assertThat(resolver.resolve(geo("어딘가도", "어딘가시", "", ""))).isEmpty();

        when(dao.findSidoCodeByName("부산광역시")).thenReturn("26");
        when(dao.findSigungusBySido("26")).thenReturn(List.of(region("26110", "26", "중구"),
                region("26140", "26", "서구")));
        assertThat(resolver.resolve(geo("부산광역시", "없는구", "", ""))).isEmpty();
    }

    /**
     * 실제 TMAP 응답(addressType A10)의 addressInfo 값입니다. address는 클라이언트가 fullAddress에서 쓰는 첫 주소입니다.
     * 서울시청, 수원 장안구청, 광주(전남광주통합특별시 광주청사), 세종시청 순서입니다.
     */
    static final ReverseGeocodeResult SEOUL_CITY_HALL = geo("서울특별시", "중구", "1114010300", "서울특별시 중구 명동");
    static final ReverseGeocodeResult SUWON_JANGAN_OFFICE =
            geo("경기도", "수원시 장안구", "4111113600", "경기도 수원시 장안구 조원2동");
    static final ReverseGeocodeResult GWANGJU_OFFICE = geo("전남광주통합특별시", "서구", "1224012000", "전남광주통합특별시 서구 치평동");
    static final ReverseGeocodeResult SEJONG_CITY_HALL = geo("세종특별자치시", "", "3611010300", "세종특별자치시 보람동");

    @Test
    void realTmapSamplesResolveByLegalDongCode() {
        stubV4Regions(true);

        assertThat(resolver.resolve(SEOUL_CITY_HALL)).contains("11140");
        assertThat(resolver.resolve(SUWON_JANGAN_OFFICE)).contains("41111");
        assertThat(resolver.resolve(GWANGJU_OFFICE)).contains("12240");
        assertThat(resolver.resolve(SEJONG_CITY_HALL)).contains("36110");
        verify(dao, never()).findSigungusBySido(anyString());
    }

    @Test
    void realTmapSamplesResolveByNameWhenCodeIsNotInRegions() {
        // 법정동 코드가 regions에 없을 때(예: 코드 체계 변경)도 이름으로 같은 시/군/구를 찾습니다.
        stubV4Regions(false);

        assertThat(resolver.resolve(SEOUL_CITY_HALL)).contains("11140");
        assertThat(resolver.resolve(SUWON_JANGAN_OFFICE)).contains("41111");
        assertThat(resolver.resolve(GWANGJU_OFFICE)).contains("12240");
        // 세종은 gu_gun이 비어 있고 시/군/구가 하나뿐이라 그것입니다.
        assertThat(resolver.resolve(SEJONG_CITY_HALL)).contains("36110");
    }

    /** V4 regions의 해당 행과 같게 맞춥니다. byCode가 false면 법정동 코드로는 찾지 못하게 둡니다. */
    private void stubV4Regions(boolean byCode) {
        List<VerificationRegion> seoul = List.of(region("11110", "11", "종로구"), region("11140", "11", "중구"),
                region("11170", "11", "용산구"));
        List<VerificationRegion> merged = List.of(region("12110", "12", "목포시"), region("12210", "12", "동구"),
                region("12240", "12", "서구"), region("12270", "12", "남구"));
        List<VerificationRegion> sejong = List.of(region("36110", "36", "세종시"));
        List<VerificationRegion> gyeonggi = List.of(region("41111", "41", "수원시 장안구"),
                region("41113", "41", "수원시 권선구"), region("41115", "41", "수원시 팔달구"),
                region("41117", "41", "수원시 영통구"));
        if (byCode) {
            for (List<VerificationRegion> regions : List.of(seoul, merged, sejong, gyeonggi)) {
                regions.forEach(region -> when(dao.findSigungu(region.getRegionCode())).thenReturn(Optional.of(region)));
            }
        }
        when(dao.findSidoCodeByName("서울특별시")).thenReturn("11");
        when(dao.findSidoCodeByName("전남광주통합특별시")).thenReturn("12");
        when(dao.findSidoCodeByName("세종특별자치시")).thenReturn("36");
        when(dao.findSidoCodeByName("경기도")).thenReturn("41");
        when(dao.findSigungusBySido("11")).thenReturn(seoul);
        when(dao.findSigungusBySido("12")).thenReturn(merged);
        when(dao.findSigungusBySido("36")).thenReturn(sejong);
        when(dao.findSigungusBySido("41")).thenReturn(gyeonggi);
    }

    static ReverseGeocodeResult geo(String sido, String sigungu, String legalDongCode, String address) {
        return new ReverseGeocodeResult(sido, sigungu, legalDongCode, address);
    }

    static VerificationRegion region(String code, String sidoCode, String sigunguName) {
        VerificationRegion region = new VerificationRegion();
        ReflectionTestUtils.setField(region, "regionCode", code);
        ReflectionTestUtils.setField(region, "sidoCode", sidoCode);
        ReflectionTestUtils.setField(region, "sigunguName", sigunguName);
        return region;
    }
}
