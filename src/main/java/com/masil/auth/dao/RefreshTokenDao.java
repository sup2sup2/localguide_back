package com.masil.auth.dao;

import java.sql.Timestamp;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface RefreshTokenDao {
    void deleteExpired(@Param("userId") long userId);

    int deleteActiveByHash(@Param("tokenHash") String tokenHash, @Param("userId") long userId);

    void deleteBySession(@Param("userId") long userId, @Param("sessionId") String sessionId);

    void insert(@Param("tokenHash") String tokenHash, @Param("sessionId") String sessionId,
                @Param("userId") long userId, @Param("expiresAt") Timestamp expiresAt);
}
