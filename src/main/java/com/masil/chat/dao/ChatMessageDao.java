package com.masil.chat.dao;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.masil.chat.dto.ChatMessageRow;
import com.masil.chat.dto.ChatMessageWrite;

/** chat_messages를 읽고 씁니다. 닉네임·첨부 메타데이터를 위해 users·files를 읽고, 첨부 정리 때 files 행을 잠급니다. */
@Mapper
public interface ChatMessageDao {
    void insert(ChatMessageWrite message);

    Optional<ChatMessageRow> findById(@Param("messageId") long messageId);

    /** cursor(그 메시지 ID 미만)부터 최신순으로 limit개입니다. cursor가 null이면 가장 최신부터입니다. */
    List<ChatMessageRow> findPage(@Param("roomId") long roomId, @Param("cursor") Long cursor,
                                  @Param("limit") int limit);

    /** 요약에 쓸 회원 메시지(TEXT·IMAGE·FILE)를 최신순으로 limit개 읽습니다. 첨부 정보는 채우지 않습니다. */
    List<ChatMessageRow> findLatestForSummary(@Param("roomId") long roomId, @Param("limit") int limit);

    boolean existsInRoom(@Param("roomId") long roomId, @Param("messageId") long messageId);

    /** roomIds 방의 메시지가 참조하는 첨부 파일 ID입니다(잠그지 않음). 방 행을 배타 잠금한 뒤 부릅니다. */
    List<Long> findFileIdsInRooms(@Param("roomIds") Collection<Long> roomIds);

    /**
     * roomIds 방의 메시지가 참조하는 첨부 파일 ID입니다(중복 가능). 잠금 읽기라 스냅숏보다 늦게 커밋된 첨부도 봅니다.
     * 이웃한 방의 메시지 INSERT까지 간격 잠금으로 막으므로 방 행과 파일 행을 잠근 뒤 부릅니다.
     */
    List<Long> findFileIdsInRoomsForShare(@Param("roomIds") Collection<Long> roomIds);

    /** 파일 행을 파일 ID 순으로 배타 잠그고, 있는 파일 ID를 돌려줍니다. */
    List<Long> lockFiles(@Param("fileIds") Collection<Long> fileIds);

    /** uploaderId가 올린 CHAT 파일 행을 모두 배타 잠그고 ID를 돌려줍니다. */
    List<Long> lockChatUploads(@Param("uploaderId") long uploaderId);

    /** fileIds 중 아직 메시지가 참조하는 파일 ID입니다(중복 가능). 잠금 읽기이므로 파일 행을 먼저 잠근 뒤 부릅니다. */
    List<Long> findReferencedFileIdsForShare(@Param("fileIds") Collection<Long> fileIds);
}
