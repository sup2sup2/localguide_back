package com.masil.auth.dao;

import java.sql.Timestamp;
import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.masil.auth.dto.RefreshTokenRow;

@Mapper
public interface RefreshTokenDao {
    void deleteExpired(@Param("userId") long userId);

    /** 한 로그인 세션의 토큰입니다. 회전한 토큰은 회전한 지 graceSeconds초 안일 때만 usable입니다. */
    List<RefreshTokenRow> findBySession(@Param("userId") long userId, @Param("sessionId") String sessionId,
                                        @Param("graceSeconds") long graceSeconds);

    void markRotated(@Param("tokenIds") List<Long> tokenIds);

    void deleteByIds(@Param("tokenIds") List<Long> tokenIds);

    void deleteBySession(@Param("userId") long userId, @Param("sessionId") String sessionId);

    /** 로그아웃·폐기·탈퇴하지 않은 로그인 세션이면 true입니다. */
    boolean existsSession(@Param("userId") long userId, @Param("sessionId") String sessionId);

    void insert(@Param("tokenHash") String tokenHash, @Param("sessionId") String sessionId,
                @Param("userId") long userId, @Param("expiresAt") Timestamp expiresAt);
}
