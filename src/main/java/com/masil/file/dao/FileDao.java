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

    List<StoredFile> findPendingDelete(@Param("limit") int limit);

    int deletePending(@Param("fileId") long fileId);
}
