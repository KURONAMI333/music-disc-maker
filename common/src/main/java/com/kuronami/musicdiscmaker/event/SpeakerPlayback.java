package com.kuronami.musicdiscmaker.event;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

import com.kuronami.musicdiscmaker.block.GoldenJukeboxBlockEntity;
import com.kuronami.musicdiscmaker.block.SpeakerBlock;
import com.kuronami.musicdiscmaker.block.SpeakerBlockEntity;
import com.kuronami.musicdiscmaker.component.CustomTrackData;
import com.kuronami.musicdiscmaker.component.PlaybackCursor;
import com.kuronami.musicdiscmaker.component.VanillaTrackData;
import com.kuronami.musicdiscmaker.network.PlayDiscPayload;
import com.kuronami.musicdiscmaker.network.PlayVanillaDiscPayload;
import com.kuronami.musicdiscmaker.network.SpeakerEntry;
import com.kuronami.musicdiscmaker.network.SpeakerSetPayload;
import com.kuronami.musicdiscmaker.network.StopDiscPayload;
import com.kuronami.musicdiscmaker.platform.Services;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.phys.Vec3;

/** 固定Speakerを持つGoldenのplayer別配送状態。server threadからだけ呼ぶ。 */
public final class SpeakerPlayback {

    /**
     * 既に聴いているplayerは可聴範囲の外側8ブロックまでdecoderを保持する。
     * 15tickのフェードと近傍の出入りを吸収し、それ以上離れたら解放する。
     * 新規listenerの開始距離や実際に音が届く範囲は広げない。
     */
    private static final int LISTENER_RETENTION_BLOCKS = 8;

    private record Snapshot(int range, int sourceVolume, boolean directional, List<SpeakerEntry> speakers, com.kuronami.musicdiscmaker.network.PlaybackSourceStamp identity) {
    }

    /** custom URL と SoundEvent を同じ listener/snapshot 差分へ載せるための内部表現。 */
    private record Playback(CustomTrackData custom, VanillaTrackData vanilla) {
        private static Playback custom(CustomTrackData track) {
            return new Playback(track, null);
        }

        private static Playback vanilla(VanillaTrackData track) {
            return new Playback(null, track);
        }
    }

    private static final class State {
        Snapshot snapshot;
        Playback playback;
        long generation;
        final Set<UUID> listeners = new HashSet<>();
        Set<UUID> audience = Set.of();
    }

    /** BE unload後にserver/playerをstaticに保持しない。通常の破壊経路ではremoveが先にStopを送る。 */
    private static final Map<GoldenJukeboxBlockEntity, State> STATES = new WeakHashMap<>();

    private SpeakerPlayback() {
    }

    /** Speakerが1台以上ある時はplayer別のSet→Playを完結し、旧chunk broadcastを置き換える。 */
    public static boolean play(GoldenJukeboxBlockEntity source, CustomTrackData track, long offsetMs) {
        return play(source, Playback.custom(track), offsetMs);
    }

    /** 通常盤を管理再生で配送する ({@link #managesVanilla})。 */
    public static boolean play(GoldenJukeboxBlockEntity source, VanillaTrackData track, long offsetMs) {
        return play(source, track, offsetMs, managesVanilla(source, offsetMs));
    }

    /** 呼び出し側がバニラの再生 event を送るかを決めた値 ({@link #managesVanilla}) をそのまま使う。 */
    public static boolean play(GoldenJukeboxBlockEntity source, VanillaTrackData track, long offsetMs,
            boolean managed) {
        return play(source, Playback.vanilla(track), offsetMs, managed);
    }

    /**
     * 固定音源の通常盤をこの再生から管理再生で鳴らすか。真なら呼び出し側はバニラの再生 event を送らない。
     *
     * <p>バニラの再生 event で始めた音を直後に client で止めると、ストリームの読み込みが終わる前の停止を
     * SoundEngine が取りこぼし、どの経路からも止められない音が残る (2026-10-10 Mac 開発クライアントで
     * 再現: 範囲を変えて一時停止→再開すると頭からの cat が残り、壊しても鳴り続けた)。管理再生になる
     * 再生ではバニラの音を最初から鳴らさない。今は常に真 ({@link #requiresManagedVanilla})。
     */
    public static boolean managesVanilla(GoldenJukeboxBlockEntity source, long offsetMs) {
        return serverLevel(source) != null;
    }

    /** Moving hosts cannot use a fixed vanilla block-event sound, even without extra speakers. */
    public static boolean playMovingVanilla(GoldenJukeboxBlockEntity source) {
        if (source.playbackCursor().state() != PlaybackCursor.State.PLAYING) return false;
        final VanillaTrackData track = source.currentVanillaTrack();
        return track != null && play(source, Playback.vanilla(track), source.currentElapsedMs(), true);
    }

    private static boolean play(GoldenJukeboxBlockEntity source, Playback playback, long offsetMs) {
        return play(source, playback, offsetMs, false);
    }

    private static boolean play(GoldenJukeboxBlockEntity source, Playback playback, long offsetMs,
            boolean managedVanillaRequired) {
        final ServerLevel level = serverLevel(source);
        if (level == null) {
            return false;
        }
        final Snapshot snapshot = snapshot(level, source);
        State state = STATES.get(source);
        final Set<UUID> audience = SourcePlaybackAudienceRegistry.viewers(source);
        final boolean continueManagedVanilla = playback.vanilla() != null
                && (managedVanillaRequired
                        || !audience.isEmpty()
                        || (state != null && state.playback != null && state.playback.vanilla() != null));
        if (snapshot.speakers().isEmpty() && audience.isEmpty() && !continueManagedVanilla) {
            clearSpeakerSet(source, level);
            return false;
        }
        // 範囲 (Speaker を含む) の外に残っている listener の音を止める。
        if (state == null || playback.vanilla() != null) {
            stopLegacyListenersOutside(level, source.getBlockPos(), snapshot, state);
        }
        if (state == null) {
            state = new State();
            STATES.put(source, state);
        }
        state.snapshot = snapshot;
        state.playback = playback;
        state.generation = source.playbackCursor().generation();
        reconcile(source, level, source.getBlockPos(), state, audience, Math.max(0L, offsetMs), true);
        return true;
    }

    /** Speaker配送中の全listenerへStopを送り、揮発stateを破棄する。 */
    public static boolean stop(GoldenJukeboxBlockEntity source) {
        return stop(source, true);
    }

    /** Golden本体が同次元全員へStopする直前に、重複送信せず揮発stateだけ破棄する。 */
    public static boolean stopWithoutSend(GoldenJukeboxBlockEntity source) {
        return stop(source, false);
    }

    private static boolean stop(GoldenJukeboxBlockEntity source, boolean notifyListeners) {
        final ServerLevel level = serverLevel(source);
        final State state = STATES.remove(source);
        final boolean hasSpeakers = level != null && !snapshot(level, source).speakers().isEmpty();
        if (notifyListeners && state != null && level != null) {
            for (ServerPlayer player : level.players()) {
                if (state.listeners.contains(player.getUUID())) {
                    Services.NETWORK.sendToPlayer(player, new StopDiscPayload(source.getBlockPos(), source.playbackIdentity()));
                }
            }
        }
        return state != null || hasSpeakers;
    }

    /** chunk watch等の個別再送。Speaker有効時は範囲判定もserver側で行う。 */
    public static boolean resendTo(GoldenJukeboxBlockEntity source, ServerPlayer player,
            CustomTrackData track, long offsetMs) {
        return resendTo(source, player, Playback.custom(track), offsetMs);
    }

    public static boolean resendTo(GoldenJukeboxBlockEntity source, ServerPlayer player,
            VanillaTrackData track, long offsetMs) {
        return resendTo(source, player, Playback.vanilla(track), offsetMs);
    }

    private static boolean resendTo(GoldenJukeboxBlockEntity source, ServerPlayer player,
            Playback playback, long offsetMs) {
        final ServerLevel level = serverLevel(source);
        if (level == null) {
            return false;
        }
        final Snapshot snapshot = snapshot(level, source);
        State state = STATES.get(source);
        final Set<UUID> audience = SourcePlaybackAudienceRegistry.viewers(source);
        if (snapshot.speakers().isEmpty() && audience.isEmpty()
                && (state == null || state.playback == null || state.playback.vanilla() == null)) {
            if (playback.vanilla() != null && requiresManagedVanilla(source, level)) {
                return play(source, playback, offsetMs, true);
            }
            return false;
        }
        if (state == null) {
            stopLegacyListenersOutside(level, source.getBlockPos(), snapshot, null);
            state = new State();
            state.snapshot = snapshot;
            state.playback = playback;
            state.generation = source.playbackCursor().generation();
            STATES.put(source, state);
            reconcile(source, level, source.getBlockPos(), state, audience, Math.max(0L, offsetMs), true);
            return true;
        }
        state.playback = playback;
        state.generation = source.playbackCursor().generation();
        if (player.level() == level && (audience.contains(player.getUUID())
                || audible(player, source.getBlockPos(), snapshot))) {
            sendSet(player, source.getBlockPos(), snapshot);
            sendPlay(source, player, source.getBlockPos(), state.playback, Math.max(0L, offsetMs),
                    state.generation, snapshot);
            state.listeners.add(player.getUUID());
        }
        return true;
    }

    /** Speaker集合・設定とplayerの入退域を差分配送する。 */
    public static void tick(GoldenJukeboxBlockEntity source) {
        final ServerLevel level = serverLevel(source);
        if (level == null) {
            return;
        }
        State state = STATES.get(source);
        // 非再生かつ配送 state が無い盤入り金ジュークは、snapshot の解決自体を行わない。
        if (state == null && source.playbackCursor().state() != PlaybackCursor.State.PLAYING) {
            return;
        }
        final Snapshot next = snapshot(level, source);
        final Set<UUID> audience = SourcePlaybackAudienceRegistry.viewers(source);
        final Playback current = currentPlayback(source);
        final boolean playing = source.playbackCursor().state() == PlaybackCursor.State.PLAYING
                && current != null;
        if (next.speakers().isEmpty()) {
            if (playing && !audience.isEmpty()) {
                if (state == null) {
                    stopLegacyListenersOutside(level, source.getBlockPos(), next, null);
                    state = new State();
                    STATES.put(source, state);
                    state.snapshot = next;
                    state.playback = current;
                    state.generation = source.playbackCursor().generation();
                    reconcile(source, level, source.getBlockPos(), state, audience,
                            source.currentElapsedMs(), true);
                    return;
                }
                final boolean setChanged = !next.equals(state.snapshot);
                state.snapshot = next;
                state.playback = current;
                state.generation = source.playbackCursor().generation();
                reconcile(source, level, source.getBlockPos(), state, audience,
                        source.currentElapsedMs(), false, setChanged);
                return;
            }
            if (state == null && playing && current.vanilla() != null
                    && requiresManagedVanilla(source, level)) {
                play(source, current, source.currentElapsedMs(), true);
                return;
            }
            if (state != null && state.playback != null && state.playback.vanilla() != null && playing) {
                final boolean setChanged = !next.equals(state.snapshot);
                state.snapshot = next;
                state.playback = current;
                state.generation = source.playbackCursor().generation();
                reconcile(source, level, source.getBlockPos(), state, audience,
                        source.currentElapsedMs(), false, setChanged);
            } else if (state != null) {
                clearSpeakerSet(source, level);
            }
            return;
        }
        if (!playing) {
            if (state != null) {
                stop(source);
            }
            return;
        }
        if (state == null) {
            stopLegacyListenersOutside(level, source.getBlockPos(), next, null);
            state = new State();
            state.snapshot = next;
            state.playback = current;
            state.generation = source.playbackCursor().generation();
            STATES.put(source, state);
            reconcile(source, level, source.getBlockPos(), state, audience,
                    source.currentElapsedMs(), true);
            return;
        }
        final boolean setChanged = !next.equals(state.snapshot);
        state.snapshot = next;
        state.playback = current;
        state.generation = source.playbackCursor().generation();
        reconcile(source, level, source.getBlockPos(), state, audience,
                source.currentElapsedMs(), false, setChanged);
    }

    /** 破壊・chunk unload用。 */
    public static void remove(GoldenJukeboxBlockEntity source) {
        stop(source);
    }

    /** server停止時は送信せず、そのserverに属する揮発stateだけ破棄する。 */
    public static void clear(MinecraftServer server) {
        STATES.keySet().removeIf(source -> source.getLevel() instanceof ServerLevel level
                && level.getServer() == server);
    }

    private static void reconcile(GoldenJukeboxBlockEntity source, ServerLevel level, BlockPos sourcePos,
            State state, Set<UUID> audience, long offsetMs, boolean replayEveryone) {
        reconcile(source, level, sourcePos, state, audience, offsetMs, replayEveryone, true);
    }

    private static void reconcile(GoldenJukeboxBlockEntity source, ServerLevel level, BlockPos sourcePos,
            State state, Set<UUID> audience, long offsetMs, boolean replayEveryone, boolean setChanged) {
        final Set<UUID> previousAudience = state.audience;
        state.audience = audience;
        if (level.players().isEmpty()) {
            state.listeners.clear();
            return;
        }
        final Set<UUID> present = new HashSet<>();
        final Vec3 sourceWorldPos = Services.PLATFORM.audioSourcePosition(level, sourcePos);
        // Every player in this source dimension appears here even when they track no source chunk.
        // Restricting candidates to this list preserves the existing payload dimension contract.
        for (ServerPlayer player : level.players()) {
            final UUID id = player.getUUID();
            final boolean currentAudience = audience.contains(id);
            final boolean newlyAddedAudience = currentAudience && !previousAudience.contains(id);
            final boolean existing = state.listeners.contains(id);
            if (existing) {
                if (setChanged || replayEveryone || newlyAddedAudience) {
                    sendSet(player, sourcePos, state.snapshot);
                }
                if (currentAudience || insideRetentionEnvelope(player, sourceWorldPos, state.snapshot)) {
                    present.add(id);
                    if ((replayEveryone || newlyAddedAudience) && state.playback != null) {
                        sendPlay(source, player, sourcePos, state.playback, Math.max(0L, offsetMs),
                                state.generation, state.snapshot);
                    }
                } else {
                    Services.NETWORK.sendToPlayer(player, new StopDiscPayload(sourcePos, state.snapshot.identity()));
                }
                continue;
            }
            if (!currentAudience && !audible(player, sourceWorldPos, state.snapshot)) {
                continue;
            }
            present.add(id);
            final boolean entered = state.listeners.add(id);
            if (entered || setChanged || replayEveryone) {
                sendSet(player, sourcePos, state.snapshot);
            }
            if ((entered || replayEveryone) && state.playback != null) {
                sendPlay(source, player, sourcePos, state.playback, Math.max(0L, offsetMs),
                        state.generation, state.snapshot);
            }
        }
        state.listeners.retainAll(present);
    }

    private static void sendSet(ServerPlayer player, BlockPos sourcePos, Snapshot snapshot) {
        Services.NETWORK.sendToPlayer(player, new SpeakerSetPayload(sourcePos, snapshot.range(),
                snapshot.sourceVolume(), snapshot.directional(), snapshot.speakers(), snapshot.identity()));
    }

    private static void sendPlay(GoldenJukeboxBlockEntity source, ServerPlayer player,
            BlockPos sourcePos, Playback playback,
            long offsetMs, long generation, Snapshot snapshot) {
        SourcePlaybackAudienceRegistry.beforeCorePlay(source, player);
        if (playback.custom() != null) {
            Services.NETWORK.sendToPlayer(player,
                    new PlayDiscPayload(sourcePos, playback.custom(), offsetMs,
                            snapshot.range(), snapshot.sourceVolume(), snapshot.directional(), snapshot.identity()));
        } else if (playback.vanilla() != null) {
            Services.NETWORK.sendToPlayer(player,
                    new PlayVanillaDiscPayload(sourcePos, playback.vanilla(), offsetMs,
                            snapshot.range(), snapshot.sourceVolume(), snapshot.directional(), snapshot.identity()));
        }
    }

    private static Playback currentPlayback(GoldenJukeboxBlockEntity source) {
        final CustomTrackData custom = source.currentTrack();
        if (custom != null) {
            return Playback.custom(custom);
        }
        final VanillaTrackData vanilla = source.currentVanillaTrack();
        return vanilla != null ? Playback.vanilla(vanilla) : null;
    }

    private static boolean audible(ServerPlayer player, BlockPos sourcePos, Snapshot snapshot) {
        return audible(player, Services.PLATFORM.audioSourcePosition((ServerLevel) player.level(), sourcePos),
                snapshot);
    }

    private static boolean audible(ServerPlayer player, Vec3 sourceWorldPos, Snapshot snapshot) {
        if (insideSource(player, sourceWorldPos, snapshot.range())) {
            return true;
        }
        for (SpeakerEntry speaker : snapshot.speakers()) {
            if (!speaker.muted() && speaker.volumePercent() > 0
                    && inside(player, speaker.pos(), snapshot.range())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Keep an already-started client voice past the audible boundary so its local fade can complete and
     * stepping back across the boundary does not require a second decoder load.  This must not be used to
     * start a voice: {@link #audible} remains the admission rule.
     */
    private static boolean insideRetentionEnvelope(ServerPlayer player, Vec3 sourceWorldPos, Snapshot snapshot) {
        final int retainedRange = snapshot.range() + LISTENER_RETENTION_BLOCKS;
        if (insideSource(player, sourceWorldPos, retainedRange)) {
            return true;
        }
        for (SpeakerEntry speaker : snapshot.speakers()) {
            if (inside(player, speaker.pos(), retainedRange)) {
                return true;
            }
        }
        return false;
    }

    /** Speaker集合消滅をSet(empty)でStaticへ戻し、元音源にも届かないlistenerだけ解放する。 */
    private static void clearSpeakerSet(GoldenJukeboxBlockEntity source, ServerLevel level) {
        final State state = STATES.remove(source);
        if (state == null) {
            return;
        }
        final Snapshot empty = new Snapshot(source.getRangeBlocks(), source.getVolumePercent(),
                source.isDirectional(), List.of(), source.audioIdentity());
        for (UUID listener : state.listeners) {
            ServerPlayer player = level.getServer().getPlayerList().getPlayer(listener);
            if (player != null && player.level() == level) {
                sendSet(player, source.getBlockPos(), empty);
                if (!insideSource(player, source.getBlockPos(), empty.range())) {
                    Services.NETWORK.sendToPlayer(player, new StopDiscPayload(source.getBlockPos(), source.playbackIdentity()));
                }
            }
        }
    }

    private static boolean inside(ServerPlayer player, BlockPos pos, int range) {
        final double dx = player.getX() - (pos.getX() + 0.5D);
        final double dy = player.getY() - (pos.getY() + 0.5D);
        final double dz = player.getZ() - (pos.getZ() + 0.5D);
        return dx * dx + dy * dy + dz * dz <= (double) range * range;
    }

    private static boolean insideSource(ServerPlayer player, BlockPos pos, int range) {
        return insideSource(player, Services.PLATFORM.audioSourcePosition((ServerLevel) player.level(), pos), range);
    }

    private static boolean insideSource(ServerPlayer player, Vec3 world, int range) {
        final double dx = player.getX() - world.x;
        final double dy = player.getY() - world.y;
        final double dz = player.getZ() - world.z;
        return dx * dx + dy * dy + dz * dz <= (double) range * range;
    }

    private static Snapshot snapshot(ServerLevel level, GoldenJukeboxBlockEntity source) {
        final Set<SpeakerBlockEntity> linked = SpeakerNetwork.findLinkedSpeakers(level, source);
        if (linked.isEmpty()) {
            return new Snapshot(source.getRangeBlocks(), source.getVolumePercent(), source.isDirectional(),
                    List.of(), source.audioIdentity());
        }
        final List<SpeakerEntry> speakers = new ArrayList<>(linked.size());
        for (SpeakerBlockEntity speaker : linked) {
            speakers.add(new SpeakerEntry(speaker.getBlockPos(), speaker.getVolumePercent(),
                    speaker.isMuted(), orientation(speaker.getBlockState())));
        }
        speakers.sort((left, right) -> Long.compare(left.pos().asLong(), right.pos().asLong()));
        return new Snapshot(source.getRangeBlocks(), source.getVolumePercent(), source.isDirectional(),
                List.copyOf(speakers), source.audioIdentity());
    }

    /**
     * 金ジュークの通常盤は常に管理再生で鳴らす (2026-10-10 本人裁定「1は入れてくれよ」)。
     * バニラの再生は後から範囲に入った人・ワールドに入った人に聞こえず、途中から鳴らせず、
     * 管理再生へ切り替える時に止め損ねた音が残り得たため。以前は既定設定の頭からの再生だけ
     * バニラの再生に任せていた。
     */
    private static boolean requiresManagedVanilla(GoldenJukeboxBlockEntity source, ServerLevel level) {
        return true;
    }

    public static List<SpeakerEntry> movingSpeakers(ServerLevel level, UUID id, Object actor) {
        if (!GoldenSourceRegistry.ownsMovingSource(level, id, actor)) return List.of();
        final List<SpeakerEntry> speakers = new ArrayList<>();
        for (SpeakerBlockEntity speaker : SpeakerNetwork.findLinkedSpeakers(level, id)) {
            speakers.add(new SpeakerEntry(speaker.getBlockPos(), speaker.getVolumePercent(),
                    speaker.isMuted(), orientation(speaker.getBlockState())));
        }
        speakers.sort((a, b) -> Long.compare(a.pos().asLong(), b.pos().asLong()));
        return List.copyOf(speakers);
    }

    private static int orientation(BlockState state) {
        final AttachFace face = state.getValue(SpeakerBlock.FACE);
        final Direction facing = state.getValue(SpeakerBlock.FACING);
        final int horizontal = switch (facing) {
            case NORTH -> 0;
            case EAST -> 1;
            case SOUTH -> 2;
            case WEST -> 3;
            default -> throw new IllegalStateException("Speaker facing is not horizontal: " + facing);
        };
        final int base = face.ordinal() * 4 + horizontal;
        return base + state.getValue(SpeakerBlock.HORN_TURN).orientationBand() * 12;
    }

    private static ServerLevel serverLevel(GoldenJukeboxBlockEntity source) {
        return source.getLevel() instanceof ServerLevel level && !source.isRemoved() ? level : null;
    }

    /** 単体配送から切り替える瞬間、どの新しい聴取点にも届かない旧decoderだけ解放する。 */
    private static void stopLegacyListenersOutside(ServerLevel level, BlockPos sourcePos, Snapshot snapshot,
            State previousState) {
        for (ServerPlayer player : level.players()) {
            if (!audible(player, sourcePos, snapshot)) {
                Services.NETWORK.sendToPlayer(player, new StopDiscPayload(sourcePos, snapshot.identity()));
                // 旧 listener を残すと reconcile(replay=true) が muted Speaker へ直後に Play を
                // 送り直す。unmute 時に現在 offset から入り直させる。
                if (previousState != null) {
                    previousState.listeners.remove(player.getUUID());
                }
            }
        }
    }
}
