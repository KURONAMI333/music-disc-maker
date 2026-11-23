package com.kuronami.musicdiscmaker.client.audio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.kuronami.musicdiscmaker.component.CustomTrackData;

/**
 * ブームボックスの「開けたのに実音が来ない」再生が、期限で回収されて次の keep-alive で
 * 鳴らし直されることを固定する。
 *
 * <p>これが無いと、engine が黙って捨てた再生は {@code ACTIVE} に残り続ける。同じ URL の
 * 1 Hz keep-alive は {@link PlaybackRequestGate} で {@code REFRESH} に落ちるので、server の
 * 曲名と進捗だけが進み、<b>音は永久に出ない</b>。
 *
 * <p>拒否の扱いは {@link DeferredEngineRejectionTest} の続きで、ここでは
 * <b>保留 → 期限 → 解放 → START</b> の 1 本の流れと、期限切れの失敗予算
 * ({@link LoadFailureBackoff}) の噛み合いを見る。
 */
class BoomboxSilentDeadlineTest {

    private static final long KEY = 7L;
    private static final CustomTrackData SONG = new CustomTrackData(
            "https://example.invalid/song", "song", "artist", 180_000L, "", false);
    private static final CustomTrackData RADIO = new CustomTrackData(
            "https://example.invalid/radio", "radio", "artist", 0L, "", true);
    private static final PlaybackFailure REJECTED = PlaybackFailure.soundEngineRejected();

    /** {@link PlaybackVoice} の最小の偽物。解放回数だけ数える。 */
    static final class Voice implements PlaybackVoice {
        int stops;

        @Override
        public boolean isVoiceStopped() {
            return stops > 0;
        }

        @Override
        public void setDirectional(boolean value) {
        }

        @Override
        public void setRangeBlocks(int value) {
        }

        @Override
        public void setVolumePercent(int value) {
        }

        @Override
        public void stopAndRelease() {
            stops++;
        }
    }

    private final AtomicLong clock = new AtomicLong(1_000L);
    private PlaybackSessions<Long> sessions;
    private LoadFailureBackoff<Long> noAudio;
    private Voice voice;

    @BeforeEach
    void setUp() {
        sessions = new PlaybackSessions<>(clock::get, clock::get);
        noAudio = new LoadFailureBackoff<>(clock::get);
        voice = new Voice();
    }

    /** 実コードの {@code ACTIVE} を見立てて、1 Hz keep-alive が何を選ぶかを答える。 */
    private PlaybackRequestGate.Decision keepAliveDecision(long generation) {
        final PlaybackVoice active = sessions.activeVoice(KEY);
        final String activeUrl = active == null ? null : SONG.sourceKey();
        final boolean stopped = active != null && active.isVoiceStopped();
        return PlaybackRequestGate.decide(activeUrl, stopped, null, SONG.sourceKey(), generation, generation);
    }

    private int startInstalled(long generation, CustomTrackData track) {
        final int token = sessions.start(KEY, track, 0L, 64, 100, true).token();
        assertTrue(sessions.install(KEY, token, track.sourceKey(), 0L, voice), "install が受け付けない");
        return token;
    }

    @Test
    void aRejectedSoundIsHeldAndTheKeepAliveKeepsRefreshingUntilTheDeadline() {
        final int token = startInstalled(1L, SONG);

        assertNull(sessions.engineRejected(KEY, token, REJECTED),
                "拒否は数 ms 遅れて開栓する経路があるので、その場では報告しない");
        assertEquals(PlaybackRequestGate.Decision.REFRESH, keepAliveDecision(1L),
                "保留中の音源は ACTIVE に残るので、keep-alive は鳴らし直さない (穴そのもの)");

        clock.addAndGet(PlaybackSessions.FIRST_AUDIO_DEADLINE_MS - 1L);
        assertFalse(sessions.firstAudioOverdue(KEY, token), "期限の 1ms 前で早くも切れている");

        clock.addAndGet(1L);
        assertTrue(sessions.firstAudioOverdue(KEY, token), "期限を過ぎても実音の判定が起きない");
    }

    @Test
    void theDeadlineReportsTheHeldRejectionReleasesTheVoiceAndLetsTheNextKeepAliveStart() {
        final int token = startInstalled(1L, SONG);
        sessions.engineRejected(KEY, token, REJECTED);
        clock.addAndGet(PlaybackSessions.FIRST_AUDIO_DEADLINE_MS);

        // 期限時点で engine が音源を保持していなければ、保留していた拒否は本当だった。
        assertTrue(sessions.firstAudioOverdue(KEY, token));
        assertEquals(REJECTED, sessions.resolveHeldEngineRejection(KEY, token, false),
                "期限まで開栓しなかった拒否が報告されない");
        assertNotNull(sessions.firstAudioDeadlineFailure(KEY, token, REJECTED),
                "期限切れの報告可否が立たない");

        // teardown = SESSIONS.stop + ACTIVE の解放。
        sessions.stop(KEY);
        assertEquals(1, voice.stops, "期限で音源を手放していない");

        assertTrue(sessions.wouldReload(KEY, SONG, 0L), "止めた後も再ロードしない判定のまま");
        assertEquals(PlaybackRequestGate.Decision.START, keepAliveDecision(1L),
                "ACTIVE から外れていないので次の keep-alive が START に戻らない");

        final PlaybackSessions.StartDecision next = sessions.start(KEY, SONG, 0L, 64, 100, true);
        assertTrue(next.load(), "期限の後の keep-alive で鳴らし直していない");
        assertNotEquals(token, next.token(), "前の世代のまま鳴らし直している");
    }

    @Test
    void aDeadlineWithoutARejectionIsReportedAsStreamUnavailableAndGatedByTheBackoff() {
        final int token = startInstalled(1L, SONG);
        clock.addAndGet(PlaybackSessions.FIRST_AUDIO_DEADLINE_MS);

        assertNull(sessions.resolveHeldEngineRejection(KEY, token, false), "拒否は無い");
        assertEquals(PlaybackFailure.streamUnavailable(),
                sessions.firstAudioDeadlineFailure(KEY, token, PlaybackFailure.streamUnavailable()),
                "理由の無い期限切れが黙って捨てられている");

        // 期限切れは失敗として数える。開くたびに reset される BACKOFF とは別の予算に置く。
        assertFalse(noAudio.recordFailure(KEY, SONG.sourceKey(), PlaybackFailure.streamUnavailable()),
                "1 回目の期限切れで打ち切っている");
        assertTrue(noAudio.isExhausted(KEY, SONG.sourceKey()),
                "期限切れの直後に 1 Hz で開き直している (30 秒おきの永久リトライになる)");

        clock.addAndGet(TransientOpenRetry.SLOW_OPEN.delayMs());
        assertFalse(noAudio.isExhausted(KEY, SONG.sourceKey()), "間隔を過ぎても 1 回も試せない");

        // 期限そのものが 30 秒なので、間隔 7.5 秒を置いても次の期限切れは 30 秒後。予算 30 秒は
        // その 1 回でほぼ埋まり、通るのは 2 回目まで (最長 約 70 秒)。
        clock.addAndGet(PlaybackSessions.FIRST_AUDIO_DEADLINE_MS);
        assertTrue(noAudio.recordFailure(KEY, SONG.sourceKey(), PlaybackFailure.streamUnavailable()),
                "期限切れを 2 回重ねても打ち切っていない (30 秒おきの開き直しが続く)");
        clock.addAndGet(10L * PlaybackSessions.FIRST_AUDIO_DEADLINE_MS);
        assertTrue(noAudio.isExhausted(KEY, SONG.sourceKey()), "打ち切り後も開き直している");
    }

    @Test
    void aRejectedDeadlineRetriesOnTheSameIntervalAndBudgetAsASilentOne() {
        // engine の拒否 (SOUND_ENGINE) は分類上は恒久的な失敗。recordFailure に渡すと 1 Hz で
        // 1 回だけ開き直して打ち切る。期限切れは理由によらず時間の予算で数える。
        assertFalse(noAudio.recordTimedFailure(KEY, SONG.sourceKey()), "1 回目の拒否で打ち切っている");
        assertTrue(noAudio.isExhausted(KEY, SONG.sourceKey()),
                "拒否の直後に 1 Hz で開き直している (間隔 7.5 秒を待っていない)");

        clock.addAndGet(TransientOpenRetry.SLOW_OPEN.delayMs());
        assertFalse(noAudio.isExhausted(KEY, SONG.sourceKey()), "間隔を過ぎても 1 回も試せない");

        clock.addAndGet(PlaybackSessions.FIRST_AUDIO_DEADLINE_MS);
        assertTrue(noAudio.recordTimedFailure(KEY, SONG.sourceKey()), "2 回目の期限切れで打ち切っていない");

        // 対照: 分類どおりに数えると、間隔を待たずに開き直してしまう (直した穴)。
        final LoadFailureBackoff<Long> byKind = new LoadFailureBackoff<>(clock::get);
        byKind.recordFailure(KEY, SONG.sourceKey(), REJECTED);
        assertFalse(byKind.isExhausted(KEY, SONG.sourceKey()),
                "前提が変わった: 拒否を分類どおりに数えても間隔を待つなら、この試験の対照は不要");
    }

    @Test
    void aMutedDeadlineIsNotCountedAsANoAudioFailure() {
        final int token = startInstalled(1L, SONG);
        assertEquals(PlaybackFailure.soundMuted(),
                sessions.engineRejected(KEY, token, PlaybackFailure.soundMuted()),
                "音量 0 は遅れて直らないので、その場で見せる");
        clock.addAndGet(PlaybackSessions.FIRST_AUDIO_DEADLINE_MS);

        assertTrue(sessions.mutedAlreadyReported(KEY, token));
        assertNull(sessions.firstAudioDeadlineFailure(KEY, token, PlaybackFailure.streamUnavailable()),
                "同じ世代に 2 つ目の理由を付けている");

        // 音量 0 は利用者が上げれば直る。ここで予算を減らすと、直した後も 30 秒おきにしか戻らない。
        assertFalse(noAudio.isExhausted(KEY, SONG.sourceKey()),
                "音量 0 の期限切れを「開けたのに鳴らない」失敗として数えている");
    }

    @Test
    void realAudioBeforeTheDeadlineStopsTheDeadlineAndClearsTheHeldRejection() {
        final int token = startInstalled(1L, SONG);
        sessions.engineRejected(KEY, token, REJECTED);

        assertTrue(sessions.noteFirstAudio(KEY, token), "最初の実 PCM を受け付けていない");
        clock.addAndGet(PlaybackSessions.FIRST_AUDIO_DEADLINE_MS);

        assertFalse(sessions.firstAudioOverdue(KEY, token), "鳴り始めたのに期限が切れている");
        assertNull(sessions.resolveHeldEngineRejection(KEY, token, false),
                "鳴っている音源に保留していた拒否を付けている");
    }

    @Test
    void aRadioTrackWithoutADurationStillGetsTheDeadline() {
        final int token = startInstalled(1L, RADIO);
        clock.addAndGet(PlaybackSessions.FIRST_AUDIO_DEADLINE_MS);

        assertTrue(sessions.firstAudioOverdue(KEY, token),
                "尺の無いラジオ/ライブが期限の対象から漏れている (沈黙したまま固定される)");
    }
}
