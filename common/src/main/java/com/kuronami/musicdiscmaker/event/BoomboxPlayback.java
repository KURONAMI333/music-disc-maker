package com.kuronami.musicdiscmaker.event;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.LongSupplier;

import org.jetbrains.annotations.Nullable;

import com.kuronami.musicdiscmaker.block.BoomboxBlockEntity;
import com.kuronami.musicdiscmaker.component.BoomboxContents;
import com.kuronami.musicdiscmaker.component.BoomboxPlaybackState;
import com.kuronami.musicdiscmaker.component.CustomTrackData;
import com.kuronami.musicdiscmaker.component.MediaSequence;
import com.kuronami.musicdiscmaker.component.MediaSequenceResolver;
import com.kuronami.musicdiscmaker.component.PlaybackCursor;
import com.kuronami.musicdiscmaker.component.PlaybackClockAccess;
import com.kuronami.musicdiscmaker.component.PauseAwarePlaybackClock;
import com.kuronami.musicdiscmaker.component.PlayableDiscs;
import com.kuronami.musicdiscmaker.component.VanillaTrackData;
//? if >=1.21 {
//?} else {
/*import com.kuronami.musicdiscmaker.item.CustomMusicDiscItem;
*///?}
import com.kuronami.musicdiscmaker.network.BoomboxPlayPayload;
import com.kuronami.musicdiscmaker.network.BoomboxStopPayload;
import com.kuronami.musicdiscmaker.network.BoomboxTrace;
import com.kuronami.musicdiscmaker.network.ModPayload;
import com.kuronami.musicdiscmaker.platform.Services;
//? if >=1.21 {
import com.kuronami.musicdiscmaker.register.ModDataComponents;
//?}

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;

/**
 * ブームボックスの再生を統括する server 側の揮発 state。
 *
 * <h2>鍵は機体そのもの</h2>
 * セッションは {@code BoomboxContents#id} で引く。持ち主でも座標でもスロットでもない。これにより
 * 「持ち替えても鳴り続ける」「同じ曲を積んだ 2 台が独立に鳴り独立に止まる」が両立する
 * (設計上の決定 2026-09-07「複数台は、同時に鳴らすかな　金のジュークボックスと同じ仕様」)。
 *
 * <h2>tick 源は 2 つあり、どちらも「生きている」を打刻するだけ</h2>
 * <ul>
 *   <li><b>持ち歩き</b>: {@link #tick(MinecraftServer)} が {@link #SCAN_INTERVAL_TICKS} ごとに
 *       オンラインの player を走査する。バニラの {@code inventoryTick} には乗せない — あれは
 *       「バニラがそのスロットを tick するか」に継続条件を委ねることになり、カーソルに掴んだ
 *       スタックのような境界例を原理的に扱えない ({@link BoomboxCarry})</li>
 *   <li><b>設置</b>: BlockEntity の server ticker が {@link #servePlaced} を毎 tick 呼ぶ</li>
 * </ul>
 *
 * <p>どちらの経路も {@code lastSeenMillis} を打つだけで、<b>停止は「打刻が途絶えたこと」で決まる</b>
 * ({@link #STALE_MS})。持ち歩きは失効前に再走査し、遅い server tick と実際の不在を区別する。
 * 2 つの tick 源の順序に依存しないので、落とした / チェストへ入れた /
 * 死亡ドロップ / ログアウト / ブロック破壊がどれも同じ 1 本の経路で止まる。
 *
 * <h2>GUI の媒体投入</h2>
 * GUI の slot 0 に媒体を入れると、その機体は直ちに再生を始める。停止・一時停止・音量・曲送りは
 * 引き続き GUI の操作で行う。差し替え前の session は先に止め、取り出しだけでは開始しない。
 */
public final class BoomboxPlayback {

    /** keep-alive を撃つ間隔 (ms)。client 側のタイムアウトはこれより十分長い。 */
    public static final long HEARTBEAT_MS = 1_000L;

    /**
     * client の「鳴り始めの遅れ」の上限 (ms)。金のジュークボックスと同じ値。
     *
     * <p>server が持つ経過は<b>payload を撃った時刻</b>基準だが、client の音は「S2C レイテンシ +
     * URL 解決 + プリバッファ」ぶん遅れて立つ。待たないと次の曲・停止が可聴位置 {@code 尺 - 遅れ} で
     * 走り、<b>毎曲の末尾が切れる</b>。そこで各 client が実音の開始時に遅れを報告し
     * ({@code BoomboxAudioLagPayload})、server はいちばん遅い人が鳴り終わるまで待つ。
     * 3.1.1 までは報告経路が無く、固定の 8 秒を待っていた (曲と曲の間に約 8 秒の無音ができた)。
     *
     * <p>報告は最初の実音の時の 1 回だけなので、曲の途中で読み込みが詰まって後ろへずれた分は入らない。
     * その分は、曲の終わりの停止 ({@link BoomboxStopPayload#naturalEnd()}) を受けた client が前の曲を
     * 自分の再生位置で鳴らし切ってから次の曲を始めて吸収する ({@code NaturalEndHandoff})。server は待たない。
     */
    public static final long MAX_LISTENER_LAG_MS = com.kuronami.musicdiscmaker.block.GoldenJukeboxBlockEntity.MAX_LISTENER_LAG_MS;

    /**
     * 報告された遅れに足す余白 (ms)。報告は「再生要求が client に届いた時刻」から数えるので、server から
     * client への片道と、最初の PCM が耳に届くまでの出力の遅れは入っていない。バニラの盤の猶予
     * ({@link #VANILLA_TAIL_GRACE_MS}) と同じ 1 秒にした。
     */
    public static final long TAIL_MARGIN_MS = 1_000L;

    /** 曲の終わりで server が黙って待つ最長 (ms)。client はこの間 server が黙っても止めない。 */
    public static final long TAIL_GRACE_MS = MAX_LISTENER_LAG_MS + TAIL_MARGIN_MS;

    /**
     * 持ち歩きの走査間隔 (tick)。keep-alive 間隔より短くしておかないと、送信判定の粒度が走査に
     * 律速されて実効間隔が倍近くまで伸びる。
     */
    public static final int SCAN_INTERVAL_TICKS = 10;

    /**
     * 打刻が途絶えてから停止するまでの猶予 (ms)。持ち歩きの走査間隔 (0.5 秒) より十分長く、
     * client 側の keep-alive タイムアウトより十分短く取る。
     */
    public static final long STALE_MS = 1_500L;

    /** 設置セッションの所有元。dimension と座標の両方が一致した BE だけが同じ機体を名乗れる。 */
    private record PlacedOwner(ResourceKey<Level> dimension, BlockPos pos) {
        private boolean matches(ServerLevel level, BlockPos candidate) {
            return dimension.equals(level.dimension()) && pos.equals(candidate);
        }
    }

    /** 再生中だけ持つ解決済み媒体と時計。component は永続状態、ここは tick 用 cache。 */
    private static final class Session {
        private final ItemStack medium;
        private final MediaSequenceResolver.ResolvedSequence resolved;
        private final MediaSequence playbackSequence;
        private final long startMillis;
        private final long audioGeneration;
        private long lastSentMillis;
        private long lastSeenMillis;
        /** 聞いている client の中でいちばん大きい鳴り始めの遅れ (ms)。この再生 ({@link #audioGeneration}) の分だけ。 */
        private long listenerLagMs;
        private final LongSupplier clock;
        private ResourceKey<Level> levelKey;
        private ChunkPos chunk;
        @Nullable private PlacedOwner placedOwner;

        Session(ItemStack medium, MediaSequenceResolver.ResolvedSequence resolved,
                MediaSequence playbackSequence, long startMillis, long audioGeneration,
                ResourceKey<Level> levelKey, ChunkPos chunk, long clockNow, LongSupplier clock,
                @Nullable PlacedOwner placedOwner) {
            this.medium = medium.copy();
            this.resolved = resolved;
            this.playbackSequence = playbackSequence;
            this.startMillis = startMillis;
            this.audioGeneration = audioGeneration;
            this.lastSentMillis = clockNow;
            this.lastSeenMillis = clockNow;
            this.clock = clock;
            this.levelKey = levelKey;
            this.chunk = chunk;
            this.placedOwner = placedOwner;
        }
    }

    /** 機体の識別子 → セッション。 */
    private static final Map<Long, Session> SESSIONS = new HashMap<>();

    private static long playbackTimeMs(ServerLevel level) {
        return level.getServer() instanceof PlaybackClockAccess clock
                ? clock.mdm$playbackTimeMs() : PauseAwarePlaybackClock.realTimeMs();
    }

    /** 同じ機体を stop→start しても前の heartbeat と衝突させない server 内の音声 epoch。 */
    private static long nextAudioGeneration = 1L;

    private static int tickCounter;

    @FunctionalInterface
    private interface PayloadFactory {
        ModPayload create(Sound sound, long offset, long audioGeneration, int volumePercent);
    }

    /**
     * バニラ・他 MOD の盤の曲の終わりを待つ猶予 (ms)。読み込みの遅れが無いので、MDM の曲の
     * {@link #TAIL_GRACE_MS} ではなくジュークボックスと同じ 20 tick にする (曲の間が 8 秒空かない)。
     */
    public static final long VANILLA_TAIL_GRACE_MS = 1_000L;

    /** 鳴らす 1 曲。MDM の盤の曲 ({@code track}) かバニラ・他 MOD の盤の曲 ({@code vanilla}) のどちらか。 */
    private record Sound(@Nullable CustomTrackData track, @Nullable VanillaTrackData vanilla) {
        boolean live() {
            return track != null && (track.radio() || track.durationMs() <= 0L);
        }

        long automaticDurationMs() {
            if (track != null) {
                return track.radio() ? 0L : track.durationMs();
            }
            return vanilla.durationMs();
        }

        /** @param listenerLagMs この再生で報告された、いちばん大きい遅れ */
        long tailGraceMs(long listenerLagMs) {
            return track != null ? Math.min(listenerLagMs, MAX_LISTENER_LAG_MS) + TAIL_MARGIN_MS
                    : VANILLA_TAIL_GRACE_MS;
        }
    }

    /** 曲の並びの 1 曲を、鳴らせる形にする。バニラの盤の音と尺は世界の registry から引く。 */
    @Nullable
    private static Sound soundOf(MediaSequenceResolver.ResolvedTrack resolved, ServerLevel level) {
        if (resolved.track() != null) {
            return new Sound(resolved.track(), null);
        }
        final VanillaTrackData vanilla = PlayableDiscs.vanillaTrackOf(resolved.disc(), level);
        return vanilla == null ? null : new Sound(null, vanilla);
    }

    private BoomboxPlayback() {
    }

    // ── 問い合わせ ──────────────────────────────────────────────────────

    /** component の読み書きは帯差をここだけに閉じる。 */
    private static BoomboxContents contentsOf(ItemStack stack) {
        //? if >=1.21 {
        return stack.getOrDefault(ModDataComponents.BOOMBOX_CONTENTS.get(), BoomboxContents.EMPTY);
        //?} else {
        /*return BoomboxContents.of(stack);
        *///?}
    }

    /**
     * 機体の中身が実際に鳴っているか (置いたブームボックスの blockstate {@code playing} に使う)。
     * 画面の表示と同じく、保存された cursor が再生中でもセッションが無ければ鳴っていない扱い
     * (ワールドの読み直し・chunk の読み直し・曲が引けない時)。
     */
    public static boolean isPlaying(ItemStack stack) {
        final BoomboxContents contents = contentsOf(stack);
        return contents.cursor().state() == PlaybackCursor.State.PLAYING && isPlaying(contents.id());
    }

    private static void storeContents(ItemStack stack, BoomboxContents contents) {
        //? if >=1.21 {
        stack.set(ModDataComponents.BOOMBOX_CONTENTS.get(), contents);
        //?} else {
        /*BoomboxContents.store(stack, contents);
        *///?}
    }

    /** Menu/S2C 用の永続状態。Session が無い PLAYING は勝手に復帰させず表示だけ停止へ正規化する。 */
    public static BoomboxPlaybackState stateOf(ItemStack stack) {
        final BoomboxContents contents = contentsOf(stack);
        PlaybackCursor cursor = contents.cursor();
        final Session session = SESSIONS.get(contents.id());
        long elapsed = 0L;
        if (cursor.state() == PlaybackCursor.State.PAUSED) {
            elapsed = contents.pausedOffsetMs();
        } else if (cursor.state() == PlaybackCursor.State.PLAYING && session != null) {
            elapsed = Math.max(0L, session.clock.getAsLong() - session.startMillis);
        } else if (cursor.state() == PlaybackCursor.State.PLAYING) {
            cursor = new PlaybackCursor(cursor.discIndex(), cursor.trackIndex(), PlaybackCursor.State.STOPPED,
                    cursor.generation());
        }
        return new BoomboxPlaybackState(cursor, elapsed, contents.repeat(), contents.shuffle(),
                contents.volumePercent());
    }

    private static MediaSequence playbackSequence(BoomboxContents contents,
            MediaSequenceResolver.ResolvedSequence resolved) {
        final MediaSequence physical = resolved.positions();
        if (!contents.shuffle() || physical.isEmpty()) {
            return physical;
        }
        final MediaSequence.Position anchor = contents.shuffleAnchorDisc() >= 0
                ? new MediaSequence.Position(contents.shuffleAnchorDisc(), contents.shuffleAnchorTrack())
                : contents.cursor().hasPosition()
                        ? new MediaSequence.Position(contents.cursor().discIndex(), contents.cursor().trackIndex())
                        : null;
        return physical.shuffled(anchor, contents.shuffleSeed());
    }

    private static long mintAudioGeneration() {
        final long current = nextAudioGeneration;
        nextAudioGeneration = current == Long.MAX_VALUE ? 1L : current + 1L;
        return current;
    }

    /**
     * その機体が実際に鳴っているか。<b>判定の正本はセッションであって component ではない。</b>
     *
     * @param boomboxId 機体の識別子
     * @return 鳴っていれば {@code true}
     */
    public static boolean isPlaying(long boomboxId) {
        return boomboxId != BoomboxContents.UNASSIGNED && SESSIONS.containsKey(boomboxId);
    }

    /**
     * client からの遅れの報告。今鳴っている音と違う (曲が変わった後の) 報告と、別の次元の player からの
     * 報告は捨てる。誰かが大きな値を送っても、上限で丸めるので次の曲が少し遅れるだけ (金のジュークボックスと同じ)。
     *
     * @param player          報告した player
     * @param boomboxId       機体の識別子
     * @param audioGeneration 報告した client が鳴らしている再生の印
     * @param lagMs           遅れ (ms)
     */
    public static void noteListenerLag(ServerPlayer player, long boomboxId, long audioGeneration, long lagMs) {
        final Session session = SESSIONS.get(boomboxId);
        if (session == null || session.audioGeneration != audioGeneration
                || !player.level().dimension().equals(session.levelKey)) {
            return;
        }
        session.listenerLagMs = Math.max(session.listenerLagMs, Math.max(0L, Math.min(lagMs, MAX_LISTENER_LAG_MS)));
    }

    /** テスト用: その機体で今待っている曲の終わりの遅れ (ms)。鳴っていなければ -1。 */
    public static long listenerLagMs(long boomboxId) {
        final Session session = SESSIONS.get(boomboxId);
        return session == null ? -1L : session.listenerLagMs;
    }

    /** テスト用: その機体の今の再生の印。鳴っていなければ -1。 */
    public static long audioGeneration(long boomboxId) {
        final Session session = SESSIONS.get(boomboxId);
        return session == null ? -1L : session.audioGeneration;
    }

    /** テスト用: 生きているセッション数。 */
    public static int activeSessionCount() {
        return SESSIONS.size();
    }

    /**
     * そのスタックの機体識別子を返す (未採番なら採番する)。
     *
     * <p>クラフト直後のスタックに採番する口がバニラに無いので、<b>鳴らそうとした時に無ければ振る</b>。
     * 同一インベントリ内の重複 (クリエイティブの複製・{@code /give}・NBT 直書き) は
     * {@link #scan} が見つけて振り直す。
     *
     * @param stack ブームボックスのスタック
     * @return 識別子
     */
    public static long identify(ItemStack stack) {
        final BoomboxContents contents = contentsOf(stack);
        if (contents.hasId()) {
            return contents.id();
        }
        final long minted = BoomboxContents.mintId();
        storeContents(stack, contents.withId(minted));
        return minted;
    }

    /**
     * コピーされた機体を、鳴っている元機体と別の個体へ分離する。
     * 現在位置は一時停止状態として保存し、コピーしただけで二重再生は始めない。
     */
    public static void separateDuplicate(ItemStack stack) {
        final BoomboxContents contents = contentsOf(stack);
        final BoomboxPlaybackState state = stateOf(stack);
        PlaybackCursor cursor = state.cursor();
        if (cursor.hasPosition()) {
            cursor = cursor.state() == PlaybackCursor.State.PLAYING ? cursor.pause() : cursor.invalidate();
        } else {
            cursor = cursor.stop();
        }
        storeContents(stack, contents.withId(BoomboxContents.mintId()).withPlayback(cursor, state.elapsedMs()));
    }

    /** 設置機が別座標の active session を名乗っていたら、操作前に別個体へ分離する。 */
    private static void preparePlacedSource(ServerLevel level, BlockPos pos, BoomboxBlockEntity be) {
        final ItemStack stack = be.getStored();
        final BoomboxContents contents = contentsOf(stack);
        final Session session = SESSIONS.get(contents.id());
        if (session == null || session.placedOwner != null && session.placedOwner.matches(level, pos)) {
            return;
        }
        if (session.placedOwner == null
                && contents.cursor().state() == PlaybackCursor.State.PLAYING
                && ItemStack.matches(session.medium, contents.disc())) {
            // survival/creative の通常設置は、持ち歩き中の同じ機体と再生をそのまま移す。
            session.placedOwner = new PlacedOwner(level.dimension(), pos.immutable());
            return;
        }
        separateDuplicate(stack);
        be.setChanged();
    }

    /** 手元の旧コピーが設置機の active session を名乗っていたら、操作前に別個体へ分離する。 */
    private static void prepareCarriedSource(ItemStack stack) {
        final Session session = SESSIONS.get(contentsOf(stack).id());
        if (session != null && session.placedOwner != null) {
            separateDuplicate(stack);
        }
    }

    @Nullable
    private static CustomTrackData trackOf(ItemStack stack) {
        //? if >=1.21 {
        final BoomboxContents contents = contentsOf(stack);
        if (contents == null || !contents.hasDisc()) {
            return null;
        }
        final CustomTrackData track = contents.disc().get(ModDataComponents.CUSTOM_TRACK.get());
        //?} else {
        /*// 1.20.1 は曲メタも NBT。読み出しの糊は CustomMusicDiscItem が持つ (版側の override)。
        final BoomboxContents contents = BoomboxContents.of(stack);
        if (!contents.hasDisc()) {
            return null;
        }
        final CustomTrackData track = CustomMusicDiscItem.getTrack(contents.disc());
        *///?}
        return track != null && !track.isEmpty() ? track : null;
    }

    private record Started(long id, BoomboxContents contents, Session session, Sound sound, long offset) {
    }

    @Nullable
    private static Started begin(ItemStack stack, ServerLevel level, ChunkPos chunk,
            @Nullable BlockPos placedPos) {
        BoomboxContents contents = contentsOf(stack);
        if (!contents.hasDisc()) {
            BoomboxTrace.beginNull("no-disc");
            return null;
        }
        final MediaSequenceResolver.ResolvedSequence resolved = MediaSequenceResolver.resolve(contents.disc());
        final MediaSequence sequence = playbackSequence(contents, resolved);
        final MediaSequence.Position current = new MediaSequence.Position(
                Math.max(0, contents.cursor().discIndex()), Math.max(0, contents.cursor().trackIndex()));
        final MediaSequence.Position selected = sequence.positions().contains(current)
                ? current : sequence.first().orElse(null);
        if (selected == null) {
            BoomboxTrace.beginNull("no-position");
            return null;
        }
        final Sound sound = resolved.at(selected).map(track -> soundOf(track, level)).orElse(null);
        if (sound == null) {
            BoomboxTrace.beginNull("no-sound");
            return null;
        }
        final long id = identify(stack);
        contents = contentsOf(stack);
        final long offset = contents.cursor().state() == PlaybackCursor.State.PAUSED
                ? contents.pausedOffsetMs() : 0L;
        final PlaybackCursor cursor = contents.cursor().startAt(selected.discIndex(), selected.trackIndex());
        contents = contents.withPlayback(cursor, 0L);
        storeContents(stack, contents);
        final long now = playbackTimeMs(level);
        final Session session = new Session(contents.disc(), resolved, sequence, now - offset, mintAudioGeneration(),
                level.dimension(), chunk, now, () -> playbackTimeMs(level),
                placedPos == null ? null : new PlacedOwner(level.dimension(), placedPos.immutable()));
        SESSIONS.put(id, session);
        return new Started(id, contents, session, sound, offset);
    }

    // ── GUI のための口 ──────────────────────────────────────────────────

    /**
     * 持ち歩いている機体の再生を起こす。
     *
     * @param player 持ち主
     * @param stack  ブームボックスのスタック
     * @return 鳴らせたか ({@code false} = ディスクが無い / custom disc でない)
     */
    public static boolean startCarried(ServerPlayer player, ItemStack stack) {
        // 新しい帯 (1.21.11 / 26.x で実測) では ServerPlayer#serverLevel() が無く、level() が
        // ServerLevel を返す共変オーバーライドになっている。キャストなら 4 帯とも同じ 1 行で書ける。
        final ServerLevel level = (ServerLevel) player.level();
        prepareCarriedSource(stack);
        final Started started = begin(stack, level, player.chunkPosition(), null);
        if (started == null) {
            return false;
        }
        send(level, player.chunkPosition(),
                BoomboxPlayPayload.carried(started.id(), player.getId(), started.sound().track(),
                        started.sound().vanilla(), started.offset(),
                        started.session().audioGeneration, started.contents().volumePercent()));
        return true;
    }

    /**
     * 設置してある機体の再生を起こす。
     *
     * @param level 世界
     * @param pos   設置位置
     * @param be    その BlockEntity
     * @return 鳴らせたか
     */
    public static boolean startPlaced(ServerLevel level, BlockPos pos, BoomboxBlockEntity be) {
        final ChunkPos chunk = chunkOf(pos);
        preparePlacedSource(level, pos, be);
        final Started started = begin(be.getStored(), level, chunk, pos);
        if (started == null) {
            return false;
        }
        be.setChanged();
        send(level, chunk, BoomboxPlayPayload.placed(started.id(), pos, started.sound().track(),
                started.sound().vanilla(), started.offset(),
                started.session().audioGeneration, started.contents().volumePercent()));
        return true;
    }

    private record ControlContext(ServerLevel level, ChunkPos chunk, ItemStack stack, PayloadFactory payload,
            Runnable changed, @Nullable BlockPos placedPos) {
    }

    private static ControlContext carriedContext(ServerPlayer player, ItemStack stack) {
        final ServerLevel level = (ServerLevel) player.level();
        prepareCarriedSource(stack);
        final long id = contentsOf(stack).id();
        return new ControlContext(level, player.chunkPosition(), stack,
                (sound, offset, epoch, volume) -> BoomboxPlayPayload.carried(id, player.getId(), sound.track(),
                        sound.vanilla(), offset, epoch, volume), () -> { }, null);
    }

    private static ControlContext placedContext(ServerLevel level, BlockPos pos, BoomboxBlockEntity be) {
        preparePlacedSource(level, pos, be);
        final long id = contentsOf(be.getStored()).id();
        return new ControlContext(level, chunkOf(pos), be.getStored(),
                (sound, offset, epoch, volume) -> BoomboxPlayPayload.placed(id, pos, sound.track(), sound.vanilla(),
                        offset, epoch, volume),
                be::setChanged, pos);
    }

    public static boolean pauseCarried(ServerPlayer player, ItemStack stack, long expectedGeneration) {
        return pause(carriedContext(player, stack), expectedGeneration);
    }

    public static boolean pausePlaced(ServerLevel level, BlockPos pos, BoomboxBlockEntity be,
            long expectedGeneration) {
        return pause(placedContext(level, pos, be), expectedGeneration);
    }

    public static boolean nextCarried(ServerPlayer player, ItemStack stack, long expectedGeneration) {
        return move(carriedContext(player, stack), expectedGeneration, true);
    }

    public static boolean nextPlaced(ServerLevel level, BlockPos pos, BoomboxBlockEntity be,
            long expectedGeneration) {
        return move(placedContext(level, pos, be), expectedGeneration, true);
    }

    public static boolean previousCarried(ServerPlayer player, ItemStack stack, long expectedGeneration) {
        return move(carriedContext(player, stack), expectedGeneration, false);
    }

    public static boolean previousPlaced(ServerLevel level, BlockPos pos, BoomboxBlockEntity be,
            long expectedGeneration) {
        return move(placedContext(level, pos, be), expectedGeneration, false);
    }

    public static boolean seekCarried(ServerPlayer player, ItemStack stack, long offsetMs,
            long expectedGeneration) {
        return seek(carriedContext(player, stack), offsetMs, expectedGeneration);
    }

    public static boolean seekPlaced(ServerLevel level, BlockPos pos, BoomboxBlockEntity be, long offsetMs,
            long expectedGeneration) {
        return seek(placedContext(level, pos, be), offsetMs, expectedGeneration);
    }

    public static boolean setRepeatCarried(ServerPlayer player, ItemStack stack, boolean enabled,
            long expectedGeneration) {
        return setRepeat(carriedContext(player, stack), enabled, expectedGeneration);
    }

    public static boolean setRepeatPlaced(ServerLevel level, BlockPos pos, BoomboxBlockEntity be,
            boolean enabled, long expectedGeneration) {
        return setRepeat(placedContext(level, pos, be), enabled, expectedGeneration);
    }

    public static boolean setShuffleCarried(ServerPlayer player, ItemStack stack, boolean enabled,
            long expectedGeneration) {
        return setShuffle(carriedContext(player, stack), enabled, expectedGeneration);
    }

    public static boolean setShufflePlaced(ServerLevel level, BlockPos pos, BoomboxBlockEntity be,
            boolean enabled, long expectedGeneration) {
        return setShuffle(placedContext(level, pos, be), enabled, expectedGeneration);
    }

    public static boolean setVolumeCarried(ServerPlayer player, ItemStack stack, int volumePercent,
            long expectedGeneration) {
        return setVolume(carriedContext(player, stack), volumePercent, expectedGeneration);
    }

    public static boolean setVolumePlaced(ServerLevel level, BlockPos pos, BoomboxBlockEntity be,
            int volumePercent, long expectedGeneration) {
        return setVolume(placedContext(level, pos, be), volumePercent, expectedGeneration);
    }

    /** GUI の slot 0 差し替え。鳴っていれば先に止め、旧媒体を指す操作 generation を失効させる。 */
    public static boolean replaceMediaCarried(ServerPlayer player, ItemStack stack, ItemStack disc,
            long expectedGeneration) {
        final boolean replaced = replaceMedia(carriedContext(player, stack), disc, expectedGeneration);
        if (replaced && !disc.isEmpty()) {
            startCarried(player, stack);
        }
        return replaced;
    }

    /** 設置機体の GUI からの媒体差し替え。 */
    public static boolean replaceMediaPlaced(ServerLevel level, BlockPos pos, BoomboxBlockEntity be, ItemStack disc,
            long expectedGeneration) {
        final boolean replaced = replaceMedia(placedContext(level, pos, be), disc, expectedGeneration);
        if (replaced && !disc.isEmpty()) {
            startPlaced(level, pos, be);
        }
        return replaced;
    }

    /**
     * 保存値を縮めた時の媒体差し替え (持ち歩き)。<b>開いただけで再生状態を変えない</b>:
     * 残った盤を指していた位置・一時停止位置・順序設定はそのまま保ち、鳴っていれば同じ曲の同じ
     * 位置から鳴らし直す。鳴っていた曲が外へ出た時だけ、残った先頭から鳴らす。
     *
     * @param removedLeading 保存順の先頭から外した盤の枚数
     */
    public static boolean replaceMediaCarriedKeepingPlayback(ServerPlayer player, ItemStack stack, ItemStack disc,
            int removedLeading, long expectedGeneration) {
        return replaceMediaKeepingPlayback(carriedContext(player, stack), disc, removedLeading, expectedGeneration);
    }

    /** 設置機体の同じ口。 */
    public static boolean replaceMediaPlacedKeepingPlayback(ServerLevel level, BlockPos pos, BoomboxBlockEntity be,
            ItemStack disc, int removedLeading, long expectedGeneration) {
        return replaceMediaKeepingPlayback(placedContext(level, pos, be), disc, removedLeading, expectedGeneration);
    }

    private static boolean replaceMediaKeepingPlayback(ControlContext context, ItemStack disc, int removedLeading,
            long expectedGeneration) {
        // context を作った後 (重複の分離が済んだ後) の識別子で鳴っていたかを見る。
        final BoomboxContents contents = contentsOf(context.stack());
        if (!matchesGeneration(contents, expectedGeneration)) {
            return false;
        }
        final long id = contents.id();
        final Session session = isPlaying(id) ? SESSIONS.get(id) : null;
        final long offset = session == null ? 0L
                : Math.max(0L, playbackTimeMs(context.level()) - session.startMillis);
        stop(context.level(), context.chunk(), id);
        final BoomboxContents shrunk = contents.withLeadingDiscsRemoved(disc, removedLeading);
        // session の無い PLAYING (再読込後の古い保存値) は、実態に合わせて止めた状態で保存する。
        final BoomboxContents reduced = session == null && shrunk.cursor().state() == PlaybackCursor.State.PLAYING
                ? shrunk.withPlayback(shrunk.cursor().stop(), 0L) : shrunk;
        storeContents(context.stack(), reduced);
        context.changed().run();
        if (session == null || !reduced.hasDisc()) {
            return true;
        }
        try {
            final PlaybackCursor cursor = reduced.cursor();
            final boolean resumed = cursor.hasPosition() && startAt(context, reduced,
                    new MediaSequence.Position(cursor.discIndex(), cursor.trackIndex()), offset);
            if (!resumed && !startFromBeginning(context)) {
                storeContents(context.stack(), contentsOf(context.stack()).withPlayback(cursor.stop(), 0L));
                context.changed().run();
            }
        } catch (RuntimeException failure) {
            // 呼び出し側は保存値を元へ戻す。鳴らし直しかけた session を残さない。
            stop(context.level(), context.chunk(), contentsOf(context.stack()).id());
            throw failure;
        }
        return true;
    }

    /** 位置を持たない機体を、並びの先頭から鳴らす。 */
    private static boolean startFromBeginning(ControlContext context) {
        final Started started = begin(context.stack(), context.level(), context.chunk(), context.placedPos());
        if (started == null) {
            return false;
        }
        context.changed().run();
        send(context.level(), context.chunk(), context.payload().create(started.sound(), started.offset(),
                started.session().audioGeneration, started.contents().volumePercent()));
        return true;
    }

    private static boolean matchesGeneration(BoomboxContents contents, long expectedGeneration) {
        return contents.cursor().generation() == expectedGeneration;
    }

    private static boolean replaceMedia(ControlContext context, ItemStack disc, long expectedGeneration) {
        final BoomboxContents contents = contentsOf(context.stack());
        if (!matchesGeneration(contents, expectedGeneration)) {
            return false;
        }
        stop(context.level(), context.chunk(), contents.id());
        storeContents(context.stack(), contents.withDisc(disc));
        context.changed().run();
        return true;
    }

    /** pause と resume を交互に行う。resume は保存 offset から別 audio epoch で開始する。 */
    private static boolean pause(ControlContext context, long expectedGeneration) {
        final BoomboxContents contents = contentsOf(context.stack());
        if (!matchesGeneration(contents, expectedGeneration) || !contents.cursor().hasPosition()) {
            return false;
        }
        final long id = contents.id();
        if (contents.cursor().state() == PlaybackCursor.State.PLAYING) {
            final Session session = SESSIONS.remove(id);
            final long offset = session == null ? 0L : Math.max(0L, playbackTimeMs(context.level()) - session.startMillis);
            storeContents(context.stack(), contents.withPlayback(contents.cursor().pause(), offset));
            context.changed().run();
            send(context.level(), context.chunk(), new BoomboxStopPayload(id));
            return true;
        }
        if (contents.cursor().state() == PlaybackCursor.State.PAUSED) {
            return startAt(context, contents, new MediaSequence.Position(contents.cursor().discIndex(),
                    contents.cursor().trackIndex()), contents.pausedOffsetMs());
        }
        return false;
    }

    private static boolean move(ControlContext context, long expectedGeneration, boolean forward) {
        final BoomboxContents contents = contentsOf(context.stack());
        if (!matchesGeneration(contents, expectedGeneration) || !contents.hasDisc()) {
            return false;
        }
        final PlaybackCursor effectiveCursor = stateOf(context.stack()).cursor();
        final MediaSequenceResolver.ResolvedSequence resolved = MediaSequenceResolver.resolve(contents.disc());
        final MediaSequence sequence = playbackSequence(contents, resolved);
        if (sequence.isEmpty()) {
            return false;
        }
        final MediaSequence.Position current = effectiveCursor.hasPosition()
                ? new MediaSequence.Position(effectiveCursor.discIndex(), effectiveCursor.trackIndex())
                : sequence.first().orElseThrow();
        final MediaSequence.Position target = (forward ? sequence.next(current, true)
                : sequence.previous(current, true)).orElseThrow();
        if (effectiveCursor.state() == PlaybackCursor.State.PLAYING) {
            return startAt(context, contents.withPlayback(effectiveCursor, contents.pausedOffsetMs()), target, 0L);
        }
        storeContents(context.stack(), contents.withPlayback(effectiveCursor.moveTo(target.discIndex(),
                target.trackIndex()), 0L));
        context.changed().run();
        return true;
    }

    private static boolean seek(ControlContext context, long requestedOffset, long expectedGeneration) {
        final BoomboxContents contents = contentsOf(context.stack());
        if (!matchesGeneration(contents, expectedGeneration) || !contents.cursor().hasPosition()) {
            return false;
        }
        final MediaSequenceResolver.ResolvedSequence resolved = MediaSequenceResolver.resolve(contents.disc());
        final MediaSequence.Position position = new MediaSequence.Position(contents.cursor().discIndex(),
                contents.cursor().trackIndex());
        // バニラ・他 MOD の盤も MDM の音として鳴らしているので、カスタム盤と同じく頭出しできる。
        final Sound sound = resolved.at(position).map(found -> soundOf(found, context.level())).orElse(null);
        if (sound == null || sound.live() || sound.automaticDurationMs() <= 0L) {
            return false;
        }
        final long offset = Math.min(Math.max(0L, requestedOffset), sound.automaticDurationMs());
        if (contents.cursor().state() == PlaybackCursor.State.PLAYING) {
            return startAt(context, contents, position, offset);
        }
        storeContents(context.stack(), contents.withPlayback(contents.cursor().invalidate(), offset));
        context.changed().run();
        return true;
    }

    private static boolean setRepeat(ControlContext context, boolean enabled, long expectedGeneration) {
        final BoomboxContents contents = contentsOf(context.stack());
        if (!matchesGeneration(contents, expectedGeneration)) {
            return false;
        }
        storeContents(context.stack(), contents.withRepeat(enabled).withPlayback(contents.cursor().invalidate(),
                contents.pausedOffsetMs()));
        context.changed().run();
        return true;
    }

    private static boolean setShuffle(ControlContext context, boolean enabled, long expectedGeneration) {
        final BoomboxContents contents = contentsOf(context.stack());
        if (!matchesGeneration(contents, expectedGeneration)) {
            return false;
        }
        final MediaSequenceResolver.ResolvedSequence resolved = MediaSequenceResolver.resolve(contents.disc());
        final MediaSequence.Position anchor = contents.cursor().hasPosition()
                ? new MediaSequence.Position(contents.cursor().discIndex(), contents.cursor().trackIndex())
                : resolved.first().map(MediaSequenceResolver.ResolvedTrack::position).orElse(null);
        final long seed = enabled ? ThreadLocalRandom.current().nextLong() : 0L;
        final int anchorDisc = enabled && anchor != null ? anchor.discIndex() : PlaybackCursor.NO_INDEX;
        final int anchorTrack = enabled && anchor != null ? anchor.trackIndex() : PlaybackCursor.NO_INDEX;
        final BoomboxContents updated = contents.withShuffle(enabled, seed, anchorDisc, anchorTrack)
                .withPlayback(contents.cursor().invalidate(), contents.pausedOffsetMs());
        storeContents(context.stack(), updated);
        context.changed().run();
        final Session session = SESSIONS.get(updated.id());
        if (session != null) {
            final Session reordered = new Session(updated.disc(), resolved, playbackSequence(updated, resolved),
                    session.startMillis, session.audioGeneration, session.levelKey, session.chunk,
                    session.clock.getAsLong(), session.clock, session.placedOwner);
            // 鳴っている音はそのまま (同じ印) なので、その曲の終わりの待ちも引き継ぐ。
            reordered.listenerLagMs = session.listenerLagMs;
            SESSIONS.put(updated.id(), reordered);
        }
        return true;
    }

    private static boolean setVolume(ControlContext context, int volumePercent, long expectedGeneration) {
        final BoomboxContents contents = contentsOf(context.stack());
        if (!matchesGeneration(contents, expectedGeneration)) {
            return false;
        }
        final BoomboxContents updated = contents.withVolumePercent(volumePercent)
                .withPlayback(contents.cursor().invalidate(), contents.pausedOffsetMs());
        storeContents(context.stack(), updated);
        context.changed().run();
        final Session session = SESSIONS.get(updated.id());
        if (session != null && updated.cursor().state() == PlaybackCursor.State.PLAYING) {
            final MediaSequence.Position position = new MediaSequence.Position(updated.cursor().discIndex(),
                    updated.cursor().trackIndex());
            session.resolved.at(position).map(track -> soundOf(track, context.level())).ifPresent(sound ->
                    send(context.level(), context.chunk(), context.payload().create(sound,
                            offsetFor(sound, session, playbackTimeMs(context.level())),
                            session.audioGeneration, updated.volumePercent())));
        }
        return true;
    }

    private static boolean startAt(ControlContext context, BoomboxContents contents, MediaSequence.Position position,
            long offset) {
        final MediaSequenceResolver.ResolvedSequence resolved = MediaSequenceResolver.resolve(contents.disc());
        final MediaSequence sequence = playbackSequence(contents, resolved);
        final Sound sound = resolved.at(position).map(track -> soundOf(track, context.level())).orElse(null);
        if (sound == null) {
            return false;
        }
        final PlaybackCursor cursor = contents.cursor().startAt(position.discIndex(), position.trackIndex());
        final BoomboxContents updated = contents.withPlayback(cursor, 0L);
        storeContents(context.stack(), updated);
        context.changed().run();
        final long now = playbackTimeMs(context.level());
        final Session session = new Session(updated.disc(), resolved, sequence,
                now - Math.max(0L, offset), mintAudioGeneration(), context.level().dimension(),
                context.chunk(), now, () -> playbackTimeMs(context.level()), context.placedPos() == null
                        ? null : new PlacedOwner(context.level().dimension(), context.placedPos().immutable()));
        SESSIONS.put(updated.id(), session);
        send(context.level(), context.chunk(), context.payload().create(sound, offset, session.audioGeneration,
                updated.volumePercent()));
        return true;
    }

    /**
     * 再生を止めて即時停止 packet を撃つ。
     *
     * @param level     世界 (宛先の解決に使う)
     * @param chunk     音が出ていた chunk
     * @param boomboxId 機体の識別子
     */
    public static void stop(ServerLevel level, ChunkPos chunk, long boomboxId) {
        if (SESSIONS.remove(boomboxId) != null) {
            send(level, chunk, new BoomboxStopPayload(boomboxId));
        }
    }

    /**
     * 曲の並びを鳴らし切って止める。client は自分の音が鳴り終わるまで止めるのを待つ
     * ({@link BoomboxStopPayload#naturalEnd()})。
     */
    private static void stopNaturally(ServerLevel level, ChunkPos chunk, long boomboxId) {
        if (SESSIONS.remove(boomboxId) != null) {
            send(level, chunk, new BoomboxStopPayload(boomboxId, true));
        }
    }

    /**
     * 設置機を撤去する直前に、その座標が所有するセッションだけを止める。
     * 旧保存の同一 ID 複製なら先に別機体へ分離し、別座標で鳴る元機体を止めない。
     */
    public static void stopPlaced(ServerLevel level, BlockPos pos, BoomboxBlockEntity be) {
        preparePlacedSource(level, pos, be);
        stop(level, chunkOf(pos), BoomboxCarry.idOf(be.getStored()));
    }

    // ── 定期走査 ────────────────────────────────────────────────────────

    /**
     * server tick から毎 tick 呼ばれる。持ち歩きの走査は {@link #SCAN_INTERVAL_TICKS} tick に 1 回、
     * 打刻切れの掃除は毎回。
     *
     * <p><b>server tick の後半 (post) で呼ぶこと。</b> 設置してある機体の打刻は BlockEntity の
     * ticker が行うので、先に呼ぶとその tick の打刻を見ずに掃除してしまう。
     *
     * @param server 対象サーバー
     */
    public static void tick(MinecraftServer server) {
        com.kuronami.musicdiscmaker.audio.local.LocalAudioServer.tick(server);
        final long now = playbackTimeMs(server.overworld());
        tick(server, server.getPlayerList().getPlayers(), now);
    }

    /** 定期走査と失効処理の本体。GameTest でも実際の処理へ player 集合と時刻を渡す。 */
    public static void tick(MinecraftServer server, Collection<ServerPlayer> players, long now) {
        if (++tickCounter >= SCAN_INTERVAL_TICKS) {
            tickCounter = 0;
            scan(players, now);
        }
        sweep(server, players, now);
    }

    /**
     * 持ち歩きの走査の本体。player 集合を引数に取るのは、テストの mock プレイヤーが
     * {@code PlayerList} に載らないため (載らない集合を走査すると、テストが何も検証しない)。
     *
     * @param players 走査対象
     * @param now     現在時刻 (ms)
     */
    public static void scan(Collection<ServerPlayer> players, long now) {
        final Set<Long> seen = new HashSet<>();
        // 走査中に stop() が SESSIONS を触るので、player ごとに対象を取り切ってから処理する。
        for (final ServerPlayer player : new ArrayList<>(players)) {
            if (player.isRemoved()) {
                continue; // 退出・次元移動で除去された旧 player の所持品を生存打刻に使わない。
            }
            for (final ItemStack stack : BoomboxCarry.carried(player)) {
                serveCarried(player, stack, seen, now);
            }
        }
    }

    /** 走査で見つけた 1 スタックを処理する。 */
    private static void serveCarried(ServerPlayer player, ItemStack stack, Set<Long> seen, long now) {
        final long id = BoomboxCarry.idOf(stack);
        final Session session = SESSIONS.get(id);
        if (id == BoomboxContents.UNASSIGNED || session == null) {
            return; // 鳴っていない機体。採番も再生も GUI 側から起こす
        }
        if (session.placedOwner != null) {
            // 同じ ID の設置機がセッションを所有している。手元側は creative 設置・pick block・
            // 旧保存で残った複製なので、設置側を止めずに別機体へ直す。
            separateDuplicate(stack);
            return;
        }
        if (!seen.add(id)) {
            // 同じ走査で 2 個目が同じ識別子を名乗った = クリエ複製 / /give / NBT 直書き。
            // 放置すると 2 台が 1 セッションの url を交互に書き換えて再起動し続ける。
            // 振り直せば次の走査から別個体として扱われる (鳴っているのは先に見つけた側)。
            storeContents(stack, contentsOf(stack).withId(BoomboxContents.mintId()));
            return;
        }
        // 新しい帯 (1.21.11 / 26.x で実測) では ServerPlayer#serverLevel() が無く、level() が
        // ServerLevel を返す共変オーバーライドになっている。キャストなら 4 帯とも同じ 1 行で書ける。
        final ServerLevel level = (ServerLevel) player.level();
        final ChunkPos chunk = player.chunkPosition();
        if (!contentsOf(stack).hasDisc()) {
            stop(level, chunk, id); // ディスクを抜かれた
            return;
        }
        serve(level, chunk, id, session, stack, now,
                (sound, offset, epoch, volume) -> BoomboxPlayPayload.carried(id, player.getId(), sound.track(),
                        sound.vanilla(), offset, epoch, volume));
    }

    /**
     * 設置してある機体の打刻。BlockEntity の server ticker から毎 tick 呼ぶ。
     *
     * @param level 世界
     * @param pos   設置位置
     * @param be    その BlockEntity
     */
    public static void servePlaced(ServerLevel level, BlockPos pos, BoomboxBlockEntity be) {
        preparePlacedSource(level, pos, be);
        final long id = BoomboxCarry.idOf(be.getStored());
        final Session session = SESSIONS.get(id);
        if (id == BoomboxContents.UNASSIGNED || session == null) {
            return;
        }
        final ChunkPos chunk = chunkOf(pos);
        if (!contentsOf(be.getStored()).hasDisc()) {
            stop(level, chunk, id);
            return;
        }
        final long generation = contentsOf(be.getStored()).cursor().generation();
        serve(level, chunk, id, session, be.getStored(), playbackTimeMs(level),
                (sound, offset, epoch, volume) -> BoomboxPlayPayload.placed(id, pos, sound.track(),
                        sound.vanilla(), offset, epoch, volume));
        if (contentsOf(be.getStored()).cursor().generation() != generation) {
            be.setChanged();
        }
    }

    /** 打刻と、心拍 1 発ぶんの判断。持ち歩き / 設置で共通。 */
    private static void serve(ServerLevel level, ChunkPos chunk, long id, Session session, ItemStack stack,
            long now, PayloadFactory payload) {
        session.lastSeenMillis = now;
        session.levelKey = level.dimension();
        session.chunk = chunk;
        BoomboxContents contents = contentsOf(stack);
        if (!ItemStack.matches(session.medium, contents.disc())) {
            storeContents(stack, contents.withPlayback(contents.cursor().clear(), 0L));
            stop(level, chunk, id);
            return;
        }
        if (contents.cursor().state() != PlaybackCursor.State.PLAYING) {
            stop(level, chunk, id);
            return;
        }
        final MediaSequence.Position position = new MediaSequence.Position(contents.cursor().discIndex(),
                contents.cursor().trackIndex());
        final Sound sound = session.resolved.at(position).map(track -> soundOf(track, level)).orElse(null);
        if (sound == null) {
            stop(level, chunk, id);
            return;
        }
        final long elapsed = Math.max(0L, now - session.startMillis);
        final BoomboxHeartbeat.Action action = BoomboxHeartbeat.decide(true, false, elapsed,
                sound.automaticDurationMs(), now - session.lastSentMillis, HEARTBEAT_MS,
                sound.tailGraceMs(session.listenerLagMs));
        switch (action) {
            case END -> {
                final MediaSequence.Position next = session.playbackSequence.next(position, contents.repeat())
                        .orElse(null);
                if (next == null) {
                    final MediaSequence.Position first = session.playbackSequence.first().orElse(position);
                    storeContents(stack, contents.withPlayback(contents.cursor().moveTo(first.discIndex(),
                            first.trackIndex()).stop(), 0L));
                    stopNaturally(level, chunk, id);
                } else {
                    restartAt(level, chunk, id, stack, contents, session, next, payload);
                }
            }
            case KEEP_ALIVE -> {
                session.lastSentMillis = now;
                send(level, chunk, payload.create(sound, offsetFor(sound, session, now), session.audioGeneration,
                        contents.volumePercent()));
            }
            case IDLE, START -> {
                // IDLE は末尾猶予帯。client を早く切らないため再送しない。
            }
        }
    }

    private static void restartAt(ServerLevel level, ChunkPos chunk, long id, ItemStack stack,
            BoomboxContents contents, Session previous, MediaSequence.Position position, PayloadFactory payload) {
        final Sound sound = previous.resolved.at(position).map(track -> soundOf(track, level)).orElse(null);
        if (sound == null) {
            stop(level, chunk, id);
            return;
        }
        final PlaybackCursor cursor = contents.cursor().startAt(position.discIndex(), position.trackIndex());
        final BoomboxContents updated = contents.withPlayback(cursor, 0L);
        storeContents(stack, updated);
        final long now = playbackTimeMs(level);
        final Session restarted = new Session(updated.disc(), previous.resolved, previous.playbackSequence,
                now, mintAudioGeneration(), level.dimension(), chunk, now, () -> playbackTimeMs(level),
                previous.placedOwner);
        SESSIONS.put(id, restarted);
        // 曲の終わりによる切り替わりの印。読み込みが途中で詰まって後ろへずれた client は、この印を見て前の曲を
        // 自分の再生位置で鳴らし切ってから次の曲を始める (NaturalEndHandoff)。server は待たない。
        send(level, chunk, new BoomboxStopPayload(id, true));
        send(level, chunk, payload.create(sound, 0L, restarted.audioGeneration, updated.volumePercent()));
    }

    /**
     * 打刻が途絶えたセッションを畳む = インベントリの外へ出た / 持ち主がログアウトした /
     * 設置していたブロックが壊れた・chunk が抜けた。
     */
    /** stale session を明示的に掃除する。server tick と GameTest の双方から使う。 */
    public static void sweep(MinecraftServer server, long now) {
        sweep(server, server.getPlayerList().getPlayers(), now);
    }

    /**
     * 失効する持ち歩き session があれば、破棄する前に所持先をもう一度確認する。
     *
     * <p>壁時計は server の長い tick 中も進む。定期走査の位相だけで破棄すると、所持品に残る
     * 再生まで失い、次の scan は session を新規作成しないため再生操作まで復旧しない。
     * 通常の scan を使うことで、媒体差し替え・pause・複製の境界も同じ判断を通す。
     * 設置 session は BE ticker が打刻するため、この救済の対象にはしない。
     *
     * @param players オンラインの player。GameTest の mock 集合も明示的に渡せる
     */
    public static void sweep(MinecraftServer server, Collection<ServerPlayer> players, long now) {
        if (SESSIONS.isEmpty()) {
            return;
        }
        boolean staleCarried = false;
        final Iterator<Session> detect = SESSIONS.values().iterator();
        while (detect.hasNext()) {
            final Session session = detect.next();
            if (session.placedOwner == null && now - session.lastSeenMillis > STALE_MS) {
                staleCarried = true;
                break;
            }
        }
        if (staleCarried) {
            // scan は stop/restart で SESSIONS を変更するので、iterator を作る前に行う。
            scan(players, now);
        }
        final Iterator<Map.Entry<Long, Session>> it = SESSIONS.entrySet().iterator();
        while (it.hasNext()) {
            final Map.Entry<Long, Session> entry = it.next();
            final Session session = entry.getValue();
            if (now - session.lastSeenMillis <= STALE_MS) {
                continue;
            }
            it.remove();
            // 宛先が消えていることもある (ログアウト・次元ごと消えた)。その場合でも周囲の client は
            // keep-alive 途絶で自己停止するので、ここは「撃てるなら撃つ」でよい。
            final ServerLevel level = server.getLevel(session.levelKey);
            if (level != null) {
                send(level, session.chunk, new BoomboxStopPayload(entry.getKey()));
            }
        }
    }

    private static long offsetFor(Sound sound, Session session, long now) {
        return BoomboxHeartbeat.offsetFor(sound.live(), now - session.startMillis);
    }

    /**
     * 宛先は「その chunk を追跡中の player」。ブームボックスは持ち主本人にも聴こえる必要があるが、
     * 自分が立っている chunk は自分で追跡しているので、この 1 本で本人も入る。
     */
    private static void send(ServerLevel level, ChunkPos chunk, ModPayload payload) {
        if (payload instanceof BoomboxPlayPayload play) {
            com.kuronami.musicdiscmaker.network.BoomboxTrace.audio("server-play-dispatch", play);
        }
        Services.NETWORK.sendToPlayersTrackingChunk(level, chunk, payload);
    }

    /**
     * その座標を含む chunk。{@code new ChunkPos(BlockPos)} は 26.1 で消えて
     * {@code ChunkPos.containing} になった (26.x では ChunkPos が record)。
     *
     * @param pos 座標
     * @return その座標を含む chunk
     */
    public static ChunkPos chunkOf(BlockPos pos) {
        //? if >=26.1 {
        return ChunkPos.containing(pos);
        //?} else {
        /*return new ChunkPos(pos);
        *///?}
    }

    /** server 停止でセッションを破棄する (シングルプレイのワールド退出含む)。 */
    public static void clear() {
        com.kuronami.musicdiscmaker.audio.local.LocalAudioServer.closeAll();
        SESSIONS.clear();
        tickCounter = 0;
    }
}
