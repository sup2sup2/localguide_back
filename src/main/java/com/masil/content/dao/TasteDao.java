package com.masil.content.dao;

import java.util.Collection;
import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.masil.content.dto.SavedPlace;
import com.masil.content.dto.TasteSpot;

/** 회원의 취향을 계산할 때 읽는 기록입니다. 쓰는 SQL은 두지 않습니다. */
@Mapper
public interface TasteDao {
    List<SavedPlace> findLikedPlaces(@Param("userId") long userId, @Param("limit") int limit);

    List<SavedPlace> findCoursePlaces(@Param("userId") long userId, @Param("limit") int limit);

    List<TasteSpot> findByContentIds(@Param("contentIds") Collection<String> contentIds);

    /** places의 좌표 근처에 있고 이름에 그 장소 이름이 들어 있는 관광지입니다. */
    List<TasteSpot> findByNameAndPlace(@Param("regionCodes") Collection<String> regionCodes,
                                       @Param("places") Collection<SavedPlace> places);
}
