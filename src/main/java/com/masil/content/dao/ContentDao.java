package com.masil.content.dao;

import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.masil.content.dto.ContentItem;
import com.masil.content.dto.ContentPageResponse;
import com.masil.content.dto.ContentSearchCondition;
import com.masil.content.dto.RegionResponse;
import com.masil.content.dto.TourDetail;

@Repository
public class ContentDao {
    private static final String VISIBLE_CONTENT = """
            SELECT content_id AS id, 'tour' AS source, title, region_name, district_name,
                   address, content_type, image_url, NULL AS like_count, created_at
            FROM tour_place WHERE visible = TRUE
            UNION ALL
            SELECT id, 'local', title, region_name, district_name, address, content_type,
                   image_url, like_count, created_at
            FROM local_post WHERE visible = TRUE
            """;
    private static final String FILTERED_CONTENT = """
            FROM (%s) AS content
            WHERE (:source = 'all' OR source = :source)
              AND (:region IS NULL OR region_name = :region)
              AND (:district IS NULL OR district_name = :district)
              AND (:type IS NULL OR content_type = :type)
              AND (:keyword IS NULL OR title LIKE :keyword ESCAPE '!'
                                    OR address LIKE :keyword ESCAPE '!')
            """.formatted(VISIBLE_CONTENT);

    private final JdbcClient jdbc;

    public ContentDao(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public ContentPageResponse findVisible(ContentSearchCondition query) {
        String order = switch (query.sort()) {
            case "name" -> "title ASC, source ASC, id DESC";
            case "likes" -> "like_count DESC, created_at DESC, source ASC, id DESC";
            default -> "created_at DESC, source ASC, id DESC";
        };
        List<ContentItem> items = filtered("""
                SELECT id AS content_id, source, title, region_name, district_name, address,
                       content_type, image_url, like_count
                """ + FILTERED_CONTENT + " ORDER BY " + order + " LIMIT :size OFFSET :offset", query)
                .param("size", ContentSearchCondition.PAGE_SIZE)
                .param("offset", (query.page() - 1L) * ContentSearchCondition.PAGE_SIZE)
                .query(ContentItem.class)
                .list();
        long total = filtered("SELECT COUNT(*) " + FILTERED_CONTENT, query).query(Long.class).single();
        return new ContentPageResponse(items, query.page(), ContentSearchCondition.PAGE_SIZE, total,
                Math.ceilDiv(total, ContentSearchCondition.PAGE_SIZE));
    }

    private JdbcClient.StatementSpec filtered(String sql, ContentSearchCondition query) {
        String keyword = query.keyword() == null ? null : "%" + query.keyword()
                .replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
        return jdbc.sql(sql)
                .param("source", query.source())
                .param("region", query.region())
                .param("district", query.district())
                .param("type", query.type())
                .param("keyword", keyword);
    }

    public List<RegionResponse> regions() {
        return jdbc.sql("SELECT DISTINCT region_name, district_name FROM (" + VISIBLE_CONTENT
                        + ") AS content ORDER BY region_name, district_name")
                .query(RegionResponse.class)
                .list();
    }

    public Optional<TourDetail> tourDetail(long id) {
        return jdbc.sql("""
                SELECT p.content_id, p.title, p.region_name, p.district_name, p.address,
                       p.content_type, p.image_url, d.overview
                FROM tour_place p LEFT JOIN tour_place_detail d ON d.content_id = p.content_id
                WHERE p.content_id = :id AND p.visible = TRUE
                """)
                .param("id", id)
                .query(TourDetail.class)
                .optional();
    }

    public void cacheTourOverview(long id, String overview) {
        jdbc.sql("""
                INSERT INTO tour_place_detail (content_id, overview)
                SELECT content_id, :overview FROM tour_place WHERE content_id = :id AND visible = TRUE
                ON DUPLICATE KEY UPDATE content_id = tour_place_detail.content_id
                """)
                .param("id", id).param("overview", overview).update();
    }

}
