package com.masil.file;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

import com.masil.chat.ChatFixtures;
import com.masil.file.domain.FileDomainType;
import com.masil.file.service.FileCleanupService;
import com.masil.file.service.FileService;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.user.service.UserService;

/**
 * 쓰지 않는 업로드 정리를 실제 MySQL과 디스크로 돌려 봅니다. 쓰고 있는 파일이 하나라도 지워지면 안 됩니다.
 * 테스트 DB(MASIL_DB_PORT=23306)에서만 돌립니다.
 */
@SpringBootTest(properties = "masil.auth.jwt-secret=YWJjZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXphYmNkZWY=")
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "MASIL_RUN_MYSQL_TESTS", matches = "true")
// Without an explicit port the local profile falls back to the development DB, which these tests write to.
@EnabledIfEnvironmentVariable(named = "MASIL_DB_PORT", matches = "\\d+")
class AbandonedFileCleanupTest {
    private static final Path UPLOAD_DIR = createUploadDir();
    private static final int LIMIT = 1_000;

    @Autowired
    FileCleanupService cleanup;

    @Autowired
    FileService files;

    @Autowired
    UserService users;

    @Autowired
    TransactionTemplate transactions;

    @Autowired
    JdbcClient jdbc;

    private final List<Long> userIds = new ArrayList<>();
    private final List<Long> fileIds = new ArrayList<>();
    private final List<Long> recruitIds = new ArrayList<>();
    private final List<Long> roomIds = new ArrayList<>();

    @DynamicPropertySource
    static void uploadDir(DynamicPropertyRegistry registry) {
        registry.add("masil.file.upload-dir", UPLOAD_DIR::toString);
    }

    @AfterEach
    void cleanUp() {
        roomIds.forEach(id -> jdbc.sql("DELETE FROM chat_rooms WHERE room_id = :id").param("id", id).update());
        ChatFixtures.deleteRecruits(jdbc, recruitIds);
        fileIds.forEach(id -> jdbc.sql("DELETE FROM files WHERE file_id = :id").param("id", id).update());
        userIds.forEach(id -> jdbc.sql("DELETE FROM users WHERE user_id = :id").param("id", id).update());
    }

    @AfterAll
    static void removeUploadDir() throws IOException {
        try (var paths = Files.walk(UPLOAD_DIR)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        }
    }

    /** files를 참조하는 테이블이 늘었는데 정리 쿼리에 더하지 않으면, 새 테이블이 쓰는 파일이 하루 뒤 지워집니다. */
    @Test
    void everyTableThatReferencesFilesIsKnownToTheCleanup() {
        List<String> byForeignKey = jdbc.sql("""
                SELECT CONCAT(TABLE_NAME, '.', COLUMN_NAME) FROM information_schema.KEY_COLUMN_USAGE
                WHERE REFERENCED_TABLE_SCHEMA = DATABASE() AND REFERENCED_TABLE_NAME = 'files'
                """).query(String.class).list();
        List<String> byName = jdbc.sql("""
                SELECT CONCAT(TABLE_NAME, '.', COLUMN_NAME) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE() AND COLUMN_NAME LIKE '%file%id%' AND TABLE_NAME <> 'files'
                """).query(String.class).list();

        assertThat(byForeignKey).containsExactlyInAnyOrder("local_post_images.file_id", "guide_recruit_images.file_id",
                "chat_messages.file_id");
        assertThat(byName).containsExactlyInAnyOrderElementsOf(byForeignKey);
    }

    @Test
    void onlyOldFilesThatNothingUsesAreDeleted() {
        long userId = newUser();
        long abandoned = upload(userId, FileDomainType.LOCAL_POST, 1_441);
        long abandonedChat = upload(userId, FileDomainType.CHAT, 100_000);
        long withoutUploader = upload(userId, FileDomainType.CHAT, 1_441);
        jdbc.sql("UPDATE files SET uploader_id = NULL WHERE file_id = :id").param("id", withoutUploader).update();
        long fresh = upload(userId, FileDomainType.LOCAL_POST, 0);
        long almostOld = upload(userId, FileDomainType.CHAT, 1_435);
        long inPost = upload(userId, FileDomainType.LOCAL_POST, 100_000);
        attachToPost(newPost(userId), inPost, 1);
        long inHiddenPost = upload(userId, FileDomainType.LOCAL_POST, 100_000);
        long hidden = newPost(userId);
        attachToPost(hidden, inHiddenPost, 1);
        jdbc.sql("UPDATE local_posts SET is_hidden = 1 WHERE post_id = :id").param("id", hidden).update();
        long inRecruit = upload(userId, FileDomainType.GUIDE_RECRUIT, 100_000);
        attachToRecruit(userId, inRecruit);
        long inChat = upload(userId, FileDomainType.CHAT, 100_000);
        attachToChat(userId, inChat);
        List<Path> deletedPaths = paths(abandoned, abandonedChat, withoutUploader);
        List<Path> keptPaths = paths(fresh, almostOld, inPost, inHiddenPost, inRecruit, inChat);

        assertThat(cleanup.purgeAbandoned(LIMIT)).isGreaterThanOrEqualTo(3);

        assertThat(remaining(abandoned, abandonedChat, withoutUploader)).isEmpty();
        assertThat(deletedPaths).noneMatch(Files::exists);
        assertThat(remaining(fresh, almostOld, inPost, inHiddenPost, inRecruit, inChat)).hasSize(6);
        assertThat(keptPaths).allMatch(Files::exists);
    }

    /** 정리가 대상을 고른 뒤 잠그기 전에 글에 붙은 사진입니다. 붙인 트랜잭션이 커밋되면 남기고, 롤백되면 지웁니다. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void photoAttachedWhileTheCleanupWaitsIsKept(boolean committed) throws Exception {
        long userId = newUser();
        long postId = newPost(userId);
        long fileId = upload(userId, FileDomainType.LOCAL_POST, 100_000);
        Path path = paths(fileId).getFirst();
        var attached = new CountDownLatch(1);
        var finish = new CountDownLatch(1);

        var attaching = CompletableFuture.runAsync(() -> transactions.executeWithoutResult(status -> {
            files.requireUsable(List.of(fileId), userId, FileDomainType.LOCAL_POST);
            attachToPost(postId, fileId, 1);
            attached.countDown();
            await(finish);
            if (!committed) {
                status.setRollbackOnly();
            }
        }));
        await(attached);
        var cleaning = CompletableFuture.supplyAsync(() -> cleanup.purgeAbandoned(LIMIT));
        // 정리가 파일 행의 잠금을 기다릴 때까지 기다립니다. 이때는 이미 대상을 골랐습니다.
        Awaitility.await().atMost(8, TimeUnit.SECONDS).until(() -> jdbc.sql("""
                SELECT COUNT(*) FROM information_schema.PROCESSLIST
                WHERE ID <> CONNECTION_ID() AND INFO LIKE '%FROM files%FOR UPDATE%'
                """).query(Long.class).single() > 0);
        assertThat(cleaning).isNotDone();
        finish.countDown();
        attaching.join();
        cleaning.join();

        assertThat(remaining(fileId)).hasSize(committed ? 1 : 0);
        assertThat(Files.exists(path)).isEqualTo(committed);
        if (committed) {
            assertThat(jdbc.sql("SELECT pending_delete_at IS NULL FROM files WHERE file_id = :id").param("id", fileId)
                    .query(Boolean.class).single()).isTrue();
        }
    }

    /** 붙이기와 정리를 마구 겹칩니다. 붙이기에 성공한 사진은 모두 남고, 실패는 404뿐입니다. */
    @Test
    void attachedPhotosSurviveRepeatedCleanups() {
        long userId = newUser();
        long postId = newPost(userId);
        List<Long> old = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            old.add(upload(userId, FileDomainType.LOCAL_POST, 100_000));
        }
        // 정리는 앞에서부터, 붙이기는 뒤에서부터 하여 중간에서 만납니다.
        var stop = new AtomicBoolean();
        var cleaning = CompletableFuture.runAsync(() -> {
            while (!stop.get()) {
                cleanup.purgeAbandoned(5);
            }
        });
        List<Long> kept = new ArrayList<>();
        int refused = 0;
        for (long fileId : old.reversed()) {
            try {
                transactions.executeWithoutResult(status -> {
                    files.requireUsable(List.of(fileId), userId, FileDomainType.LOCAL_POST);
                    attachToPost(postId, fileId, kept.size() + 1);
                });
                kept.add(fileId);
            } catch (BusinessException ex) {
                assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FILE_NOT_FOUND);
                refused++;
            }
        }
        stop.set(true);
        cleaning.join();
        while (cleanup.purgeAbandoned(LIMIT) > 0) {
            // 남은 것을 모두 정리합니다.
        }

        assertThat(kept).isNotEmpty();
        assertThat(refused).isPositive();
        assertThat(remaining(old.toArray(Long[]::new))).containsExactlyInAnyOrderElementsOf(kept);
        assertThat(paths(kept.toArray(Long[]::new))).hasSameSizeAs(kept).allMatch(Files::exists);
    }

    private long upload(long userId, FileDomainType type, int minutesAgo) {
        long id = Long.parseLong(files.upload(userId, type,
                new MockMultipartFile("file", "a.png", null, ImageSamples.plain("png"))).getFileId());
        fileIds.add(id);
        jdbc.sql("UPDATE files SET created_at = created_at - INTERVAL :minutes MINUTE WHERE file_id = :id")
                .param("minutes", minutesAgo).param("id", id).update();
        return id;
    }

    private void attachToPost(long postId, long fileId, int order) {
        jdbc.sql("INSERT INTO local_post_images (post_id, file_id, sort_order) VALUES (:post, :file, :sort)")
                .param("post", postId).param("file", fileId).param("sort", order).update();
    }

    private void attachToRecruit(long userId, long fileId) {
        long recruitId = ChatFixtures.insertRecruit(jdbc, userId, "[테스트] 파일 정리");
        recruitIds.add(recruitId);
        jdbc.sql("INSERT INTO guide_recruit_images (recruit_id, file_id, sort_order) VALUES (:recruit, :file, 1)")
                .param("recruit", recruitId).param("file", fileId).update();
    }

    private void attachToChat(long userId, long fileId) {
        long recruitId = recruitIds.getFirst();
        jdbc.sql("INSERT INTO chat_rooms (room_type, recruit_id, title, room_key) VALUES ('GROUP', :id, '정리', :key)")
                .param("id", recruitId).param("key", "test-cleanup-" + recruitId).update();
        long roomId = jdbc.sql("SELECT room_id FROM chat_rooms WHERE recruit_id = :id").param("id", recruitId)
                .query(Long.class).single();
        roomIds.add(roomId);
        jdbc.sql("""
                INSERT INTO chat_messages (room_id, sender_id, message_type, file_id)
                VALUES (:room, :user, 'IMAGE', :file)
                """).param("room", roomId).param("user", userId).param("file", fileId).update();
    }

    private long newUser() {
        LocalDateTime now = LocalDateTime.now();
        long id = users.signUp("google", UUID.randomUUID().toString(), "파일정리", now, now).getUserId();
        userIds.add(id);
        return id;
    }

    private long newPost(long userId) {
        jdbc.sql("""
                INSERT INTO local_posts (user_id, region_code, post_type, content_type_id, title, content)
                VALUES (:userId, '11110', 'PLACE', 39, '[테스트] 파일 정리', '본문')
                """).param("userId", userId).update();
        return jdbc.sql("SELECT MAX(post_id) FROM local_posts WHERE user_id = :id").param("id", userId)
                .query(Long.class).single();
    }

    private List<Long> remaining(Long... ids) {
        return jdbc.sql("SELECT file_id FROM files WHERE file_id IN (:ids)").param("ids", List.of(ids))
                .query(Long.class).list();
    }

    private List<Path> paths(Long... ids) {
        return jdbc.sql("SELECT storage_path FROM files WHERE file_id IN (:ids)").param("ids", List.of(ids))
                .query(String.class).list().stream().map(UPLOAD_DIR::resolve).toList();
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(9, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static Path createUploadDir() {
        try {
            return Files.createTempDirectory("masil-file-cleanup-test");
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
