package com.kuronami.musicdiscmaker.client.audio;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import com.kuronami.musicdiscmaker.Config;
import com.kuronami.musicdiscmaker.network.SpeakerEntry;
import com.kuronami.musicdiscmaker.network.SpeakerSetPayload;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;

/** Logical playback owner for the Golden voice and every linked speaker voice. */
final class SpeakerVoiceGroup implements PlaybackVoice {
    /** 予期しない close の再建を、その場ではなく次の tick 以降へ送る待ち (ms)。 */
    private static final long RECREATE_FLUSH_DELAY_MS = 50L;

    private final DiscSoundInstance source;
    private final DiscAnchor sourceAnchor;
    private final FanoutAudioSource pcm;
    private final Map<BlockPos, DiscSoundInstance> voices = new HashMap<>();
    private final Map<BlockPos, SpeakerEmitterAnchor> anchors = new HashMap<>();
    private final Map<BlockPos, FanoutAudioSource.Branch> branches = new HashMap<>();
    /** branch を張った時の次元。close は sound engine の thread からも来るので、次元はここで持つ。 */
    private final Map<BlockPos, ClientLevel> branchLevels = new HashMap<>();
    /** 再建待ちの branch。close 通知は sound engine の thread からも来るので並行 map。 */
    private final Map<BlockPos, FanoutAudioSource.Branch> pending = new ConcurrentHashMap<>();
    private final AtomicBoolean flushScheduled = new AtomicBoolean();
    private SpeakerSetPayload latestSet;
    /** 枠不足でまだ始めていない子だけ。自然終了した子はここへ戻さない。 */
    private final java.util.Set<BlockPos> deferred = new java.util.HashSet<>();
    private boolean initialUpdate = true;
    private volatile boolean stopped;

    SpeakerVoiceGroup(DiscSoundInstance source, DiscAnchor sourceAnchor, FanoutAudioSource pcm,
            SpeakerSetPayload set) {
        this.source = source;
        this.sourceAnchor = sourceAnchor;
        this.pcm = pcm;
        this.latestSet = set;
    }

    /** 他MODによる遅延再投入でmasterが後から鳴った場合も、未開始のspeakerを現時点へ合わせる。 */
    void onFirstAudio() {
        if (stopped || !initialUpdate) return;
        initialUpdate = false;
        update(latestSet);
    }

    void update(SpeakerSetPayload set) {
        latestSet = set;
        if (sourceAnchor instanceof GoldenEmitterAnchor golden) golden.update(set);
        final Map<BlockPos, SpeakerEntry> incoming = new HashMap<>();
        for (SpeakerEntry entry : set.speakers()) incoming.put(entry.pos(), entry);
        for (BlockPos pos : new ArrayList<>(anchors.keySet())) {
            final SpeakerEntry entry = incoming.remove(pos);
            if (entry == null || entry.muted() || entry.volumePercent() <= 0) {
                removeSpeaker(pos);
            } else {
                anchors.get(pos).update(set, entry);
            }
        }
        deferred.removeIf(pos -> set.speakers().stream().noneMatch(entry -> entry.pos().equals(pos)
                && !entry.muted() && entry.volumePercent() > 0));
        for (SpeakerEntry entry : incoming.values()) {
            if (!stopped && entry.volumePercent() > 0 && !entry.muted()) {
                if (PlaybackConcurrency.client().sweepAll() < Config.maxConcurrent()) {
                    deferred.remove(entry.pos());
                    startSpeaker(set, entry, initialUpdate);
                } else deferred.add(entry.pos());
            }
        }
        initialUpdate = false;
    }

    /**
     * 枠不足で未開始だった子を、client END tickで現在のPCM位置から補充する。
     * sweep/isVoiceStoppedから呼ばない。掃除中の再帰計数を避け、自然EOFや意図停止は再開しない。
     */
    void retryDeferredSpeakers() {
        if (stopped) return;
        // 遅延した再建はここでも流す (delayed task が落ちた場合の取りこぼし防止)。
        flushPendingRecreations();
        if (stopped || deferred.isEmpty()) return;
        if (source.isVoiceStopped() || !sourceAnchor.isValid()) { stopAndRelease(); return; }
        for (BlockPos pos : new ArrayList<>(deferred)) {
            final SpeakerEntry entry = findSpeaker(latestSet, pos);
            if (entry == null || entry.muted() || entry.volumePercent() <= 0 || voices.containsKey(pos)) {
                deferred.remove(pos);
                continue;
            }
            if (PlaybackConcurrency.client().sweepAll() >= Config.maxConcurrent()) break;
            if (stopped) return; // sweep中にmaster終了を拾った場合は補充しない。
            deferred.remove(pos);
            startSpeaker(latestSet, entry, false);
        }
    }

    private void startSpeaker(SpeakerSetPayload set, SpeakerEntry entry, boolean initial) {
        final SpeakerEmitterAnchor anchor = new SpeakerEmitterAnchor(sourceAnchor, set, entry);
        final FanoutAudioSource.Branch branch = initial ? pcm.openInitialBranch() : pcm.openLateBranch();
        final DiscSoundInstance voice = new DiscSoundInstance(anchor, branch, anchor.rangeBlocks(),
                anchor.volumePercent(), null);
        voices.put(entry.pos(), voice);
        anchors.put(entry.pos(), anchor);
        branches.put(entry.pos(), branch);
        branchLevels.put(entry.pos(), Minecraft.getInstance().level);
        // この座標の再建待ちは、今張った branch が引き継ぐ。
        pending.remove(entry.pos());
        // Child end/fault is never a second user-facing playback failure; the Golden master owns reporting.
        voice.setFailureSink(ignored -> {});
        final Runnable recreate = () -> deferRecreation(entry.pos(), branch);
        branch.onDesynchronised(recreate);
        branch.onUnexpectedClose(recreate);
        try {
            Minecraft.getInstance().getSoundManager().play(voice);
        } catch (RuntimeException failure) {
            removeSpeaker(entry.pos());
            throw failure;
        }
    }

    /**
     * 予期しない close / 同期喪失の再建を、render thread のその場ではなく次の tick 以降へ送る。
     *
     * <p>{@code Minecraft.execute} は render thread から呼ぶと即時実行になる。次元移動の
     * {@code SoundEngine.stopAll} はその場で子 channel を閉じるため、close 通知の中で
     * {@code SoundEngine.play} を呼ぶと停止済み executor の future を待って固まる (GitHub #17)。
     */
    private void deferRecreation(BlockPos pos, FanoutAudioSource.Branch branch) {
        if (stopped) return;
        // stopAll 由来 (Golden が受理済みなのに channel を失っている) は再建しない。
        // 鳴っていた音ごと止められているので、張り替える先が無い。
        if (engineWideStopNow()) {
            pending.remove(pos);
            return;
        }
        pending.put(pos, branch);
        scheduleFlush();
    }

    /**
     * close が engine 全体の停止 (次元移動・ワールド退出・音量リロード) の最中かを、
     * Golden が「受理済みなのに channel を失っている」かで見る。子 channel だけが外れた時は
     * Golden が生きているので false。engine の map は client thread からしか読まない。
     */
    private boolean engineWideStopNow() {
        // 音声スレッドからの通知では Golden の状態 (engine の HashMap と stopAndRelease) に触らない。
        // 判定は 50ms 後の render thread の再建でやり直される。
        if (!Minecraft.getInstance().isSameThread()) {
            return false;
        }
        return RecreateDecision.engineWideStop(true, source.isVoiceStopped());
    }

    /** 溜まった再建を 50ms 後の render thread で流す。予約は 1 本だけ。 */
    private void scheduleFlush() {
        if (!flushScheduled.compareAndSet(false, true)) return;
        CompletableFuture.delayedExecutor(RECREATE_FLUSH_DELAY_MS, TimeUnit.MILLISECONDS)
                .execute(() -> Minecraft.getInstance().execute(this::flushPendingRecreations));
    }

    /** 予約した再建を流す。判定は close 時ではなく今の状態で行う。 */
    private void flushPendingRecreations() {
        flushScheduled.set(false);
        if (stopped || pending.isEmpty()) return;
        if (!Minecraft.getInstance().isSameThread()) { scheduleFlush(); return; }
        for (BlockPos pos : new ArrayList<>(pending.keySet())) {
            final FanoutAudioSource.Branch branch = pending.remove(pos);
            if (branch != null) recreateSpeaker(pos, branch);
            if (stopped) { pending.clear(); return; }
        }
        if (!pending.isEmpty()) scheduleFlush();
    }

    /**
     * 同期喪失と、EOF を伴わない子 channel の close を現在の master 位置へ接続し直す。
     * 古い branch の遅延通知は同座標の後継を触らない。掃除中にも呼ぶので sweepAll を再帰しない。
     * 既存の子枠を1本置換するだけで、同時再生数は増やさない。
     */
    private void recreateSpeaker(BlockPos pos, FanoutAudioSource.Branch closed) {
        if (stopped) return;
        final FanoutAudioSource.Branch branch = branches.get(pos);
        final ClientLevel startedLevel = branchLevels.get(pos);
        // isVoiceStopped は true の時点で Golden を解放する (self-release)。
        final boolean goldenPlaying = !source.isVoiceStopped();
        if (!RecreateDecision.recreate(startedLevel != null && startedLevel == Minecraft.getInstance().level,
                branch != null && branch == closed,
                branch != null && branch.needsRecreation(), goldenPlaying)) {
            if (!goldenPlaying) stopAndRelease();
            return;
        }
        final SpeakerEntry entry = findSpeaker(latestSet, pos);
        removeSpeaker(pos);
        if (sourceAnchor.isValid() && entry != null && !entry.muted() && entry.volumePercent() > 0) {
            startSpeaker(latestSet, entry, false);
        }
    }

    private void removeSpeaker(BlockPos pos) {
        final SpeakerEmitterAnchor anchor = anchors.remove(pos);
        if (anchor != null) anchor.remove();
        final DiscSoundInstance voice = voices.remove(pos);
        // main thread の execute は即時実行もある。停止が branch.close を呼ぶ前に所有を外す。
        final FanoutAudioSource.Branch branch = branches.remove(pos);
        branchLevels.remove(pos);
        if (voice != null) voice.stopAndRelease();
        if (branch != null) branch.close();
        // close 通知が同じ座標を再建待ちへ戻すので、畳んだ後に落とす。
        pending.remove(pos);
    }

    @Override public long paddedSilenceMs() {
        // Golden の音は共有の時間軸 (fanout) から読む。読み込みの詰まりは fanout が無音で埋めるので、そちらも足す。
        return source.paddedSilenceMs() + pcm.underrunSilenceMs();
    }

    @Override public boolean isVoiceStopped() {
        if (stopped || source.isVoiceStopped()) {
            stopAndRelease();
            return true;
        }
        if (!voices.isEmpty()) {
            for (BlockPos pos : new ArrayList<>(voices.keySet())) {
                if (stopped) return true;
                final FanoutAudioSource.Branch branch = branches.get(pos);
                if (branch != null && branch.needsRecreation()) {
                    // 掃除の最中に engine へ子を戻さない。再建は次の tick 以降へ送る。
                    deferRecreation(pos, branch);
                } else if ((branch != null && branch.isClosed()) || voices.get(pos).isVoiceStopped()) {
                    removeSpeaker(pos);
                }
            }
        }
        return stopped;
    }

    /** 現在の集合から座標のエントリを単純ループで引く (Stream を作らない)。 */
    private static SpeakerEntry findSpeaker(SpeakerSetPayload set, BlockPos pos) {
        if (set == null) return null;
        for (SpeakerEntry candidate : set.speakers()) {
            if (candidate.pos().equals(pos)) return candidate;
        }
        return null;
    }

    @Override public int voiceCount() { return stopped ? 0 : 1 + voices.size(); }
    @Override public void setDirectional(boolean value) { source.setDirectional(value); voices.values().forEach(v -> v.setDirectional(value)); }
    @Override public void setRangeBlocks(int value) { source.setRangeBlocks(value); }
    @Override public void setVolumePercent(int value) { source.setVolumePercent(value); }
    @Override public void stopAndRelease() {
        if (stopped) return;
        stopped = true;
        deferred.clear();
        pending.clear();
        for (BlockPos pos : new ArrayList<>(voices.keySet())) removeSpeaker(pos);
        source.stopAndRelease();
    }

    /**
     * 再建の可否 (Minecraft を掴まない = headless テストで叩ける)。
     *
     * <p>close は「鳴っていた音が止められた」だけの時と「子の channel だけが外れた」時があり、
     * 前者で張り替えると停止済みの engine へ入って固まる。close の種類は Golden の channel の
     * 有無で、再建の可否は close 後の状態 (次元・branch・master・Golden) で決める。
     */
    static final class RecreateDecision {
        private RecreateDecision() {}

        /**
         * @param clientThread  close 通知が client thread に来たか
         * @param goldenStopped Golden が「受理済みなのに channel を失っている」か
         */
        static boolean engineWideStop(boolean clientThread, boolean goldenStopped) {
            return clientThread && goldenStopped;
        }

        /**
         * @param sameLevel       close 時と同じ次元か
         * @param sameBranch      再建対象の branch が今も同じ座標の担当か
         * @param needsRecreation branch が今も張り替えを要求しているか
         * @param goldenPlaying   Golden が今も鳴っているか
         */
        static boolean recreate(boolean sameLevel, boolean sameBranch, boolean needsRecreation,
                boolean goldenPlaying) {
            return sameLevel && sameBranch && needsRecreation && goldenPlaying;
        }
    }
}
