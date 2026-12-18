package com.masil.content.dao;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.masil.content.dto.RegionRow;
import com.masil.content.dto.SidoResponse;
import com.masil.content.dto.SigunguResponse;

@Mapper
public interface RegionDao {
    List<SidoResponse> findSidos();

    List<SigunguResponse> findSigungus(@Param("sidoCode") String sidoCode);

    boolean existsSido(@Param("sidoCode") String sidoCode);

    boolean existsSigungu(@Param("sidoCode") String sidoCode, @Param("sigunguCode") String sigunguCode);

    List<RegionRow> findAll();
}
