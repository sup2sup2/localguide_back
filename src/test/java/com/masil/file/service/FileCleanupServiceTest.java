package com.masil.file.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.transaction.PlatformTransactionManager;

import com.masil.file.dao.FileDao;
import com.masil.file.domain.FileDomainType;
import com.masil.file.domain.StoredFile;

/** 실제 로컬 저장소(@TempDir)로 재시도 정리를 확인합니다. */
class FileCleanupServiceTest {
    @TempDir
    Path root;

    private FileDao files;
    private LocalFileStorageService storage;
    private FileCleanupService cleanup;

    @BeforeEach
    void setUp() {
        files = mock(FileDao.class);
        storage = new LocalFileStorageService(root.toString());
        cleanup = new FileCleanupService(files, storage, mock(PlatformTransactionManager.class),
                Runnable::run);
    }

    @Test
    void retryDeletesDiskFileThenRowAndTreatsMissingFileAsDeleted() {
        storage.store("chat/2026/12/a.txt", new ByteArrayInputStream(new byte[] {1}));
        StoredFile onDisk = pending(1L, "chat/2026/12/a.txt");
        StoredFile alreadyGone = pending(2L, "chat/2026/12/gone.txt");
        when(files.findPendingDelete(null, FileCleanupService.DEFAULT_RETRY_LIMIT))
                .thenReturn(List.of(onDisk, alreadyGone));
        when(files.deletePending(1L)).thenReturn(1);
        when(files.deletePending(2L)).thenReturn(1);

        assertThat(cleanup.retryPendingDeletes()).isEqualTo(2);

        assertThat(root.resolve("chat/2026/12/a.txt")).doesNotExist();
        verify(files).deletePending(1L);
        verify(files).deletePending(2L);
    }

    @Test
    void invalidStoredKeyIsKeptAndOthersContinue() {
        StoredFile broken = pending(1L, "../escape.txt");
        StoredFile fine = pending(2L, "chat/x.txt");
        when(files.findPendingDelete(null, 10)).thenReturn(List.of(broken, fine));
        when(files.deletePending(2L)).thenReturn(1);

        assertThat(cleanup.retryPendingDeletes(10)).isEqualTo(1);

        verify(files, never()).deletePending(1L);
        verify(files).deletePending(2L);
    }

    /** 계속 실패하는 파일이 한 번에 보는 개수만큼 있어도 다음 재시도는 그 뒤의 파일을 보고, 끝까지 본 뒤 처음으로 돌아갑니다. */
    @Test
    void filesThatKeepFailingDoNotBlockTheOnesBehindThem() {
        StoredFile brokenA = pending(1L, "../a.txt");
        StoredFile brokenB = pending(2L, "../b.txt");
        StoredFile fine = pending(3L, "chat/x.txt");
        when(files.findPendingDelete(null, 2)).thenReturn(List.of(brokenA, brokenB));
        when(files.findPendingDelete(brokenB, 2)).thenReturn(List.of(fine));
        when(files.deletePending(3L)).thenReturn(1);

        assertThat(cleanup.retryPendingDeletes(2)).isZero();
        assertThat(cleanup.retryPendingDeletes(2)).isEqualTo(1);
        assertThat(cleanup.retryPendingDeletes(2)).isZero();

        verify(files, times(2)).findPendingDelete(null, 2);
        verify(files).deletePending(3L);
    }

    private static StoredFile pending(long fileId, String key) {
        return new StoredFile(fileId, null, FileDomainType.CHAT, "a.txt", "a.txt", key, "text/plain", 1,
                LocalDateTime.now(), LocalDateTime.now());
    }
}
