package com.masil.member.dao;

import java.util.List;
import java.util.Optional;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.masil.member.domain.Member;
import com.masil.member.dto.MemberPostResponse;
import com.masil.member.dto.WithdrawalCounts;

@Mapper
public interface MemberDao {
    Optional<Member> find(@Param("id") long id);

    Optional<Member> lock(@Param("id") long id);

    Optional<Member> forProvider(@Param("provider") String provider, @Param("providerId") String providerId);

    void create(@Param("provider") String provider, @Param("providerId") String providerId,
                @Param("nickname") String nickname);

    void rename(@Param("id") long id, @Param("nickname") String nickname);

    int delete(@Param("id") long id);

    List<MemberPostResponse> posts(@Param("id") long id);

    WithdrawalCounts withdrawalCounts(@Param("id") long id);
}
