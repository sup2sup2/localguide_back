package com.masil.file.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.management.BufferPoolMXBean;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Executors;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

import com.masil.file.ImageSamples;
import com.masil.file.dao.FileDao;
import com.masil.file.domain.FileDomainType;
import com.masil.file.dto.FileUploadResponse;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;

/** 큰 파일을 디스크의 임시 파일(실제 업로드와 같은 모양)에서 읽어 디스크에 저장할 때의 메모리와 내용을 봅니다. */
class UploadMemoryTest {
    @TempDir
    Path folder;

    private FileDao files;
    private FileService service;

    @BeforeEach
    void setUp() {
        files = mock(FileDao.class);
        service = new FileService(files, new LocalFileStorageService(folder.resolve("uploads").toString()),
                mock(FileCleanupService.class), List.of());
        doAnswer(invocation -> {
            ReflectionTestUtils.setField(invocation.<Object>getArgument(0), "fileId", 1L);
            return null;
        }).when(files).insert(any());
    }

    /** 파일 채널은 한 번에 읽고 쓴 크기만큼의 직접 버퍼를 스레드마다 남깁니다. 요청 스레드가 많으면 직접 메모리가 모자랍니다. */
    @ParameterizedTest
    @ValueSource(strings = {"a.png", "a.zip"})
    void aBigUploadLeavesNoBigDirectBufferOnItsThread(String name) throws Exception {
        byte[] content = png((int) FileService.MAX_FILE_SIZE);
        MockMultipartFile upload = onDisk(name, content);

        long left;
        try (var thread = Executors.newSingleThreadExecutor()) {
            left = thread.submit(() -> {
                long before = directMemory();
                service.upload(1, FileDomainType.CHAT, upload);
                return directMemory() - before;
            }).get();
        }

        assertThat(left).isLessThan(1024 * 1024);
        assertThat(stored()).hasSize(1).allSatisfy(path -> assertThat(path).hasBinaryContent(content));
    }

    @Test
    void aPhotoOfExactlyTheLimitIsStoredAndOneByteMoreIsRejected() throws Exception {
        FileUploadResponse response = service.upload(1, FileDomainType.CHAT,
                onDisk("a.png", png((int) FileService.MAX_FILE_SIZE)));
        assertThat(response.getFileSize()).isEqualTo(FileService.MAX_FILE_SIZE);

        MockMultipartFile big = onDisk("a.png", png((int) FileService.MAX_FILE_SIZE + 1));
        assertThatThrownBy(() -> service.upload(1, FileDomainType.CHAT, big))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.PAYLOAD_TOO_LARGE));
        assertThat(stored()).hasSize(1);
    }

    /** 요청이 알린 크기는 믿지 않고 실제 내용을 끝까지 읽습니다. */
    @ParameterizedTest
    @ValueSource(longs = {1, 5_000_000})
    void aWrongDeclaredSizeDoesNotChangeWhatIsStored(long declared) throws Exception {
        byte[] content = png(300_000);
        var upload = new MockMultipartFile("file", "a.png", null, content) {
            @Override
            public long getSize() {
                return declared;
            }
        };

        assertThat(service.upload(1, FileDomainType.CHAT, upload).getFileSize()).isEqualTo(content.length);
        assertThat(stored()).hasSize(1).allSatisfy(path -> assertThat(path).hasBinaryContent(content));
    }

    @Test
    void aPhotoThatBreaksWhileReadingIsNotStoredAndGivesItsTurnBack() throws Exception {
        var broken = new IOException("reset");
        var upload = new MockMultipartFile("file", "a.png", null, png(300_000)) {
            @Override
            public InputStream getInputStream() throws IOException {
                return new FilterInputStream(super.getInputStream()) {
                    @Override
                    public int read(byte[] to, int at, int length) throws IOException {
                        if (in.available() < 200_000) {
                            throw broken;
                        }
                        return super.read(to, at, length);
                    }
                };
            }
        };

        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> service.upload(1, FileDomainType.CHAT, upload))
                    .isInstanceOf(UncheckedIOException.class).hasCause(broken);
        }

        assertThat(stored()).isEmpty();
        verify(files, never()).insert(any());
        service.upload(1, FileDomainType.CHAT, new MockMultipartFile("file", "a.png", null, png(100)));
    }

    private MockMultipartFile onDisk(String name, byte[] content) throws IOException {
        Path temp = Files.write(folder.resolve("request.tmp"), content);
        return new MockMultipartFile("file", name, null, content) {
            @Override
            public InputStream getInputStream() throws IOException {
                return Files.newInputStream(temp);
            }
        };
    }

    private List<Path> stored() throws IOException {
        Path uploads = folder.resolve("uploads");
        if (!Files.exists(uploads)) {
            return List.of();
        }
        try (Stream<Path> paths = Files.walk(uploads)) {
            return paths.filter(Files::isRegularFile).toList();
        }
    }

    private static long directMemory() {
        return ManagementFactory.getPlatformMXBeans(BufferPoolMXBean.class).stream()
                .filter(pool -> pool.getName().equals("direct")).findFirst().orElseThrow().getMemoryUsed();
    }

    /** 지울 메타데이터가 없어 그대로 저장되는, 크기가 정확히 size인 PNG입니다. */
    private static byte[] png(int size) {
        byte[] header = new byte[13];
        header[3] = 16;
        header[7] = 8;
        header[8] = 8;
        header[9] = 2;
        byte[] signature = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};
        // 서명 8바이트와 청크 셋의 길이·종류·CRC(12바이트씩), IHDR 13바이트를 뺀 나머지가 화소입니다.
        byte[] pixels = new byte[Math.max(0, size - 8 - 3 * 12 - 13)];
        new Random(1).nextBytes(pixels);
        return ImageSamples.concat(signature, ImageSamples.pngChunk("IHDR", header),
                ImageSamples.pngChunk("IDAT", pixels), ImageSamples.pngChunk("IEND", new byte[0]));
    }
}
