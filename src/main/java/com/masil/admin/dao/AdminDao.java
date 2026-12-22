package com.masil.admin.dao;

import java.util.List;
import java.util.Optional;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.masil.admin.domain.AdminContentType;
import com.masil.admin.dto.AdminHiddenContentResponse;
import com.masil.admin.dto.AdminPageRequest;
import com.masil.admin.dto.AdminUserRow;
import com.masil.admin.dto.AdminUserSearchCondition;
import com.masil.admin.dto.TourSyncLogResponse;
import com.masil.localpost.dto.CommentRow;

/**
 * 관리자 대시보드(F901)가 다른 기능의 테이블(users, local_verifications, local_posts, comments,
 * guide_recruits, tour_sync_logs)에 쓰는 SQL입니다. 각 기능의 매퍼에 없는 조회·숨김·삭제만 둡니다.
 * 숨김·삭제는 서비스가 대상 행(댓글은 소속 글)을 먼저 잠근 뒤에 부릅니다.
 */
@Mapper
public interface AdminDao {
    List<AdminUserRow> findUsers(@Param("condition") AdminUserSearchCondition condition);

    long countUsers(@Param("condition") AdminUserSearchCondition condition);

    /** 숨긴 콘텐츠를 ID 내림차순으로 읽습니다. */
    List<AdminHiddenContentResponse> findHiddenContents(@Param("type") AdminContentType type,
                                                        @Param("page") AdminPageRequest page);

    long countHiddenContents(@Param("type") AdminContentType type);

    /**
     * 댓글 행을 배타 잠금하고 최신 커밋을 읽습니다(닉네임은 채우지 않음). 소속 글을 먼저 잠근 뒤 부릅니다.
     * 일반 SELECT는 같은 트랜잭션에서 앞서 읽은 값(MyBatis 1차 캐시, REPEATABLE READ 스냅숏)을 돌려주므로 쓰지 않습니다.
     */
    Optional<CommentRow> findCommentForUpdate(@Param("commentId") long commentId);

    /** 수정 시각(updated_at)은 그대로 둡니다. */
    int updatePostHidden(@Param("postId") long postId, @Param("hidden") boolean hidden);

    int updateCommentHidden(@Param("commentId") long commentId, @Param("hidden") boolean hidden);

    int updateRecruitHidden(@Param("recruitId") long recruitId, @Param("hidden") boolean hidden);

    /** 신청은 함께 지워지고(CASCADE), 결제 기록과 채팅방은 남으며 연결만 끊깁니다(SET NULL). */
    int deleteRecruit(@Param("recruitId") long recruitId);

    List<TourSyncLogResponse> findTourSyncLogs(@Param("page") AdminPageRequest page);

    long countTourSyncLogs();
}
