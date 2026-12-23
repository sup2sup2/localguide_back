package com.masil.file.service;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import com.masil.file.domain.FileDomainType;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;

/** 업로드 파일 이름 정리와 확장자 검증입니다. Content-Type은 클라이언트 값 대신 확장자로 정합니다. */
final class FileNames {
    static final int MAX_ORIGINAL_NAME = 255;
    private static final Map<String, String> CONTENT_TYPES = Map.of(
            "jpg", "image/jpeg",
            "jpeg", "image/jpeg",
            "png", "image/png",
            "gif", "image/gif",
            "webp", "image/webp",
            "pdf", "application/pdf",
            "txt", "text/plain",
            "zip", "application/zip");

    /** 제어 문자와 글자 방향을 바꾸는 문자입니다. 방향 문자(U+202E 등)가 있으면 zip이 "….jpg"처럼 보일 수 있습니다. */
    private static final Pattern HIDDEN =
            Pattern.compile("[\\p{Cntrl}\\u061C\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069]");

    private FileNames() {
    }

    /** 경로 부분과 제어·방향 문자를 빼고 255자 안으로 줄인 원래 파일 이름입니다. 남는 이름이 없으면 null입니다. */
    static String clean(String originalFilename) {
        if (originalFilename == null) {
            return null;
        }
        String name = originalFilename.substring(Math.max(originalFilename.lastIndexOf('/'),
                originalFilename.lastIndexOf('\\')) + 1);
        name = HIDDEN.matcher(name).replaceAll("").strip();
        if (name.isEmpty()) {
            return null;
        }
        if (name.length() > MAX_ORIGINAL_NAME) {
            int dot = name.lastIndexOf('.');
            String extension = dot > 0 && name.length() - dot <= 16 ? name.substring(dot) : "";
            int end = MAX_ORIGINAL_NAME - extension.length();
            // 이모지처럼 두 칸을 쓰는 글자의 가운데를 자르지 않습니다.
            name = name.substring(0, Character.isHighSurrogate(name.charAt(end - 1)) ? end - 1 : end) + extension;
        }
        return name;
    }

    /**
     * 마지막 점 뒤의 확장자를 소문자로 돌려줍니다. 확장자가 없거나({@code a}, {@code a.}, {@code .png})
     * domainType에서 허용하지 않으면 UNSUPPORTED_FILE_TYPE입니다.
     */
    static String extension(String name, FileDomainType domainType) {
        int dot = name == null ? -1 : name.lastIndexOf('.');
        if (dot <= 0 || dot == name.length() - 1) {
            throw new BusinessException(ErrorCode.UNSUPPORTED_FILE_TYPE);
        }
        String extension = name.substring(dot + 1).toLowerCase(Locale.ROOT);
        if (!domainType.allows(extension) || !CONTENT_TYPES.containsKey(extension)) {
            throw new BusinessException(ErrorCode.UNSUPPORTED_FILE_TYPE);
        }
        return extension;
    }

    static String contentType(String extension) {
        return CONTENT_TYPES.get(extension);
    }

    static boolean isImage(String extension) {
        return contentType(extension).startsWith("image/");
    }
}
