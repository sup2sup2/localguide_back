package com.masil.auth.dao;

import java.sql.Timestamp;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface RefreshTokenDao {
    void deleteExpired(@Param("memberId") long memberId);

    int deleteActiveByHash(@Param("tokenHash") String tokenHash, @Param("memberId") long memberId);

    void deleteBySession(@Param("memberId") long memberId, @Param("sessionId") String sessionId);

    void insert(@Param("tokenHash") String tokenHash, @Param("sessionId") String sessionId,
                @Param("memberId") long memberId, @Param("expiresAt") Timestamp expiresAt);
}
