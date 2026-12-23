package com.masil.file.service;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Semaphore;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import com.masil.file.dao.FileDao;
import com.masil.file.domain.FileDomainType;
import com.masil.file.domain.StoredFile;
import com.masil.file.dto.FileDownload;
import com.masil.file.dto.FileUploadResponse;
import com.masil.file.dto.FileWrite;
import com.masil.global.dao.DeadlockRetry;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;

import lombok.extern.slf4j.Slf4j;

/**
 * 파일 업로드·권한 다운로드(F801)와 다른 기능이 쓰는 파일 공통 기능입니다.
 *
 * <p>다른 기능(추천 사진, 채팅, 회원 탈퇴)에서 쓰는 공개 메서드:
 * <ul>
 *   <li>{@link #findFile(long)}: 메타데이터 조회</li>
 *   <li>{@link #requireUsable(long, long, FileDomainType)}, {@link #requireUsable(List, long, FileDomainType)}:
 *       글·메시지에 붙이기 전에 쓸 수 있는 파일인지 확인</li>
 *   <li>{@link #markForDeletion(Collection)}, {@link #markForDeletionByUploader(long, FileDomainType)}:
 *       삭제 대기 표시 후 커밋되면 디스크·행 정리</li>
 * </ul>
 *
 * <p>남의 파일·삭제 대기 파일·없는 파일은 있는지조차 알리지 않도록 모두 404 FILE_NOT_FOUND입니다.
 */
@Slf4j
@Service
public class FileService {
    static final long MAX_FILE_SIZE = 10L * 1024 * 1024;
    /** 사진 하나가 메모리를 크기의 세 배쯤 쓰므로 서버 전체에서 한 번에 처리하는 수를 제한합니다. 나머지는 차례를 기다립니다. */
    private static final Semaphore IMAGE_SLOTS = new Semaphore(4, true);

    private final FileDao files;
    private final FileStorageService storage;
    private final FileCleanupService cleanup;
    private final Map<FileDomainType, FileAccessPolicy> policies = new EnumMap<>(FileDomainType.class);

    /** policies는 domainType별 다운로드 권한 규칙 빈 목록입니다. 같은 domainType이 둘이면 시작하지 않습니다. */
    public FileService(FileDao files, FileStorageService storage, FileCleanupService cleanup,
                       List<FileAccessPolicy> policies) {
        this.files = files;
        this.storage = storage;
        this.cleanup = cleanup;
        for (FileAccessPolicy policy : policies) {
            if (this.policies.put(policy.domainType(), policy) != null) {
                throw new IllegalStateException("Duplicate file access policy: " + policy.domainType());
            }
        }
    }

    // ---- API ----

    /**
     * 파일을 검증해 저장하고 메타데이터를 기록합니다. 확장자는 domainType별 허용 목록, 크기는 파일당 10MB입니다.
     * 이미지는 촬영 위치 같은 메타데이터를 지워 저장하므로({@link ImageMetadata}) fileSize가 올린 크기와 다를 수 있습니다.
     * 읽을 수 없는 이미지는 UNSUPPORTED_FILE_TYPE입니다.
     * 디스크에 쓰는 동안 DB 연결을 잡지 않도록 트랜잭션 없이 돌고, DB 기록이 실패하면 저장한 디스크 파일을 지웁니다.
     */
    public FileUploadResponse upload(long uploaderId, FileDomainType domainType, MultipartFile file) {
        if (domainType == null || file == null) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
        if (file.isEmpty()) {
            throw new BusinessException(ErrorCode.EMPTY_FILE);
        }
        if (file.getSize() > MAX_FILE_SIZE) {
            throw new BusinessException(ErrorCode.PAYLOAD_TOO_LARGE);
        }
        String originalName = FileNames.clean(file.getOriginalFilename());
        String extension = FileNames.extension(originalName, domainType);
        String storedName = UUID.randomUUID() + "." + extension;
        YearMonth month = YearMonth.now();
        String key = "%s/%04d/%02d/%s".formatted(domainType.name().toLowerCase(Locale.ROOT),
                month.getYear(), month.getMonthValue(), storedName);

        long size = file.getSize();
        try (InputStream content = file.getInputStream()) {
            if (FileNames.isImage(extension)) {
                size = storeImage(key, content);
            } else {
                storage.store(key, content);
            }
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }

        FileWrite write = FileWrite.builder()
                .uploaderId(uploaderId)
                .domainType(domainType)
                .originalName(originalName)
                .storedName(storedName)
                .storagePath(key)
                .contentType(FileNames.contentType(extension))
                .fileSize(size)
                .build();
        try {
            DeadlockRetry.run("File upload", () -> {
                files.insert(write);
                return null;
            });
        } catch (RuntimeException ex) {
            deleteOrphan(key);
            throw ex;
        }
        return new FileUploadResponse(Long.toString(write.getFileId()), domainType.name(), write.getOriginalName(),
                write.getContentType(), write.getFileSize());
    }

    /**
     * 다운로드할 파일을 권한 확인 후 돌려줍니다. viewerId는 로그인하지 않았으면 null입니다.
     * 삭제 대기 파일은 막고, 나머지는 domainType별 {@link FileAccessPolicy}로 확인합니다.
     * 채팅 파일은 사적인 내용이라 공용 PC의 디스크에 남지 않도록 브라우저가 저장하지 못하게 합니다.
     */
    @Transactional(readOnly = true)
    public FileDownload download(Long viewerId, long fileId) {
        StoredFile file = files.findById(fileId).orElseThrow(FileService::notFound);
        FileAccessPolicy policy = policies.get(file.getDomainType());
        if (file.isPendingDelete() || policy == null || !policy.canDownload(file, viewerId)) {
            throw notFound();
        }
        try {
            return new FileDownload(storage.load(file.getStoragePath()), file.getOriginalName(),
                    file.getContentType(), file.getFileSize(),
                    file.getDomainType() == FileDomainType.CHAT ? null : etag(file));
        } catch (UncheckedIOException | IllegalArgumentException ex) {
            log.warn("Stored file is missing. fileId={}, path={}", fileId, file.getStoragePath(), ex);
            throw notFound();
        }
    }

    // ---- 다른 기능에서 쓰는 공개 메서드 ----

    /** 파일 메타데이터를 조회합니다. 삭제 대기 파일도 돌려주므로 필요하면 {@link StoredFile#isPendingDelete()}를 봅니다. */
    @Transactional(readOnly = true)
    public Optional<StoredFile> findFile(long fileId) {
        return files.findById(fileId);
    }

    /**
     * 파일을 ownerId의 domainType 기능에 붙일 수 있는지 확인합니다. 호출한 트랜잭션이 끝날 때까지 행을 잠급니다.
     * 업로더 본인이 아니거나, domainType이 다르거나, 삭제 대기이거나, 없으면 404 FILE_NOT_FOUND입니다.
     */
    @Transactional
    public StoredFile requireUsable(long fileId, long ownerId, FileDomainType domainType) {
        return requireUsable(List.of(fileId), ownerId, domainType).get(0);
    }

    /**
     * 여러 파일을 한 번에 {@link #requireUsable(long, long, FileDomainType)}로 확인하고 요청 순서대로 돌려줍니다.
     * 빈 목록은 빈 목록을 돌려주고, 같은 fileId가 두 번 있으면 400 INVALID_REQUEST입니다.
     */
    @Transactional
    public List<StoredFile> requireUsable(List<Long> fileIds, long ownerId, FileDomainType domainType) {
        // List.of()는 contains(null)에서 예외가 나므로 직접 확인합니다.
        if (fileIds == null || domainType == null || fileIds.stream().anyMatch(Objects::isNull)) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
        if (fileIds.isEmpty()) {
            return List.of();
        }
        if (new HashSet<>(fileIds).size() != fileIds.size()) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
        Map<Long, StoredFile> found = new HashMap<>();
        for (StoredFile file : files.findByIdsForUpdate(fileIds)) {
            found.put(file.getFileId(), file);
        }
        List<StoredFile> result = new ArrayList<>(fileIds.size());
        for (Long fileId : fileIds) {
            StoredFile file = found.get(fileId);
            if (file == null || file.isPendingDelete() || file.getDomainType() != domainType
                    || !file.isUploadedBy(ownerId)) {
                throw notFound();
            }
            result.add(file);
        }
        return result;
    }

    /**
     * 파일들을 삭제 대기로 표시해 바로 다운로드를 막고, 호출한 트랜잭션이 커밋되면 곧 전용 스레드에서 디스크 파일과 행을
     * 지웁니다. 돌아온 때에는 아직 지우는 중일 수 있습니다.
     * 롤백되면 표시도 취소되고 아무것도 지우지 않습니다. 없는 fileId는 건너뜁니다.
     * 디스크 삭제가 실패한 파일은 삭제 대기로 남아 {@link FileCleanupService#retryPendingDeletes()}에서 다시 정리됩니다.
     *
     * @return 삭제 대기로 표시한 파일 수(이미 삭제 대기였던 파일 포함)
     */
    @Transactional
    public int markForDeletion(Collection<Long> fileIds) {
        if (fileIds == null || fileIds.isEmpty()) {
            return 0;
        }
        List<Long> ids = new ArrayList<>(new LinkedHashSet<>(fileIds));
        ids.remove(null);
        if (ids.isEmpty()) {
            return 0;
        }
        return markAndPurge(files.findByIdsForUpdate(ids));
    }

    /**
     * uploaderId가 올린 domainType 파일을 모두 {@link #markForDeletion(Collection)}과 같은 방식으로 삭제 대기로 표시합니다.
     * 회원 탈퇴에서 회원 행을 지우기 전에(uploader_id가 NULL이 되기 전에) 같은 트랜잭션 안에서 부릅니다.
     *
     * <p>CHAT은 남는 메시지가 참조하는 첨부를 보존해야 하므로 이 메서드에 넘기지 않습니다. 탈퇴의 CHAT 파일 정리는
     * {@code ChatWithdrawalService.handleWithdrawal}이 메시지에 붙지 않은 업로드만 골라 {@link #markForDeletion}으로 합니다.
     *
     * @return 삭제 대기로 표시한 파일 수
     */
    @Transactional
    public int markForDeletionByUploader(long uploaderId, FileDomainType domainType) {
        if (domainType == null) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
        return markAndPurge(files.findByUploaderForUpdate(uploaderId, domainType));
    }

    private int markAndPurge(List<StoredFile> targets) {
        if (targets.isEmpty()) {
            return 0;
        }
        files.markPendingDelete(targets.stream().map(StoredFile::getFileId).toList());
        cleanup.purgeAfterCommit(targets);
        return targets.size();
    }

    private long storeImage(String key, InputStream content) throws IOException {
        IMAGE_SLOTS.acquireUninterruptibly();
        try {
            // 디스크 임시 파일의 스트림은 한 번에 읽은 크기만큼 직접 버퍼를 요청 스레드마다 남깁니다. 10MB씩 쌓이지 않게 조금씩 읽습니다.
            byte[] image = ImageMetadata.strip(new BufferedInputStream(content).readAllBytes());
            storage.store(key, new ByteArrayInputStream(image));
            return image.length;
        } finally {
            IMAGE_SLOTS.release();
        }
    }

    private void deleteOrphan(String key) {
        try {
            storage.delete(key);
        } catch (RuntimeException ex) {
            log.warn("Orphan upload could not be deleted. path={}", key, ex);
        }
    }

    /**
     * 파일마다 하나뿐인 저장 이름(UUID)의 해시입니다. DB를 새로 만들면 파일 ID는 다시 쓰이므로 쓰지 않고,
     * 저장 이름은 응답에 드러내지 않습니다.
     */
    private static String etag(StoredFile file) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(file.getStoredName().getBytes(StandardCharsets.UTF_8));
            return "\"" + HexFormat.of().formatHex(hash, 0, 16) + "\"";
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorCode.FILE_NOT_FOUND);
    }
}
