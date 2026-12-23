package com.masil.localpost.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.masil.content.dao.RegionDao;
import com.masil.content.dao.TourSpotDao;
import com.masil.content.support.RegionResolver;
import com.masil.course.service.CourseService;
import com.masil.file.domain.FileDomainType;
import com.masil.file.domain.ImageChanges;
import com.masil.file.service.FileService;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.global.text.VisibleText;
import com.masil.localpost.dao.LikeDao;
import com.masil.localpost.dao.LocalPostDao;
import com.masil.localpost.dto.LocalPostIdResponse;
import com.masil.localpost.dto.LocalPostImageResponse;
import com.masil.localpost.dto.LocalPostPlaceRequest;
import com.masil.localpost.dto.LocalPostPlaceResponse;
import com.masil.localpost.dto.LocalPostRequest;
import com.masil.localpost.dto.LocalPostResponse;
import com.masil.localpost.dto.LocalPostRow;
import com.masil.localpost.dto.LocalPostUpdate;
import com.masil.verification.service.LocalVerificationQueryService;

import lombok.RequiredArgsConstructor;

/**
 * 현지인 추천 글 등록·상세·수정·삭제(F401)입니다.
 * 숨김 글은 작성자에게만 보이고, 남에게는 글이 없는 것처럼 404입니다.
 */
@Service
@RequiredArgsConstructor
public class LocalPostService {
    static final int MAX_IMAGES = 10;
    static final int MAX_CONTENT_LENGTH = 10_000;
    private static final String PLACE = "PLACE";
    private static final String COURSE = "COURSE";
    private static final String TOUR_API = "TOUR_API";
    private static final String TMAP = "TMAP";
    private static final int COURSE_CONTENT_TYPE = 25;
    /** 장소 추천의 유형입니다. 여행코스(25)는 코스 추천에만 씁니다. */
    private static final Set<Integer> PLACE_CONTENT_TYPES = Set.of(12, 14, 15, 28, 32, 38, 39);
    private static final BigDecimal MAX_LAT = BigDecimal.valueOf(90);
    private static final BigDecimal MAX_LNG = BigDecimal.valueOf(180);
    private static final int MAX_COORDINATE_SCALE = 30;

    private final LocalPostDao posts;
    private final LikeDao likes;
    private final CourseService courses;
    private final FileService files;
    private final TourSpotDao tourSpots;
    private final RegionDao regions;
    private final LocalVerificationQueryService verifications;

    /**
     * 인증한 시/군/구에만 쓸 수 있습니다. 인증이 없거나 만료됐거나 다른 지역이면 403 LOCAL_VERIFICATION_REQUIRED입니다.
     * READ COMMITTED로 실행합니다. REPEATABLE READ에서는 파일 잠금을 기다리는 사이 다른 글에 붙은 사진이 보이지 않고,
     * 사진 행을 고치거나 지울 때 이웃 글이 들어갈 자리까지 잠겨 동시에 저장하는 글끼리 교착합니다.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public LocalPostIdResponse create(long userId, LocalPostRequest request) {
        if (request == null || request.getRegionCode() == null
                || !(PLACE.equals(request.getPostType()) || COURSE.equals(request.getPostType()))) {
            throw invalid();
        }
        String regionCode = request.getRegionCode();
        verifications.requireVerified(userId, regionCode);
        boolean place = PLACE.equals(request.getPostType());
        LocalPostUpdate post = place ? toPlaceUpdate(request) : toCourseUpdate(userId, request);
        if (place) {
            requireSameRegion(regionCode, placeRegion(post));
        }
        posts.insertPost(userId, regionCode, request.getPostType(), post);
        if (place) {
            replaceImages(userId, post.getPostId(), request.getFileIds());
        }
        return new LocalPostIdResponse(Long.toString(post.getPostId()));
    }

    /** viewerId는 로그인하지 않았으면 null입니다. */
    @Transactional(readOnly = true)
    public LocalPostResponse get(Long viewerId, long postId) {
        LocalPostRow post = posts.findPost(postId).orElseThrow(LocalPostService::notFound);
        boolean owner = viewerId != null && viewerId == post.getUserId();
        if (!post.isVisibleTo(viewerId)) {
            throw notFound();
        }
        return toResponse(post, viewerId, owner);
    }

    /**
     * 제목·본문·장소(또는 코스)·사진을 통째로 바꿉니다. 지역과 postType은 바꿀 수 없습니다. 인증이 만료되어도 수정할 수 있습니다.
     * 등록과 같은 이유로 READ COMMITTED로 실행합니다.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public LocalPostResponse update(long userId, long postId, LocalPostRequest request) {
        LocalPostRow post = lockOwnPost(userId, postId);
        if (request == null || (request.getPostType() != null && !request.getPostType().equals(post.getPostType()))
                || (request.getRegionCode() != null && !request.getRegionCode().equals(post.getRegionCode()))) {
            throw invalid();
        }
        if (COURSE.equals(post.getPostType())) {
            posts.updatePost(postId, toCourseUpdate(userId, request));
        } else {
            LocalPostUpdate update = toPlaceUpdate(request);
            // 관광 정보의 지역이 나중에 바뀌거나 사라져도, 장소를 바꾸지 않으면 본문과 사진은 고칠 수 있습니다.
            if (!isSamePlace(post, update)) {
                requireSameRegion(post.getRegionCode(), placeRegion(update));
            }
            replaceImages(userId, postId, request.getFileIds());
            posts.updatePost(postId, update);
        }
        return get(userId, postId);
    }

    /** 사진 파일은 삭제 대기로 표시하고, 커밋되면 디스크에서도 지웁니다. 연결한 코스는 그대로 둡니다. */
    @Transactional
    public void delete(long userId, long postId) {
        lockOwnPost(userId, postId);
        files.markForDeletion(posts.findImageFileIds(postId));
        posts.deletePost(postId);
    }

    /** 남의 글은 공개 중이면 403, 숨김이면 있다는 것도 알리지 않도록 404입니다. */
    private LocalPostRow lockOwnPost(long userId, long postId) {
        LocalPostRow post = posts.findPostForUpdate(postId).orElseThrow(LocalPostService::notFound);
        if (post.getUserId() == userId) {
            return post;
        }
        throw post.isHidden() ? notFound() : new BusinessException(ErrorCode.FORBIDDEN);
    }

    private LocalPostResponse toResponse(LocalPostRow post, Long viewerId, boolean owner) {
        boolean place = PLACE.equals(post.getPostType());
        return LocalPostResponse.builder()
                .postId(Long.toString(post.getPostId()))
                .postType(post.getPostType())
                .nickname(post.getNickname())
                .editable(owner)
                .hidden(post.isHidden())
                .regionCode(post.getRegionCode())
                .regionName(post.getRegionName())
                .contentTypeId(post.getContentTypeId())
                .title(post.getTitle())
                .content(post.getContent())
                .place(place ? LocalPostPlaceResponse.from(post) : null)
                .course(post.getCourseId() == null ? null : courses.get(viewerId, post.getCourseId()))
                .images(posts.findImageFileIds(post.getPostId()).stream().map(LocalPostImageResponse::from).toList())
                .likeCount(post.getLikeCount())
                .liked(viewerId != null && likes.existsLike(post.getPostId(), viewerId))
                .createdAt(post.getCreatedAt())
                .updatedAt(post.getUpdatedAt())
                .build();
    }

    /** 사진 목록을 요청 순서대로 바꾸고, 빠진 사진은 파일까지 지웁니다. */
    private void replaceImages(long userId, long postId, List<Long> fileIds) {
        // requireUsable이 파일 행을 잠그므로, 같은 파일을 두 글에 동시에 붙이는 요청은 차례로 처리됩니다.
        files.requireUsable(fileIds, userId, FileDomainType.LOCAL_POST);
        if (!fileIds.isEmpty() && posts.existsImageOfOtherPost(postId, fileIds)) {
            throw invalid();
        }
        ImageChanges changes = new ImageChanges(posts.findImageOrders(postId), fileIds);
        if (!changes.getRemoved().isEmpty()) {
            files.markForDeletion(changes.getRemoved());
            posts.deleteImages(postId, changes.getRemoved());
        }
        if (!changes.getMoved().isEmpty()) {
            posts.updateImageOrders(postId, changes.getMoved());
        }
        if (!changes.getAdded().isEmpty()) {
            posts.insertImages(postId, changes.getAdded());
        }
    }

    // ---- 요청 검증·변환 (형식이 틀리면 400 INVALID_REQUEST) ----

    private LocalPostUpdate toCourseUpdate(long userId, LocalPostRequest request) {
        boolean hasImages = request.getFileIds() != null && !request.getFileIds().isEmpty();
        if (request.getCourseId() == null || request.getPlace() != null || hasImages
                || (request.getContentTypeId() != null && request.getContentTypeId() != COURSE_CONTENT_TYPE)) {
            throw invalid();
        }
        String title = text(request.getTitle(), 150);
        String content = text(request.getContent(), MAX_CONTENT_LENGTH);
        courses.requireOwn(userId, request.getCourseId());
        return LocalPostUpdate.builder()
                .contentTypeId(COURSE_CONTENT_TYPE)
                .courseId(request.getCourseId())
                .title(title)
                .content(content)
                .build();
    }

    private LocalPostUpdate toPlaceUpdate(LocalPostRequest request) {
        LocalPostPlaceRequest place = request.getPlace();
        // fileIds를 빠뜨린 요청이 사진을 모두 지우지 않도록, 사진이 없을 때도 빈 배열을 받습니다.
        if (place == null || request.getCourseId() != null || request.getContentTypeId() == null
                || !PLACE_CONTENT_TYPES.contains(request.getContentTypeId())
                || request.getFileIds() == null || request.getFileIds().size() > MAX_IMAGES) {
            throw invalid();
        }
        return LocalPostUpdate.builder()
                .contentTypeId(request.getContentTypeId())
                .placeSource(place.getSourceType())
                .externalPlaceId(text(place.getExternalPlaceId(), 50))
                .placeName(text(place.getPlaceName(), 150))
                .address(VisibleText.isBlank(place.getAddress()) ? null
                        : text(place.getAddress(), 255))
                .lat(coordinate(place.getLat(), MAX_LAT))
                .lng(coordinate(place.getLng(), MAX_LNG))
                .title(text(request.getTitle(), 150))
                .content(text(request.getContent(), MAX_CONTENT_LENGTH))
                .build();
    }

    private static boolean isSamePlace(LocalPostRow post, LocalPostUpdate update) {
        return Objects.equals(post.getPlaceSource(), update.getPlaceSource())
                && Objects.equals(post.getExternalPlaceId(), update.getExternalPlaceId())
                && Objects.equals(post.getAddress(), update.getAddress());
    }

    /** 관광 정보는 저장된 지역을, TMAP 장소는 주소로 찾은 지역을 씁니다. 지역을 알 수 없으면 null입니다. */
    private String placeRegion(LocalPostUpdate place) {
        if (TOUR_API.equals(place.getPlaceSource())) {
            return tourSpots.findRegionCodeByContentId(place.getExternalPlaceId())
                    .orElseThrow(() -> new BusinessException(ErrorCode.PLACE_NOT_FOUND));
        }
        if (TMAP.equals(place.getPlaceSource()) && place.getAddress() != null) {
            return new RegionResolver(regions.findAll()).resolve(null, null, place.getAddress());
        }
        throw invalid();
    }

    /** 한쪽이 시/도까지만 알려져 있으면(2자리 코드) 시/도만 비교합니다. 5자리 코드의 앞 2자리가 시/도입니다. */
    private static void requireSameRegion(String postRegion, String placeRegion) {
        if (placeRegion == null || !(placeRegion.startsWith(postRegion) || postRegion.startsWith(placeRegion))) {
            throw new BusinessException(ErrorCode.PLACE_REGION_MISMATCH);
        }
    }

    private static String text(String value, int max) {
        String stripped = value == null ? "" : value.strip();
        if (VisibleText.isBlank(stripped) || stripped.codePointCount(0, stripped.length()) > max) {
            throw invalid();
        }
        return stripped;
    }

    /** DECIMAL(10,7)·(11,7)에 맞게 소수 7자리로 반올림합니다. 1e-9000000처럼 자릿수가 긴 값은 반올림이 오래 걸려 받지 않습니다. */
    private static BigDecimal coordinate(BigDecimal value, BigDecimal limit) {
        if (value == null || value.scale() > MAX_COORDINATE_SCALE || value.abs().compareTo(limit) > 0) {
            throw invalid();
        }
        return value.setScale(7, RoundingMode.HALF_UP);
    }

    private static BusinessException invalid() {
        return new BusinessException(ErrorCode.INVALID_REQUEST);
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorCode.NOT_FOUND);
    }
}
