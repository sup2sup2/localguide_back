package com.masil.verification.dao;

import java.util.List;
import java.util.Optional;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.masil.verification.domain.LocalVerification;
import com.masil.verification.dto.LocalVerificationRow;
import com.masil.verification.dto.VerificationRegion;

/** local_verifications를 읽고 쓰며, 인증 지역 확인을 위해 regions를 읽기만 합니다. */
@Mapper
public interface LocalVerificationDao {
    Optional<LocalVerification> findByUserId(@Param("userId") long userId);

    Optional<LocalVerificationRow> findStatusByUserId(@Param("userId") long userId);

    /** 회원당 한 행입니다. 이미 있으면 지역·인증 시각·만료 시각을 바꿉니다. */
    void upsert(LocalVerification verification);

    /** 회원의 인증을 지웁니다(관리자 강제 해제). 지운 행 수를 돌려줍니다. */
    int deleteByUserId(@Param("userId") long userId);

    // ---- regions (읽기 전용) ----

    Optional<VerificationRegion> findSigungu(@Param("regionCode") String regionCode);

    /** 정식 시/도 이름으로 시/도 코드를 찾습니다. 없으면 null입니다. */
    String findSidoCodeByName(@Param("sidoName") String sidoName);

    List<VerificationRegion> findSigungusBySido(@Param("sidoCode") String sidoCode);
}
