package com.masil.content.service;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.masil.content.dao.RegionDao;
import com.masil.content.dto.SidoResponse;
import com.masil.content.dto.SigunguResponse;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class RegionService {
    private final RegionDao regionDao;

    @Transactional(readOnly = true)
    public List<SidoResponse> getSidos() {
        return regionDao.findSidos();
    }

    @Transactional(readOnly = true)
    public List<SigunguResponse> getSigungus(String sidoCode) {
        if (sidoCode == null || !regionDao.existsSido(sidoCode)) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
        return regionDao.findSigungus(sidoCode);
    }
}
