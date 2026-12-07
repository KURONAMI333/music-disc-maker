package com.kuronami.musicdiscmaker.component;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** 曲から自動アクセントを選ぶhash契約を固定する。 */
class TrackKeyTest {

    @Test
    void oldTwelveVariantResultsStayCompatible() {
        assertEquals(5, TrackKey.variantIndex("Alpha", "Artist"));
        assertEquals(7, TrackKey.variantIndex("Beta", "Artist"));
    }

    @Test
    void recordOverloadKeepsNormalizedResult() {
        final CustomTrackData track = new CustomTrackData("https://example.com/a",
                "Alpha (Official Video)", "Artist", 1L, "", false);
        assertEquals(TrackKey.variantIndex("Alpha", "Artist"), TrackKey.variantIndex(track));
        assertEquals(TrackKey.automaticDyeIndex("Alpha", "Artist"), TrackKey.automaticDyeIndex(track));
    }

    @Test
    void automaticDyeUsesSixteenStableChoices() {
        final int alpha = TrackKey.automaticDyeIndex("Alpha", "Artist");
        assertEquals(alpha, TrackKey.automaticDyeIndex("Alpha", "Artist"));
        assertEquals(alpha, TrackKey.automaticDyeIndex("Alpha (Official Video)", "Artist"));
        assertNotEquals(alpha, TrackKey.automaticDyeIndex("Beta", "Artist"));
        assertEquals(5, alpha);
        assertEquals(3, TrackKey.automaticDyeIndex("Beta", "Artist"));
    }

    @Test
    void normStripsBracketsNoiseWordsAndChannelSuffix() {
        assertEquals("alpha", TrackKey.norm("Alpha (Official Video)"));
        assertEquals("alphabeta", TrackKey.norm("Alpha [HD] {Remix} feat. Beta"));
        assertEquals("song", TrackKey.norm("Song VEVO"));
        assertEquals("", TrackKey.norm(null));
        assertEquals("", TrackKey.norm(""));
    }

    @Test
    void normKeepsJapaneseLetters() {
        assertEquals("曲名", TrackKey.norm("曲名 (Live)"));
    }

    @Test
    void cacheEvictsLeastRecentlyUsedBeyondLimit() throws Exception {
        final Field field = TrackKey.class.getDeclaredField("VARIANT_INDEX_CACHE");
        field.setAccessible(true);
        @SuppressWarnings("unchecked")
        final Map<CustomTrackData, Integer> cache = (Map<CustomTrackData, Integer>) field.get(null);
        synchronized (cache) {
            cache.clear();
        }
        final CustomTrackData first = trackOf("LRU-0");
        final CustomTrackData second = trackOf("LRU-1");
        TrackKey.variantIndex(first);
        TrackKey.variantIndex(second);
        for (int i = 2; i <= 2048; i++) {
            TrackKey.variantIndex(trackOf("LRU-" + i));
        }
        assertEquals(2048, cache.size());
        assertFalse(cache.containsKey(first));
        // 最古だった second へ触れて最近使った側へ寄せ、新規投入で次点が落ちることを確かめる。
        cache.get(second);
        TrackKey.variantIndex(trackOf("LRU-2049"));
        assertTrue(cache.containsKey(second));
        assertEquals(2048, cache.size());
    }

    private static CustomTrackData trackOf(String title) {
        return new CustomTrackData("https://example.com/" + title, title, "Artist", 1L, "", false);
    }
}
