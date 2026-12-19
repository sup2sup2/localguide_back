package com.masil.file.service;

import java.io.InputStream;

import org.springframework.core.io.Resource;

/**
 * 파일 내용을 저장하는 곳입니다. 저장 위치는 키(예: {@code chat/2026/12/<uuid>.png})로만 다루므로
 * 로컬 디스크 구현을 S3 같은 다른 저장소로 바꿔도 호출하는 쪽은 그대로 둡니다.
 *
 * <p>키는 {@code /}로 구분한 상대 경로입니다. 빈 키, 절대 경로, {@code ..}·역슬래시가 들어간 키는
 * {@link IllegalArgumentException}으로 거부합니다. 입출력 실패는 {@link java.io.UncheckedIOException}으로 알립니다.
 */
public interface FileStorageService {
    /** 내용을 key 위치에 저장합니다. 같은 키가 이미 있으면 덮어쓰지 않고 실패합니다. 스트림은 호출한 쪽이 닫습니다. */
    void store(String key, InputStream content);

    /** key의 내용을 읽을 Resource를 돌려줍니다. 없으면 {@link java.io.UncheckedIOException}(NoSuchFileException)입니다. */
    Resource load(String key);

    /** key를 지웁니다. 이미 없으면 지운 것으로 봅니다. 지우지 못하면 {@link java.io.UncheckedIOException}입니다. */
    void delete(String key);
}
