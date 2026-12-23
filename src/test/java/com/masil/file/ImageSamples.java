package com.masil.file;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.zip.CRC32;

import javax.imageio.ImageIO;

/** 업로드 테스트에 쓰는 작은 이미지입니다. 지워져야 하는 메타데이터에는 {@link #SECRET}을 넣습니다. */
public final class ImageSamples {
    public static final String SECRET = "SECRET";
    /** 회전값 6, 색 프로필, EXIF(GPS), XMP가 든 8x4 손실 WebP입니다. */
    public static final byte[] WEBP = Base64.getDecoder().decode("UklGRhQBAABXRUJQVlA4WAoAAAAsAAAABwAAAwAASUNDUBAA"
            + "AABGQUtFSUNDUFJPRklMRTAwVlA4IDwAAAAQAgCdASoIAAQAAsBMJbACdEf/gbiYHD2AAP7mnnEUQVvq+PcVDvMFAN1o6iX/ekWSnoQL"
            + "nref7HLAAABFWElGcgAAAE1NACoAAAAIAAMBDwACAAAACgAAADIBEgADAAAAAQAGAACIJQAEAAAAAQAAADwAAAAAU0VDUkVUQ0FNAAAC"
            + "AAEAAgAAAAJOAAAAAAIABQAAAAMAAABaAAAAAAAAACUAAAABAAAAIgAAAAEAAAAAAAAAAVhNUCAgAAAAPHg6eG1wbWV0YT5TRUNSRVRY"
            + "TVA8L3g6eG1wbWV0YT4=");
    /** 회전값 6, EXIF(GPS), XMP가 든 두 장짜리 움직이는 WebP입니다. */
    public static final byte[] ANIMATED_WEBP = Base64.getDecoder().decode("UklGRnABAABXRUJQVlA4WAoAAAAOAAAABwAAAwAAQU5J"
            + "TQYAAAAAAAAAAwBBTk1GUgAAAAAAAAAAAAcAAAMAAGQAAAJWUDhMOQAAAC8HwAAA/0CQbTOwItzf6QbjMWTzX4QMAMtzgIIAAMpUtu0i"
            + "+h+ACBPKOJBKG+u8iCmX2nqYa5/7/gBBTk1GUgAAAAAAAAAAAAcAAAMAAGQAAABWUDhMOQAAAC8HwAAA/0CQbTOwItzf6QbjMWTzX4QM"
            + "AMtzgIIAAMpUtu0i+h9nlGAEAXfWaCWFb7XkFEN/9+w1xwBFWElGeAAAAEV4aWYAAE1NACoAAAAIAAMBDwACAAAACgAAADIBEgADAAAA"
            + "AQAGAACIJQAEAAAAAQAAADwAAAAAU0VDUkVUQ0FNAAACAAEAAgAAAAJOAAAAAAIABQAAAAMAAABaAAAAAAAAACUAAAABAAAAIgAAAAEA"
            + "AAAAAAAAAVhNUCAQAAAAPHg+U0VDUkVUWE1QPC94Pg==");
    /** 메타데이터가 없는 WebP입니다. */
    public static final byte[] SIMPLE_WEBP = Base64.getDecoder().decode(
            "UklGRi4AAABXRUJQVlA4TCEAAAAvB8AAALmM6H/sIgrf/4BCthGggZ0/2YswHkMWE4Dk1Q0A");

    private ImageSamples() {
    }

    /** 메타데이터가 없는 이미지를 ImageIO로 만듭니다. format은 png, jpg, gif입니다. */
    public static byte[] plain(String format) {
        var image = new BufferedImage(16, 8, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < 16; x++) {
            for (int y = 0; y < 8; y++) {
                image.setRGB(x, y, x * 15 << 16 | y * 30 << 8 | 90);
            }
        }
        var out = new ByteArrayOutputStream();
        try {
            ImageIO.write(image, format, out);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
        return out.toByteArray();
    }

    /** 기종 이름(SECRET), 회전값, GPS 위도가 든 TIFF 구조(EXIF 본문)입니다. */
    public static byte[] exif(int orientation, ByteOrder order) {
        ByteBuffer tiff = ByteBuffer.allocate(120).order(order);
        tiff.put((order == ByteOrder.BIG_ENDIAN ? "MM" : "II").getBytes(StandardCharsets.US_ASCII));
        tiff.putShort((short) 42).putInt(8).putShort((short) 3);
        tiff.putShort((short) 0x010F).putShort((short) 2).putInt(10).putInt(50);
        tiff.putShort((short) 0x0112).putShort((short) 3).putInt(1).putShort((short) orientation).putShort((short) 0);
        tiff.putShort((short) 0x8825).putShort((short) 4).putInt(1).putInt(60);
        tiff.putInt(0).put("SECRETCAM\0".getBytes(StandardCharsets.US_ASCII));
        tiff.putShort((short) 1).putShort((short) 2).putShort((short) 5).putInt(3).putInt(78).putInt(0);
        tiff.putInt(37).putInt(1).putInt(34).putInt(1).putInt(0).putInt(1);
        return Arrays.copyOf(tiff.array(), tiff.position());
    }

    public static byte[] concat(byte[]... parts) {
        var out = new ByteArrayOutputStream();
        for (byte[] part : parts) {
            out.writeBytes(part);
        }
        return out.toByteArray();
    }

    /** at 위치에 inserted를 끼워 넣습니다. */
    public static byte[] insert(byte[] source, int at, byte[]... inserted) {
        return concat(Arrays.copyOf(source, at), concat(inserted), Arrays.copyOfRange(source, at, source.length));
    }

    public static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.ISO_8859_1);
    }

    public static byte[] jpegSegment(int marker, byte[] body) {
        return concat(ByteBuffer.allocate(4).put((byte) 0xFF).put((byte) marker).putShort((short) (body.length + 2))
                .array(), body);
    }

    public static byte[] pngChunk(String type, byte[] body) {
        byte[] content = concat(ascii(type), body);
        CRC32 crc = new CRC32();
        crc.update(content);
        return concat(ByteBuffer.allocate(4).putInt(body.length).array(), content,
                ByteBuffer.allocate(4).putInt((int) crc.getValue()).array());
    }

    /** 촬영 위치와 기종이 든 JPEG입니다. */
    public static byte[] jpegWithGps(int orientation) {
        return insert(plain("jpg"), 2, jpegSegment(0xE1, concat(ascii("Exif\0\0"),
                exif(orientation, ByteOrder.LITTLE_ENDIAN))));
    }
}
