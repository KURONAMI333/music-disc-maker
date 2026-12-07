package com.kuronami.musicdiscmaker.client.audio;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 音声ロードとプリバッファの共有有界スレッドプール。
 *
 * <p>旧来は各マネージャが無制限の cached pool を持っていた。遅いネットワークや
 * リトライバジェットでブロックするタスクがスレッドを長時間占有し得るため、
 * 上限付きプールへ統合する。ロードとプリバッファは別プールにする
 * (ロードタスクがプリバッファ完了を待つ場合に同一プールが枯渇して
 * デッドロックするのを避ける)。
 *
 * <p>飽和時は {@link ThreadPoolExecutor.AbortPolicy} で即時に拒否する。
 * {@code CallerRunsPolicy} は呼び出し側 (main thread) を塞ぐので使わない。
 * 拒否されたプリバッファは呼び出し側が sound engine thread で埋める経路へ
 * 落ちる (DiscSoundInstance の既存フォールバック)。
 */
final class AudioExecutors {
    private AudioExecutors() {}

    // core == max にする。有界キューを持つ ThreadPoolExecutor はキューが満杯になるまで
    // corePoolSize を超えるスレッドを作らないため、core < max では実質 core 本の直列に退化する。
    // allowCoreThreadTimeOut(true) により、アイドル時は 0 本へ縮む。
    private static final ThreadPoolExecutor LOADER =
            pool("music_disc_maker-audio-loader-", 16, 16, 128);
    private static final ThreadPoolExecutor PREBUFFER =
            pool("music_disc_maker-audio-prebuffer-", 8, 8, 64);

    /** URL 解決・ストリームオープン・再試行などのロード用。 */
    static ExecutorService loader() {
        return LOADER;
    }

    /** 再生開始前のプリバッファ充填用。 */
    static ExecutorService prebuffer() {
        return PREBUFFER;
    }

    private static ThreadPoolExecutor pool(String namePrefix, int core, int max, int queueCapacity) {
        final AtomicInteger sequence = new AtomicInteger();
        final ThreadFactory factory = runnable -> {
            final Thread thread = new Thread(runnable, namePrefix + sequence.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
        final ThreadPoolExecutor executor = new ThreadPoolExecutor(
                core, max, 60L, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(queueCapacity), factory,
                new ThreadPoolExecutor.AbortPolicy());
        executor.allowCoreThreadTimeOut(true);
        return executor;
    }
}
