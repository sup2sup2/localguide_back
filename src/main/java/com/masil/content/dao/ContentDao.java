package com.masil.content.dao;

import java.util.List;
import java.util.Optional;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.masil.content.dto.ContentItem;
import com.masil.content.dto.RegionResponse;
import com.masil.content.dto.TourDetail;

@Mapper
public interface ContentDao {
    List<ContentItem> findVisible(@Param("source") String source, @Param("sort") String sort,
                                  @Param("region") String region, @Param("district") String district,
                                  @Param("type") Integer type, @Param("keyword") String keyword,
                                  @Param("size") int size, @Param("offset") long offset);

    long countVisible(@Param("source") String source, @Param("region") String region,
                      @Param("district") String district, @Param("type") Integer type,
                      @Param("keyword") String keyword);

    List<RegionResponse> regions();

    Optional<TourDetail> tourDetail(@Param("id") long id);

    void cacheTourOverview(@Param("id") long id, @Param("overview") String overview);
}
