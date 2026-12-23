package com.masil.verification.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.verification.client.TmapReverseGeocodingClient;
import com.masil.verification.dao.LocalVerificationDao;
import com.masil.verification.domain.LocalVerification;
import com.masil.verification.dto.LocalVerificationRequest;
import com.masil.verification.dto.LocalVerificationResponse;
import com.masil.verification.dto.LocalVerificationRow;
import com.masil.verification.dto.ReverseGeocodeResult;

import jakarta.validation.Validator;
import lombok.extern.slf4j.Slf4j;

/**
 * 현지인 동네 인증(F301)입니다. 좌표를 TMAP으로 시/군/구로 바꿔 선택 지역과 같으면 90일 인증을 저장합니다.
 * 좌표와 TMAP으로 확인한 현재 위치(시/군/구)는 저장하지 않고 로그·예외 메시지에도 남기지 않습니다.
 * <p>
 * TMAP 호출이 최대 약 8초 걸리므로 이 클래스에는 트랜잭션을 두지 않습니다. 저장만
 * {@link LocalVerificationWriter}의 트랜잭션에서 합니다.
 */
@Slf4j
@Service
public class LocalVerificationService {
    static final int VALID_DAYS = 90;

    private final LocalVerificationDao dao;
    private final TmapReverseGeocodingClient tmap;
    private final VerificationRegionResolver resolver;
    private final LocalVerificationWriter writer;
    private final Validator validator;
    private final Clock clock;

    @Autowired
    public LocalVerificationService(LocalVerificationDao dao, TmapReverseGeocodingClient tmap,
                                    VerificationRegionResolver resolver, LocalVerificationWriter writer,
                                    Validator validator) {
        this(dao, tmap, resolver, writer, validator, Clock.systemDefaultZone());
    }

    /** 테스트에서 시각을 고정할 때 씁니다. */
    LocalVerificationService(LocalVerificationDao dao, TmapReverseGeocodingClient tmap,
                             VerificationRegionResolver resolver, LocalVerificationWriter writer, Validator validator,
                             Clock clock) {
        this.dao = dao;
        this.tmap = tmap;
        this.resolver = resolver;
        this.writer = writer;
        this.validator = validator;
        this.clock = clock;
    }

    public LocalVerificationResponse getMine(long userId) {
        LocalDateTime now = LocalDateTime.now(clock);
        return dao.findStatusByUserId(userId).map(row -> LocalVerificationResponse.of(row, now))
                .orElseGet(LocalVerificationResponse::none);
    }

    /**
     * 요청 검증(400 INVALID_REQUEST) → 선택 지역 확인(400 INVALID_REQUEST) → TMAP 역지오코딩(503 TMAP_UNAVAILABLE)
     * → 지역 비교(400 REGION_MISMATCH) → 저장 순서입니다. 다른 지역으로 다시 인증하면 기존 인증을 바꿉니다.
     * 저장 전 단계는 트랜잭션 밖에서 하고, 저장과 응답용 재조회만 {@link LocalVerificationWriter}의 트랜잭션에서 합니다.
     */
    public LocalVerificationResponse verify(long userId, LocalVerificationRequest request) {
        // 요청 본문 검증 실패(MethodArgumentNotValidException)는 공통 핸들러가 500으로 처리하므로 여기서 검증합니다.
        if (request == null || !validator.validate(request).isEmpty()) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
        String regionCode = request.getRegionCode();
        if (dao.findSigungu(regionCode).isEmpty()) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
        ReverseGeocodeResult geo = tmap.reverseGeocode(request.getLat(), request.getLng());
        String resolved = resolver.resolve(geo).orElse(null);
        if (!regionCode.equals(resolved)) {
            // 확인한 시/군/구는 회원의 현재 대략 위치이므로 로그에 남기지 않습니다.
            log.info("Local verification mismatch: userId={}, requested={}", userId, regionCode);
            throw new BusinessException(ErrorCode.REGION_MISMATCH);
        }
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
        Optional<LocalVerificationRow> saved =
                writer.save(new LocalVerification(null, userId, regionCode, now, now.plusDays(VALID_DAYS)));
        // 인증한 지역도 회원의 현재 대략 위치이므로 로그에 남기지 않습니다.
        log.info("Local verification saved: userId={}", userId);
        return saved.map(row -> LocalVerificationResponse.of(row, now)).orElseGet(LocalVerificationResponse::none);
    }

    /**
     * 관리자가 회원의 인증을 강제로 해제합니다(F901). 인증 기록이 없으면 404 NOT_FOUND입니다.
     * 이미 쓴 추천 글·모집 글은 그대로 두고, 다시 인증하기 전까지 새 글 작성만 막힙니다.
     */
    public void revoke(long userId) {
        if (writer.delete(userId) == 0) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
        log.info("Local verification revoked: userId={}", userId);
    }
}
