package com.masil.file.service;

import static com.masil.file.ImageSamples.ascii;
import static com.masil.file.ImageSamples.concat;
import static com.masil.file.ImageSamples.plain;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.time.Duration;
import java.util.Arrays;
import java.util.Map;
import java.util.Random;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.masil.file.ImageSamples;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;

/** 깨진 이미지와 화소가 지나치게 많은 이미지입니다. 어떤 입력이든 정상 처리나 UNSUPPORTED_FILE_TYPE으로 끝나야 합니다. */
class ImageMetadataRobustnessTest {
    private static final Map<String, byte[]> SAMPLES = Map.of(
            "jpg", ImageSamples.jpegWithGps(6), "png", plain("png"), "gif", plain("gif"),
            "webp", ImageSamples.WEBP, "animatedWebp", ImageSamples.ANIMATED_WEBP, "simpleWebp", ImageSamples.SIMPLE_WEBP);

    @ParameterizedTest
    @ValueSource(strings = {"jpg", "png", "gif", "webp", "animatedWebp", "simpleWebp"})
    void imageCutAtAnyLengthIsHandled(String name) {
        byte[] sample = SAMPLES.get(name);
        assertTimeoutPreemptively(Duration.ofSeconds(20), () -> {
            for (int length = 0; length <= sample.length; length++) {
                assertHandled(Arrays.copyOf(sample, length), name + " cut at " + length);
            }
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"jpg", "png", "gif", "webp", "animatedWebp", "simpleWebp"})
    void imageWithRandomBytesIsHandled(String name) {
        byte[] sample = SAMPLES.get(name);
        // 실패하면 다시 만들 수 있게 씨앗을 고정합니다.
        Random random = new Random(20261223);
        byte[] extremes = {0, 1, 0x7F, (byte) 0x80, (byte) 0xFF};
        assertTimeoutPreemptively(Duration.ofSeconds(30), () -> {
            for (int round = 0; round < 30_000; round++) {
                byte[] broken = sample.clone();
                int changes = 1 + random.nextInt(8);
                for (int i = 0; i < changes; i++) {
                    // 구조가 모인 앞부분을 더 자주 바꿉니다.
                    int at = random.nextInt(random.nextBoolean() ? Math.min(64, broken.length) : broken.length);
                    broken[at] = random.nextBoolean() ? extremes[random.nextInt(extremes.length)]
                            : (byte) random.nextInt(256);
                }
                assertHandled(broken, name + " round " + round);
            }
        });
    }

    // ---- 화소 수 한도 ----

    /** 12,000 x 10,000은 딱 1억 2천만이고, 12,000 x 9,000은 1억 800만 화소 휴대폰 사진입니다. */
    @Test
    void photosUpToTheLimitPassInEveryFormat() {
        for (int height : new int[] {9_000, 10_000}) {
            accepts(jpeg(0xC0, 12_000, height));
            accepts(png(12_000, height));
            accepts(gif(12_000, height, 1, 1));
            accepts(vp8(12_000, height));
            accepts(vp8l(12_000, height));
            accepts(vp8x(12_000, height));
        }
    }

    @Test
    void imagesOverTheLimitAreRefusedInEveryFormat() {
        for (int marker : new int[] {0xC0, 0xC1, 0xC2, 0xC3, 0xC5, 0xC9, 0xCA, 0xCF}) {
            refuses(jpeg(marker, 12_000, 10_001));
        }
        refuses(jpeg(0xC0, 65_535, 65_535));
        refuses(png(12_000, 10_001));
        refuses(png(0x7FFFFFFF, 0x7FFFFFFF));
        // 부호 없이 읽고, 곱이 넘치지 않아야 합니다.
        refuses(png(-1, -1));
        refuses(gif(12_000, 10_001, 1, 1));
        refuses(gif(1, 1, 65_535, 65_535));
        refuses(vp8(12_000, 10_001));
        refuses(vp8l(12_000, 10_001));
        refuses(vp8x(12_000, 10_001));
        refuses(vp8x(16_777_216, 16_777_216));
    }

    /** 장면마다 봅니다. 장면이 많아 합이 한도를 넘는 것은 괜찮습니다. */
    @Test
    void animationIsCheckedFrameByFrame() {
        byte[] oneFrame = gif(12_000, 9_000, 12_000, 9_000);
        byte[] frame = Arrays.copyOfRange(oneFrame, 13, oneFrame.length - 1);
        accepts(concat(Arrays.copyOf(oneFrame, 13), frame, frame, frame, ascii(";")));

        byte[] webp = ImageSamples.ANIMATED_WEBP.clone();
        accepts(webp);
        int secondFrame = lastIndexOf(webp, "ANMF");
        for (int i = 0; i < 6; i++) {
            webp[secondFrame + 8 + 6 + i] = (byte) 0xFF;
        }
        refuses(webp);
    }

    private static void assertHandled(byte[] image, String description) {
        try {
            assertThat(ImageMetadata.strip(image)).as(description).isNotEmpty();
        } catch (BusinessException ex) {
            assertThat(ex.getErrorCode()).as(description).isEqualTo(ErrorCode.UNSUPPORTED_FILE_TYPE);
        } catch (RuntimeException ex) {
            throw new AssertionError(description, ex);
        }
    }

    private static void accepts(byte[] image) {
        assertThatCode(() -> ImageMetadata.strip(image)).doesNotThrowAnyException();
    }

    private static void refuses(byte[] image) {
        assertThatThrownBy(() -> ImageMetadata.strip(image)).isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode()).isEqualTo(ErrorCode.UNSUPPORTED_FILE_TYPE);
    }

    // ---- 실제 이미지의 크기 값만 바꾼 견본 ----

    private static byte[] jpeg(int marker, int width, int height) {
        byte[] image = plain("jpg");
        for (int i = 0; i < image.length - 9; i++) {
            if (image[i] == (byte) 0xFF && image[i + 1] == (byte) 0xC0) {
                image[i + 1] = (byte) marker;
                ByteBuffer.wrap(image).putShort(i + 5, (short) height).putShort(i + 7, (short) width);
                return image;
            }
        }
        throw new IllegalStateException("no SOF0");
    }

    private static byte[] png(int width, int height) {
        byte[] image = plain("png");
        ByteBuffer.wrap(image).putInt(16, width).putInt(20, height);
        return image;
    }

    private static byte[] gif(int width, int height, int frameWidth, int frameHeight) {
        return ByteBuffer.allocate(28).order(ByteOrder.LITTLE_ENDIAN).put(ascii("GIF89a"))
                .putShort((short) width).putShort((short) height).put(new byte[3])
                .put((byte) 0x2C).putInt(0).putShort((short) frameWidth).putShort((short) frameHeight).put((byte) 0)
                .put(new byte[] {2, 1, 0, 0}).put((byte) 0x3B).array();
    }

    private static byte[] vp8(int width, int height) {
        return webp("VP8 ", ByteBuffer.allocate(10).order(ByteOrder.LITTLE_ENDIAN).put(new byte[3])
                .put(new byte[] {(byte) 0x9D, 1, 0x2A})
                // 위 2비트는 크기가 아니라 확대 방식입니다.
                .putShort((short) (width | 0x4000)).putShort((short) (height | 0x4000)).array());
    }

    private static byte[] vp8l(int width, int height) {
        return webp("VP8L", ByteBuffer.allocate(6).order(ByteOrder.LITTLE_ENDIAN).put((byte) 0x2F)
                .putInt(width - 1 | height - 1 << 14).array());
    }

    private static byte[] vp8x(int width, int height) {
        byte[] body = new byte[10];
        for (int i = 0; i < 3; i++) {
            body[4 + i] = (byte) (width - 1 >> 8 * i);
            body[7 + i] = (byte) (height - 1 >> 8 * i);
        }
        return webp("VP8X", body, webpChunk("VP8L", new byte[] {0x2F, 0, 0, 0, 0, 0}));
    }

    private static byte[] webp(String type, byte[] body, byte[]... others) {
        byte[] chunks = concat(webpChunk(type, body), concat(others));
        return concat(ascii("RIFF"), littleEndian(chunks.length + 4), ascii("WEBP"), chunks);
    }

    private static byte[] webpChunk(String type, byte[] body) {
        return concat(ascii(type), littleEndian(body.length), body);
    }

    private static byte[] littleEndian(int value) {
        return ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array();
    }

    private static int lastIndexOf(byte[] image, String text) {
        return new String(image, java.nio.charset.StandardCharsets.ISO_8859_1).lastIndexOf(text);
    }
}
