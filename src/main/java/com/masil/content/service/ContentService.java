package com.masil.content.service;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.masil.content.dao.ContentDao;
import com.masil.content.dao.RegionDao;
import com.masil.content.dto.ContentItem;
import com.masil.content.dto.ContentPageResponse;
import com.masil.content.dto.ContentSearchCondition;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class ContentService {
    private final ContentDao contentDao;
    private final RegionDao regionDao;

    @Transactional(readOnly = true)
    public ContentPageResponse getContents(ContentSearchCondition condition) {
        validateRegion(condition);
        long total = contentDao.countContents(condition);
        List<ContentItem> content = condition.getOffset() < total ? contentDao.findContents(condition) : List.of();
        return new ContentPageResponse(content, condition.getPage(), condition.getSize(), total,
                Math.ceilDiv(total, condition.getSize()));
    }

    /** 지역 마스터에 없는 코드나 서로 다른 시/도·시/군/구 조합은 400입니다. */
    private void validateRegion(ContentSearchCondition condition) {
        String sidoCode = condition.getSidoCode();
        String sigunguCode = condition.getSigunguCode();
        boolean valid = sigunguCode != null ? regionDao.existsSigungu(sidoCode, sigunguCode)
                : sidoCode == null || regionDao.existsSido(sidoCode);
        if (!valid) {
            throw new BusinessException(ErrorCode.INVALID_PAGE_REQUEST);
        }
    }
}
