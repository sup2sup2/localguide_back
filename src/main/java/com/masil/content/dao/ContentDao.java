package com.masil.content.dao;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;

import com.masil.content.dto.ContentItem;
import com.masil.content.dto.ContentSearchCondition;

@Mapper
public interface ContentDao {
    List<ContentItem> findContents(ContentSearchCondition condition);

    long countContents(ContentSearchCondition condition);
}
