package com.masil.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.UUID;

import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.scripting.defaults.DefaultParameterHandler;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import com.masil.content.dao.ContentDao;
import com.masil.content.dao.TourSpotDao;
import com.masil.content.dto.ContentItem;
import com.masil.content.dto.ContentSearchCondition;
import com.masil.content.service.ContentService;

/**
 * 통합 목록과 근처 장소의 SQL을 실제 MySQL에서 확인합니다. 테스트 DB(MASIL_DB_PORT=23306)에서만 돌립니다.
 * 넣은 자료는 테스트마다 롤백하므로 남지 않습니다.
 */
@SpringBootTest(properties = "masil.auth.jwt-secret=YWJjZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXphYmNkZWY=")
@ActiveProfiles("local")
@Transactional
@EnabledIfEnvironmentVariable(named = "MASIL_RUN_MYSQL_TESTS", matches = "true")
// Without an explicit port the local profile falls back to the development DB, which these tests write to.
@EnabledIfEnvironmentVariable(named = "MASIL_DB_PORT", matches = "\\d+")
class ContentQueryTest {
    /** 두 표를 모두 이은 뒤 조건과 정렬을 거는 처음 쿼리입니다. 느리지만 뜻이 분명해 결과의 기준으로 씁니다. */
    private static final String EXPECTED = """
            FROM (
                SELECT 'TOUR' AS source, s.spot_id AS id, s.title, s.region_code, r.sido_code,
                       CONCAT_WS(' ', r.sido_name, r.sigungu_name) AS region_name, s.content_type_id,
                       s.addr1 AS address, s.first_image AS thumbnail_url, s.modified_at AS sort_at,
                       NULL AS like_count
                FROM tour_spots s
                JOIN regions r ON r.region_code = s.region_code
                WHERE s.show_flag = 1
                UNION ALL
                SELECT 'LOCAL', p.post_id, p.title, p.region_code, r.sido_code,
                       CONCAT_WS(' ', r.sido_name, r.sigungu_name), p.content_type_id,
                       p.address, NULL, p.created_at, p.like_count
                FROM local_posts p
                JOIN regions r ON r.region_code = p.region_code
                WHERE p.is_hidden = 0
            ) AS c
            WHERE (:source = 'ALL' OR c.source = :source)
              AND (:sigungu IS NULL OR c.region_code = :sigungu)
              AND (:sigungu IS NOT NULL OR :sido IS NULL OR c.sido_code = :sido)
              AND (:type IS NULL OR c.content_type_id = :type)
              AND (:keyword IS NULL OR c.title LIKE :keyword ESCAPE '!' OR c.address LIKE :keyword ESCAPE '!')
            """;
    private static final String EXPECTED_ITEMS = """
            SELECT c.source, CAST(c.id AS CHAR) AS id, c.title, c.region_code, c.region_name, c.content_type_id,
                   c.address,
                   CASE WHEN c.source = 'LOCAL' THEN (
                       SELECT CONCAT('/api/v1/files/', i.file_id, '/download')
                       FROM local_post_images i WHERE i.post_id = c.id ORDER BY i.sort_order LIMIT 1
                   ) ELSE c.thumbnail_url END AS thumbnail_url,
                   c.sort_at, c.like_count,
                   CASE WHEN c.source = 'LOCAL' THEN (
                       SELECT COUNT(*) FROM comments m
                       LEFT JOIN comments parent ON parent.comment_id = m.parent_comment_id
                       WHERE m.post_id = c.id AND m.is_hidden = 0 AND COALESCE(parent.is_hidden, 0) = 0
                   ) END AS comment_count
            """;
    private static final Map<String, String> EXPECTED_ORDER = Map.of(
            "latest", "ORDER BY c.source = 'TOUR' AND COALESCE(c.thumbnail_url, '') = '', c.sort_at IS NULL,"
                    + " c.sort_at DESC, c.source ASC, c.id DESC",
            "title", "ORDER BY c.title COLLATE utf8mb4_0900_ai_ci ASC, c.source ASC, c.id ASC",
            "likes", "ORDER BY c.source ASC, COALESCE(c.like_count, 0) DESC, c.sort_at IS NULL, c.sort_at DESC,"
                    + " c.id DESC");

    private static final List<String> SOURCES = List.of("ALL", "TOUR", "LOCAL");
    private static final List<String> SORTS = List.of("latest", "title", "likes");
    private static final int[] TYPES = {12, 14, 15, 25, 28, 32, 38, 39};
    /** 시도 셋과 그 안의 시군구입니다. */
    private static final String[] REGIONS = {"11110", "11140", "47130", "47150", "50110"};
    /** 정렬에서 같은 값으로 보는 이름(대소문자, 악센트)과 LIKE에서 뜻이 있는 글자를 섞었습니다. */
    private static final String[] TITLES = {"경주 산책길", "경주 산책길", "Cafe", "café", "CAFE", "100% 식당", "100_식당",
            "느낌!", "가", "산책", "한옥 100", "a\\b"};
    private static final String[] ADDRESSES = {null, "", "경북 경주시 산책로 1", "서울 종로구 100%", "제주시 cafe"};
    /** 사진이 없는 곳은 NULL과 빈 문자열 두 가지입니다. */
    private static final String[] IMAGES = {null, "", "https://example.com/1.jpg", "https://example.com/2.jpg"};
    private static final String[] KEYWORDS = {"산책", "cafe", "100%", "100_", "!", "\\", "경주", "없는 말 zz"};

    @Autowired
    ContentDao contents;

    @Autowired
    ContentService service;

    @Autowired
    TourSpotDao tourSpots;

    @Autowired
    SqlSessionFactory sessions;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    JdbcTemplate template;

    private final Random random = new Random(20261223);

    @BeforeEach
    void setUp() {
        LocalDateTime start = LocalDateTime.of(2026, 12, 1, 0, 0);
        List<Object[]> spots = new ArrayList<>();
        for (int i = 0; i < 400; i++) {
            // 같은 시각이 여럿이고 추천 글과도 겹칩니다. 수정 시각이 없는 곳과 숨긴 곳도 있습니다.
            spots.add(new Object[] {"it-list-" + i, TYPES[random.nextInt(TYPES.length)], pick(REGIONS), pick(TITLES),
                    pick(ADDRESSES), pick(IMAGES),
                    random.nextInt(8) == 0 ? 0 : 1,
                    random.nextInt(10) == 0 ? null : start.plusHours(random.nextInt(40))});
        }
        template.batchUpdate("""
                INSERT INTO tour_spots (content_id, content_type_id, region_code, title, addr1, first_image, show_flag,
                                        modified_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, spots);

        String key = UUID.randomUUID().toString();
        jdbc.sql("""
                INSERT INTO users (provider, provider_user_id, nickname, terms_agreed_at, privacy_agreed_at)
                VALUES ('KAKAO', :key, :name, NOW(), NOW())
                """).param("key", key).param("name", "it-" + key.substring(0, 8)).update();
        long user = lastId();
        List<Object[]> posts = new ArrayList<>();
        for (int i = 0; i < 300; i++) {
            posts.add(new Object[] {user, pick(REGIONS), TYPES[random.nextInt(TYPES.length)], pick(TITLES),
                    pick(ADDRESSES), random.nextInt(4), random.nextInt(8) == 0 ? 1 : 0,
                    start.plusHours(random.nextInt(40))});
        }
        template.batchUpdate("""
                INSERT INTO local_posts (user_id, region_code, content_type_id, title, address, like_count, is_hidden,
                                         created_at, content)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, '')
                """, posts);
        // 사진은 글의 절반에 두 장씩, 댓글은 숨긴 댓글과 숨긴 댓글의 대댓글까지 붙입니다.
        jdbc.sql("""
                INSERT INTO files (uploader_id, domain_type, original_name, stored_name, storage_path, content_type,
                                   file_size)
                SELECT :user, 'LOCAL_POST', CONCAT(p.post_id, '-', n.n), CONCAT('it-list-', p.post_id, '-', n.n), 'x',
                       'image/png', 1
                FROM local_posts p JOIN (SELECT 1 AS n UNION ALL SELECT 2) n
                WHERE p.user_id = :user AND p.post_id % 2 = 0
                """).param("user", user).update();
        jdbc.sql("""
                INSERT INTO local_post_images (post_id, file_id, sort_order)
                SELECT SUBSTRING_INDEX(original_name, '-', 1), file_id, 3 - SUBSTRING_INDEX(original_name, '-', -1)
                FROM files WHERE uploader_id = :user
                """).param("user", user).update();
        jdbc.sql("""
                INSERT INTO comments (post_id, user_id, content, is_hidden)
                SELECT p.post_id, :user, '댓글', n.n % 2
                FROM local_posts p JOIN (SELECT 1 AS n UNION ALL SELECT 2 UNION ALL SELECT 3) n
                WHERE p.user_id = :user AND p.post_id % 3 != 0
                """).param("user", user).update();
        jdbc.sql("""
                INSERT INTO comments (post_id, user_id, parent_comment_id, content)
                SELECT post_id, :user, comment_id, '대댓글' FROM comments WHERE user_id = :user
                """).param("user", user).update();
    }

    /** 출처·정렬·지역·유형·검색어의 모든 조합을 처음, 가운데, 마지막, 마지막 다음 쪽에서 비교합니다. */
    @Test
    void listIsTheSameAsSortingEverythingForEveryCombination() {
        String[][] places = {{null, null}, {"11", null}, {"47", null}, {"47", "47130"}, {"50", "50110"}, {"26", null}};
        int withItems = 0;
        for (String source : SOURCES) {
            for (String sort : SORTS) {
                for (String[] place : places) {
                    for (Integer type : new Integer[] {null, 12, 25}) {
                        for (String keyword : new String[] {null, "산책", "100%", "없는 말 zz"}) {
                            long total = expectedCount(condition(source, place, type, keyword, sort, 1));
                            int last = (int) Math.max(1, Math.ceilDiv(total, 12));
                            for (int page : new int[] {1, (last + 1) / 2, last, last + 1}) {
                                withItems += compare(condition(source, place, type, keyword, sort, page)) > 0 ? 1 : 0;
                            }
                        }
                    }
                }
            }
        }
        assertThat(withItems).isGreaterThan(1000);
    }

    @Test
    void listIsTheSameAsSortingEverythingForRandomConditions() {
        int withItems = 0;
        for (int i = 0; i < 1500; i++) {
            String region = pick(REGIONS);
            String[] place = switch (random.nextInt(4)) {
                case 0 -> new String[] {region.substring(0, 2), null};
                case 1 -> new String[] {region.substring(0, 2), region};
                default -> new String[] {null, null};
            };
            withItems += compare(condition(pick(SOURCES.toArray(String[]::new)), place,
                    random.nextInt(3) == 0 ? TYPES[random.nextInt(TYPES.length)] : null,
                    random.nextInt(3) == 0 ? pick(KEYWORDS) : null, pick(SORTS.toArray(String[]::new)),
                    1 + random.nextInt(random.nextBoolean() ? 3 : 60))) > 0 ? 1 : 0;
        }
        assertThat(withItems).isGreaterThan(500);
    }

    /** 쪽을 처음부터 끝까지 넘기면 빠지거나 두 번 나오는 글이 없습니다. */
    @Test
    void everyItemAppearsOnceAcrossPages() {
        String[] everywhere = new String[2];
        String[] sido = {"47", null};
        for (String source : SOURCES) {
            for (String sort : SORTS) {
                for (ContentSearchCondition first : List.of(condition(source, everywhere, null, null, sort, 1),
                        condition(source, sido, null, null, sort, 1), condition(source, everywhere, 12, null, sort, 1),
                        condition(source, everywhere, null, "산책", sort, 1),
                        condition(source, sido, 12, "산책", sort, 1))) {
                    List<String> seen = new ArrayList<>();
                    long total = expectedCount(first);
                    for (int page = 1; page <= Math.ceilDiv(total, 12); page++) {
                        contents.findContents(condition(source, new String[] {first.getSidoCode(), null},
                                        first.getContentTypeId(), first.getKeyword(), sort, page))
                                .forEach(item -> seen.add(item.getSource() + item.getId()));
                    }
                    assertThat(seen).hasSize((int) total).doesNotHaveDuplicates();
                }
            }
        }
    }

    /** 최신순에서 사진 없는 관광지는 더 최근이어도 뒤로 가고, 사진 없는 추천 글은 날짜 자리에 그대로 있습니다. */
    @Test
    void latestPutsOnlySpotsWithoutPhotosLast() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 20, 0, 0);
        String title = "사진 먼저 확인";
        Object[][] spots = {{"new-null", null, now.plusHours(5)}, {"new-blank", "", now.plusHours(4)},
                {"photo", "https://example.com/p.jpg", now.plusHours(3)},
                {"old-photo", "https://example.com/o.jpg", now.plusHours(1)},
                {"undated-photo", "https://example.com/u.jpg", null}, {"undated", null, null}};
        for (Object[] spot : spots) {
            jdbc.sql("""
                    INSERT INTO tour_spots (content_id, content_type_id, region_code, title, addr1, first_image,
                                            modified_at)
                    VALUES (:id, 12, '47130', :title, :id, :image, :at)
                    """).param("id", spot[0]).param("title", title).param("image", spot[1]).param("at", spot[2])
                    .update();
        }
        jdbc.sql("""
                INSERT INTO local_posts (user_id, region_code, content_type_id, title, address, created_at, content)
                SELECT MAX(user_id), '47130', 12, :title, 'note', :at, '' FROM users
                """).param("title", title).param("at", now.plusHours(2)).update();

        assertThat(contents.findContents(condition("ALL", new String[2], null, title, "latest", 1)))
                .extracting(ContentItem::getAddress)
                .containsExactly("photo", "note", "old-photo", "undated-photo", "new-null", "new-blank", "undated");
        assertThat(contents.findContents(condition("ALL", new String[] {"47", "47130"}, 12, null, "latest", 1)))
                .extracting(ContentItem::getAddress).startsWith("photo", "note", "old-photo")
                .doesNotContain("new-null", "new-blank");
    }

    @Test
    void aChosenSourceDoesNotReadTheOtherTable() {
        for (String sort : SORTS) {
            for (String statement : List.of("findContents", "countContents")) {
                String id = ContentDao.class.getName() + "." + statement;
                assertThat(plan(id, condition("TOUR", new String[2], 12, "산책", sort, 1))).containsKey("s")
                        .doesNotContainKey("p");
                assertThat(plan(id, condition("LOCAL", new String[2], 12, "산책", sort, 1))).containsKey("p")
                        .doesNotContainKey("s");
            }
        }
    }

    /** 최신순은 목록 인덱스를 거꾸로 읽다 멈추고, 끝까지 봐야 하는 이름순과 검색은 목록 인덱스를 거치지 않습니다. */
    @Test
    void theListIndexIsUsedOnlyWhenReadingCanStopEarly() {
        String find = ContentDao.class.getName() + ".findContents";
        assertThat(plan(find, condition("ALL", new String[2], null, null, "latest", 1)))
                .containsEntry("s", "idx_tour_spots_list").containsEntry("p", "idx_local_posts_list");
        assertThat(plan(find, condition("ALL", new String[2], null, null, "title", 1)))
                .containsEntry("s", null).containsEntry("p", null);
        assertThat(plan(ContentDao.class.getName() + ".countContents",
                condition("ALL", new String[2], null, "산책", "latest", 1)))
                .containsEntry("s", null).containsEntry("p", null);
    }

    @Test
    void nearbySpotsAreFoundThroughTheCoordinateIndex() {
        List<Object[]> spots = new ArrayList<>();
        for (int i = 0; i < 4000; i++) {
            spots.add(new Object[] {"it-near-" + i, TYPES[i % TYPES.length], 126.5 + random.nextInt(3000) / 1000.0,
                    34.5 + random.nextInt(3000) / 1000.0});
        }
        template.batchUpdate("""
                INSERT INTO tour_spots (content_id, content_type_id, region_code, title, first_image, mapx, mapy)
                VALUES (?, ?, '47130', '근처', 'x', ?, ?)
                """, spots);

        Map<String, Object> params = Map.of("spotId", 0L, "mapx", new BigDecimal("128.0"), "mapy",
                new BigDecimal("36.0"), "contentTypeIds", List.of(12, 14, 28), "limit", 4);
        assertThat(plan(TourSpotDao.class.getName() + ".findNearby", params))
                .containsEntry("tour_spots", "idx_tour_spots_nearby");
        assertThat(tourSpots.findNearby(0, new BigDecimal("128.0"), new BigDecimal("36.0"), List.of(12, 14, 28), 4))
                .hasSize(4);
    }

    /** 새 쿼리와 기준 쿼리의 전체 건수와 이 쪽의 모든 칸, 순서를 비교하고 이 쪽의 건수를 돌려줍니다. */
    private int compare(ContentSearchCondition condition) {
        String label = Arrays.toString(new Object[] {condition.getSource(), condition.getSort(),
                condition.getSidoCode(), condition.getSigunguCode(), condition.getContentTypeId(),
                condition.getKeyword(), condition.getPage()});
        List<List<Object>> expected = new NamedParameterJdbcTemplate(template).query(
                EXPECTED_ITEMS + EXPECTED + EXPECTED_ORDER.get(condition.getSort()) + " LIMIT :size OFFSET :offset",
                params(condition), (row, i) -> Arrays.asList(row.getString(1), row.getString(2), row.getString(3),
                        row.getString(4), row.getString(5), row.getObject(6, Integer.class), row.getString(7),
                        row.getString(8), row.getObject(9, LocalDateTime.class), row.getObject(10, Integer.class),
                        row.getObject(11, Integer.class)));
        assertThat(rows(contents.findContents(condition))).as(label).isEqualTo(expected);

        var response = service.getContents(condition);
        assertThat(rows(response.getContent())).as(label).isEqualTo(expected);
        assertThat(response.getTotalElements()).as(label).isEqualTo(expectedCount(condition));
        return expected.size();
    }

    private static List<List<Object>> rows(List<ContentItem> items) {
        return items.stream().map(i -> Arrays.<Object>asList(i.getSource(), i.getId(), i.getTitle(), i.getRegionCode(),
                i.getRegionName(), i.getContentTypeId(), i.getAddress(), i.getThumbnailUrl(), i.getSortAt(),
                i.getLikeCount(), i.getCommentCount())).toList();
    }

    private long expectedCount(ContentSearchCondition condition) {
        return new NamedParameterJdbcTemplate(template).queryForObject("SELECT COUNT(*) " + EXPECTED,
                params(condition), Long.class);
    }

    private static Map<String, Object> params(ContentSearchCondition condition) {
        Map<String, Object> params = new HashMap<>();
        params.put("source", condition.getSource());
        params.put("sido", condition.getSidoCode());
        params.put("sigungu", condition.getSigunguCode());
        params.put("type", condition.getContentTypeId());
        params.put("keyword", condition.getKeywordPattern());
        params.put("size", condition.getSize());
        params.put("offset", condition.getOffset());
        return params;
    }

    private static ContentSearchCondition condition(String source, String[] place, Integer type, String keyword,
                                                    String sort, int page) {
        return ContentSearchCondition.of(source, place[0], place[1], type, keyword, sort, page, null);
    }

    /** 매퍼의 쿼리를 EXPLAIN한 표 별칭별 인덱스입니다. 인덱스를 쓰지 않으면 값이 null입니다. */
    private Map<String, String> plan(String statementId, Object parameter) {
        MappedStatement statement = sessions.getConfiguration().getMappedStatement(statementId);
        BoundSql sql = statement.getBoundSql(parameter);
        return template.execute((Connection connection) -> {
            try (PreparedStatement explain = connection.prepareStatement("EXPLAIN " + sql.getSql())) {
                new DefaultParameterHandler(statement, parameter, sql).setParameters(explain);
                Map<String, String> keys = new HashMap<>();
                try (ResultSet rows = explain.executeQuery()) {
                    while (rows.next()) {
                        String table = rows.getString("table");
                        String key = rows.getString("key");
                        // 같은 표를 여러 번 읽으면서 인덱스가 다르면 모두 적습니다.
                        keys.put(table, !keys.containsKey(table) || Objects.equals(keys.get(table), key) ? key
                                : keys.get(table) + "," + key);
                    }
                }
                return keys;
            }
        });
    }

    private long lastId() {
        return jdbc.sql("SELECT LAST_INSERT_ID()").query(Long.class).single();
    }

    private String pick(String[] values) {
        return values[random.nextInt(values.length)];
    }
}
