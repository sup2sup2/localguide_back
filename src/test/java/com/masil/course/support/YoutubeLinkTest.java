package com.masil.course.support;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class YoutubeLinkTest {
    private static final String ID = "Rs6KqKhL_7k";

    @Test
    void readsTheVideoIdFromEveryShareLink() {
        for (String url : new String[] {"https://www.youtube.com/watch?v=" + ID,
                "https://www.youtube.com/watch?v=" + ID + "&pp=ygUM6rWt64K07Jes7ZaJ",
                "https://www.youtube.com/watch?app=desktop&v=" + ID + "&t=30s", "http://m.youtube.com/watch?v=" + ID,
                "https://youtu.be/" + ID + "?si=abc", "https://youtube.com/shorts/" + ID + "?feature=share",
                "https://www.youtube.com/live/" + ID, "https://www.youtube.com/embed/" + ID,
                "www.youtube.com/watch?v=" + ID + "&next=https://example.com", "  youtu.be/" + ID + "  ", "HTTPS://WWW.YOUTUBE.COM/watch?v=" + ID}) {
            assertThat(YoutubeLink.videoId(url)).as(url).contains(ID);
        }
    }

    @Test
    void refusesEverythingElse() {
        for (String url : new String[] {null, "", "  ", ID, "https://www.youtube.com/@channel",
                "https://www.youtube.com/playlist?list=PL123", "https://www.youtube.com/watch?v=short",
                "https://www.youtube.com/watch?v=" + ID + "x", "https://www.youtube.com/watch?list=" + ID,
                "https://evil.example/watch?v=" + ID, "https://youtube.com.evil.example/watch?v=" + ID,
                "https://www.youtube.com@evil.example/watch?v=" + ID, "https://youtu.be/../" + ID,
                "file:///watch?v=" + ID, "javascript://www.youtube.com/watch?v=" + ID, "https://youtu.be/한글",
                "https://www.youtube.com/watch?v=" + ID + "&x=" + "a".repeat(500), "http://", "://",
                "//www.youtube.com/watch?v=" + ID, "//www.youtube.com/watch?v=" + ID + "&next=https://example.com"}) {
            assertThat(YoutubeLink.videoId(url)).as(url).isEmpty();
        }
    }
}
