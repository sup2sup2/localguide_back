package com.masil.file.service;

import static com.masil.file.ImageSamples.ascii;
import static com.masil.file.ImageSamples.concat;
import static com.masil.file.ImageSamples.exif;
import static com.masil.file.ImageSamples.insert;
import static com.masil.file.ImageSamples.jpegSegment;
import static com.masil.file.ImageSamples.plain;
import static com.masil.file.ImageSamples.pngChunk;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

import com.masil.file.ImageSamples;
import com.masil.file.dao.FileDao;
import com.masil.file.domain.FileDomainType;
import com.masil.file.dto.FileUploadResponse;
import com.masil.file.dto.FileWrite;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;

/** 올린 이미지에서 촬영 위치 같은 메타데이터만 지우고, 화소·회전·색 프로필·움직임은 그대로 두는지 봅니다. */
class ImageUploadMetadataTest {
    private FileDao files;
    private FileStorageService storage;
    private FileService service;
    private byte[] stored;

    @BeforeEach
    void setUp() {
        files = mock(FileDao.class);
        storage = mock(FileStorageService.class);
        service = new FileService(files, storage, mock(FileCleanupService.class), List.of());
        doAnswer(invocation -> {
            FileWrite write = invocation.getArgument(0);
            ReflectionTestUtils.setField(write, "fileId", 1L);
            return null;
        }).when(files).insert(any());
        doAnswer(invocation -> {
            stored = invocation.getArgument(1, InputStream.class).readAllBytes();
            return null;
        }).when(storage).store(anyString(), any());
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 3, 6, 8})
    void jpegLosesMetadataButKeepsPixelsOrientationAndColor(int orientation) throws Exception {
        byte[] original = plain("jpg");
        byte[] icc = jpegSegment(0xE2, ascii("ICC_PROFILE\0\1\1fake-profile"));
        byte[] adobe = jpegSegment(0xEE, ascii("Adobe\0\144\0\0\0\0\1"));
        byte[] dirty = concat(insert(original, 2,
                jpegSegment(0xE1, concat(ascii("Exif\0\0"), exif(orientation, ByteOrder.LITTLE_ENDIAN))),
                jpegSegment(0xE1, ascii("http://ns.adobe.com/xap/1.0/\0<x>SECRET</x>")), icc, adobe,
                jpegSegment(0xE2, ascii("MPF\0SECRET")), jpegSegment(0xED, ascii("Photoshop 3.0\0SECRET")),
                jpegSegment(0xEB, ascii("JP SECRET")), jpegSegment(0xFE, ascii("SECRET"))),
                // MPF 보조 사진처럼 끝난 뒤에 붙은 사진에도 위치가 들어 있습니다.
                ImageSamples.jpegWithGps(orientation));

        upload("사진.JPG", dirty);

        assertClean();
        assertThat(indexOf(stored, icc)).isPositive();
        assertThat(indexOf(stored, adobe)).isPositive();
        assertThat(jpegOrientation(stored)).isEqualTo(orientation);
        assertSamePixels(stored, insert(original, 2, adobe));
    }

    @Test
    void bigEndianOrientationIsKeptAndBrokenExifIsDropped() throws Exception {
        byte[] original = plain("jpg");
        upload("a.jpg", insert(original, 2, jpegSegment(0xE1, concat(ascii("Exif\0\0"),
                exif(6, ByteOrder.BIG_ENDIAN)))));
        assertClean();
        assertThat(jpegOrientation(stored)).isEqualTo(6);

        byte[] broken = Arrays.copyOf(exif(6, ByteOrder.BIG_ENDIAN), 20);
        upload("a.jpg", insert(original, 2, jpegSegment(0xE1, concat(ascii("Exif\0\0"), broken))));
        assertThat(jpegOrientation(stored)).isEqualTo(1);
        assertSamePixels(stored, original);
    }

    /** 점진식 JPEG은 스캔 사이에도 세그먼트가 있습니다. */
    @Test
    void progressiveJpegIsCleanedBetweenScans() throws Exception {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpg").next();
        ImageWriteParam param = writer.getDefaultWriteParam();
        param.setProgressiveMode(ImageWriteParam.MODE_DEFAULT);
        var out = new ByteArrayOutputStream();
        writer.setOutput(ImageIO.createImageOutputStream(out));
        writer.write(null, new IIOImage(ImageIO.read(new ByteArrayInputStream(plain("png"))), null, null), param);
        ((javax.imageio.stream.ImageOutputStream) writer.getOutput()).flush();
        byte[] original = out.toByteArray();
        int secondScan = original.length;
        for (int i = original.length - 2; i > 0; i--) {
            if ((original[i] & 0xFF) == 0xFF && (original[i + 1] & 0xFF) == 0xDA) {
                secondScan = i;
                break;
            }
        }

        upload("a.jpeg", insert(original, secondScan, jpegSegment(0xFE, ascii("SECRET"))));

        assertThat(stored).isEqualTo(original);
    }

    @Test
    void pngLosesMetadataButKeepsPixelsOrientationColorAndAnimation() throws Exception {
        byte[] original = plain("png");
        byte[] color = pngChunk("gAMA", new byte[] {0, 0, (byte) 0xB1, (byte) 0x8F});
        byte[] animation = pngChunk("acTL", new byte[] {0, 0, 0, 1, 0, 0, 0, 0});
        byte[] orientation = pngChunk("eXIf", exif(6, ByteOrder.BIG_ENDIAN));
        byte[] dirty = concat(insert(original, 33, color, animation, orientation,
                pngChunk("tEXt", ascii("Comment\0SECRET")), pngChunk("zTXt", ascii("a\0\0SECRET")),
                pngChunk("iTXt", ascii("XML:com.adobe.xmp\0\0\0\0\0SECRET")), pngChunk("tIME", new byte[7]),
                pngChunk("prVt", ascii("SECRET"))), ascii("SECRET"));

        upload("a.png", dirty);

        assertClean();
        assertThat(indexOf(stored, color)).isPositive();
        assertThat(indexOf(stored, animation)).isPositive();
        int exif = indexOf(stored, ascii("eXIf"));
        assertThat(tiffOrientation(stored, exif + 4)).isEqualTo(6);
        assertThat(indexOf(stored, ascii("tIME"))).isNegative();
        assertSamePixels(stored, original);
    }

    @Test
    void gifLosesCommentsAndXmpButKeepsFramesAndLoop() throws Exception {
        byte[] original = animatedGif();
        int firstExtension = indexOf(original, new byte[] {0x21, (byte) 0xF9});
        byte[] loop = concat(new byte[] {0x21, (byte) 0xFF, 11}, ascii("NETSCAPE2.0"), new byte[] {3, 1, 0, 0, 0});
        byte[] xmp = concat(new byte[] {0x21, (byte) 0xFF, 11}, ascii("XMP DataXMP"), new byte[] {6}, ascii("SECRET"),
                new byte[] {0});
        byte[] comment = concat(new byte[] {0x21, (byte) 0xFE, 6}, ascii("SECRET"), new byte[] {0});

        upload("a.gif", concat(insert(original, firstExtension, xmp, loop, comment), ascii("SECRET")));

        assertClean();
        assertThat(stored).isEqualTo(insert(original, firstExtension, loop));
        var reader = ImageIO.getImageReadersByFormatName("gif").next();
        reader.setInput(ImageIO.createImageInputStream(new ByteArrayInputStream(stored)));
        assertThat(reader.getNumImages(true)).isEqualTo(2);
    }

    @Test
    void webpLosesMetadataButKeepsImageOrientationColorAndAnimation() {
        upload("a.webp", ImageSamples.WEBP);
        assertClean();
        assertThat(indexOf(stored, ascii("XMP "))).isNegative();
        assertThat(indexOf(stored, ascii("FAKEICCPROFILE00"))).isPositive();
        assertThat(tiffOrientation(stored, indexOf(stored, ascii("EXIF")) + 8)).isEqualTo(6);
        // VP8X 표시: 색 프로필 0x20 + EXIF 0x08. XMP(0x04)는 꺼집니다.
        assertThat(stored[20]).isEqualTo((byte) 0x28);
        assertThat(ByteBuffer.wrap(stored).order(ByteOrder.LITTLE_ENDIAN).getInt(4)).isEqualTo(stored.length - 8);
        int image = indexOf(ImageSamples.WEBP, ascii("VP8 "));
        assertThat(indexOf(stored, Arrays.copyOfRange(ImageSamples.WEBP, image, image + 68))).isPositive();

        upload("a.webp", ImageSamples.ANIMATED_WEBP);
        assertClean();
        assertThat(stored[20]).isEqualTo((byte) 0x0A);
        int animation = indexOf(ImageSamples.ANIMATED_WEBP, ascii("ANIM"));
        int metadata = indexOf(ImageSamples.ANIMATED_WEBP, ascii("EXIF"));
        assertThat(indexOf(stored, Arrays.copyOfRange(ImageSamples.ANIMATED_WEBP, animation, metadata))).isPositive();
        assertThat(tiffOrientation(stored, indexOf(stored, ascii("EXIF")) + 8)).isEqualTo(6);
    }

    @ParameterizedTest
    @MethodSource("cleanImages")
    void imagesWithoutMetadataAreStoredAsTheyAre(String name, byte[] image) {
        upload(name, image);
        assertThat(stored).isEqualTo(image);
    }

    static Stream<Arguments> cleanImages() throws IOException {
        return Stream.of(
                Arguments.of("a.jpg", plain("jpg")),
                Arguments.of("a.png", plain("png")),
                Arguments.of("a.gif", animatedGif()),
                Arguments.of("a.webp", ImageSamples.SIMPLE_WEBP));
    }

    /** 확장자와 실제 형식이 달라도 실제 형식으로 지웁니다. */
    @Test
    void realFormatDecidesHowMetadataIsRemoved() {
        upload("a.png", ImageSamples.jpegWithGps(6));
        assertClean();
    }

    @ParameterizedTest
    @MethodSource("brokenImages")
    void imagesThatCannotBeReadAreRejectedAndNotStored(byte[] image) {
        for (FileDomainType type : FileDomainType.values()) {
            assertThatThrownBy(() -> service.upload(1L, type, new MockMultipartFile("file", "a.jpg", null, image)))
                    .isInstanceOfSatisfying(BusinessException.class,
                            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.UNSUPPORTED_FILE_TYPE));
        }
        verify(storage, never()).store(anyString(), any());
        verify(files, never()).insert(any());
    }

    static Stream<byte[]> brokenImages() {
        byte[] jpeg = ImageSamples.jpegWithGps(6);
        byte[] png = insert(plain("png"), 33, pngChunk("eXIf", exif(6, ByteOrder.BIG_ENDIAN)));
        return Stream.of(ascii("not an image"), new byte[] {(byte) 0xFF}, ascii("ftypheic SECRET"),
                Arrays.copyOf(jpeg, 60), Arrays.copyOf(jpeg, 200),
                Arrays.copyOf(png, 60), Arrays.copyOf(png, png.length - 12),
                insert(plain("png"), 33, new byte[] {(byte) 0xFF, 0, 0, 0}, ascii("eXIfSECRET")),
                insert(plain("png"), 33, pngChunk("SEcR", ascii("SECRET"))),
                Arrays.copyOf(plain("gif"), 40), concat(ascii("GIF89a"), new byte[7], new byte[] {0x3B}),
                Arrays.copyOf(ImageSamples.WEBP, 40), Arrays.copyOf(ImageSamples.WEBP, 200),
                concat(Arrays.copyOf(ImageSamples.WEBP, 16), new byte[] {-1, -1, -1, 127}, ascii("SECRET")));
    }

    /** 이미지가 아닌 채팅 첨부는 바꾸지 않습니다. */
    @Test
    void otherChatFilesAreNotChanged() {
        byte[] jpeg = ImageSamples.jpegWithGps(6);
        service.upload(1L, FileDomainType.CHAT, new MockMultipartFile("file", "사진 묶음.zip", null, jpeg));
        assertThat(stored).isEqualTo(jpeg);
    }

    private void upload(String name, byte[] image) {
        FileUploadResponse response = service.upload(1L, FileDomainType.LOCAL_POST,
                new MockMultipartFile("file", name, null, image));
        ArgumentCaptor<FileWrite> saved = ArgumentCaptor.forClass(FileWrite.class);
        verify(files, atLeastOnce()).insert(saved.capture());
        assertThat(saved.getValue().getFileSize()).isEqualTo(stored.length);
        assertThat(response.getFileSize()).isEqualTo(stored.length);
    }

    private void assertClean() {
        assertThat(new String(stored, StandardCharsets.ISO_8859_1)).doesNotContain(ImageSamples.SECRET);
        // GPS IFD를 가리키는 태그(0x8825)도 없습니다. 압축된 화소와 우연히 겹치지 않도록 형식(LONG)까지 봅니다.
        assertThat(indexOf(stored, new byte[] {(byte) 0x88, 0x25, 0, 4})).isNegative();
        assertThat(indexOf(stored, new byte[] {0x25, (byte) 0x88, 4, 0})).isNegative();
    }

    private static void assertSamePixels(byte[] actual, byte[] expected) throws IOException {
        BufferedImage a = ImageIO.read(new ByteArrayInputStream(actual));
        BufferedImage b = ImageIO.read(new ByteArrayInputStream(expected));
        assertThat(a.getRGB(0, 0, a.getWidth(), a.getHeight(), null, 0, a.getWidth()))
                .isEqualTo(b.getRGB(0, 0, b.getWidth(), b.getHeight(), null, 0, b.getWidth()));
    }

    private static int jpegOrientation(byte[] jpeg) {
        int exif = indexOf(jpeg, ascii("Exif\0\0"));
        return exif < 0 ? 1 : tiffOrientation(jpeg, exif + 6);
    }

    /** 항목이 회전값 하나뿐인 EXIF여야 합니다. */
    private static int tiffOrientation(byte[] image, int offset) {
        ByteBuffer tiff = ByteBuffer.wrap(image, offset, image.length - offset).slice();
        tiff.order(tiff.get(0) == 'M' ? ByteOrder.BIG_ENDIAN : ByteOrder.LITTLE_ENDIAN);
        int directory = tiff.getInt(4);
        assertThat(tiff.getShort(directory)).isEqualTo((short) 1);
        assertThat(tiff.getShort(directory + 2)).isEqualTo((short) 0x0112);
        return tiff.getShort(directory + 10);
    }

    private static byte[] animatedGif() throws IOException {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("gif").next();
        var out = new ByteArrayOutputStream();
        try (var output = ImageIO.createImageOutputStream(out)) {
            writer.setOutput(output);
            BufferedImage frame = ImageIO.read(new ByteArrayInputStream(plain("gif")));
            var metadata = writer.getDefaultImageMetadata(ImageTypeSpecifier.createFromRenderedImage(frame), null);
            writer.prepareWriteSequence(null);
            writer.writeToSequence(new IIOImage(frame, null, metadata), null);
            writer.writeToSequence(new IIOImage(frame, null, metadata), null);
            writer.endWriteSequence();
        }
        return out.toByteArray();
    }

    private static int indexOf(byte[] data, byte[] part) {
        return new String(data, StandardCharsets.ISO_8859_1).indexOf(new String(part, StandardCharsets.ISO_8859_1));
    }
}
