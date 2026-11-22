package com.kuronami.musicdiscmaker.network;

import com.kuronami.musicdiscmaker.MusicDiscMaker;

/** Opt-in local diagnosis; only numeric session identifiers and fixed stage names are logged. */
public final class BoomboxTrace {
    private static final boolean ENABLED = Boolean.getBoolean("music_disc_maker.traceBoombox");

    private BoomboxTrace() { }

    public static void control(String stage, ControlBoomboxPayload payload, long currentGeneration) {
        if (ENABLED) {
            MusicDiscMaker.LOGGER.info("[Boombox trace] {} menu={} action={} generation={} current={}",
                    stage, payload.containerId(), payload.action(), payload.generation(), currentGeneration);
        }
    }

    public static void audio(String stage, BoomboxPlayPayload payload) {
        if (ENABLED) {
            MusicDiscMaker.LOGGER.info("[Boombox trace] {} box={} owner={} generation={} volume={}",
                    stage, payload.boomboxId(), payload.ownerEntityId(), payload.audioGeneration(), payload.volumePercent());
        }
    }

    /**
     * engine へ渡した結果まで載せる版。{@code accepted=false} は
     * {@code SoundManager#play} が黙って捨てた (音が出ていない) ことを意味する。
     *
     * <p>{@code soundVolume} は減衰前の音量、{@code range} は実効可聴範囲 (ブロック)。
     * 範囲外・フラット聴取のフェードで意図的に 0 になることがあるので、拒否の理由は
     * この 2 つと {@code relative} を並べて切り分ける。
     */
    public static void audio(String stage, BoomboxPlayPayload payload, boolean accepted,
            float soundVolume, boolean relative, int range) {
        if (ENABLED) {
            MusicDiscMaker.LOGGER.info(
                    "[Boombox trace] {} box={} owner={} generation={} volume={} accepted={} soundVolume={} relative={} range={}",
                    stage, payload.boomboxId(), payload.ownerEntityId(), payload.audioGeneration(),
                    payload.volumePercent(), accepted, soundVolume, relative, range);
        }
    }

    public static void stop(String stage, long boomboxId) {
        if (ENABLED) {
            MusicDiscMaker.LOGGER.info("[Boombox trace] {} box={}", stage, boomboxId);
        }
    }

    /** client が generation 未受信のため操作を送れなかった。 */
    public static void controlNotReady(int menuId, long generation) {
        if (ENABLED) {
            MusicDiscMaker.LOGGER.info("[Boombox trace] client-control-not-ready menu={} generation={}",
                    menuId, generation);
        }
    }

    /** server が再生を起こせなかった理由。個人情報を含まない固定の理由だけを出す。 */
    public static void beginNull(String reason) {
        if (ENABLED) {
            MusicDiscMaker.LOGGER.info("[Boombox trace] server-begin-null reason={}", reason);
        }
    }

    public static void state(String stage, BoomboxStatePayload payload) {
        if (ENABLED) {
            MusicDiscMaker.LOGGER.info("[Boombox trace] {} menu={} generation={} state={}", stage,
                    payload.containerId(), payload.state().cursor().generation(), payload.state().cursor().state());
        }
    }
}
