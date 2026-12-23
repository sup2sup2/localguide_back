package com.masil.file;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.IntConsumer;
import java.util.stream.IntStream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.masil.course.dto.CourseRequest;
import com.masil.course.service.CourseService;
import com.masil.file.domain.FileDomainType;
import com.masil.file.service.FileService;
import com.masil.guide.dto.GuideRecruitRequest;
import com.masil.guide.service.GuideRecruitService;
import com.masil.localpost.dto.LocalPostRequest;
import com.masil.localpost.service.LocalPostService;
import com.masil.user.service.UserService;

import tools.jackson.databind.ObjectMapper;

/**
 * 서로 다른 회원이 자기 글의 사진(코스는 경유지)을 동시에 바꿔도 교착하지 않는지 실제 MySQL로 돌려 봅니다.
 * 테스트 DB(MASIL_DB_PORT=23306)에서만 돌립니다.
 */
@SpringBootTest(properties = "masil.auth.jwt-secret=YWJjZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXphYmNkZWY=")
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "MASIL_RUN_MYSQL_TESTS", matches = "true")
// Without an explicit port the local profile falls back to the development DB, which these tests write to.
@EnabledIfEnvironmentVariable(named = "MASIL_DB_PORT", matches = "\\d+")
// 캐시에 남은 컨텍스트마다 DB 연결을 10개씩 쥐어 전체 테스트가 MySQL의 연결 한도를 넘으므로 끝나면 닫습니다.
@DirtiesContext
class ImageEditConcurrencyTest {
    private static final int MEMBERS = 8;
    private static final int ROUNDS = 15;
    private static final Path UPLOAD_DIR = createUploadDir();

    @Autowired
    LocalPostService posts;

    @Autowired
    GuideRecruitService recruits;

    @Autowired
    CourseService courses;

    @Autowired
    UserService users;

    @Autowired
    FileService files;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    ObjectMapper json;

    private final ExecutorService executor = Executors.newFixedThreadPool(MEMBERS);
    private final List<Long> userIds = new ArrayList<>();
    private final List<Long> fileIds = new ArrayList<>();

    @DynamicPropertySource
    static void uploadDir(DynamicPropertyRegistry registry) {
        registry.add("masil.file.upload-dir", UPLOAD_DIR::toString);
    }

    @AfterEach
    void cleanUp() {
        executor.shutdown();
        userIds.forEach(id -> jdbc.sql("DELETE FROM users WHERE user_id = :id").param("id", id).update());
        fileIds.forEach(id -> jdbc.sql("DELETE FROM files WHERE file_id = :id").param("id", id).update());
    }

    @AfterAll
    static void removeUploadDir() throws IOException {
        try (var paths = Files.walk(UPLOAD_DIR)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        }
    }

    @Test
    void membersChangeThePhotosOfTheirOwnPostsTogether() {
        List<Long> members = newMembers();
        for (int round = 0; round < ROUNDS; round++) {
            List<List<Long>> photos = uploadAll(members, FileDomainType.LOCAL_POST);
            List<Long> ids = members.stream().map(this::newPost).toList();
            for (int[] order : new int[][] {{0, 1}, {1, 2}, {3, 2, 1}, {3, 2, 1}}) {
                together(i -> posts.update(members.get(i), ids.get(i), post(pick(photos.get(i), order))));
                for (int i = 0; i < MEMBERS; i++) {
                    assertThat(posts.get(null, ids.get(i)).getImages()).extracting(image -> image.getFileId())
                            .containsExactlyElementsOf(pick(photos.get(i), order));
                }
            }
        }
    }

    @Test
    void membersChangeThePhotosOfTheirOwnRecruitsTogether() {
        List<Long> members = newMembers();
        for (int round = 0; round < ROUNDS; round++) {
            List<List<Long>> photos = uploadAll(members, FileDomainType.GUIDE_RECRUIT);
            List<Long> ids = members.stream().map(this::newRecruit).toList();
            for (int[] order : new int[][] {{0, 1}, {1, 2}, {3, 2, 1}, {3, 2, 1}}) {
                together(i -> recruits.update(members.get(i), ids.get(i), recruit(pick(photos.get(i), order))));
                for (int i = 0; i < MEMBERS; i++) {
                    assertThat(recruits.get(null, ids.get(i)).getImages()).extracting(image -> image.getFileId())
                            .containsExactlyElementsOf(pick(photos.get(i), order));
                }
            }
        }
    }

    @Test
    void membersChangeTheStopsOfTheirOwnCoursesTogether() {
        List<Long> members = newMembers();
        for (int round = 0; round < ROUNDS; round++) {
            List<Long> ids = members.stream()
                    .map(member -> Long.parseLong(courses.create(member, course("가", "나")).getCourseId())).toList();
            for (String[] stops : new String[][] {{"나", "다"}, {"다", "나", "가"}, {"라"}, {"마", "바", "사"}}) {
                together(i -> courses.update(members.get(i), ids.get(i), course(stops)));
                for (int i = 0; i < MEMBERS; i++) {
                    var saved = courses.get(members.get(i), ids.get(i)).getStops();
                    assertThat(saved).extracting(stop -> stop.getPlaceName()).containsExactly(stops);
                    assertThat(saved).extracting(stop -> stop.getStopOrder())
                            .containsExactlyElementsOf(IntStream.rangeClosed(1, stops.length).boxed().toList());
                }
            }
        }
    }

    /** 모두 같은 때에 시작하고, 하나라도 실패하면 그 예외를 던집니다. */
    private void together(IntConsumer edit) {
        CompletableFuture<Void> start = new CompletableFuture<>();
        var calls = IntStream.range(0, MEMBERS)
                .mapToObj(i -> start.thenRunAsync(() -> edit.accept(i), executor)).toList();
        start.complete(null);
        calls.forEach(CompletableFuture::join);
    }

    private static List<String> pick(List<Long> photos, int[] order) {
        return IntStream.of(order).mapToObj(i -> photos.get(i).toString()).toList();
    }

    /** 회원마다 사진을 네 장씩 올립니다. 파일 번호가 회원끼리 섞이도록 한 장씩 돌아가며 올립니다. */
    private List<List<Long>> uploadAll(List<Long> members, FileDomainType type) {
        List<List<Long>> photos = members.stream().map(member -> (List<Long>) new ArrayList<Long>()).toList();
        for (int n = 0; n < 4; n++) {
            for (int i = 0; i < MEMBERS; i++) {
                long id = Long.parseLong(files.upload(members.get(i), type,
                        new MockMultipartFile("file", "a.png", null, ImageSamples.plain("png"))).getFileId());
                photos.get(i).add(id);
                fileIds.add(id);
            }
        }
        return photos;
    }

    private LocalPostRequest post(List<String> images) {
        return json.convertValue(Map.of("title", "제목", "content", "본문", "contentTypeId", 39, "fileIds", images,
                "place", Map.of("sourceType", "TMAP", "externalPlaceId", "p", "placeName", "식당",
                        "address", "서울특별시 종로구 부암동 1", "lat", 37.59, "lng", 126.96)), LocalPostRequest.class);
    }

    private GuideRecruitRequest recruit(List<String> images) {
        return json.convertValue(Map.of("title", "제목", "description", "설명", "meetingPlace", "역", "maxParticipants", 3,
                "meetingAt", LocalDateTime.now().plusDays(3).withNano(0).toString(), "fileIds", images),
                GuideRecruitRequest.class);
    }

    private CourseRequest course(String... stops) {
        return json.convertValue(Map.of("title", "코스", "departure", Map.of("name", "역", "lat", 37.5, "lng", 127),
                "arrival", Map.of("name", "역", "lat", 37.5, "lng", 127), "departureTime", "2026-12-20T09:00:00",
                "stops", List.of(stops).stream().map(name -> Map.of("sourceType", "TMAP", "externalPlaceId", name,
                        "placeName", name, "lat", 37.5, "lng", 127)).toList()), CourseRequest.class);
    }

    private List<Long> newMembers() {
        LocalDateTime now = LocalDateTime.now();
        for (int i = 0; i < MEMBERS; i++) {
            userIds.add(users.signUp("google", UUID.randomUUID().toString(), "사진수정", now, now).getUserId());
        }
        return List.copyOf(userIds);
    }

    private long newPost(long userId) {
        jdbc.sql("""
                INSERT INTO local_posts (user_id, region_code, post_type, content_type_id, place_source,
                                         external_place_id, place_name, address, title, content)
                VALUES (:userId, '11110', 'PLACE', 39, 'TMAP', 'p', '식당', '서울특별시 종로구 부암동 1', '제목', '본문')
                """).param("userId", userId).update();
        return jdbc.sql("SELECT MAX(post_id) FROM local_posts WHERE user_id = :userId").param("userId", userId)
                .query(Long.class).single();
    }

    private long newRecruit(long userId) {
        jdbc.sql("""
                INSERT INTO guide_recruits (user_id, region_code, title, description, meeting_at, meeting_place,
                                            max_participants)
                VALUES (:userId, '11110', '제목', '설명', :meetingAt, '역', 3)
                """).param("userId", userId).param("meetingAt", LocalDateTime.now().plusDays(3)).update();
        return jdbc.sql("SELECT MAX(recruit_id) FROM guide_recruits WHERE user_id = :userId").param("userId", userId)
                .query(Long.class).single();
    }

    private static Path createUploadDir() {
        try {
            return Files.createTempDirectory("masil-image-edit-test");
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
