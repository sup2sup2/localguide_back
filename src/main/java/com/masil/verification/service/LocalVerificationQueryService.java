package com.masil.verification.service;

import java.time.Clock;
import java.time.LocalDateTime;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.verification.dao.LocalVerificationDao;

/**
 * 다른 기능이 현지인 인증 여부를 확인할 때 쓰는 공개 서비스입니다.
 * <p>
 * 사용 예:
 * <ul>
 *   <li>F401 현지인 추천 글 작성: 글의 지역 코드로 {@code requireVerified(userId, regionCode)}를 부릅니다.</li>
 *   <li>F601 가이드 모집 글 작성: 모집 글의 지역 코드로 {@code requireVerified(userId, regionCode)}를 부릅니다.</li>
 *   <li>화면 표시용으로 예외 없이 여부만 필요하면 {@link #isVerified(long, String)}를 씁니다.</li>
 * </ul>
 * 인증은 회원당 1개 시/군/구(5자리 regionCode)이고 90일 뒤 만료됩니다. 만료되면 이미 쓴 글은 그대로 두고
 * 새 작성만 막는다는 정책(docs/features/local-verification.md, local-posts.md)이므로, 조회·수정·삭제에는 부르지 않습니다.
 * regionCode는 regions의 시/군/구 코드와 정확히 같아야 하며 시/도 코드(2자리)는 인증된 것으로 보지 않습니다.
 */
@Service
public class LocalVerificationQueryService {
    private final LocalVerificationDao dao;
    private final Clock clock;

    @Autowired
    public LocalVerificationQueryService(LocalVerificationDao dao) {
        this(dao, Clock.systemDefaultZone());
    }

    /** 테스트에서 시각을 고정할 때 씁니다. */
    LocalVerificationQueryService(LocalVerificationDao dao, Clock clock) {
        this.dao = dao;
        this.clock = clock;
    }

    /** 인증 기록이 있고, 지역이 같고, 만료 전이면 true입니다. */
    public boolean isVerified(long userId, String regionCode) {
        if (regionCode == null) {
            return false;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        return dao.findByUserId(userId)
                .filter(verification -> regionCode.equals(verification.getRegionCode()))
                .filter(verification -> !verification.isExpiredAt(now))
                .isPresent();
    }

    /** {@link #isVerified(long, String)}가 false면 403 LOCAL_VERIFICATION_REQUIRED를 던집니다. */
    public void requireVerified(long userId, String regionCode) {
        if (!isVerified(userId, regionCode)) {
            throw new BusinessException(ErrorCode.LOCAL_VERIFICATION_REQUIRED);
        }
    }
}
