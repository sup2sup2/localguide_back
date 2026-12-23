package com.masil.file.controller;

import java.nio.charset.StandardCharsets;

import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.masil.file.domain.FileDomainType;
import com.masil.file.dto.FileDownload;
import com.masil.file.dto.FileUploadResponse;
import com.masil.file.service.FileService;
import com.masil.global.web.ApiResponse;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/v1/files")
@RequiredArgsConstructor
public class FileController {
    private final FileService fileService;

    /** multipart의 file이 없으면 400 INVALID_REQUEST입니다(누락 part 예외가 500으로 빠지지 않도록 서비스에서 확인). */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<FileUploadResponse> upload(@AuthenticationPrincipal Jwt jwt,
                                                  @RequestParam FileDomainType domainType,
                                                  @RequestParam(value = "file", required = false) MultipartFile file) {
        return ApiResponse.ok(fileService.upload(userId(jwt), domainType, file));
    }

    /**
     * 비회원도 호출할 수 있고, 권한은 서비스가 확인합니다. 이미지도 attachment로 내려 줍니다.
     * 채팅이 아닌 파일은 브라우저만 저장하고(private) 쓸 때마다 다시 묻게(no-cache) 합니다. 그때마다 권한을 확인하므로 숨기거나 지운 파일,
     * 볼 수 없는 회원의 요청은 저장된 사본이 있어도 404이고, 볼 수 있으면 본문 없이 304입니다.
     * 채팅 파일은 캐시 헤더를 정하지 않아 Spring Security 기본값(no-store)이 붙습니다.
     */
    @GetMapping("/{fileId}/download")
    public ResponseEntity<Resource> download(@AuthenticationPrincipal Jwt jwt, @PathVariable long fileId) {
        FileDownload file = fileService.download(jwt == null ? null : userId(jwt), fileId);
        ContentDisposition disposition = ContentDisposition.attachment()
                .filename(file.getOriginalName(), StandardCharsets.UTF_8).build();
        ResponseEntity.BodyBuilder response = ResponseEntity.ok();
        if (file.getEtag() != null) {
            response.cacheControl(CacheControl.noCache().cachePrivate()).eTag(file.getEtag());
        }
        return response
                .contentType(MediaType.parseMediaType(file.getContentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .body(file.getResource());
    }

    private static long userId(Jwt jwt) {
        return Long.parseLong(jwt.getSubject());
    }
}
