package com.kuronami.musicdiscmaker.client.audio;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.ByteArrayOutputStream;

import org.junit.jupiter.api.Test;

class StereoDownmixTest {

    /** 決まった刻みでしか返さない元 (frame の途中で切れる読み出しを作る)。 */
    private static StereoDownmix.Reader chunked(byte[] data, int chunk) {
        final int[] pos = {0};
        return (dst, off, len) -> {
            if (pos[0] >= data.length) {
                return -1;
            }
            final int n = Math.min(Math.min(len, chunk), data.length - pos[0]);
            System.arraycopy(data, pos[0], dst, off, n);
            pos[0] += n;
            return n;
        };
    }

    private static byte[] drain(StereoDownmix downmix, StereoDownmix.Reader source, int len) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        final byte[] buf = new byte[len];
        int n;
        while ((n = downmix.read(source, buf, 0, len)) >= 0) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    private static byte[] s16le(int... samples) {
        final byte[] out = new byte[samples.length * 2];
        for (int i = 0; i < samples.length; i++) {
            out[i * 2] = (byte) samples[i];
            out[i * 2 + 1] = (byte) (samples[i] >> 8);
        }
        return out;
    }

    @Test
    void averagesLeftAndRightSigned16LittleEndian() {
        final byte[] stereo = s16le(1000, 3000, -2000, -4000, 32767, 32767, -32768, -32768);
        final byte[] mono = drain(new StereoDownmix(16, false), chunked(stereo, 1024), 64);
        assertArrayEquals(s16le(2000, -3000, 32767, -32768), mono);
    }

    @Test
    void keepsChannelsAlignedWhenReadsSplitFrames() {
        final int frames = 50;
        final int[] samples = new int[frames * 2];
        final int[] expected = new int[frames];
        for (int i = 0; i < frames; i++) {
            samples[i * 2] = i * 100;
            samples[i * 2 + 1] = -i * 50;
            expected[i] = (i * 100 + -i * 50) >> 1;
        }
        // 3 バイトずつ: 毎回 frame (4 バイト) の途中で切れる
        final byte[] mono = drain(new StereoDownmix(16, false), chunked(s16le(samples), 3), 6);
        assertArrayEquals(s16le(expected), mono);
    }

    @Test
    void handlesBigEndianAndEightBit() {
        final byte[] be = {0x01, 0x00, 0x03, 0x00}; // L=256, R=768 (big endian)
        assertArrayEquals(new byte[] {0x02, 0x00},
                drain(new StereoDownmix(16, true), chunked(be, 16), 16));
        final byte[] eight = {10, 20, -10, -30};
        assertArrayEquals(new byte[] {15, -20},
                drain(new StereoDownmix(8, false), chunked(eight, 16), 16));
    }

    @Test
    void returnsZeroForLengthBelowOneSampleAndMinusOneAtEnd() {
        final StereoDownmix downmix = new StereoDownmix(16, false);
        assertEquals(0, downmix.read(chunked(s16le(1, 2), 16), new byte[1], 0, 1));
        assertEquals(-1, downmix.read(chunked(new byte[0], 16), new byte[4], 0, 4));
    }
}
