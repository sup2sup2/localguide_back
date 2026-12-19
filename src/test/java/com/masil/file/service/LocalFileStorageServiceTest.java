package com.masil.file.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class LocalFileStorageServiceTest {
    @TempDir
    Path root;

    private LocalFileStorageService storage;

    @BeforeEach
    void setUp() {
        storage = new LocalFileStorageService(root.resolve("uploads").toString());
    }

    @Test
    void storeCreatesDirectoriesAndLoadReadsBack() throws Exception {
        storage.store("chat/2026/12/a.txt", stream("hello"));

        Path saved = root.resolve("uploads/chat/2026/12/a.txt");
        assertThat(saved).hasContent("hello");
        assertThat(storage.load("chat/2026/12/a.txt").getContentAsString(StandardCharsets.UTF_8)).isEqualTo("hello");
    }

    @Test
    void storeDoesNotOverwriteExistingKey() {
        storage.store("a/b.txt", stream("first"));

        assertThatThrownBy(() -> storage.store("a/b.txt", stream("second")))
                .isInstanceOf(UncheckedIOException.class).hasCauseInstanceOf(FileAlreadyExistsException.class);
        assertThat(root.resolve("uploads/a/b.txt")).hasContent("first");
    }

    @Test
    void loadOfMissingKeyFails() {
        assertThatThrownBy(() -> storage.load("a/missing.txt"))
                .isInstanceOf(UncheckedIOException.class).hasCauseInstanceOf(NoSuchFileException.class);
    }

    @Test
    void deleteRemovesFileAndTreatsMissingAsDeleted() {
        storage.store("a/b.txt", stream("x"));

        storage.delete("a/b.txt");
        storage.delete("a/b.txt");

        assertThat(root.resolve("uploads/a/b.txt")).doesNotExist();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " ", "../outside.txt", "a/../../outside.txt", "a/../b.txt", "/etc/passwd",
            "a\\..\\b.txt", "a//b.txt", "./a.txt", "a/", "a/."})
    void keysOutsideRootOrUnnormalizedAreRejected(String key) throws Exception {
        assertThatThrownBy(() -> storage.store(key, stream("x"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> storage.load(key)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> storage.delete(key)).isInstanceOf(IllegalArgumentException.class);
        assertThat(root.resolve("outside.txt")).doesNotExist();
        try (var files = Files.list(root)) {
            assertThat(files.filter(path -> !path.getFileName().toString().equals("uploads"))).isEmpty();
        }
    }

    private static ByteArrayInputStream stream(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }
}
