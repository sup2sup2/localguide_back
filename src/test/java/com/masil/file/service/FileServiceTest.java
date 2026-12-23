package com.masil.file.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.NoSuchFileException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import com.masil.file.ImageSamples;
import com.masil.file.dao.FileDao;
import com.masil.file.domain.FileDomainType;
import com.masil.file.domain.StoredFile;
import com.masil.file.dto.FileDownload;
import com.masil.file.dto.FileUploadResponse;
import com.masil.file.dto.FileWrite;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;

class FileServiceTest {
    private static final long OWNER = 7L;
    private static final long OTHER = 8L;
    private static final long FILE = 100L;

    private FileDao files;
    private FileStorageService storage;
    private FileService service;

    @BeforeEach
    void setUp() {
        files = mock(FileDao.class);
        storage = mock(FileStorageService.class);
        FileCleanupService cleanup = new FileCleanupService(files, storage, mock(PlatformTransactionManager.class),
                Runnable::run);
        service = new FileService(files, storage, cleanup,
                List.of(new LocalPostFileAccessPolicy(files), new GuideRecruitFileAccessPolicy(files),
                        new ChatFileAccessPolicy(files)));
        doAnswer(invocation -> {
            FileWrite write = invocation.getArgument(0);
            ReflectionTestUtils.setField(write, "fileId", FILE);
            return null;
        }).when(files).insert(any());
    }

    @AfterEach
    void clearSynchronization() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    // ---- 업로드 ----

    @Test
    void uploadStoresUnderUuidKeyAndRecordsMetadata() {
        var upload = new MockMultipartFile("file", "C:\\fakepath\\바다 사진.JPG", "application/x-evil",
                ImageSamples.jpegWithGps(6));

        FileUploadResponse response = service.upload(OWNER, FileDomainType.LOCAL_POST, upload);

        ArgumentCaptor<FileWrite> saved = ArgumentCaptor.forClass(FileWrite.class);
        verify(files).insert(saved.capture());
        FileWrite write = saved.getValue();
        long size = ImageMetadata.strip(ImageSamples.jpegWithGps(6)).length;
        assertThat(size).isLessThan(upload.getSize());
        assertThat(write.getUploaderId()).isEqualTo(OWNER);
        assertThat(write.getOriginalName()).isEqualTo("바다 사진.JPG");
        assertThat(write.getStoredName()).matches("[0-9a-f-]{36}\\.jpg");
        assertThat(write.getStoragePath()).matches("local_post/\\d{4}/\\d{2}/" + write.getStoredName());
        assertThat(write.getContentType()).isEqualTo("image/jpeg");
        assertThat(write.getFileSize()).isEqualTo(size);
        verify(storage).store(eq(write.getStoragePath()), any());

        assertThat(response.getFileId()).isEqualTo("100");
        assertThat(response.getDomainType()).isEqualTo("LOCAL_POST");
        assertThat(response.getOriginalName()).isEqualTo("바다 사진.JPG");
        assertThat(response.getContentType()).isEqualTo("image/jpeg");
        assertThat(response.getFileSize()).isEqualTo(size);
    }

    @Test
    void uploadRejectsEmptyMissingWrongTypeAndOversizedFiles() {
        assertError(() -> service.upload(OWNER, FileDomainType.CHAT,
                new MockMultipartFile("file", "a.png", "image/png", new byte[0])), ErrorCode.EMPTY_FILE);
        assertError(() -> service.upload(OWNER, FileDomainType.CHAT, null), ErrorCode.INVALID_REQUEST);
        assertError(() -> service.upload(OWNER, FileDomainType.LOCAL_POST,
                new MockMultipartFile("file", "a.pdf", "application/pdf", new byte[1])), ErrorCode.UNSUPPORTED_FILE_TYPE);
        assertError(() -> service.upload(OWNER, FileDomainType.CHAT,
                new MockMultipartFile("file", "noext", "text/plain", new byte[1])), ErrorCode.UNSUPPORTED_FILE_TYPE);
        assertError(() -> service.upload(OWNER, FileDomainType.CHAT,
                new MockMultipartFile("file", "big.zip", "application/zip", new byte[(int) FileService.MAX_FILE_SIZE + 1])),
                ErrorCode.PAYLOAD_TOO_LARGE);
        verifyNoInteractions(storage);
        verify(files, never()).insert(any());
    }

    @Test
    void storedFileIsDeletedWhenTheRecordCannotBeSaved() {
        var failure = new DataIntegrityViolationException("uploader is gone");
        doThrow(failure).when(files).insert(any());
        ArgumentCaptor<String> key = ArgumentCaptor.forClass(String.class);

        assertThatThrownBy(() -> service.upload(OWNER, FileDomainType.CHAT,
                new MockMultipartFile("file", "a.txt", "text/plain", new byte[3]))).isSameAs(failure);

        verify(storage).store(key.capture(), any());
        verify(storage).delete(key.getValue());
    }

    @Test
    void storedFileIsKeptWhenTheRecordIsSaved() {
        service.upload(OWNER, FileDomainType.CHAT, new MockMultipartFile("file", "a.txt", "text/plain", new byte[3]));

        verify(storage, never()).delete(anyString());
    }

    /** 디스크에 쓰는 동안 DB 연결을 잡지 않습니다. */
    @Test
    void uploadRunsWithoutATransaction() throws Exception {
        assertThat(FileService.class.getMethod("upload", long.class, FileDomainType.class, MultipartFile.class)
                .isAnnotationPresent(Transactional.class)).isFalse();
        assertThat(FileService.class.isAnnotationPresent(Transactional.class)).isFalse();
    }

    @Test
    void onlyFourPhotosAreProcessedAtOnceAndFailuresGiveTheirTurnBack() throws Exception {
        for (int i = 0; i < 5; i++) {
            assertError(() -> service.upload(OWNER, FileDomainType.CHAT,
                    new MockMultipartFile("file", "a.png", null, new byte[] {1})), ErrorCode.UNSUPPORTED_FILE_TYPE);
        }
        var running = new AtomicInteger();
        var most = new AtomicInteger();
        doAnswer(invocation -> {
            most.accumulateAndGet(running.incrementAndGet(), Math::max);
            Thread.sleep(50);
            running.decrementAndGet();
            return null;
        }).when(storage).store(anyString(), any());

        try (var threads = Executors.newFixedThreadPool(12)) {
            var uploads = IntStream.range(0, 12).mapToObj(i -> threads.submit(() -> service.upload(OWNER,
                    FileDomainType.CHAT, new MockMultipartFile("file", "a.png", null, ImageSamples.plain("png")))))
                    .toList();
            for (var upload : uploads) {
                upload.get(10, TimeUnit.SECONDS);
            }
        }

        assertThat(most).hasValue(4);
    }

    // ---- 다운로드 권한 ----

    @Test
    void uploaderCanDownloadOwnFile() {
        when(files.findById(FILE)).thenReturn(Optional.of(file(OWNER, FileDomainType.CHAT, null)));
        var resource = new ByteArrayResource(new byte[] {1, 2});
        when(storage.load("chat/2026/12/x.pdf")).thenReturn(resource);

        FileDownload download = service.download(OWNER, FILE);

        assertThat(download.getResource()).isSameAs(resource);
        assertThat(download.getOriginalName()).isEqualTo("보고서.pdf");
        assertThat(download.getContentType()).isEqualTo("application/pdf");
    }

    @Test
    void otherMemberAnonymousPendingAndMissingAllLookNotFound() {
        when(files.findById(FILE)).thenReturn(Optional.of(file(OWNER, FileDomainType.LOCAL_POST, null)));
        assertError(() -> service.download(OTHER, FILE), ErrorCode.FILE_NOT_FOUND);
        assertError(() -> service.download(null, FILE), ErrorCode.FILE_NOT_FOUND);

        when(files.findById(FILE)).thenReturn(Optional.of(file(OWNER, FileDomainType.CHAT, LocalDateTime.now())));
        assertError(() -> service.download(OWNER, FILE), ErrorCode.FILE_NOT_FOUND);

        when(files.findById(FILE)).thenReturn(Optional.of(file(null, FileDomainType.CHAT, null)));
        assertError(() -> service.download(OWNER, FILE), ErrorCode.FILE_NOT_FOUND);

        when(files.findById(FILE)).thenReturn(Optional.empty());
        assertError(() -> service.download(OWNER, FILE), ErrorCode.FILE_NOT_FOUND);
        verifyNoInteractions(storage);
    }

    @Test
    void missingDiskFileLooksNotFound() {
        when(files.findById(FILE)).thenReturn(Optional.of(file(OWNER, FileDomainType.CHAT, null)));
        when(storage.load(anyString())).thenThrow(new UncheckedIOException(new NoSuchFileException("x")));

        assertError(() -> service.download(OWNER, FILE), ErrorCode.FILE_NOT_FOUND);
    }

    @Test
    void chatRoomParticipantCanDownloadChatAttachmentButUnattachedLocalPostPhotoIsNotShared() {
        var resource = new ByteArrayResource(new byte[] {1});
        when(storage.load(anyString())).thenReturn(resource);
        when(files.existsChatParticipantAccess(FILE, OTHER)).thenReturn(true);

        // 업로더가 탈퇴해 uploader_id가 NULL이어도 메시지가 있는 방의 참여자는 받을 수 있습니다.
        when(files.findById(FILE)).thenReturn(Optional.of(file(null, FileDomainType.CHAT, null)));
        assertThat(service.download(OTHER, FILE).getResource()).isSameAs(resource);
        assertError(() -> service.download(null, FILE), ErrorCode.FILE_NOT_FOUND);

        when(files.findById(FILE)).thenReturn(Optional.of(file(OWNER, FileDomainType.LOCAL_POST, null)));
        assertError(() -> service.download(OTHER, FILE), ErrorCode.FILE_NOT_FOUND);
    }

    @Test
    void anyoneCanDownloadPhotoOfPublicLocalPostUnlessPendingDelete() {
        var resource = new ByteArrayResource(new byte[] {1});
        when(storage.load(anyString())).thenReturn(resource);
        when(files.existsPublicLocalPostImage(FILE)).thenReturn(true);

        when(files.findById(FILE)).thenReturn(Optional.of(file(OWNER, FileDomainType.LOCAL_POST, null)));
        assertThat(service.download(OTHER, FILE).getResource()).isSameAs(resource);
        assertThat(service.download(null, FILE).getResource()).isSameAs(resource);

        when(files.findById(FILE)).thenReturn(Optional.of(file(OWNER, FileDomainType.LOCAL_POST, LocalDateTime.now())));
        assertError(() -> service.download(null, FILE), ErrorCode.FILE_NOT_FOUND);
    }

    @Test
    void anyoneCanDownloadPhotoOfPublicGuideRecruit() {
        var resource = new ByteArrayResource(new byte[] {1});
        when(storage.load(anyString())).thenReturn(resource);
        when(files.findById(FILE)).thenReturn(Optional.of(file(OWNER, FileDomainType.GUIDE_RECRUIT, null)));
        assertThat(service.download(OWNER, FILE).getResource()).isSameAs(resource);
        assertError(() -> service.download(null, FILE), ErrorCode.FILE_NOT_FOUND);

        when(files.existsPublicGuideRecruitImage(FILE)).thenReturn(true);
        assertThat(service.download(OTHER, FILE).getResource()).isSameAs(resource);
        assertThat(service.download(null, FILE).getResource()).isSameAs(resource);
    }

    @Test
    void domainWithoutPolicyIsDenied() {
        var onlyChat = new FileService(files, storage, mock(FileCleanupService.class), List.of(new ChatFileAccessPolicy(files)));
        when(files.findById(FILE)).thenReturn(Optional.of(file(OWNER, FileDomainType.LOCAL_POST, null)));

        assertError(() -> onlyChat.download(OWNER, FILE), ErrorCode.FILE_NOT_FOUND);
    }

    @Test
    void duplicatePolicyForSameDomainFailsFast() {
        assertThatThrownBy(() -> new FileService(files, storage, mock(FileCleanupService.class),
                List.of(new ChatFileAccessPolicy(files), new ChatFileAccessPolicy(files))))
                .isInstanceOf(IllegalStateException.class);
    }

    // ---- 다른 기능에서 쓰는 확인 ----

    @Test
    void requireUsableReturnsFilesInRequestOrder() {
        StoredFile first = file(101L, OWNER, FileDomainType.LOCAL_POST, null);
        StoredFile second = file(102L, OWNER, FileDomainType.LOCAL_POST, null);
        when(files.findByIdsForUpdate(List.of(102L, 101L))).thenReturn(List.of(first, second));

        assertThat(service.requireUsable(List.of(102L, 101L), OWNER, FileDomainType.LOCAL_POST))
                .containsExactly(second, first);
        assertThat(service.requireUsable(List.of(), OWNER, FileDomainType.LOCAL_POST)).isEmpty();
    }

    @Test
    void requireUsableRejectsOthersWrongDomainPendingMissingAndDuplicates() {
        when(files.findByIdsForUpdate(List.of(FILE))).thenReturn(List.of(file(OWNER, FileDomainType.CHAT, null)));
        assertError(() -> service.requireUsable(FILE, OTHER, FileDomainType.CHAT), ErrorCode.FILE_NOT_FOUND);
        assertError(() -> service.requireUsable(FILE, OWNER, FileDomainType.LOCAL_POST), ErrorCode.FILE_NOT_FOUND);
        assertThat(service.requireUsable(FILE, OWNER, FileDomainType.CHAT).getFileId()).isEqualTo(FILE);

        when(files.findByIdsForUpdate(List.of(FILE)))
                .thenReturn(List.of(file(OWNER, FileDomainType.CHAT, LocalDateTime.now())));
        assertError(() -> service.requireUsable(FILE, OWNER, FileDomainType.CHAT), ErrorCode.FILE_NOT_FOUND);

        when(files.findByIdsForUpdate(List.of(FILE))).thenReturn(List.of());
        assertError(() -> service.requireUsable(FILE, OWNER, FileDomainType.CHAT), ErrorCode.FILE_NOT_FOUND);

        assertError(() -> service.requireUsable(List.of(FILE, FILE), OWNER, FileDomainType.CHAT),
                ErrorCode.INVALID_REQUEST);
    }

    // ---- 삭제 대기 → 커밋 후 디스크 삭제 ----

    @Test
    void markedFilesAreDeletedFromDiskOnlyAfterCommit() {
        TransactionSynchronizationManager.initSynchronization();
        StoredFile target = file(OWNER, FileDomainType.LOCAL_POST, null);
        when(files.findByIdsForUpdate(List.of(FILE))).thenReturn(List.of(target));
        when(files.deletePending(FILE)).thenReturn(1);

        assertThat(service.markForDeletion(List.of(FILE, FILE))).isEqualTo(1);

        verify(files).markPendingDelete(List.of(FILE));
        verify(storage, never()).delete(anyString());
        verify(files, never()).deletePending(anyLong());

        synchronizations().forEach(TransactionSynchronization::afterCommit);

        verify(storage).delete(target.getStoragePath());
        verify(files).deletePending(FILE);
    }

    @Test
    void rolledBackMarkDeletesNothing() {
        TransactionSynchronizationManager.initSynchronization();
        when(files.findByUploaderForUpdate(OWNER, FileDomainType.LOCAL_POST))
                .thenReturn(List.of(file(OWNER, FileDomainType.LOCAL_POST, null)));

        assertThat(service.markForDeletionByUploader(OWNER, FileDomainType.LOCAL_POST)).isEqualTo(1);
        synchronizations().forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));

        verify(files).markPendingDelete(List.of(FILE));
        verifyNoInteractions(storage);
        verify(files, never()).deletePending(anyLong());
    }

    @Test
    void diskDeleteFailureKeepsRowForRetry() {
        TransactionSynchronizationManager.initSynchronization();
        StoredFile target = file(OWNER, FileDomainType.CHAT, null);
        when(files.findByIdsForUpdate(List.of(FILE))).thenReturn(List.of(target));
        doThrow(new UncheckedIOException(new IOException("disk busy"))).when(storage).delete(anyString());

        service.markForDeletion(List.of(FILE));
        synchronizations().forEach(TransactionSynchronization::afterCommit);

        verify(storage).delete(target.getStoragePath());
        verify(files, never()).deletePending(anyLong());
    }

    @Test
    void nothingToMarkDoesNotTouchStorage() {
        assertThat(service.markForDeletion(List.of())).isZero();
        when(files.findByIdsForUpdate(List.of(FILE))).thenReturn(List.of());
        assertThat(service.markForDeletion(List.of(FILE))).isZero();
        verify(files, never()).markPendingDelete(any());
        verifyNoInteractions(storage);
    }

    private static List<TransactionSynchronization> synchronizations() {
        return TransactionSynchronizationManager.getSynchronizations();
    }

    private static StoredFile file(Long uploaderId, FileDomainType domainType, LocalDateTime pendingDeleteAt) {
        return file(FILE, uploaderId, domainType, pendingDeleteAt);
    }

    private static StoredFile file(long fileId, Long uploaderId, FileDomainType domainType,
                                   LocalDateTime pendingDeleteAt) {
        return new StoredFile(fileId, uploaderId, domainType, "보고서.pdf", "x.pdf", "chat/2026/12/x.pdf",
                "application/pdf", 2, LocalDateTime.now(), pendingDeleteAt);
    }

    private static void assertError(Runnable call, ErrorCode expected) {
        assertThatThrownBy(call::run)
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(expected);
    }
}
