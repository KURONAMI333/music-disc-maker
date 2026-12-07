package com.kuronami.musicdiscmaker.lavaplayer;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.io.Reader;

import org.junit.jupiter.api.Test;

/**
 * {@link YoutubeWatchPage#scan} の増分走査を、chunk 境界の割れ方を変えて確かめる。
 * marker・object 開始・JSON 文字列内の括弧が chunk の境目にかかっても、
 * 先頭から探し直す実装と同一の結果にならなければならない。
 */
class YoutubeWatchPageTest {

    private static final String VIDEO_ID = "bnlodp7ftlU";

    @Test
    void parsesVideoDetailsWhenChunksSplitTheMarkerAndObject() throws Exception {
        // 1 read あたり 7 字しか返さない reader で、marker と "{" と escape を全て割る。
        final String title = "Odd } { \"quoted\" song";
        final String page = watchPage(VIDEO_ID, title, "Some Artist", "line } \"desc\"", "178");

        final YoutubeWatchPage.Result result = scan(page, 7, VIDEO_ID);

        assertEquals(178_000L, result.durationMs());
        assertEquals(title, result.title());
        assertEquals("Some Artist", result.author());
        assertEquals("line } \"desc\"", result.shortDescription());
    }

    @Test
    void parsesVideoDetailsAfterALargeNoisePrefix() throws Exception {
        final String page = "x".repeat(500_000)
                + watchPage(VIDEO_ID, "Song", "Artist - Topic", "desc", "120");

        final YoutubeWatchPage.Result result = scan(page, 1_000, VIDEO_ID);

        assertEquals(120_000L, result.durationMs());
        assertEquals("Song", result.title());
    }

    @Test
    void findsTheMarkerStraddlingTheFirstChunkBoundary() throws Exception {
        // 先頭 chunk (32,768 字) の末尾で marker が割れる位置に置く。続きから探し直す実装では
        // marker を見落として EMPTY になる。
        final int chunkChars = 32_768;
        final String markerHead = "\"vi";
        final String head = "<html><script>var ytInitialPlayerResponse={";
        final String prefix = "y".repeat(chunkChars - markerHead.length() - head.length());
        final String page = prefix + watchPage(VIDEO_ID, "Song", "Artist", "desc", "60");

        final YoutubeWatchPage.Result result = scan(page, chunkChars, VIDEO_ID);

        assertEquals(60_000L, result.durationMs());
        assertEquals("Song", result.title());
    }

    @Test
    void rejectsDetailsForAnotherVideoIdAcrossChunks() throws Exception {
        final String page = watchPage("aaaaaaaaaaa", "Song", "Artist", "desc", "120");

        assertEquals(YoutubeWatchPage.Result.EMPTY, scan(page, 5, VIDEO_ID));
    }

    @Test
    void fallsBackToTheIsoDurationWhenNoVideoDetailsExist() throws Exception {
        final String page = "<html><meta itemprop=\"duration\" content=\"PT1M30S\"></html>";

        final YoutubeWatchPage.Result result = scan(page, 3, VIDEO_ID);

        assertEquals(90_000L, result.durationMs());
    }

    private static YoutubeWatchPage.Result scan(String page, int chunkChars, String videoId)
            throws Exception {
        return YoutubeWatchPage.scan(new ChunkedReader(page, chunkChars), videoId,
                System.currentTimeMillis() + 10_000L);
    }

    /** 1 回の read で最大 {@code maxPerRead} 字しか返さない reader (境界割れの再現用)。 */
    private static final class ChunkedReader extends Reader {
        private final String text;
        private final int maxPerRead;
        private int pos;

        ChunkedReader(String text, int maxPerRead) {
            this.text = text;
            this.maxPerRead = maxPerRead;
        }

        @Override
        public int read(char[] buffer, int offset, int length) throws IOException {
            if (pos >= text.length()) {
                return -1;
            }
            final int count = Math.min(maxPerRead, Math.min(length, text.length() - pos));
            text.getChars(pos, pos + count, buffer, offset);
            pos += count;
            return count;
        }

        @Override
        public void close() {
        }
    }

    private static String watchPage(String videoId, String title, String author,
            String description, String seconds) {
        return "<html><script>var ytInitialPlayerResponse={\"videoDetails\":"
                + jsonObject(videoId, title, author, description, seconds)
                + ",\"other\":{\"brace\":\"} inside a string\"}};</script></html>";
    }

    private static String jsonObject(String videoId, String title, String author,
            String description, String seconds) {
        return "{\"videoId\":\"" + escape(videoId)
                + "\",\"title\":\"" + escape(title)
                + "\",\"author\":\"" + escape(author)
                + "\",\"shortDescription\":\"" + escape(description)
                + "\",\"lengthSeconds\":\"" + escape(seconds) + "\"}";
    }

    private static String escape(String value) {
        return value.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\r", "\\r")
                .replace("\n", "\\n");
    }
}
