package com.kuronami.musicdiscmaker.lavaplayer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.kuronami.musicdiscmaker.lavaplayer.api.ResolveException;
import com.sedmelluq.discord.lavaplayer.natives.mp3.Mp3Decoder;

/**
 * {@link LocalMp3Index} の stream 走査と (path, size, mtime) キャッシュを確認する。
 * frame 本体は読まないため、header を並べただけの擬似 frame 列で足りる。
 */
class LocalMp3IndexTest {

    @TempDir
    Path tempDir;

    @Test
    void streamedScanReadsTheSameFramesAndCachesByFileStamp() throws Exception {
        final Path file = tempDir.resolve("song.mp3");
        Files.write(file, mp3Frames(10));

        final LocalMp3Index first = LocalMp3Index.read(file);
        // MPEG-1 Layer III は 1152 samples/frame、44.1kHz。
        assertEquals(Math.round(10L * 1_152L * 1_000.0D / 44_100.0D), first.durationMs());

        // 保存時と再生時の二重走査を避けるため、同じ stamp では同じ索引が返る。
        assertSame(first, LocalMp3Index.read(file));

        // mtime が変われば作り直す (中身が同じでも stamp で切り替わる)。
        Files.setLastModifiedTime(file,
                FileTime.fromMillis(Files.getLastModifiedTime(file).toMillis() + 5_000L));
        assertNotSame(first, LocalMp3Index.read(file));
    }

    @Test
    void sameMillisButDifferentFileTimeIsNotACacheHit() throws Exception {
        final Path file = tempDir.resolve("submillis.mp3");
        Files.write(file, mp3Frames(10));
        final FileTime base = FileTime.fromMillis(1_700_000_000_000L);
        Files.setLastModifiedTime(file, base);
        final LocalMp3Index first = LocalMp3Index.read(file);
        assertSame(first, LocalMp3Index.read(file));

        // ミリ秒は同じで、FileTime だけが違う stamp。ミリ秒切り捨てのキーでは誤ヒットする。
        final FileTime shifted = FileTime.from(base.toInstant().plusNanos(250_000L));
        Files.setLastModifiedTime(file, shifted);
        final FileTime actual = Files.getLastModifiedTime(file);
        Assumptions.assumeTrue(actual.toMillis() == base.toMillis() && !actual.equals(base),
                "filesystem does not keep sub-millisecond timestamps");

        assertNotSame(first, LocalMp3Index.read(file));
    }

    @Test
    void aTruncatedLastFrameIsRejectedEveryTime() throws Exception {
        final byte[] frames = mp3Frames(3);
        final Path file = tempDir.resolve("truncated.mp3");
        // 最後の frame を途中で切る。短い曲として受理してはいけない。
        Files.write(file, java.util.Arrays.copyOf(frames, frames.length - 20));

        assertThrows(ResolveException.class, () -> LocalMp3Index.read(file));
        assertThrows(ResolveException.class, () -> LocalMp3Index.read(file));
    }

    /** 44.1kHz・128kbps 相当の MPEG-1 Layer III frame を {@code frames} 個並べる。 */
    private static byte[] mp3Frames(int frames) throws Exception {
        final byte[] header = {(byte) 0xFF, (byte) 0xFB, (byte) 0x90, 0x00};
        final int frameSize = Mp3Decoder.getFrameSize(header, 0);
        final ByteArrayOutputStream out = new ByteArrayOutputStream(frameSize * frames);
        for (int i = 0; i < frames; i++) {
            out.write(header);
            out.write(new byte[frameSize - header.length]);
        }
        return out.toByteArray();
    }
}
