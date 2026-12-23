package com.masil.file.dao;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.masil.file.domain.FileDomainType;
import com.masil.file.domain.StoredFile;
import com.masil.file.dto.FileWrite;

@Mapper
public interface FileDao {
    void insert(FileWrite file);

    Optional<StoredFile> findById(@Param("fileId") long fileId);

    List<StoredFile> findByIdsForUpdate(@Param("fileIds") Collection<Long> fileIds);

    List<StoredFile> findByUploaderForUpdate(@Param("uploaderId") long uploaderId,
                                             @Param("domainType") FileDomainType domainType);

    int markPendingDelete(@Param("fileIds") Collection<Long> fileIds);

    /** 삭제 대기 파일을 오래된 순(같으면 파일 ID 순)으로 최대 limit개 읽습니다. after가 있으면 그 파일 다음부터입니다. */
    List<StoredFile> findPendingDelete(@Param("after") StoredFile after, @Param("limit") int limit);

    /**
     * 올린 지 24시간이 지났는데 아무 데도 붙지 않은 파일 ID를 오래된 것부터 최대 limit개 읽습니다. 삭제 대기 파일은 빠집니다.
     * fileIds가 있으면 그중에서만 봅니다.
     */
    List<Long> findAbandonedIds(@Param("fileIds") Collection<Long> fileIds, @Param("limit") int limit);

    int deletePending(@Param("fileId") long fileId);

    /** 이 파일을 첨부한 채팅 메시지가 있는 방에 userId가 참여 중이면 true입니다. */
    boolean existsChatParticipantAccess(@Param("fileId") long fileId, @Param("userId") long userId);

    /** 이 파일이 숨김이 아닌 추천 글에 붙어 있으면 true입니다. */
    boolean existsPublicLocalPostImage(@Param("fileId") long fileId);

    /** 이 파일이 숨김이 아닌 가이드 모집 글에 붙어 있으면 true입니다. */
    boolean existsPublicGuideRecruitImage(@Param("fileId") long fileId);
}
