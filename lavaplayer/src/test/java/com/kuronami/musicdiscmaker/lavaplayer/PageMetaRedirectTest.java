package com.kuronami.musicdiscmaker.lavaplayer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

import org.junit.jupiter.api.Test;

/**
 * リダイレクト先の検証とホップ跨ぎの締切を、ネットワーク無しで固定する。
 */
class PageMetaRedirectTest {

    @Test
    void bracketedIpv6LoopbackIsLoopback() throws Exception {
        assertTrue(isLoopbackHost("[::1]"));
        assertTrue(isLoopbackHost("::1"));
        assertTrue(isLoopbackHost("127.0.0.1"));
        assertTrue(isLoopbackHost("localhost"));
    }

    @Test
    void redirectToBracketedLoopbackFromPublicHostIsRefused() throws Exception {
        // http のループバック宛でも、元のホストが公開ホストなら辿らない。
        final IOException ex = assertThrows(IOException.class, () -> resolveRedirect(
                "https://open.spotify.com/track/abc", "http://[::1]:9/steal", "open.spotify.com"));
        assertTrue(ex.getMessage().contains("unlisted host"), ex.getMessage());
    }

    @Test
    void loopbackToLoopbackRedirectIsAllowed() throws Exception {
        final String resolved = resolveRedirect(
                "http://[::1]:1234/a", "http://[::1]:1234/b", "::1");
        assertEquals("http://[::1]:1234/b", resolved);
    }

    @Test
    void deadlineExceededBeforeAHopTimesOut() {
        final long deadline = 10_000L;
        // 締切ちょうどのホップ開始も、過ぎたホップ開始も打ち切る。
        assertThrows(IOException.class, () -> PageMeta.remainingBeforeHop(deadline, deadline));
        final IOException ex = assertThrows(IOException.class,
                () -> PageMeta.remainingBeforeHop(deadline, deadline + 1L));
        assertEquals("timeout", ex.getMessage());
        // 残りがあるホップは残り時間を返す。
        assertEquals(400L, remaining(deadline, deadline - 400L));
    }

    @Test
    void zeroTimeoutFetchTimesOutBeforeAnyHop() {
        // 最初のホップの先頭で締切切れになるため、ネットワークへは出ない。
        final IOException ex = assertThrows(IOException.class,
                () -> PageMeta.fetchPage("https://open.spotify.com/track/abc", 0));
        assertEquals("timeout", ex.getMessage());
    }

    private static long remaining(long deadline, long nowMs) {
        try {
            return PageMeta.remainingBeforeHop(deadline, nowMs);
        } catch (final IOException ex) {
            throw new AssertionError(ex);
        }
    }

    private static boolean isLoopbackHost(String host) throws Exception {
        final Method method = PageMeta.class.getDeclaredMethod("isLoopbackHost", String.class);
        method.setAccessible(true);
        return (Boolean) method.invoke(null, host);
    }

    private static String resolveRedirect(String currentUrl, String location, String originalHost)
            throws Exception {
        final Method method = PageMeta.class.getDeclaredMethod("resolveRedirect",
                String.class, String.class, String.class);
        method.setAccessible(true);
        try {
            return (String) method.invoke(null, currentUrl, location, originalHost);
        } catch (final InvocationTargetException ex) {
            if (ex.getCause() instanceof IOException io) {
                throw io;
            }
            throw ex;
        }
    }
}
