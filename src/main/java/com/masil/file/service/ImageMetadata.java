package com.masil.file.service;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Set;
import java.util.zip.CRC32;

import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;

/**
 * 이미지에서 촬영 위치(GPS), 기종, 설명 같은 메타데이터를 지웁니다(F801). JPEG·PNG·GIF·WebP를 다룹니다.
 * 화소를 다시 압축하지 않고 파일 구조만 다시 써서 화질이 그대로입니다.
 * <ul>
 *   <li>화면에 필요하다고 아는 부분만 남기고, 모르는 부분과 이미지가 끝난 뒤에 붙은 데이터는 버립니다.</li>
 *   <li>색 프로필과 움직임은 남깁니다. 사진이 돌아가 보이지 않게, 회전값이 있으면 회전값만 든 EXIF를 새로 넣습니다.</li>
 *   <li>확장자가 아니라 파일 앞부분으로 형식을 알아냅니다. 다루지 못하는 형식이거나 구조가 깨졌으면 메타데이터가 남은 채
 *       저장되지 않도록 UNSUPPORTED_FILE_TYPE입니다.</li>
 *   <li>펼친 크기가 {@link #MAX_PIXELS}를 넘는 이미지도 UNSUPPORTED_FILE_TYPE입니다.</li>
 * </ul>
 */
final class ImageMetadata {
    /**
     * 한 장면의 화소 수 한도입니다. 파일은 작아도 가로·세로가 아주 크면 보는 사람의 브라우저가 화소마다 4바이트씩 메모리를 써
     * 멈출 수 있습니다. 1억 800만 화소 휴대폰 사진까지는 받도록 1억 2천만으로 정했습니다. 움직이는 이미지는 장면마다 봅니다.
     */
    static final long MAX_PIXELS = 120_000_000;
    private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};
    private static final String JPEG_EXIF = "Exif\0\0";
    private static final int NO_ROTATION = 1;

    /** 화면에 보이는 데 쓰이는 PNG 청크입니다. acTL·fcTL·fdAT는 움직이는 PNG입니다. */
    private static final Set<String> PNG_CHUNKS = Set.of("IHDR", "PLTE", "IDAT", "IEND", "tRNS", "cHRM", "gAMA", "iCCP",
            "sBIT", "sRGB", "cICP", "mDCV", "cLLI", "bKGD", "hIST", "pHYs", "sPLT", "acTL", "fcTL", "fdAT");
    /** 반복 횟수와 색 프로필입니다. 그 밖의 GIF 앱 확장(XMP 등)은 지웁니다. */
    private static final Set<String> GIF_APPLICATIONS = Set.of("NETSCAPE2.0", "ANIMEXTS1.0", "ICCRGBG1012");
    private static final Set<String> WEBP_CHUNKS = Set.of("VP8 ", "VP8L", "VP8X", "ALPH", "ANIM", "ICCP");
    private static final Set<String> WEBP_FRAME_CHUNKS = Set.of("VP8 ", "VP8L", "ALPH");
    /** RIFF 머리말(12)과 VP8X 청크의 종류·길이(8) 뒤에 표시 바이트가 있습니다. */
    private static final int WEBP_FLAGS_AT = 20;
    private static final int WEBP_EXIF_FLAG = 0x08;
    private static final int WEBP_XMP_FLAG = 0x04;
    private static final int WEBP_FRAME_HEADER = 16;

    private final byte[] in;
    private final ByteArrayOutputStream out;
    private int pos;

    private ImageMetadata(byte[] image, int expectedSize) {
        in = image;
        out = new ByteArrayOutputStream(expectedSize);
    }

    /** 메타데이터를 지운 이미지입니다. 지울 것이 없으면 내용이 원본과 같습니다. */
    static byte[] strip(byte[] image) {
        ImageMetadata metadata = new ImageMetadata(image, image.length);
        if (metadata.startsWith(0, new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF})) {
            return metadata.jpeg();
        }
        if (metadata.startsWith(0, PNG_SIGNATURE)) {
            return metadata.png();
        }
        if (metadata.startsWith(0, ascii("GIF87a")) || metadata.startsWith(0, ascii("GIF89a"))) {
            return metadata.gif();
        }
        if (metadata.startsWith(0, ascii("RIFF")) && metadata.startsWith(8, ascii("WEBP"))) {
            return metadata.webp();
        }
        throw unreadable();
    }

    // ---- JPEG: 0xFF로 시작하는 세그먼트의 나열 ----

    private byte[] jpeg() {
        copy(2);
        boolean scanned = false;
        boolean oriented = false;
        while (true) {
            // 세그먼트 사이에 낀 값은 디코더처럼 건너뛰고 버립니다.
            while (pos < in.length && in[pos] != (byte) 0xFF) {
                pos++;
            }
            while (pos < in.length && in[pos] == (byte) 0xFF) {
                pos++;
            }
            if (pos >= in.length) {
                // 끝 표시 없이 잘린 사진도 브라우저는 보여 줍니다. 사진 부분까지 왔을 때만 끝 표시를 붙여 받습니다.
                if (!scanned) {
                    throw unreadable();
                }
                writeMarker(0xD9);
                return out.toByteArray();
            }
            int marker = in[pos++] & 0xFF;
            if (marker == 0xD9) {
                if (!scanned) {
                    throw unreadable();
                }
                writeMarker(marker);
                return out.toByteArray();
            }
            if (marker == 0x00 || marker == 0x01 || (marker >= 0xD0 && marker <= 0xD7)) {
                continue;
            }
            if (marker == 0xD8) {
                throw unreadable();
            }
            require(2);
            int length = (in[pos] & 0xFF) << 8 | in[pos + 1] & 0xFF;
            if (length < 2) {
                throw unreadable();
            }
            require(length);
            if (marker == 0xE1 && !oriented && jpegBodyStartsWith(length, JPEG_EXIF)) {
                int orientation = orientation(pos + 2 + JPEG_EXIF.length(), pos + length);
                if (orientation != NO_ROTATION) {
                    byte[] exif = orientationExif(orientation);
                    writeMarker(marker);
                    int size = 2 + JPEG_EXIF.length() + exif.length;
                    out.write(size >> 8);
                    out.write(size);
                    out.writeBytes(ascii(JPEG_EXIF));
                    out.writeBytes(exif);
                    oriented = true;
                }
            }
            if (isJpegFrame(marker)) {
                // 길이(2), 정밀도(1) 뒤에 세로와 가로가 2바이트씩 있습니다.
                if (length < 7) {
                    throw unreadable();
                }
                requirePixels(unsigned(pos + 5, 2, ByteOrder.BIG_ENDIAN), unsigned(pos + 3, 2, ByteOrder.BIG_ENDIAN));
            }
            if (isJpegImageSegment(marker, length)) {
                writeMarker(marker);
                copy(length);
            } else {
                pos += length;
            }
            if (marker == 0xDA) {
                scanned = true;
                copyJpegScan();
            }
        }
    }

    /** 압축된 화소입니다. 0xFF 뒤가 0x00이거나 RST(0xD0~0xD7)면 화소의 일부입니다. */
    private void copyJpegScan() {
        int start = pos;
        while (pos < in.length) {
            if (in[pos] == (byte) 0xFF) {
                int next = pos + 1 < in.length ? in[pos + 1] & 0xFF : 0xFF;
                if (next != 0x00 && (next < 0xD0 || next > 0xD7)) {
                    break;
                }
                pos++;
            }
            pos++;
        }
        out.write(in, start, pos - start);
    }

    /** 사진 크기가 든 SOF 세그먼트입니다. 같은 범위의 DHT(C4), JPG(C8), DAC(CC)는 아닙니다. */
    private static boolean isJpegFrame(int marker) {
        return marker >= 0xC0 && marker <= 0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC;
    }

    /** JFIF, 색 프로필, Adobe(색 변환 방식)와 화소를 푸는 데 필요한 세그먼트만 남깁니다. */
    private boolean isJpegImageSegment(int marker, int length) {
        return switch (marker) {
            case 0xE0 -> jpegBodyStartsWith(length, "JFIF\0");
            case 0xE2 -> jpegBodyStartsWith(length, "ICC_PROFILE\0");
            case 0xEE -> jpegBodyStartsWith(length, "Adobe");
            default -> marker >= 0xC0 && marker <= 0xDF && marker != 0xC8;
        };
    }

    /** 길이(2바이트) 뒤의 내용이 name으로 시작하는지 세그먼트 안에서만 봅니다. */
    private boolean jpegBodyStartsWith(int length, String name) {
        return length >= 2 + name.length() && startsWith(pos + 2, ascii(name));
    }

    private void writeMarker(int marker) {
        out.write(0xFF);
        out.write(marker);
    }

    // ---- PNG: 길이·종류·내용·CRC로 된 청크의 나열 ----

    private byte[] png() {
        copy(PNG_SIGNATURE.length);
        boolean oriented = false;
        while (true) {
            require(12);
            int length = ByteBuffer.wrap(in).getInt(pos);
            if (length < 0) {
                throw unreadable();
            }
            require(12L + length);
            String type = text(pos + 4, 4);
            if (type.equals("IHDR")) {
                if (length < 8) {
                    throw unreadable();
                }
                requirePixels(unsigned(pos + 8, 4, ByteOrder.BIG_ENDIAN), unsigned(pos + 12, 4, ByteOrder.BIG_ENDIAN));
            }
            if (PNG_CHUNKS.contains(type)) {
                copy(12 + length);
            } else if (Character.isUpperCase(type.charAt(0))) {
                // 대문자로 시작하는 청크는 모르면 이미지를 풀 수 없습니다.
                throw unreadable();
            } else {
                if (type.equals("eXIf") && !oriented) {
                    int orientation = orientation(pos + 8, pos + 8 + length);
                    if (orientation != NO_ROTATION) {
                        writePngChunk(type, orientationExif(orientation));
                        oriented = true;
                    }
                }
                pos += 12 + length;
            }
            if (type.equals("IEND")) {
                return out.toByteArray();
            }
        }
    }

    private void writePngChunk(String type, byte[] body) {
        CRC32 crc = new CRC32();
        crc.update(ascii(type));
        crc.update(body);
        out.writeBytes(ByteBuffer.allocate(4).putInt(body.length).array());
        out.writeBytes(ascii(type));
        out.writeBytes(body);
        out.writeBytes(ByteBuffer.allocate(4).putInt((int) crc.getValue()).array());
    }

    // ---- GIF: 머리말 뒤로 프레임(0x2C)과 확장(0x21)이 이어짐. 회전값은 없음 ----

    private byte[] gif() {
        require(13);
        requirePixels(unsigned(6, 2, ByteOrder.LITTLE_ENDIAN), unsigned(8, 2, ByteOrder.LITTLE_ENDIAN));
        int flags = in[10];
        copy(13);
        copy(gifColorTableSize(flags));
        boolean framed = false;
        while (true) {
            // 끝 표시 없이 끝난 GIF도 디코더는 보여 줍니다.
            int block = pos < in.length ? in[pos] & 0xFF : framed ? 0x3B : -1;
            switch (block) {
                case 0x3B -> {
                    if (!framed) {
                        throw unreadable();
                    }
                    out.write(block);
                    return out.toByteArray();
                }
                case 0x00 -> pos++;
                case 0x2C -> {
                    require(10);
                    requirePixels(unsigned(pos + 5, 2, ByteOrder.LITTLE_ENDIAN),
                            unsigned(pos + 7, 2, ByteOrder.LITTLE_ENDIAN));
                    flags = in[pos + 9];
                    copy(10);
                    copy(gifColorTableSize(flags));
                    copy(1);
                    copy(gifSubBlocksSize(pos));
                    framed = true;
                }
                case 0x21 -> {
                    require(2);
                    int size = 2 + gifSubBlocksSize(pos + 2);
                    if (isGifImageExtension(in[pos + 1] & 0xFF)) {
                        copy(size);
                    } else {
                        pos += size;
                    }
                }
                default -> throw unreadable();
            }
        }
    }

    private boolean isGifImageExtension(int label) {
        return switch (label) {
            // 프레임 시간·투명색, 화면에 그리는 글자
            case 0xF9, 0x01 -> true;
            case 0xFF -> in[pos + 2] == 11 && GIF_APPLICATIONS.contains(text(pos + 3, 11));
            default -> false;
        };
    }

    private static int gifColorTableSize(int flags) {
        return (flags & 0x80) == 0 ? 0 : 3 * (2 << (flags & 0x07));
    }

    /** start에서 시작해 길이 0으로 끝나는 하위 블록들의 전체 크기입니다. */
    private int gifSubBlocksSize(int start) {
        int at = start;
        while (at < in.length) {
            int size = in[at] & 0xFF;
            at += 1 + size;
            if (size == 0) {
                return at - start;
            }
        }
        throw unreadable();
    }

    // ---- WebP: RIFF 안에 종류·길이·내용으로 된 청크의 나열 ----

    private byte[] webp() {
        // 마지막 청크의 채움 바이트가 빠진 파일이 있어, 적힌 크기가 더 커도 청크가 온전하면 받습니다.
        int end = (int) Math.min(in.length, webpEnd(4));
        copy(12);
        boolean extended = startsWith(pos, ascii("VP8X"));
        boolean oriented = false;
        boolean imaged = false;
        while (pos < end) {
            String type = text(pos, Math.min(4, end - pos));
            int next = nextWebpChunk(end);
            if (type.equals("ANMF")) {
                copyWebpFrame(next);
                imaged = true;
            } else if (type.equals("EXIF")) {
                // 확장 형식(VP8X)이 아니면 EXIF를 읽지 않으므로 회전값도 뜻이 없습니다.
                if (extended && !oriented) {
                    int start = startsWith(pos + 8, ascii(JPEG_EXIF)) ? pos + 8 + JPEG_EXIF.length() : pos + 8;
                    int orientation = orientation(start, next);
                    if (orientation != NO_ROTATION) {
                        writeWebpChunk(type, orientationExif(orientation));
                        oriented = true;
                    }
                }
            } else if (WEBP_CHUNKS.contains(type)) {
                if (type.equals("VP8X") && next - pos < 18) {
                    throw unreadable();
                }
                requireWebpPixels(type, pos + 8, next);
                writeWebpChunk(type, Arrays.copyOfRange(in, pos + 8, next));
                imaged |= WEBP_FRAME_CHUNKS.contains(type);
            }
            pos = next + (next - pos) % 2;
        }
        if (!imaged) {
            throw unreadable();
        }
        byte[] result = out.toByteArray();
        ByteBuffer.wrap(result).order(ByteOrder.LITTLE_ENDIAN).putInt(4, result.length - 8);
        if (extended) {
            int flags = result[WEBP_FLAGS_AT] & ~(WEBP_EXIF_FLAG | WEBP_XMP_FLAG);
            result[WEBP_FLAGS_AT] = (byte) (oriented ? flags | WEBP_EXIF_FLAG : flags);
        }
        return result;
    }

    /** 움직이는 WebP의 한 장입니다. 위치·시간 16바이트 뒤에 그 장의 청크가 이어집니다. */
    private void copyWebpFrame(int end) {
        int header = pos + 8;
        if (end - header < WEBP_FRAME_HEADER) {
            throw unreadable();
        }
        requirePixels(unsigned(header + 6, 3, ByteOrder.LITTLE_ENDIAN) + 1,
                unsigned(header + 9, 3, ByteOrder.LITTLE_ENDIAN) + 1);
        ImageMetadata frame = new ImageMetadata(in, end - pos);
        frame.pos = header;
        frame.copy(WEBP_FRAME_HEADER);
        while (frame.pos < end) {
            String type = text(frame.pos, Math.min(4, end - frame.pos));
            int next = frame.nextWebpChunk(end);
            if (WEBP_FRAME_CHUNKS.contains(type)) {
                requireWebpPixels(type, frame.pos + 8, next);
                frame.writeWebpChunk(type, Arrays.copyOfRange(in, frame.pos + 8, next));
            }
            frame.pos = next + (next - frame.pos) % 2;
        }
        writeWebpChunk("ANMF", frame.out.toByteArray());
    }

    /** 청크 내용(start~end)에 적힌 크기를 봅니다. 크기를 읽을 만큼 길지 않으면 디코더도 풀지 못하므로 그냥 둡니다. */
    private void requireWebpPixels(String type, int start, int end) {
        if (type.equals("VP8X") && end - start >= 10) {
            requirePixels(unsigned(start + 4, 3, ByteOrder.LITTLE_ENDIAN) + 1,
                    unsigned(start + 7, 3, ByteOrder.LITTLE_ENDIAN) + 1);
        } else if (type.equals("VP8 ") && end - start >= 10) {
            // 프레임 정보(3), 시작 표시(3) 뒤에 가로와 세로가 14비트씩 있습니다. 위 2비트는 확대 방식입니다.
            requirePixels(unsigned(start + 6, 2, ByteOrder.LITTLE_ENDIAN) & 0x3FFF,
                    unsigned(start + 8, 2, ByteOrder.LITTLE_ENDIAN) & 0x3FFF);
        } else if (type.equals("VP8L") && end - start >= 5) {
            // 시작 표시(1) 뒤에 1을 뺀 가로와 세로가 14비트씩 이어집니다.
            long size = unsigned(start + 1, 4, ByteOrder.LITTLE_ENDIAN);
            requirePixels((size & 0x3FFF) + 1, (size >> 14 & 0x3FFF) + 1);
        }
    }

    /** pos에 있는 청크의 내용이 끝나는 위치입니다. end를 넘으면 깨진 파일입니다. */
    private int nextWebpChunk(int end) {
        if (end - pos < 8 || webpEnd(pos + 4) > end) {
            throw unreadable();
        }
        return (int) webpEnd(pos + 4);
    }

    /** sizeAt에 적힌 길이만큼의 내용이 끝나는 위치입니다. */
    private long webpEnd(int sizeAt) {
        return sizeAt + 4 + (ByteBuffer.wrap(in).order(ByteOrder.LITTLE_ENDIAN).getInt(sizeAt) & 0xFFFFFFFFL);
    }

    /** 홀수 길이면 0 하나로 짝수를 맞춥니다. */
    private void writeWebpChunk(String type, byte[] body) {
        out.writeBytes(ascii(type));
        out.writeBytes(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(body.length).array());
        out.writeBytes(body);
        if (body.length % 2 != 0) {
            out.write(0);
        }
    }

    // ---- EXIF ----

    /** EXIF 본문(TIFF 구조)의 회전값(1~8)입니다. 없거나 읽을 수 없으면 1입니다. */
    private int orientation(int start, int end) {
        if (end - start < 8) {
            return NO_ROTATION;
        }
        ByteBuffer tiff = ByteBuffer.wrap(in, start, end - start).slice();
        if (startsWith(start, ascii("II*\0"))) {
            tiff.order(ByteOrder.LITTLE_ENDIAN);
        } else if (!startsWith(start, ascii("MM\0*"))) {
            return NO_ROTATION;
        }
        long directory = tiff.getInt(4) & 0xFFFFFFFFL;
        if (directory + 2 > tiff.limit()) {
            return NO_ROTATION;
        }
        int count = tiff.getShort((int) directory) & 0xFFFF;
        for (int i = 0; i < count; i++) {
            long entry = directory + 2 + 12L * i;
            if (entry + 12 > tiff.limit()) {
                return NO_ROTATION;
            }
            int at = (int) entry;
            if (tiff.getShort(at) == 0x0112) {
                int value = tiff.getShort(at + 2) == 3 ? tiff.getShort(at + 8) : NO_ROTATION;
                return value >= 1 && value <= 8 ? value : NO_ROTATION;
            }
        }
        return NO_ROTATION;
    }

    /** 회전값 하나만 든 EXIF 본문입니다. */
    private static byte[] orientationExif(int orientation) {
        return ByteBuffer.allocate(26).put(ascii("MM\0*")).putInt(8).putShort((short) 1)
                .putShort((short) 0x0112).putShort((short) 3).putInt(1).putShort((short) orientation).putShort((short) 0)
                .putInt(0).array();
    }

    // ---- 공통 ----

    /** 나눗셈으로 비교해 큰 값끼리 곱할 때의 넘침을 피합니다. */
    private static void requirePixels(long width, long height) {
        if (height > 0 && width > MAX_PIXELS / height) {
            throw unreadable();
        }
    }

    /** at부터 length(4 이하)바이트의 부호 없는 정수입니다. 범위는 부르는 쪽이 확인합니다. */
    private long unsigned(int at, int length, ByteOrder order) {
        long value = 0;
        for (int i = 0; i < length; i++) {
            int index = order == ByteOrder.BIG_ENDIAN ? at + i : at + length - 1 - i;
            value = value << 8 | in[index] & 0xFF;
        }
        return value;
    }

    private void copy(int length) {
        require(length);
        out.write(in, pos, length);
        pos += length;
    }

    private void require(long length) {
        if (length > in.length - pos) {
            throw unreadable();
        }
    }

    private boolean startsWith(int at, byte[] expected) {
        return at + expected.length <= in.length
                && Arrays.equals(in, at, at + expected.length, expected, 0, expected.length);
    }

    private String text(int at, int length) {
        return new String(in, at, length, StandardCharsets.ISO_8859_1);
    }

    private static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.ISO_8859_1);
    }

    private static BusinessException unreadable() {
        return new BusinessException(ErrorCode.UNSUPPORTED_FILE_TYPE);
    }
}
