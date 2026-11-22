package com.kuronami.musicdiscmaker.client.audio;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * {@link SpeakerVoiceGroup.RecreateDecision} の真偽表を固定する。
 *
 * <p>次元移動の {@code SoundEngine.stopAll} は子 channel をその場で閉じるので、close 通知の中で
 * 子を張り替えると停止済み executor の future を待って render thread が固まる (GitHub #17)。
 * だから「engine 全体の停止か」と「今その子を張り替えてよいか」を別々に決め、
 * 前者は捨て、後者は close 後の状態で判定する。
 */
class SpeakerRecreateDecisionTest {

    /** stopAll の最中は Golden が先に登録を外れている (instanceToChannel.clear が先)。 */
    @Test
    void closeDuringBulkStopIsEngineWide() {
        assertTrue(SpeakerVoiceGroup.RecreateDecision.engineWideStop(true, true));
    }

    /** 子の channel だけが外れた時は Golden が生きているので、通常の再建対象。 */
    @Test
    void childChannelLossIsNotEngineWide() {
        assertFalse(SpeakerVoiceGroup.RecreateDecision.engineWideStop(true, false));
    }

    /** sound engine thread からは engine の map を読まない。判定は deferred 側へ任せる。 */
    @Test
    void offThreadCloseIsNeverJudgedAsBulkStop() {
        assertFalse(SpeakerVoiceGroup.RecreateDecision.engineWideStop(false, false));
        assertFalse(SpeakerVoiceGroup.RecreateDecision.engineWideStop(false, true));
    }

    @Test
    void recreateWhenEveryConditionHolds() {
        assertTrue(SpeakerVoiceGroup.RecreateDecision.recreate(true, true, true, true));
    }

    /** 次元が変わった・branch が後継に替わった・張り替え不要・Golden が止まった、は再建しない。 */
    @Test
    void recreateIsBlockedByAnyStaleCondition() {
        assertFalse(SpeakerVoiceGroup.RecreateDecision.recreate(false, true, true, true));
        assertFalse(SpeakerVoiceGroup.RecreateDecision.recreate(true, false, true, true));
        assertFalse(SpeakerVoiceGroup.RecreateDecision.recreate(true, true, false, true));
        assertFalse(SpeakerVoiceGroup.RecreateDecision.recreate(true, true, true, false));
    }
}
