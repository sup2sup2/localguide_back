package com.masil.localpost.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.LongStream;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import com.masil.content.dao.RegionDao;
import com.masil.content.dao.TourSpotDao;
import com.masil.content.dto.RegionRow;
import com.masil.course.service.CourseService;
import com.masil.file.domain.FileDomainType;
import com.masil.file.service.FileService;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.localpost.dao.LocalPostDao;
import com.masil.localpost.dto.LocalPostImageResponse;
import com.masil.localpost.dto.LocalPostRequest;
import com.masil.localpost.dto.LocalPostRow;
import com.masil.localpost.dto.LocalPostUpdate;

import tools.jackson.databind.json.JsonMapper;

class LocalPostServiceTest {
    private static final long OWNER = 7L;
    private static final long OTHER = 8L;
    private static final long POST = 100L;
    private static final long COURSE = 50L;
    private final JsonMapper json = JsonMapper.builder().build();
    private LocalPostDao posts;
    private CourseService courses;
    private FileService files;
    private TourSpotDao tourSpots;
    private LocalPostService service;

    @BeforeEach
    void setUp() {
        posts = mock(LocalPostDao.class);
        courses = mock(CourseService.class);
        files = mock(FileService.class);
        tourSpots = mock(TourSpotDao.class);
        RegionDao regions = mock(RegionDao.class);
        List<RegionRow> regionRows = List.of(region("11", "서울특별시", null, 1), region("11110", "서울특별시", "종로구", 2),
                region("11140", "서울특별시", "중구", 2));
        when(regions.findAll()).thenReturn(regionRows);
        service = new LocalPostService(posts, courses, files, tourSpots, regions);
    }

    // ---- 조회 ----

    @Test
    void anyoneSeesPublicPostAndOnlyOwnerCanEdit() {
        givenPost("PLACE", false);
        when(posts.findImageFileIds(POST)).thenReturn(List.of(3L, 1L));

        var detail = service.get(null, POST);

        assertThat(detail.getPostId()).isEqualTo("100");
        assertThat(detail.isEditable()).isFalse();
        assertThat(detail.getPlace().getPlaceName()).isEqualTo("작은 식탁");
        assertThat(detail.getCourse()).isNull();
        assertThat(detail.getImages()).extracting(LocalPostImageResponse::getUrl)
                .containsExactly("/api/v1/files/3/download", "/api/v1/files/1/download");
        assertThat(service.get(OTHER, POST).isEditable()).isFalse();
        assertThat(service.get(OWNER, POST).isEditable()).isTrue();
    }

    @Test
    void hiddenPostIsVisibleOnlyToOwner() {
        givenPost("PLACE", true);

        assertError(() -> service.get(null, POST), ErrorCode.NOT_FOUND);
        assertError(() -> service.get(OTHER, POST), ErrorCode.NOT_FOUND);
        assertThat(service.get(OWNER, POST).isHidden()).isTrue();
        assertError(() -> service.get(OWNER, 999L), ErrorCode.NOT_FOUND);
    }

    // ---- 수정·삭제 권한 ----

    @Test
    void othersCannotUpdateOrDelete() {
        givenPost("PLACE", false);
        assertError(() -> service.update(OTHER, POST, place(body -> { })), ErrorCode.FORBIDDEN);
        assertError(() -> service.delete(OTHER, POST), ErrorCode.FORBIDDEN);

        givenPost("PLACE", true);
        assertError(() -> service.update(OTHER, POST, place(body -> { })), ErrorCode.NOT_FOUND);
        assertError(() -> service.delete(OTHER, POST), ErrorCode.NOT_FOUND);

        verify(posts, never()).updatePost(anyLong(), any());
        verify(posts, never()).deletePost(anyLong());
        verifyNoInteractions(files);
    }

    @Test
    void deleteMarksImagesBeforeRemovingPost() {
        givenPost("PLACE", false);
        when(posts.findImageFileIds(POST)).thenReturn(List.of(1L, 2L));

        service.delete(OWNER, POST);

        var order = inOrder(files, posts);
        order.verify(files).markForDeletion(List.of(1L, 2L));
        order.verify(posts).deletePost(POST);
    }

    // ---- 장소 추천 수정 ----

    @Test
    void updateReplacesPlaceAndImagesInRequestOrder() {
        givenPost("PLACE", false);
        when(posts.findImageFileIds(POST)).thenReturn(List.of(1L, 2L, 3L));

        service.update(OWNER, POST, place(body -> body.put("fileIds", List.of("4", "3"))));

        ArgumentCaptor<LocalPostUpdate> update = ArgumentCaptor.forClass(LocalPostUpdate.class);
        verify(posts).updatePost(eq(POST), update.capture());
        assertThat(update.getValue().getTitle()).isEqualTo("골목 식당");
        assertThat(update.getValue().getLat()).isEqualTo(new BigDecimal("37.5730000"));
        assertThat(update.getValue().getCourseId()).isNull();
        verify(files).requireUsable(List.of(4L, 3L), OWNER, FileDomainType.LOCAL_POST);
        verify(files).markForDeletion(List.of(1L, 2L));
        verify(posts).insertImages(POST, List.of(4L, 3L));
    }

    @Test
    void emptyFileIdsRemovesAllImages() {
        givenPost("PLACE", false);
        when(posts.findImageFileIds(POST)).thenReturn(List.of(1L));

        service.update(OWNER, POST, place(body -> body.put("fileIds", List.of())));

        verify(files).markForDeletion(List.of(1L));
        verify(posts).deleteImages(POST);
        verify(posts, never()).insertImages(anyLong(), anyList());
    }

    @Test
    void imageOfAnotherPostOrAnotherUserIsRejected() {
        givenPost("PLACE", false);
        when(posts.existsImageOfOtherPost(POST, List.of(1L))).thenReturn(true);
        assertError(() -> service.update(OWNER, POST, place(body -> { })), ErrorCode.INVALID_REQUEST);

        doThrow(new BusinessException(ErrorCode.FILE_NOT_FOUND)).when(files)
                .requireUsable(anyList(), anyLong(), any());
        assertError(() -> service.update(OWNER, POST, place(body -> { })), ErrorCode.FILE_NOT_FOUND);

        verify(posts, never()).deleteImages(anyLong());
        verify(posts, never()).updatePost(anyLong(), any());
    }

    @Test
    void placeMustBeInsidePostRegion() {
        givenPost("PLACE", false);
        when(tourSpots.findRegionCodeByContentId("near")).thenReturn(Optional.of("11110"));
        when(tourSpots.findRegionCodeByContentId("sidoOnly")).thenReturn(Optional.of("11"));
        when(tourSpots.findRegionCodeByContentId("far")).thenReturn(Optional.of("26200"));

        service.update(OWNER, POST, tourPlace("near"));
        // 시/군/구를 알 수 없는 관광 정보는 시/도만 비교합니다.
        service.update(OWNER, POST, tourPlace("sidoOnly"));

        assertError(() -> service.update(OWNER, POST, tourPlace("far")), ErrorCode.PLACE_REGION_MISMATCH);
        assertError(() -> service.update(OWNER, POST, tourPlace("missing")), ErrorCode.PLACE_NOT_FOUND);
        assertError(() -> service.update(OWNER, POST, place(body -> placeOf(body).put("address", "서울 중구 세종대로 1"))),
                ErrorCode.PLACE_REGION_MISMATCH);
        assertError(() -> service.update(OWNER, POST, place(body -> placeOf(body).put("address", "알 수 없는 주소"))),
                ErrorCode.PLACE_REGION_MISMATCH);
    }

    @Test
    void rejectsInvalidPlaceRequests() {
        givenPost("PLACE", false);
        List<Consumer<Map<String, Object>>> invalid = List.of(
                body -> body.put("title", " "),
                body -> body.put("title", "가".repeat(151)),
                body -> body.put("content", ""),
                body -> body.put("content", "가".repeat(LocalPostService.MAX_CONTENT_LENGTH + 1)),
                body -> body.put("postType", "COURSE"),
                body -> body.put("courseId", COURSE),
                body -> body.put("contentTypeId", 25),
                body -> body.remove("contentTypeId"),
                body -> body.remove("fileIds"),
                body -> body.put("fileIds", LongStream.rangeClosed(1, 11).boxed().toList()),
                body -> body.remove("place"),
                body -> placeOf(body).put("sourceType", "KAKAO"),
                body -> placeOf(body).remove("address"),
                body -> placeOf(body).put("lat", 91));

        for (Consumer<Map<String, Object>> change : invalid) {
            assertError(() -> service.update(OWNER, POST, place(change)), ErrorCode.INVALID_REQUEST);
        }
        assertError(() -> service.update(OWNER, POST, null), ErrorCode.INVALID_REQUEST);
        verify(posts, never()).updatePost(anyLong(), any());
        verifyNoInteractions(files);
    }

    // ---- 코스 추천 수정 ----

    @Test
    void courseUpdateLinksOwnCourse() {
        givenPost("COURSE", false);

        service.update(OWNER, POST, course(body -> { }));

        verify(courses).requireOwn(OWNER, COURSE);
        ArgumentCaptor<LocalPostUpdate> update = ArgumentCaptor.forClass(LocalPostUpdate.class);
        verify(posts).updatePost(eq(POST), update.capture());
        assertThat(update.getValue().getContentTypeId()).isEqualTo(25);
        assertThat(update.getValue().getCourseId()).isEqualTo(COURSE);
        assertThat(update.getValue().getPlaceName()).isNull();
    }

    @Test
    void courseUpdateRejectsMissingOrForeignCourseAndPlaceValues() {
        givenPost("COURSE", false);
        List<Consumer<Map<String, Object>>> invalid = List.of(
                body -> body.remove("courseId"),
                body -> body.put("fileIds", List.of(1)),
                body -> body.put("contentTypeId", 39),
                body -> body.put("place", Map.of("sourceType", "TMAP")));
        for (Consumer<Map<String, Object>> change : invalid) {
            assertError(() -> service.update(OWNER, POST, course(change)), ErrorCode.INVALID_REQUEST);
        }

        doThrow(new BusinessException(ErrorCode.NOT_FOUND)).when(courses).requireOwn(OWNER, COURSE);
        assertError(() -> service.update(OWNER, POST, course(body -> { })), ErrorCode.NOT_FOUND);
        verify(posts, never()).updatePost(anyLong(), any());
    }

    // ---- 도우미 ----

    private void givenPost(String postType, boolean hidden) {
        LocalPostRow row = new LocalPostRow();
        ReflectionTestUtils.setField(row, "postId", POST);
        ReflectionTestUtils.setField(row, "userId", OWNER);
        ReflectionTestUtils.setField(row, "nickname", "현지인");
        ReflectionTestUtils.setField(row, "regionCode", "11110");
        ReflectionTestUtils.setField(row, "postType", postType);
        ReflectionTestUtils.setField(row, "placeName", "작은 식탁");
        ReflectionTestUtils.setField(row, "hidden", hidden);
        when(posts.findPost(POST)).thenReturn(Optional.of(row));
        when(posts.findPostForUpdate(POST)).thenReturn(Optional.of(row));
    }

    private LocalPostRequest place(Consumer<Map<String, Object>> change) {
        Map<String, Object> place = new HashMap<>(Map.of("sourceType", "TMAP", "externalPlaceId", "poi-1",
                "placeName", "작은 식탁", "address", "서울 종로구 사직로 1", "lat", 37.573, "lng", 126.979));
        Map<String, Object> body = new HashMap<>(Map.of("title", " 골목 식당 ", "content", "맛있어요",
                "contentTypeId", 39, "place", place, "fileIds", List.of(1)));
        change.accept(body);
        return json.convertValue(body, LocalPostRequest.class);
    }

    private LocalPostRequest tourPlace(String contentId) {
        return place(body -> {
            placeOf(body).put("sourceType", "TOUR_API");
            placeOf(body).put("externalPlaceId", contentId);
        });
    }

    private LocalPostRequest course(Consumer<Map<String, Object>> change) {
        Map<String, Object> body = new HashMap<>(Map.of("title", "동네 한 바퀴", "content", "걷기 좋아요",
                "courseId", Long.toString(COURSE)));
        change.accept(body);
        return json.convertValue(body, LocalPostRequest.class);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> placeOf(Map<String, Object> body) {
        return (Map<String, Object>) body.get("place");
    }

    private static RegionRow region(String code, String sidoName, String sigunguName, int level) {
        RegionRow row = new RegionRow();
        ReflectionTestUtils.setField(row, "regionCode", code);
        ReflectionTestUtils.setField(row, "sidoCode", code.substring(0, 2));
        ReflectionTestUtils.setField(row, "sidoName", sidoName);
        ReflectionTestUtils.setField(row, "sigunguName", sigunguName);
        ReflectionTestUtils.setField(row, "level", level);
        return row;
    }

    private static void assertError(ThrowingCallable call, ErrorCode code) {
        assertThatThrownBy(call).isInstanceOf(BusinessException.class).extracting("errorCode").isEqualTo(code);
    }
}
