package com.kuronami.musicdiscmaker.client.audio;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;

import com.kuronami.musicdiscmaker.lavaplayer.api.FailureReason;

/**
 * ブームボックスが一時的な失敗を<b>金ジュークと同じ間隔・予算</b>で開き直すことを固定する。
 *
 * <p>1 Hz の keep-alive は待ち時間を知らないので、間隔を守る判定はここ (ロードを起こす前の
 * {@link LoadFailureBackoff#isExhausted}) に閉じている必要がある。ここが緩むと、回線の瞬断で
 * 毎秒 URL を開き直し、逆に厳しすぎると一時的な失敗で機体が黙ったままになる。
 *
 * <p>恒久的な失敗 (非公開・削除済みなど) は従来どおり 2 回で畳む。分類は
 * {@link TransientOpenRetry#isTransient} をそのまま使う (ここで別の表を持たない)。
 */
class LoadFailureBackoffTest {

    private static final String YOUTUBE = "https://www.youtube.com/watch?v=dQw4w9WgXcQ";
    private static final String DIRECT = "https://example.com/song.mp3";

    private static PlaybackFailure failure(FailureReason reason) {
        return PlaybackFailure.ofReason(reason, "");
    }

    private static PlaybackFailure network() {
        return failure(FailureReason.CONNECTION_FAILED);
    }

    @Test
    void transientFailureWaitsTheGoldenIntervalBeforeRetrying() {
        final AtomicLong clock = new AtomicLong(1_000L);
        final LoadFailureBackoff<Long> backoff = new LoadFailureBackoff<>(clock::get);
        assertFalse(backoff.recordFailure(7L, YOUTUBE, network()), "最初の失敗で諦めている");
        assertTrue(backoff.isExhausted(7L, YOUTUBE), "間隔を置かずに開き直している");

        clock.addAndGet(TransientOpenRetry.SLOW_OPEN.delayMs() - 1L);
        assertTrue(backoff.isExhausted(7L, YOUTUBE), "間隔の途中で開き直している");

        clock.addAndGet(1L);
        assertFalse(backoff.isExhausted(7L, YOUTUBE), "間隔を過ぎても開き直せない");
    }

    @Test
    void transientFailureGivesUpAfterTheGoldenBudget() {
        final AtomicLong clock = new AtomicLong(1_000L);
        final LoadFailureBackoff<Long> backoff = new LoadFailureBackoff<>(clock::get);
        final long delayMs = TransientOpenRetry.SLOW_OPEN.delayMs();
        // 最初の失敗 + 7.5 / 15 / 22.5 / 30 秒の 4 回。予算 30 秒の最後の 1 回は起こす。
        assertFalse(backoff.recordFailure(7L, YOUTUBE, network()));
        for (int attempt = 1; attempt < 4; attempt++) {
            clock.addAndGet(delayMs);
            assertFalse(backoff.isExhausted(7L, YOUTUBE), "次の試行の時刻なのに開き直せない");
            assertFalse(backoff.recordFailure(7L, YOUTUBE, network()), "予算の内側で諦めている");
        }
        clock.addAndGet(delayMs);
        assertFalse(backoff.isExhausted(7L, YOUTUBE), "予算の最後の 1 回を起こしていない");
        assertTrue(backoff.recordFailure(7L, YOUTUBE, network()), "予算を使い切っても諦めていない");
        assertTrue(backoff.isExhausted(7L, YOUTUBE), "予算を使い切った後も開き直している");

        // 諦めた後は、待っても開き直さない (keep-alive が来続けても通信しない)。
        clock.addAndGet(60_000L);
        assertTrue(backoff.isExhausted(7L, YOUTUBE));
    }

    @Test
    void permanentFailureStillStopsAfterTwoAttempts() {
        final AtomicLong clock = new AtomicLong(1_000L);
        final LoadFailureBackoff<Long> backoff = new LoadFailureBackoff<>(clock::get);
        final PlaybackFailure removed = failure(FailureReason.PRIVATE_OR_REMOVED);
        assertFalse(backoff.recordFailure(7L, YOUTUBE, removed));
        assertTrue(backoff.recordFailure(7L, YOUTUBE, removed), "恒久的な失敗を待って開き直している");
        assertTrue(backoff.isExhausted(7L, YOUTUBE));
    }

    @Test
    void botCheckOnADirectLinkIsPermanent() {
        // 直リンクの 403 は BOT_CHECK に寄せてあるが、待っても相手の答えは変わらない。
        final AtomicLong clock = new AtomicLong(1_000L);
        final LoadFailureBackoff<Long> backoff = new LoadFailureBackoff<>(clock::get);
        final PlaybackFailure botCheck = failure(FailureReason.BOT_CHECK);
        assertFalse(backoff.recordFailure(7L, DIRECT, botCheck));
        assertTrue(backoff.recordFailure(7L, DIRECT, botCheck), "直リンクの 403 を待って開き直している");
    }

    @Test
    void backoffWithoutAClockKeepsTheTwoAttemptCutoff() {
        // 金のトロッコなど、時間を置く開き直しを持たない経路の従来動作。
        final LoadFailureBackoff<Long> backoff = new LoadFailureBackoff<>();
        assertFalse(backoff.recordFailure(7L, YOUTUBE, network()));
        assertTrue(backoff.recordFailure(7L, YOUTUBE, network()));
        assertTrue(backoff.isExhausted(7L, YOUTUBE));
    }

    @Test
    void anotherTrackGetsAFreshBudget() {
        final AtomicLong clock = new AtomicLong(1_000L);
        final LoadFailureBackoff<Long> backoff = new LoadFailureBackoff<>(clock::get);
        for (int attempt = 0; attempt < 4; attempt++) {
            clock.addAndGet(attempt == 0 ? 0L : TransientOpenRetry.SLOW_OPEN.delayMs());
            backoff.recordFailure(7L, YOUTUBE, network());
        }
        assertFalse(backoff.isExhausted(7L, DIRECT), "別の曲まで巻き添えで打ち切っている");
    }
}
