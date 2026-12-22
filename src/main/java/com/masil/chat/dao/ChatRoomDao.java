package com.masil.chat.dao;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.masil.chat.domain.ChatRoom;
import com.masil.chat.dto.ChatRoomRow;
import com.masil.chat.dto.ChatRoomWrite;

/**
 * chat_rooms를 읽고 씁니다. 요약 조회는 닉네임을 위해 users를 읽기만 하고, 요약의 그룹방 제목·모집 글 확인·탈퇴 안내 방
 * 찾기는 guide_recruits를 읽기만 합니다.
 */
@Mapper
public interface ChatRoomDao {
    /** room_key가 이미 있으면 DuplicateKeyException이 납니다. */
    void insert(ChatRoomWrite room);

    Long findIdByKey(@Param("roomKey") String roomKey);

    /**
     * 공유 잠금 읽기라 다른 트랜잭션이 방금 커밋한 행도 봅니다. 중복 키로 실패한 INSERT가 같은 항목에 공유 잠금을 걸어 두므로
     * 배타 잠금(FOR UPDATE)으로 올리지 않습니다(진 트랜잭션끼리 교착). 방 행 배타 잠금은 {@link #findByIdForUpdate}로 겁니다.
     */
    Long findIdByKeyForShare(@Param("roomKey") String roomKey);

    Optional<ChatRoom> findById(@Param("roomId") long roomId);

    /**
     * 방 행을 배타 잠금합니다. 메시지 저장·참여자 추가·나가기·탈퇴 처리는 모두 이 잠금으로 방 단위로 줄을 세웁니다.
     * 잠금 읽기라 다른 트랜잭션이 커밋한 최신 값(예: lastMessageId)을 봅니다.
     */
    Optional<ChatRoom> findByIdForUpdate(@Param("roomId") long roomId);

    List<Long> findIdsByRecruitId(@Param("recruitId") long recruitId);

    /**
     * 모집 글(guide_recruits)이 있는지 공유 잠금 읽기로 확인합니다. 숨김·취소된 글도 있으면 true입니다.
     * 행이 있으면 커밋까지 공유 잠금이 남아, 그사이 그 글이 지워지지 않습니다.
     */
    boolean existsRecruitForShare(@Param("recruitId") long recruitId);

    /**
     * 모집 글(guide_recruits)의 작성자 회원 ID를 {@link #existsRecruitForShare}와 같은 공유 잠금 읽기로 돌려줍니다.
     * 숨김·취소된 글도 돌려주고, 글이 없으면 비어 있습니다.
     */
    Optional<Long> findRecruitAuthorForShare(@Param("recruitId") long recruitId);

    /**
     * 참여자 기준 방 요약입니다. userId만 주면 그 회원의 모든 방(최근 활동순), roomId만 주면 그 방의 모든 참여자 기준,
     * 둘 다 주면 한 행입니다. withdrawnUserId를 주면 그 회원을 이미 탈퇴한 것처럼(닉네임 없음) 보여 줍니다.
     */
    List<ChatRoomRow> findSummaries(@Param("userId") Long userId, @Param("roomId") Long roomId,
                                    @Param("withdrawnUserId") Long withdrawnUserId);

    /** userId가 작은 쪽 회원인 DIRECT 방입니다(이미 나간 방 포함). 인덱스로 찾아 그 방 행만 잠급니다. */
    List<ChatRoom> findDirectRoomsOfLowUserForUpdate(@Param("userId") long userId);

    /** userId가 큰 쪽 회원인 DIRECT 방입니다(이미 나간 방 포함). 인덱스로 찾아 그 방 행만 잠급니다. */
    List<ChatRoom> findDirectRoomsOfHighUserForUpdate(@Param("userId") long userId);

    /**
     * 탈퇴 안내를 남길 GROUP 방 ID입니다(방 ID 순). userId가 참여 중인 GROUP 방 중 userId가 작성한 모집 글의 방은 뺍니다.
     * 잠그지 않는 일반 읽기입니다.
     */
    List<Long> findGroupRoomIdsForWithdrawalNotice(@Param("userId") long userId);

    /** 방의 마지막 메시지 ID를 앞으로만 옮깁니다. 방 행을 배타 잠금한 트랜잭션에서 부릅니다. */
    int updateLastMessageId(@Param("roomId") long roomId, @Param("messageId") long messageId);

    int markReadOnly(@Param("roomIds") Collection<Long> roomIds);

    /** 참여자·메시지는 FK(ON DELETE CASCADE)로 함께 지워집니다. */
    int deleteById(@Param("roomId") long roomId);
}
