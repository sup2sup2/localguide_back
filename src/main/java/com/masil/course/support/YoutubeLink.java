package com.masil.course.support;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 사용자가 넣은 유튜브 링크에서 영상 ID만 꺼냅니다.
 * 외부로는 이 ID로 새로 만든 주소만 보내므로, 받은 주소를 서버가 그대로 여는 일은 없습니다.
 */
public final class YoutubeLink {
    private static final int MAX_LENGTH = 500;
    private static final Set<String> HOSTS = Set.of("youtube.com", "www.youtube.com", "m.youtube.com");
    private static final Pattern HAS_SCHEME = Pattern.compile("[A-Za-z][A-Za-z0-9+.-]*://");
    private static final Pattern VIDEO_ID = Pattern.compile("[A-Za-z0-9_-]{11}");
    private static final Pattern PATH = Pattern.compile("/(?:shorts|live|embed)/([^/]+)/?");
    private static final Pattern QUERY = Pattern.compile("(?:^|&)v=([^&]*)");

    private YoutubeLink() {
    }

    /** watch, youtu.be, shorts, live, embed 주소를 받습니다. 유튜브 영상 주소가 아니면 비어 있습니다. */
    public static Optional<String> videoId(String url) {
        String link = url == null ? "" : url.strip();
        if (link.isEmpty() || link.length() > MAX_LENGTH) {
            return Optional.empty();
        }
        URI uri;
        try {
            uri = new URI(HAS_SCHEME.matcher(link).lookingAt() ? link : "https://" + link);
        } catch (URISyntaxException ex) {
            return Optional.empty();
        }
        if (uri.getHost() == null || !Set.of("http", "https").contains(uri.getScheme().toLowerCase())) {
            return Optional.empty();
        }
        String host = uri.getHost().toLowerCase();
        String path = uri.getPath() == null ? "" : uri.getPath();
        String id = null;
        if ("youtu.be".equals(host)) {
            id = path.replaceAll("^/|/$", "");
        } else if (HOSTS.contains(host)) {
            Matcher inPath = PATH.matcher(path);
            Matcher inQuery = QUERY.matcher(uri.getRawQuery() == null ? "" : uri.getRawQuery());
            if (inPath.matches()) {
                id = inPath.group(1);
            } else if ("/watch".equals(path) && inQuery.find()) {
                id = inQuery.group(1);
            }
        }
        return Optional.ofNullable(id).filter(value -> VIDEO_ID.matcher(value).matches());
    }

    public static String watchUrl(String videoId) {
        return "https://www.youtube.com/watch?v=" + videoId;
    }
}
