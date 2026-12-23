package com.masil.verification.service;

import static com.masil.verification.service.VerificationRegionResolverTest.geo;
import static com.masil.verification.service.VerificationRegionResolverTest.region;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;

import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.verification.client.TmapReverseGeocodingClient;
import com.masil.verification.dao.LocalVerificationDao;
import com.masil.verification.domain.LocalVerification;
import com.masil.verification.dto.LocalVerificationRequest;
import com.masil.verification.dto.LocalVerificationResponse;
import com.masil.verification.dto.LocalVerificationRow;

import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import tools.jackson.databind.json.JsonMapper;

class LocalVerificationServiceTest {
    private static final long USER = 7L;
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 21, 10, 30, 15);
    private static final ValidatorFactory VALIDATION = Validation.buildDefaultValidatorFactory();
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private LocalVerificationDao dao;
    private TmapReverseGeocodingClient tmap;
    private LocalVerificationWriter writer;
    private LocalVerificationService service;

    @BeforeEach
    void setUp() {
        dao = mock(LocalVerificationDao.class);
        tmap = mock(TmapReverseGeocodingClient.class);
        Clock clock = Clock.fixed(NOW.plusNanos(123_000_000).atZone(SEOUL).toInstant(), SEOUL);
        writer = spy(new LocalVerificationWriter(dao));
        service = new LocalVerificationService(dao, tmap, new VerificationRegionResolver(dao), writer,
                VALIDATION.getValidator(), clock);
        when(dao.findSigungu(anyString())).thenReturn(Optional.empty());
        when(dao.findSigungu("11140")).thenReturn(Optional.of(region("11140", "11", "중구")));
        when(dao.findSigungu("12210")).thenReturn(Optional.of(region("12210", "12", "동구")));
    }

    @AfterAll
    static void closeValidation() {
        VALIDATION.close();
    }

    @Test
    void matchByLegalDongCodeSavesNinetyDays() {
        when(tmap.reverseGeocode(any(), any())).thenReturn(geo("서울특별시", "중구", "1114010100", ""));
        when(dao.findStatusByUserId(USER)).thenReturn(Optional.of(row("11140", NOW, NOW.plusDays(90))));

        LocalVerificationResponse response = service.verify(USER, request("37.5636", "126.9826", "11140"));

        LocalVerification saved = captureUpsert();
        assertThat(saved.getUserId()).isEqualTo(USER);
        assertThat(saved.getRegionCode()).isEqualTo("11140");
        assertThat(saved.getVerifiedAt()).isEqualTo(NOW);
        assertThat(saved.getExpiresAt()).isEqualTo(NOW.plusDays(90));
        assertThat(response.isVerified()).isTrue();
        assertThat(response.getExpired()).isFalse();
        assertThat(response.getRegionCode()).isEqualTo("11140");
        verify(tmap).reverseGeocode(new BigDecimal("37.5636"), new BigDecimal("126.9826"));
    }

    /** 인증에 성공한 지역은 회원의 현재 대략 위치이므로 로그에 남기지 않습니다. */
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void successIsLoggedWithoutTheRegion(CapturedOutput output) {
        when(tmap.reverseGeocode(any(), any())).thenReturn(geo("서울특별시", "중구", "1114010100", ""));
        when(dao.findStatusByUserId(USER)).thenReturn(Optional.of(row("11140", NOW, NOW.plusDays(90))));

        service.verify(USER, request("37.5636", "126.9826", "11140"));

        assertThat(output).contains("Local verification saved: userId=" + USER).doesNotContain("11140", "regionCode");
    }

    @Test
    void onlyTheWriteRunsInTransactionAfterTmap() throws NoSuchMethodException {
        when(tmap.reverseGeocode(any(), any())).thenReturn(geo("서울특별시", "중구", "1114010100", ""));
        when(dao.findStatusByUserId(USER)).thenReturn(Optional.of(row("11140", NOW, NOW.plusDays(90))));

        service.verify(USER, request("37.5636", "126.9826", "11140"));

        // 지역 확인과 TMAP 호출이 끝난 뒤에 저장 빈을 부르고, 응답은 저장 빈이 다시 읽은 값으로 만듭니다.
        InOrder order = inOrder(dao, tmap, writer);
        order.verify(dao).findSigungu("11140");
        order.verify(tmap).reverseGeocode(any(), any());
        order.verify(writer).save(any());
        order.verify(dao).upsert(any());
        order.verify(dao).findStatusByUserId(USER);
        verify(dao, times(1)).findStatusByUserId(USER);

        // 트랜잭션은 다른 빈(LocalVerificationWriter)의 저장 메서드에만 있습니다.
        assertThat(LocalVerificationService.class.isAnnotationPresent(Transactional.class)).isFalse();
        assertThat(LocalVerificationService.class.getMethod("verify", long.class, LocalVerificationRequest.class)
                .isAnnotationPresent(Transactional.class)).isFalse();
        assertThat(LocalVerificationWriter.class.getMethod("save", LocalVerification.class)
                .isAnnotationPresent(Transactional.class)).isTrue();
    }

    @Test
    void matchByNameFallbackForOldGwangjuCode() {
        when(tmap.reverseGeocode(any(), any())).thenReturn(geo("광주광역시", "동구", "2911010100", ""));
        when(dao.findSigungusBySido("12")).thenReturn(List.of(region("12210", "12", "동구")));
        when(dao.findStatusByUserId(USER)).thenReturn(Optional.of(row("12210", NOW, NOW.plusDays(90))));

        service.verify(USER, request("35.1468", "126.9189", "12210"));

        assertThat(captureUpsert().getRegionCode()).isEqualTo("12210");
    }

    @Test
    void differentRegionIsMismatch() {
        when(tmap.reverseGeocode(any(), any())).thenReturn(geo("광주광역시", "동구", "2911010100", ""));
        when(dao.findSigungusBySido("12")).thenReturn(List.of(region("12210", "12", "동구")));

        assertError(() -> service.verify(USER, request("35.1468", "126.9189", "11140")),
                ErrorCode.REGION_MISMATCH);
        verify(writer, never()).save(any());
        verify(dao, never()).upsert(any());
    }

    @Test
    void unresolvableLocationIsMismatch() {
        when(tmap.reverseGeocode(any(), any())).thenReturn(geo("", "", "", "알 수 없는 곳"));

        assertError(() -> service.verify(USER, request("37.5", "127.0", "11140")), ErrorCode.REGION_MISMATCH);
        verify(dao, never()).upsert(any());
    }

    @Test
    void invalidRegionCodeOrCoordinatesAreRejectedBeforeTmap() {
        assertError(() -> service.verify(USER, request("37.5", "127.0", "99999")), ErrorCode.INVALID_REQUEST);
        assertError(() -> service.verify(USER, request("37.5", "127.0", "11")), ErrorCode.INVALID_REQUEST);
        assertError(() -> service.verify(USER, request("37.5", "127.0", null)), ErrorCode.INVALID_REQUEST);
        assertError(() -> service.verify(USER, request(null, "127.0", "11140")), ErrorCode.INVALID_REQUEST);
        assertError(() -> service.verify(USER, request("37.5", null, "11140")), ErrorCode.INVALID_REQUEST);
        assertError(() -> service.verify(USER, request("32.9", "127.0", "11140")), ErrorCode.INVALID_REQUEST);
        assertError(() -> service.verify(USER, request("39.1", "127.0", "11140")), ErrorCode.INVALID_REQUEST);
        assertError(() -> service.verify(USER, request("37.5", "123.9", "11140")), ErrorCode.INVALID_REQUEST);
        assertError(() -> service.verify(USER, request("37.5", "132.1", "11140")), ErrorCode.INVALID_REQUEST);
        assertError(() -> service.verify(USER, null), ErrorCode.INVALID_REQUEST);
        verifyNoInteractions(tmap, writer);
        verify(dao, never()).upsert(any());
    }

    @Test
    void tmapUnavailablePropagatesWithoutSaving() {
        when(tmap.reverseGeocode(any(), any())).thenThrow(new BusinessException(ErrorCode.TMAP_UNAVAILABLE));

        assertError(() -> service.verify(USER, request("37.5", "127.0", "11140")), ErrorCode.TMAP_UNAVAILABLE);
        verify(writer, never()).save(any());
        verify(dao, never()).upsert(any());
    }

    @Test
    void reVerifyingAnotherRegionUpsertsAgain() {
        when(dao.findStatusByUserId(USER)).thenReturn(Optional.of(row("11140", NOW, NOW.plusDays(90))));
        when(tmap.reverseGeocode(any(), any())).thenReturn(geo("서울특별시", "중구", "1114010100", ""))
                .thenReturn(geo("광주광역시", "동구", "2911010100", ""));
        when(dao.findSigungusBySido("12")).thenReturn(List.of(region("12210", "12", "동구")));

        service.verify(USER, request("37.5636", "126.9826", "11140"));
        service.verify(USER, request("35.1468", "126.9189", "12210"));

        ArgumentCaptor<LocalVerification> captor = ArgumentCaptor.forClass(LocalVerification.class);
        verify(dao, times(2)).upsert(captor.capture());
        assertThat(captor.getAllValues()).extracting(LocalVerification::getRegionCode)
                .containsExactly("11140", "12210");
    }

    @Test
    void getMineShowsNoneExpiredAndValid() {
        assertThat(service.getMine(USER)).satisfies(response -> {
            assertThat(response.isVerified()).isFalse();
            assertThat(response.getRegionCode()).isNull();
            assertThat(response.getExpired()).isNull();
            assertThat(response.getExpiresAt()).isNull();
        });

        when(dao.findStatusByUserId(USER)).thenReturn(Optional.of(row("11140", NOW.minusDays(90), NOW)));
        LocalVerificationResponse expired = service.getMine(USER);
        assertThat(expired.isVerified()).isFalse();
        assertThat(expired.getExpired()).isTrue();
        assertThat(expired.getSigunguName()).isEqualTo("중구");

        when(dao.findStatusByUserId(USER)).thenReturn(Optional.of(row("11140", NOW, NOW.plusDays(90))));
        assertThat(service.getMine(USER).isVerified()).isTrue();
    }

    @Test
    void revokeDeletesVerificationInWriterTransactionAndMissingIsNotFound() throws Exception {
        when(dao.deleteByUserId(USER)).thenReturn(1);
        service.revoke(USER);
        verify(writer).delete(USER);
        verify(dao).deleteByUserId(USER);

        when(dao.deleteByUserId(USER)).thenReturn(0);
        assertError(() -> service.revoke(USER), ErrorCode.NOT_FOUND);
        assertThat(LocalVerificationWriter.class.getMethod("delete", long.class)
                .isAnnotationPresent(Transactional.class)).isTrue();
    }

    private LocalVerification captureUpsert() {
        ArgumentCaptor<LocalVerification> captor = ArgumentCaptor.forClass(LocalVerification.class);
        verify(dao).upsert(captor.capture());
        return captor.getValue();
    }

    private static LocalVerificationRequest request(String lat, String lng, String regionCode) {
        StringBuilder json = new StringBuilder("{");
        json.append("\"lat\":").append(lat).append(",\"lng\":").append(lng);
        json.append(",\"regionCode\":").append(regionCode == null ? "null" : "\"" + regionCode + "\"");
        return JSON.readValue(json.append('}').toString(), LocalVerificationRequest.class);
    }

    private static LocalVerificationRow row(String code, LocalDateTime verifiedAt, LocalDateTime expiresAt) {
        LocalVerificationRow row = new LocalVerificationRow();
        ReflectionTestUtils.setField(row, "regionCode", code);
        ReflectionTestUtils.setField(row, "sidoName", "서울특별시");
        ReflectionTestUtils.setField(row, "sigunguName", "중구");
        ReflectionTestUtils.setField(row, "verifiedAt", verifiedAt);
        ReflectionTestUtils.setField(row, "expiresAt", expiresAt);
        return row;
    }

    private static void assertError(ThrowingCallable call, ErrorCode code) {
        assertThatThrownBy(call).isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode()).isEqualTo(code);
    }
}
