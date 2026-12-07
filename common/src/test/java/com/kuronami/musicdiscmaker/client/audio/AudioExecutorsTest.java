package com.kuronami.musicdiscmaker.client.audio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

/** 共有有界プールの上限・キュー・スレッド属性を確認する。 */
class AudioExecutorsTest {

    @Test
    void loaderIsBoundedWithNamedDaemonThreads() throws Exception {
        final ThreadPoolExecutor loader = assertInstanceOf(ThreadPoolExecutor.class, AudioExecutors.loader());
        // core == max。core < max だと有界キューが満杯になるまでスレッドが増えず直列に退化する。
        assertEquals(16, loader.getCorePoolSize());
        assertEquals(16, loader.getMaximumPoolSize());
        assertEquals(60L, loader.getKeepAliveTime(TimeUnit.SECONDS));
        assertTrue(loader.allowsCoreThreadTimeOut(), "アイドル時はコアスレッドも縮むこと");
        assertEquals(128, loader.getQueue().remainingCapacity());

        final AtomicReference<Thread> seen = new AtomicReference<>();
        final CountDownLatch done = new CountDownLatch(1);
        loader.execute(() -> {
            seen.set(Thread.currentThread());
            done.countDown();
        });
        assertTrue(done.await(10L, TimeUnit.SECONDS));
        assertTrue(seen.get().isDaemon());
        assertTrue(seen.get().getName().startsWith("music_disc_maker-audio-loader-"));
    }

    @Test
    void prebufferIsBoundedAndSeparateFromLoader() {
        final ThreadPoolExecutor prebuffer =
                assertInstanceOf(ThreadPoolExecutor.class, AudioExecutors.prebuffer());
        assertEquals(8, prebuffer.getCorePoolSize());
        assertEquals(8, prebuffer.getMaximumPoolSize());
        assertEquals(64, prebuffer.getQueue().remainingCapacity());
        assertTrue(prebuffer != AudioExecutors.loader(),
                "ロードとプリバッファは別プール (枯渇デッドロック回避)");
    }

    /** 1 本目がブロックしていても 2 本目が直列待ちせず即実行される (core < max への退化の回帰確認)。 */
    @Test
    void loaderRunsSecondTaskInParallelWhileFirstIsBlocked() throws Exception {
        assertRunsInParallel(AudioExecutors.loader());
    }

    @Test
    void prebufferRunsSecondTaskInParallelWhileFirstIsBlocked() throws Exception {
        assertRunsInParallel(AudioExecutors.prebuffer());
    }

    private static void assertRunsInParallel(ExecutorService pool) throws Exception {
        final CountDownLatch firstStarted = new CountDownLatch(1);
        final CountDownLatch releaseFirst = new CountDownLatch(1);
        final CountDownLatch secondRan = new CountDownLatch(1);
        pool.execute(() -> {
            firstStarted.countDown();
            try {
                releaseFirst.await(10L, TimeUnit.SECONDS);
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        });
        try {
            assertTrue(firstStarted.await(10L, TimeUnit.SECONDS), "1 本目が始まらなかった");
            pool.execute(secondRan::countDown);
            assertTrue(secondRan.await(10L, TimeUnit.SECONDS),
                    "2 本目が 1 本目の完了を待ってしまった (実質直列に退化している)");
        } finally {
            releaseFirst.countDown();
        }
    }
}
