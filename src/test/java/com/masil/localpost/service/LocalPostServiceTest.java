package com.masil.localpost.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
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
import com.masil.file.dto.ImageOrder;
import com.masil.file.service.FileService;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.localpost.dao.LikeDao;
import com.masil.localpost.dao.LocalPostDao;
import com.masil.localpost.dto.LocalPostImageResponse;
import com.masil.localpost.dto.LocalPostRequest;
import com.masil.localpost.dto.LocalPostRow;
import com.masil.localpost.dto.LocalPostUpdate;
import com.masil.verification.service.LocalVerificationQueryService;

import tools.jackson.databind.json.JsonMapper;

class LocalPostServiceTest {
    private static final long OWNER = 7L;
    private static final long OTHER = 8L;
    private static final long POST = 100L;
    private static final long COURSE = 50L;
    private final JsonMapper json = JsonMapper.builder().build();
    private LocalPostDao posts;
    private LikeDao likes;
    private CourseService courses;
    private FileService files;
    private TourSpotDao tourSpots;
    private LocalVerificationQueryService verifications;
    private LocalPostService service;

    @BeforeEach
    void setUp() {
        posts = mock(LocalPostDao.class);
        likes = mock(LikeDao.class);
        courses = mock(CourseService.class);
        files = mock(FileService.class);
        tourSpots = mock(TourSpotDao.class);
        verifications = mock(LocalVerificationQueryService.class);
        RegionDao regions = mock(RegionDao.class);
        List<RegionRow> regionRows = List.of(region("11", "서울특별시", null, 1), region("11110", "서울특별시", "종로구", 2),
                region("11140", "서울특별시", "중구", 2));
        when(regions.findAll()).thenReturn(regionRows);
        service = new LocalPostService(posts, likes, courses, files, tourSpots, regions, verifications);
    }

    // ---- 등록 ----

    @Test
    void createStoresPlacePostWithImagesInVerifiedRegion() {
        givenInsertedId();

        var created = service.create(OWNER, place(body -> {
            newPost(body, "PLACE");
            body.put("fileIds", List.of("4", "3"));
        }));

        assertThat(created.getPostId()).isEqualTo("100");
        ArgumentCaptor<LocalPostUpdate> post = ArgumentCaptor.forClass(LocalPostUpdate.class);
        var order = inOrder(verifications, posts, files);
        order.verify(verifications).requireVerified(OWNER, "11110");
        order.verify(posts).insertPost(eq(OWNER), eq("11110"), eq("PLACE"), post.capture());
        order.verify(files).requireUsable(List.of(4L, 3L), OWNER, FileDomainType.LOCAL_POST);
        order.verify(posts).insertImages(eq(POST), images("4:1", "3:2"));
        assertThat(post.getValue().getTitle()).isEqualTo("골목 식당");
        assertThat(post.getValue().getPlaceName()).isEqualTo("작은 식탁");
    }

    @Test
    void createStoresCoursePostWithOwnCourse() {
        givenInsertedId();

        service.create(OWNER, course(body -> newPost(body, "COURSE")));

        verify(courses).requireOwn(OWNER, COURSE);
        ArgumentCaptor<LocalPostUpdate> post = ArgumentCaptor.forClass(LocalPostUpdate.class);
        verify(posts).insertPost(eq(OWNER), eq("11110"), eq("COURSE"), post.capture());
        assertThat(post.getValue().getContentTypeId()).isEqualTo(25);
        assertThat(post.getValue().getCourseId()).isEqualTo(COURSE);
        verifyNoInteractions(files);
    }

    @Test
    void createRequiresVerificationOfTheRegion() {
        doThrow(new BusinessException(ErrorCode.LOCAL_VERIFICATION_REQUIRED)).when(verifications)
                .requireVerified(OWNER, "11110");

        assertError(() -> service.create(OWNER, place(body -> newPost(body, "PLACE"))),
                ErrorCode.LOCAL_VERIFICATION_REQUIRED);
        verify(posts, never()).insertPost(anyLong(), any(), any(), any());
        verifyNoInteractions(files);
    }

    @Test
    void createRejectsInvalidRequestsAndPlacesOutsideTheRegion() {
        List<Consumer<Map<String, Object>>> invalid = List.of(
                body -> body.remove("regionCode"),
                body -> body.remove("postType"),
                body -> body.put("postType", "EVENT"),
                body -> body.put("title", " "),
                body -> body.put("title", "\u200B\u3164"),
                body -> body.remove("fileIds"));
        for (Consumer<Map<String, Object>> change : invalid) {
            assertError(() -> service.create(OWNER, place(body -> {
                newPost(body, "PLACE");
                change.accept(body);
            })), ErrorCode.INVALID_REQUEST);
        }
        assertError(() -> service.create(OWNER, null), ErrorCode.INVALID_REQUEST);
        assertError(() -> service.create(OWNER, place(body -> {
            newPost(body, "PLACE");
            placeOf(body).put("address", "서울 중구 세종대로 1");
        })), ErrorCode.PLACE_REGION_MISMATCH);
        verify(posts, never()).insertPost(anyLong(), any(), any(), any());
    }

    // ---- 조회 ----

    @Test
    void getShowsWhetherTheViewerLikedThePost() {
        givenPost("PLACE", false);
        when(likes.existsLike(POST, OTHER)).thenReturn(true);

        assertThat(service.get(OTHER, POST).isLiked()).isTrue();
        assertThat(service.get(OWNER, POST).isLiked()).isFalse();
        assertThat(service.get(null, POST).isLiked()).isFalse();
    }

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
        when(posts.findImageOrders(POST)).thenReturn(List.of(new ImageOrder(1, 1), new ImageOrder(2, 2),
                new ImageOrder(3, 3)));

        service.update(OWNER, POST, place(body -> body.put("fileIds", List.of("4", "3"))));

        ArgumentCaptor<LocalPostUpdate> update = ArgumentCaptor.forClass(LocalPostUpdate.class);
        verify(posts).updatePost(eq(POST), update.capture());
        assertThat(update.getValue().getTitle()).isEqualTo("골목 식당");
        assertThat(update.getValue().getLat()).isEqualTo(new BigDecimal("37.5730000"));
        assertThat(update.getValue().getCourseId()).isNull();
        verify(files).requireUsable(List.of(4L, 3L), OWNER, FileDomainType.LOCAL_POST);
        verify(files).markForDeletion(List.of(1L, 2L));
        verify(posts).deleteImages(POST, List.of(1L, 2L));
        verify(posts).insertImages(eq(POST), images("4:4"));
        verify(posts).updateImageOrders(eq(POST), images("3:5"));
    }

    @Test
    void unchangedImagesAreNotTouched() {
        givenPost("PLACE", false);
        when(posts.findImageOrders(POST)).thenReturn(List.of(new ImageOrder(1, 2), new ImageOrder(2, 5)));

        service.update(OWNER, POST, place(body -> body.put("fileIds", List.of("1", "2"))));

        verify(posts).updatePost(eq(POST), any());
        verify(files, never()).markForDeletion(any());
        verify(posts, never()).deleteImages(anyLong(), any());
        verify(posts, never()).updateImageOrders(anyLong(), any());
        verify(posts, never()).insertImages(anyLong(), any());
    }

    /** "파일 번호:순서 값" 목록과 같은 사진입니다. */
    private static List<ImageOrder> images(String... expected) {
        return argThat(images -> images != null && images.stream()
                .map(image -> image.getFileId() + ":" + image.getSortOrder()).toList().equals(List.of(expected)));
    }

    @Test
    void emptyFileIdsRemovesAllImages() {
        givenPost("PLACE", false);
        when(posts.findImageOrders(POST)).thenReturn(List.of(new ImageOrder(1, 1)));

        service.update(OWNER, POST, place(body -> body.put("fileIds", List.of())));

        verify(files).markForDeletion(List.of(1L));
        verify(posts).deleteImages(POST, List.of(1L));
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

        verify(posts, never()).deleteImages(anyLong(), anyList());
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

    /** 관광 정보의 지역이 나중에 바뀌거나 사라져도, 장소를 바꾸지 않으면 본문을 고칠 수 있습니다. */
    @Test
    void unchangedPlaceIsNotCheckedAgain() {
        givenPost("PLACE", false);
        LocalPostRow saved = posts.findPostForUpdate(POST).orElseThrow();
        ReflectionTestUtils.setField(saved, "placeSource", "TOUR_API");
        ReflectionTestUtils.setField(saved, "externalPlaceId", "moved");
        ReflectionTestUtils.setField(saved, "address", "서울 종로구 사직로 1");
        when(tourSpots.findRegionCodeByContentId("moved")).thenReturn(Optional.of("26200"));

        service.update(OWNER, POST, tourPlace("moved"));

        verify(posts).updatePost(eq(POST), any());
        assertError(() -> service.update(OWNER, POST, place(body -> placeOf(body).putAll(Map.of("sourceType", "TOUR_API",
                "externalPlaceId", "moved", "address", "부산 영도구 전망로 24")))), ErrorCode.PLACE_REGION_MISMATCH);
    }

    @Test
    void rejectsInvalidPlaceRequests() {
        givenPost("PLACE", false);
        List<Consumer<Map<String, Object>>> invalid = List.of(
                body -> body.put("title", " "),
                body -> body.put("title", "\u200B\u3164"),
                body -> body.put("title", "가".repeat(151)),
                body -> body.put("content", ""),
                body -> body.put("content", "가".repeat(LocalPostService.MAX_CONTENT_LENGTH + 1)),
                body -> body.put("postType", "COURSE"),
                body -> body.put("regionCode", "11140"),
                body -> body.put("courseId", COURSE),
                body -> body.put("contentTypeId", 25),
                body -> body.remove("contentTypeId"),
                body -> body.remove("fileIds"),
                body -> body.put("fileIds", LongStream.rangeClosed(1, 11).boxed().toList()),
                body -> body.remove("place"),
                body -> placeOf(body).put("sourceType", "KAKAO"),
                body -> placeOf(body).remove("address"),
                body -> placeOf(body).put("lat", new BigDecimal("1e-9000000")),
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

    /** MyBatis가 넣은 글의 ID를 채우는 동작을 흉내 냅니다. */
    private void givenInsertedId() {
        doAnswer(call -> {
            ReflectionTestUtils.setField(call.<Object>getArgument(3), "postId", POST);
            return null;
        }).when(posts).insertPost(anyLong(), any(), any(), any());
    }

    private static void newPost(Map<String, Object> body, String postType) {
        body.put("postType", postType);
        body.put("regionCode", "11110");
    }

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
