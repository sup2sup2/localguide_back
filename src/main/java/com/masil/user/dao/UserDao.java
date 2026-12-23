package com.masil.user.dao;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.masil.user.domain.User;
import com.masil.user.dto.MyPostResponse;
import com.masil.user.dto.WithdrawalCounts;

@Mapper
public interface UserDao {
    Optional<User> findById(@Param("userId") long userId);

    Optional<User> findByIdForUpdate(@Param("userId") long userId);

    Optional<User> findByProvider(@Param("provider") String provider,
                                  @Param("providerUserId") String providerUserId);

    void insert(@Param("provider") String provider, @Param("providerUserId") String providerUserId,
                @Param("nickname") String nickname, @Param("termsAgreedAt") LocalDateTime termsAgreedAt,
                @Param("privacyAgreedAt") LocalDateTime privacyAgreedAt);

    void updateNickname(@Param("userId") long userId, @Param("nickname") String nickname);

    boolean existsNicknameOfOtherUser(@Param("nickname") String nickname, @Param("userId") long userId);

    /** prefix로 시작하고 길이가 length인 닉네임입니다. prefix에는 LIKE 와일드카드(%, _)가 없어야 합니다. */
    List<String> findNicknames(@Param("prefix") String prefix, @Param("length") int length);

    int deleteById(@Param("userId") long userId);

    List<MyPostResponse> findMyPosts(@Param("userId") long userId);

    WithdrawalCounts countWithdrawalTargets(@Param("userId") long userId);
}
