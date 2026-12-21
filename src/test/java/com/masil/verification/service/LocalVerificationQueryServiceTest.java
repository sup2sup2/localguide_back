package com.masil.verification.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.verification.dao.LocalVerificationDao;
import com.masil.verification.domain.LocalVerification;

class LocalVerificationQueryServiceTest {
    private static final long USER = 7L;
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 21, 10, 0);

    private LocalVerificationDao dao;
    private LocalVerificationQueryService service;

    @BeforeEach
    void setUp() {
        dao = mock(LocalVerificationDao.class);
        service = new LocalVerificationQueryService(dao, Clock.fixed(NOW.atZone(SEOUL).toInstant(), SEOUL));
        when(dao.findByUserId(USER)).thenReturn(Optional.empty());
    }

    @Test
    void noRecordIsNotVerified() {
        assertThat(service.isVerified(USER, "11140")).isFalse();
        assertRequired("11140");
    }

    @Test
    void sameRegionBeforeExpiryIsVerified() {
        saved("11140", NOW.plusSeconds(1));

        assertThat(service.isVerified(USER, "11140")).isTrue();
        assertThatCode(() -> service.requireVerified(USER, "11140")).doesNotThrowAnyException();
    }

    @Test
    void otherRegionSidoCodeOrNullIsNotVerified() {
        saved("11140", NOW.plusDays(30));

        assertThat(service.isVerified(USER, "11110")).isFalse();
        assertThat(service.isVerified(USER, "11")).isFalse();
        assertThat(service.isVerified(USER, null)).isFalse();
        assertRequired("11110");
    }

    @Test
    void expiredAtOrAfterExpiresAt() {
        saved("11140", NOW);
        assertThat(service.isVerified(USER, "11140")).isFalse();
        assertRequired("11140");

        saved("11140", NOW.minusDays(1));
        assertThat(service.isVerified(USER, "11140")).isFalse();
    }

    private void saved(String regionCode, LocalDateTime expiresAt) {
        when(dao.findByUserId(USER)).thenReturn(Optional.of(
                new LocalVerification(1L, USER, regionCode, expiresAt.minusDays(90), expiresAt)));
    }

    private void assertRequired(String regionCode) {
        assertThatThrownBy(() -> service.requireVerified(USER, regionCode)).isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.LOCAL_VERIFICATION_REQUIRED);
    }
}
