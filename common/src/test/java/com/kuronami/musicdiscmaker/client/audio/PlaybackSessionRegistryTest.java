package com.kuronami.musicdiscmaker.client.audio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import com.kuronami.musicdiscmaker.component.CustomTrackData;
import com.kuronami.musicdiscmaker.lavaplayer.api.IAudioSource;

import net.minecraft.core.BlockPos;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * {@link PlaybackSessionRegistry#hasActiveSessions()} のカウンタ整合性と
 * {@link PlaybackSessionRegistry#closeAll()} 後の回復を検証する。
 */
class PlaybackSessionRegistryTest {

    private static final CustomTrackData TRACK = new CustomTrackData(
            "https://example.invalid/av", "av", "", 60_000L, "", false);
    private static final PlaybackSourceContext SOURCE =
            new PlaybackSourceContext(new BlockPos(1, 64, 1), null);
    private static final BooleanSupplier ALWAYS_CURRENT = () -> true;

    @AfterEach
    void cleanup() throws Exception {
        PlaybackSessionRegistry.closeAll();
        awaitInactive();
    }

    @Test
    void activeCounterTracksOpenAndCloseTransitions() throws Exception {
        final FakeProvider provider = new FakeProvider(new FakeSession(new FakeAudio(false)));
        final IAudioSource source = open(provider, sessionId("a"));

        assertTrue(PlaybackSessionRegistry.hasActiveSessions());
        assertTrue(PlaybackSessionRegistry.isActive(sessionId("a")));
        source.close();
        assertFalse(PlaybackSessionRegistry.hasActiveSessions(),
                "close で終端化したら即座に非アクティブになる");
        // 二重 close でもカウンタは負に潜らない。
        source.close();
        assertFalse(PlaybackSessionRegistry.hasActiveSessions());
    }

    @Test
    void duplicateSessionIdAttemptDoesNotLeakTheCounter() throws Exception {
        final FakeProvider provider = new FakeProvider(
                new FakeSession(new FakeAudio(false)), new FakeSession(new FakeAudio(false)));
        final IAudioSource first = open(provider, sessionId("dup"));
        assertTrue(PlaybackSessionRegistry.hasActiveSessions());

        final Optional<IAudioSource> duplicate = tryOpen(provider, sessionId("dup"));
        assertTrue(duplicate.isEmpty(), "同じ id の二重登録は弾かれる");
        assertTrue(PlaybackSessionRegistry.hasActiveSessions(),
                "弾かれた側の加算が残っていると数え残しになる");

        first.close();
        assertFalse(PlaybackSessionRegistry.hasActiveSessions());
    }

    @Test
    void failedProviderOpenLeavesNoActiveSession() throws Exception {
        final FakeProvider provider = new FakeProvider();
        provider.failure = new IllegalStateException("provider unavailable");
        assertTrue(tryOpen(provider, sessionId("fail-open")).isEmpty());
        assertFalse(PlaybackSessionRegistry.hasActiveSessions());
    }

    @Test
    void nullSessionLeavesNoActiveSession() throws Exception {
        final FakeProvider provider = new FakeProvider();
        provider.returnNull = true;
        assertTrue(tryOpen(provider, sessionId("null-session")).isEmpty());
        assertFalse(PlaybackSessionRegistry.hasActiveSessions());
    }

    @Test
    void audioReadFailureTerminalizesTheSessionExactlyOnce() throws Exception {
        final FakeProvider provider = new FakeProvider(new FakeSession(new FakeAudio(true)));
        final IAudioSource source = open(provider, sessionId("read-fail"));
        assertTrue(PlaybackSessionRegistry.hasActiveSessions());

        assertEquals(-1, source.read(new byte[4], 0, 4));
        assertFalse(PlaybackSessionRegistry.hasActiveSessions(),
                "読み出し失敗で終端化したらカウンタから外れる");
        source.close();
        assertFalse(PlaybackSessionRegistry.hasActiveSessions(), "後続の close で二重に減らない");
    }

    @Test
    void closeAllSweepsEverySessionAndANewOpenWorksAfterwards() throws Exception {
        final FakeProvider provider = new FakeProvider(
                new FakeSession(new FakeAudio(false)),
                new FakeSession(new FakeAudio(false)),
                new FakeSession(new FakeAudio(false)));
        open(provider, sessionId("sweep-1"));
        open(provider, sessionId("sweep-2"));
        assertTrue(PlaybackSessionRegistry.hasActiveSessions());

        PlaybackSessionRegistry.closeAll();
        awaitInactive();
        assertFalse(PlaybackSessionRegistry.isActive(sessionId("sweep-1")));
        assertFalse(PlaybackSessionRegistry.isActive(sessionId("sweep-2")));

        final IAudioSource third = open(provider, sessionId("sweep-3"));
        assertTrue(PlaybackSessionRegistry.hasActiveSessions(),
                "closeAll の後は新しいセッションを開ける (回復している)");
        third.close();
        assertFalse(PlaybackSessionRegistry.hasActiveSessions());
    }

    @Test
    void successfulDisposalReturnsTheSessionSlotEveryTime() throws Exception {
        final int baseline = sessionSlots();
        // スロット上限 (32) を超える回数を開いて閉じる。1 回でも返し漏れると途中で開けなくなる。
        for (int i = 0; i < 40; i++) {
            final String local = "slot-cycle-" + i;
            final IAudioSource source = open(
                    new FakeProvider(new FakeSession(new FakeAudio(false))), sessionId(local));
            source.close();
            awaitCondition(() -> sessionSlots() == baseline,
                    "close のたびにスロットが戻らなかった (" + local + ")");
        }
    }

    /**
     * 失敗コールバックがキュー飽和で捨てられた場合も、処分が失敗したら tombstone が残り、
     * スロットは返らず、overflow の印も誤って解けないこと (close() 経路との対称性)。
     */
    @Test
    void droppedFailureCallbackKeepsTombstoneSlotAndOverflowWhenDisposalFails() throws Exception {
        final ThreadPoolExecutor faults = (ThreadPoolExecutor) staticField("FAULTS");
        final AtomicBoolean overflow = (AtomicBoolean) staticField("CLOSE_OVERFLOWED");
        final AtomicBoolean overflowLogged = (AtomicBoolean) staticField("CLOSE_OVERFLOW_LOGGED");
        final int baseline = sessionSlots();
        final CountDownLatch faultsBusy = new CountDownLatch(1);
        final CountDownLatch releaseFaults = new CountDownLatch(1);
        // FAULTS の実行スレッドを占有し、キューを満杯にして次の失敗コールバックを拒否させる。
        faults.execute(() -> {
            faultsBusy.countDown();
            try {
                releaseFaults.await(30L, java.util.concurrent.TimeUnit.SECONDS);
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        });
        try {
            assertTrue(faultsBusy.await(10L, java.util.concurrent.TimeUnit.SECONDS));
            final int capacity = faults.getQueue().remainingCapacity();
            for (int i = 0; i < capacity; i++) {
                faults.execute(() -> {});
            }
            final FakeSession session = new FakeSession(new FakeAudio(true), true);
            final IAudioSource source = open(new FakeProvider(session), sessionId("dropped-fail"));
            // overflow の印は開いた後で立てる (立っていると tryOpen が最初から空を返すため)。
            overflow.set(true);
            assertEquals(-1, source.read(new byte[4], 0, 4)); // fail → FAULTS 拒否 → 処分も失敗
            awaitCondition(() -> PlaybackSessionRegistry.close(sessionId("dropped-fail"))
                    .isCompletedExceptionally(), "処分の失敗が確定しなかった");
            assertTrue(overflow.get(), "処分失敗で overflow が誤解除された");
            assertEquals(baseline + 1, sessionSlots(), "処分失敗でスロットが返ってしまった");
            assertTrue(PlaybackSessionRegistry.close(sessionId("dropped-fail")).isCompletedExceptionally(),
                    "tombstone が残っていないと、失敗した close が成功に見える");
            assertFalse(PlaybackSessionRegistry.isActive(sessionId("dropped-fail")));
        } finally {
            releaseFaults.countDown();
            overflow.set(false);
            overflowLogged.set(false);
        }
    }

    private static Object staticField(String name) throws Exception {
        final java.lang.reflect.Field field = PlaybackSessionRegistry.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(null);
    }

    private static int sessionSlots() {
        try {
            return ((AtomicInteger) staticField("SESSION_SLOTS")).get();
        } catch (final Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static void awaitCondition(BooleanSupplier condition, String message) throws Exception {
        final long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10L);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
            Thread.sleep(5L);
        }
        assertTrue(condition.getAsBoolean(), message);
    }

    private static PlaybackSessionId sessionId(String local) {
        return new PlaybackSessionId("test-" + local, 1L, 0);
    }

    private static IAudioSource open(FakeProvider provider, PlaybackSessionId id) throws Exception {
        return tryOpen(provider, id)
                .orElseThrow(() -> new AssertionError("session did not open: " + id));
    }

    private static Optional<IAudioSource> tryOpen(FakeProvider provider, PlaybackSessionId id) throws Exception {
        final PlaybackSelection selection =
                new PlaybackSelection(provider, SOURCE, TRACK.sourceKey());
        final PlaybackSessionRequest request =
                new PlaybackSessionRequest(id, SOURCE, TRACK, 0L, 0L);
        return PlaybackSessionRegistry.tryOpen(request, selection, failure -> {}, ALWAYS_CURRENT);
    }

    /** close の非同期完了 (エントリ除去) を待つ。終端化自体は同期なので上限付きで待てば足りる。 */
    private static void awaitInactive() throws Exception {
        final long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10L);
        while (PlaybackSessionRegistry.hasActiveSessions() && System.nanoTime() < deadline) {
            Thread.sleep(5L);
        }
    }

    private static final class FakeProvider implements PlaybackSessionProvider {
        private final java.util.ArrayDeque<FakeSession> sessions = new java.util.ArrayDeque<>();
        private final AtomicInteger opens = new AtomicInteger();
        private Exception failure;
        private boolean returnNull;

        private FakeProvider(FakeSession... sessions) {
            java.util.Collections.addAll(this.sessions, sessions);
        }

        @Override
        public PlaybackMediaSession open(PlaybackSessionRequest request) throws Exception {
            opens.incrementAndGet();
            if (failure != null) {
                throw failure;
            }
            if (returnNull) {
                return null;
            }
            return sessions.poll();
        }
    }

    private static final class FakeSession implements PlaybackMediaSession {
        private final IAudioSource audio;
        private final AtomicBoolean closed = new AtomicBoolean();
        private final boolean failOnClose;

        private FakeSession(IAudioSource audio) {
            this(audio, false);
        }

        private FakeSession(IAudioSource audio, boolean failOnClose) {
            this.audio = audio;
            this.failOnClose = failOnClose;
        }

        @Override
        public IAudioSource audioSource() {
            return audio;
        }

        @Override
        public PlaybackVideoFrame latestVideoFrame() {
            return null;
        }

        @Override
        public long presentationTimeUs() {
            return -1L;
        }

        @Override
        public void close() {
            closed.set(true);
            if (failOnClose) {
                throw new IllegalStateException("provider close failed");
            }
        }
    }

    private static final class FakeAudio implements IAudioSource {
        private final boolean failOnRead;

        private FakeAudio(boolean failOnRead) {
            this.failOnRead = failOnRead;
        }

        @Override
        public int sampleRate() {
            return 48_000;
        }

        @Override
        public int channels() {
            return 1;
        }

        @Override
        public int bitsPerSample() {
            return 16;
        }

        @Override
        public boolean bigEndian() {
            return false;
        }

        @Override
        public int read(byte[] dst, int off, int len) {
            if (failOnRead) {
                throw new IllegalStateException("decode failed");
            }
            return 0;
        }

        @Override
        public void close() {
        }
    }
}
