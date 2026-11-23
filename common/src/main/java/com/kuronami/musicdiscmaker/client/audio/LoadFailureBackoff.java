package com.kuronami.musicdiscmaker.client.audio;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

import org.jetbrains.annotations.Nullable;

/**
 * 「同じ URL のロードに何度失敗したら諦めるか」の純ロジック (MC 非依存)。
 *
 * <h2>これが要る理由</h2>
 * 周期再送を持つ経路 (携帯ブームボックスの 1 秒 keep-alive) は、ロードに失敗すると
 * in-flight ガード ({@link PlaybackRequestGate}) が外れて<b>次の再送で必ず START し直す</b>。
 * リンク切れ URL を積んだブームボックスは、それだけで <b>1 Hz のネットワーク接続試行が
 * 持っている間ずっと続く</b> (聴取範囲の client 全員で)。rot した URL はこの MOD の常態なので、
 * 実地で踏む確率が高い。
 *
 * <h2>2 つの打ち切り方</h2>
 * 恒久的な失敗 (非公開・削除済み・地域制限など) は待っても答えが変わらないので、<b>2 回で畳む</b>
 * ({@link #MAX_ATTEMPTS})。一時的な失敗 ({@link TransientOpenRetry#isTransient}) は金ジュークと
 * 同じ上限 ({@link TransientOpenRetry#SLOW_OPEN}: 間隔 7.5 秒・予算 30 秒) で開き直す。
 * どちらも、待ち時間の途中は {@link #isExhausted} が {@code true} を返して 1 Hz の keep-alive を
 * 止める。
 *
 * <p>金ジューク起点の再生は失敗を 1 回通知して畳むので、この歯止めを持たない
 * (server が再送しないため、畳めばそこで止まる)。周期再送を持つ経路にだけ要る。
 *
 * <h2>リセットの境界</h2>
 * 予算は {@code (key, url)} の組に紐づく。<b>曲が変われば予算は作り直される</b> (別の URL の記録は
 * 上書きされる) ので、「1 曲リンク切れだったせいでプレイリストの残りが鳴らない」にはならない。
 * 明示停止・ロード成功でも消す。予算はこの client セッション限りで、切断で {@link #clear()} する。
 *
 * @param <K> 経路ごとの actor キー (ブームボックス = 機体の識別子)
 */
public final class LoadFailureBackoff<K> {

    /** 恒久的な失敗を打ち切るまでの失敗回数。 */
    public static final int MAX_ATTEMPTS = 2;

    private record Record(String url, int failures, long firstFailureMs, long lastFailureMs,
            boolean transientFailure) {
    }

    /** 一時的な失敗を開き直す上限。{@code null} なら恒久的な失敗の打ち切りだけを行う。 */
    @Nullable private final TransientOpenRetry.Policy transientPolicy;
    @Nullable private final LongSupplier clockMs;

    private final Map<K, Record> records = new ConcurrentHashMap<>();

    /** 恒久的な失敗だけを 2 回で打ち切る (金のトロッコなど、一時的な失敗をやり直さない経路)。 */
    public LoadFailureBackoff() {
        this(null, null);
    }

    /**
     * 一時的な失敗を金ジュークと同じ間隔・予算で開き直す。
     *
     * @param clockMs 経過を測る時計 (ms)。単調であること
     */
    public LoadFailureBackoff(LongSupplier clockMs) {
        this(TransientOpenRetry.SLOW_OPEN, clockMs);
    }

    private LoadFailureBackoff(@Nullable TransientOpenRetry.Policy transientPolicy,
            @Nullable LongSupplier clockMs) {
        this.transientPolicy = transientPolicy;
        this.clockMs = clockMs;
    }

    /**
     * この URL のロードをもう起こしてよいか。
     *
     * <p>一時的な失敗の待ち時間の途中も {@code true} を返す (呼び出し側は「今は起こさない」の
     * 意味でしか使わない)。
     *
     * @param key 対象
     * @param url ロードしようとしている URL
     * @return 今は起こしてはいけない
     */
    public boolean isExhausted(K key, String url) {
        final Record record = records.get(key);
        if (record == null || !record.url().equals(url)) {
            return false;
        }
        if (!record.transientFailure()) {
            return record.failures() >= MAX_ATTEMPTS;
        }
        return !mayRetryNow(record, clockMs.getAsLong());
    }

    /**
     * 失敗を 1 回数える。別の URL の記録が残っていれば作り直す (曲が変わったら予算も新しい)。
     *
     * <p>失敗の分類を渡さない版は、恒久的な失敗として数える。
     *
     * @param key 対象
     * @param url 失敗した URL
     * @return 打ち切りに達したか (呼び出し側が「これ以上鳴らせない」を 1 度だけ出せるように)
     */
    public boolean recordFailure(K key, String url) {
        return recordFailure(key, url, null);
    }

    /**
     * 失敗を 1 回数える。時間を置けば直りうる失敗だけ、間隔と予算の内側で開き直す。
     *
     * @param key     対象
     * @param url     失敗した URL
     * @param failure 失敗の分類 ({@code null} 可)。{@code null} は恒久的な失敗として数える
     * @return 打ち切りに達したか (呼び出し側が「これ以上鳴らせない」を 1 度だけ出せるように)
     */
    public boolean recordFailure(K key, String url, @Nullable PlaybackFailure failure) {
        return record(key, url, transientPolicy != null && clockMs != null
                && TransientOpenRetry.isTransient(failure, url));
    }

    /**
     * 失敗の分類によらず、時間を置けば直りうる失敗として 1 回数える (間隔と予算の内側で開き直す)。
     *
     * <p>「開けたのに実音が来ない」期限切れ用。engine の拒否 ({@code SOUND_ENGINE}) は分類上は
     * 恒久的な失敗だが、実際は他の音で channel が埋まった等の一時的な理由が多く、
     * 理由が拒否か無言かで再試行の間隔が変わらないようにする。
     *
     * @return 打ち切りに達したか
     */
    public boolean recordTimedFailure(K key, String url) {
        return record(key, url, transientPolicy != null && clockMs != null);
    }

    private boolean record(K key, String url, boolean transientFailure) {
        final long nowMs = clockMs == null ? 0L : clockMs.getAsLong();
        final Record updated = records.compute(key, (ignored, previous) ->
                previous != null && previous.url().equals(url)
                        ? new Record(url, previous.failures() + 1, previous.firstFailureMs(),
                                nowMs, transientFailure)
                        : new Record(url, 1, nowMs, nowMs, transientFailure));
        if (!updated.transientFailure()) {
            return updated.failures() >= MAX_ATTEMPTS;
        }
        return budgetSpent(updated);
    }

    /**
     * 直近の失敗から間隔が経ち、最初の失敗から予算と回数を使い切っていないか。
     * {@link TransientOpenRetry#run} と同じ判定 (次の試行の前に間隔を置く)。
     */
    private boolean mayRetryNow(Record record, long nowMs) {
        return !budgetSpent(record)
                && nowMs - record.lastFailureMs() >= transientPolicy.delayMs();
    }

    /** 回数上限か予算を使い切ったか (待ち時間は見ない)。 */
    private boolean budgetSpent(Record record) {
        return record.failures() >= transientPolicy.maxAttempts()
                || record.lastFailureMs() - record.firstFailureMs() + transientPolicy.delayMs()
                        > transientPolicy.budgetMs();
    }

    /**
     * ロード成功・明示停止で予算を返す。
     *
     * @param key 対象 ({@code null} 可)
     */
    public void reset(@Nullable K key) {
        if (key != null) {
            records.remove(key);
        }
    }

    /** 切断・ワールド退出。 */
    public void clear() {
        records.clear();
    }
}
