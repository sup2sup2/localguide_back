package com.masil.file.service;

import java.io.UncheckedIOException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.masil.file.dao.FileDao;
import com.masil.file.domain.StoredFile;

import lombok.extern.slf4j.Slf4j;

/**
 * 삭제 대기 파일의 디스크 정리(docs/features/users.md "회원 탈퇴 정책" 5번)와, 쓰지 않는 업로드 정리입니다.
 * 디스크 파일을 지운 뒤에만 files 행을 지우고, 디스크 삭제가 실패하면 행과 삭제 대기 표시를 남겨 다음 정리 때 다시 시도합니다.
 * 디스크에 파일이 이미 없으면 삭제된 것으로 봅니다.
 */
@Slf4j
@Service
public class FileCleanupService {
    static final int DEFAULT_RETRY_LIMIT = 100;

    private final FileDao files;
    private final FileStorageService storage;
    private final TransactionTemplate newTransaction;
    private final TransactionTemplate readCommitted;
    private final TaskExecutor executor;
    /** 앞선 재시도가 마지막으로 본 파일입니다. 끝까지 봤으면 null이고, 다음 재시도는 처음부터 봅니다. */
    private volatile StoredFile lastRetried;

    public FileCleanupService(FileDao files, FileStorageService storage, PlatformTransactionManager transactions,
                              @Qualifier(FileSchedulingConfig.SCHEDULER) TaskExecutor executor) {
        this.files = files;
        this.storage = storage;
        this.executor = executor;
        // 트랜잭션 밖에서 바로 정리할 때도 파일마다 따로 커밋합니다.
        this.newTransaction = new TransactionTemplate(transactions);
        this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.readCommitted = new TransactionTemplate(transactions);
        this.readCommitted.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.readCommitted.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    /**
     * 지금 트랜잭션이 커밋된 뒤에 targets를 정리합니다. 롤백되면 아무것도 지우지 않습니다. 트랜잭션 밖이면 바로 정리합니다.
     * <p>
     * 정리는 전용 스레드에서 합니다. afterCommit에서는 끝난 트랜잭션이 아직 DB 연결을 쥐고 있어, 여기서 바로 행을 지우면
     * 한 요청이 연결을 두 개 씁니다. 그런 요청이 연결 풀만큼 겹치면 서로 두 번째 연결을 기다리며 모두 멈춥니다.
     * 맡기지 못했거나 정리 전에 서버가 꺼지면 삭제 대기로 남아 {@link #retryPendingDeletes()}가 정리합니다.
     */
    void purgeAfterCommit(List<StoredFile> targets) {
        if (targets.isEmpty()) {
            return;
        }
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            purge(targets);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    executor.execute(() -> purge(targets));
                } catch (TaskRejectedException ex) {
                    log.warn("File cleanup was not started; kept pending for retry. files={}", targets.size(), ex);
                }
            }
        });
    }

    /**
     * 남아 있는 삭제 대기 파일을 오래된 순으로 최대 limit개 다시 정리합니다. {@link FileCleanupScheduler}가 부릅니다.
     * 계속 실패하는 파일이 limit개 이상이어도 뒤의 파일이 막히지 않도록, 다음에 부르면 이번에 본 파일 다음부터 이어서 보고
     * 끝까지 본 뒤에는 처음으로 돌아갑니다. 이어 볼 위치는 메모리에만 두므로 서버를 다시 시작하면 처음부터 봅니다.
     * <p>
     * 커밋 직후의 정리와 겹쳐도 됩니다. 커밋된 삭제 대기 표시만 보고, 표시는 취소되지 않으며, 디스크 삭제와 행 삭제 모두
     * 이미 지워졌으면 아무것도 하지 않습니다.
     *
     * @return 행까지 정리를 마친 파일 수
     */
    public int retryPendingDeletes(int limit) {
        List<StoredFile> targets = files.findPendingDelete(lastRetried, limit);
        lastRetried = targets.size() < limit ? null : targets.getLast();
        return purge(targets);
    }

    /** 기본 개수(100개)로 {@link #retryPendingDeletes(int)}를 부릅니다. */
    public int retryPendingDeletes() {
        return retryPendingDeletes(DEFAULT_RETRY_LIMIT);
    }

    /**
     * 올린 지 24시간이 지났는데 글이나 메시지에 붙지 않은 파일을 최대 limit개 지웁니다. 저장하다가 화면을 나갔거나 글 등록이
     * 실패하면 이런 파일이 남습니다. {@link FileCleanupScheduler}가 부릅니다.
     * <p>
     * 고른 뒤 지우기 전에 글에 붙을 수 있으므로, 파일 행을 잠그고 아직 붙지 않았는지 다시 봅니다. 붙이는 쪽
     * ({@link FileService#requireUsable})도 같은 행을 잠그므로 잠근 뒤에는 새로 붙지 않고, 기다리던 요청은 삭제 대기가 된 것을
     * 보고 404로 끝납니다. 기다리는 동안 커밋된 글을 봐야 해서 READ COMMITTED입니다.
     *
     * @return 행까지 정리를 마친 파일 수
     */
    public int purgeAbandoned(int limit) {
        List<Long> candidates = files.findAbandonedIds(null, limit);
        if (candidates.isEmpty()) {
            return 0;
        }
        List<StoredFile> targets = readCommitted.execute(status -> {
            List<StoredFile> locked = files.findByIdsForUpdate(candidates);
            Set<Long> abandoned = new HashSet<>(files.findAbandonedIds(candidates, limit));
            if (!abandoned.isEmpty()) {
                files.markPendingDelete(abandoned);
            }
            return locked.stream().filter(file -> abandoned.contains(file.getFileId())).toList();
        });
        return purge(targets);
    }

    /** 기본 개수(100개)로 {@link #purgeAbandoned(int)}를 부릅니다. */
    public int purgeAbandoned() {
        return purgeAbandoned(DEFAULT_RETRY_LIMIT);
    }

    private int purge(List<StoredFile> targets) {
        int purged = 0;
        for (StoredFile file : targets) {
            try {
                storage.delete(file.getStoragePath());
            } catch (UncheckedIOException | IllegalArgumentException ex) {
                log.warn("File delete failed; kept pending for retry. fileId={}, path={}", file.getFileId(),
                        file.getStoragePath(), ex);
                continue;
            }
            try {
                Integer deleted = newTransaction.execute(status -> files.deletePending(file.getFileId()));
                purged += deleted == null ? 0 : deleted;
            } catch (RuntimeException ex) {
                // 디스크는 지웠으니 다음 재시도에서 "파일 없음 = 삭제 완료"로 행이 정리됩니다.
                log.warn("File row delete failed after disk delete. fileId={}", file.getFileId(), ex);
            }
        }
        return purged;
    }
}
