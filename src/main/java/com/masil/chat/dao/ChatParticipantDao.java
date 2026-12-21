package com.masil.chat.dao;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** chat_participants를 읽고 씁니다. */
@Mapper
public interface ChatParticipantDao {
    boolean exists(@Param("roomId") long roomId, @Param("userId") long userId);

    /** 참여 중이면 userId, 아니면 null입니다. 그 참여자 행을 공유 잠금하는 잠금 읽기입니다. */
    Long findUserIdForShare(@Param("roomId") long roomId, @Param("userId") long userId);

    /**
     * 참여자를 넣습니다. lastReadMessageId는 방 행을 잠근 채 읽은 방의 마지막 메시지 ID로 주어,
     * 들어오기 전 메시지를 미읽음으로 세지 않습니다. 이미 있으면 DuplicateKeyException이 납니다.
     */
    int insert(@Param("roomId") long roomId, @Param("userId") long userId,
               @Param("lastReadMessageId") Long lastReadMessageId);

    int delete(@Param("roomId") long roomId, @Param("userId") long userId);

    List<Long> findUserIds(@Param("roomId") long roomId);

    /** 읽음 위치는 앞으로만 옮깁니다. */
    int updateLastRead(@Param("roomId") long roomId, @Param("userId") long userId,
                       @Param("messageId") long messageId);
}
