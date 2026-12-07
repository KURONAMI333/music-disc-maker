package com.kuronami.musicdiscmaker.client.jacket;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;

import org.junit.jupiter.api.Test;

/** {@link JacketCache} の純ロジック (スキーム判定・失敗 TTL・縮小) の回帰テスト。 */
class JacketCacheTest {

    @Test
    void httpsSchemeIsPrefixBasedAndCaseInsensitive() {
        assertTrue(JacketCache.isHttpsScheme("https://example.com/a.jpg"));
        assertTrue(JacketCache.isHttpsScheme("HTTPS://example.com/a.jpg"));
        assertTrue(JacketCache.isHttpsScheme("Https://example.com"));
        assertFalse(JacketCache.isHttpsScheme("http://example.com/a.jpg"));
        assertFalse(JacketCache.isHttpsScheme("https:/example.com"));
        assertFalse(JacketCache.isHttpsScheme("https:example.com"));
        assertFalse(JacketCache.isHttpsScheme(""));
        assertFalse(JacketCache.isHttpsScheme(null));
        assertFalse(JacketCache.isHttpsScheme("ftp://example.com"));
    }

    @Test
    void freshFailureExpiresAtTtl() {
        final long at = 1_000_000L;
        assertTrue(JacketCache.isFreshFailure(at, at));
        assertTrue(JacketCache.isFreshFailure(at, at + JacketCache.FAILED_TTL_MS - 1));
        assertFalse(JacketCache.isFreshFailure(at, at + JacketCache.FAILED_TTL_MS));
        assertFalse(JacketCache.isFreshFailure(at, at + JacketCache.FAILED_TTL_MS + 1));
    }

    @Test
    void smallImagesPassThroughUnchanged() {
        final BufferedImage img = new BufferedImage(200, 100, BufferedImage.TYPE_INT_ARGB);
        assertSame(img, JacketCache.downscaleToFit(img));
        final BufferedImage exact = new BufferedImage(384, 384, BufferedImage.TYPE_INT_ARGB);
        assertSame(exact, JacketCache.downscaleToFit(exact));
    }

    @Test
    void largeImagesShrinkToFitLongEdgeKeepingAspect() {
        final BufferedImage wide = new BufferedImage(768, 384, BufferedImage.TYPE_INT_ARGB);
        final BufferedImage shrunkWide = JacketCache.downscaleToFit(wide);
        assertEquals(384, shrunkWide.getWidth());
        assertEquals(192, shrunkWide.getHeight());

        final BufferedImage tall = new BufferedImage(100, 800, BufferedImage.TYPE_INT_ARGB);
        final BufferedImage shrunkTall = JacketCache.downscaleToFit(tall);
        assertEquals(384, shrunkTall.getHeight());
        assertEquals(48, shrunkTall.getWidth());
    }

    @Test
    void veryLargeImagesShrinkInStepsToTheExactTarget() {
        final BufferedImage big = new BufferedImage(3000, 2000, BufferedImage.TYPE_INT_ARGB);
        final BufferedImage shrunk = JacketCache.downscaleToFit(big);
        assertEquals(384, shrunk.getWidth());
        assertEquals(256, shrunk.getHeight());

        final BufferedImage thin = new BufferedImage(4096, 3, BufferedImage.TYPE_INT_ARGB);
        final BufferedImage shrunkThin = JacketCache.downscaleToFit(thin);
        assertEquals(384, shrunkThin.getWidth());
        assertEquals(1, shrunkThin.getHeight());
    }
}
