package com.kuronami.musicdiscmaker.client.audio;

/**
 * interleaved stereo の符号付き PCM を、L/R の平均で mono へ落としながら読む。
 *
 * <p>OpenAL Soft は既定 ({@code AL_AUTO_SOFT}) で <b>mono のバッファしか空間化しない</b>。
 * stereo のまま渡すと、定位・距離減衰・距離での打ち切りがすべて効かず、どこにいても全音量で
 * 正面から鳴る。lavaplayer 経路は {@code LavaAudioSource} が mono へ落としているが、AV provider
 * (Vista の TV など) は stereo を返すので、provider との境目 ({@link PlaybackSessionRegistry}) で
 * ここを通す。音量の補正 ({@code DiscSoundInstance.MATERIAL_GAIN}) も mono 化の -3dB を前提にしている。
 *
 * <p>元の読み出しが frame の途中で切れても、端数を次の呼び出しへ持ち越すので L/R はずれない。
 * スレッド安全ではない (1 本のストリームを 1 つの thread が読む前提)。
 */
final class StereoDownmix {

    private final int bytesPerSample;
    private final boolean bigEndian;
    /** 前回の読み出しで余った、stereo frame の途中までのバイト。 */
    private final byte[] carry;
    private int carryLength;
    private byte[] scratch = new byte[0];

    /** stereo を読む元。{@link java.io.InputStream#read(byte[], int, int)} と同じ契約 (-1 で終わり)。 */
    @FunctionalInterface
    interface Reader {
        int read(byte[] dst, int off, int len);
    }

    StereoDownmix(int bitsPerSample, boolean bigEndian) {
        if (bitsPerSample != 8 && bitsPerSample != 16 && bitsPerSample != 24 && bitsPerSample != 32) {
            throw new IllegalArgumentException("unsupported bits per sample: " + bitsPerSample);
        }
        this.bytesPerSample = bitsPerSample / 8;
        this.bigEndian = bigEndian;
        this.carry = new byte[bytesPerSample * 2];
    }

    /**
     * mono のバイトを最大 {@code len} だけ書く。{@code len} は mono の sample 境界に切り下げる。
     *
     * @return 書いたバイト数。元が終わっていて何も書けなければ -1、今は出せなければ 0
     */
    int read(Reader source, byte[] dst, int off, int len) {
        final int monoFrames = len / bytesPerSample;
        if (monoFrames <= 0) {
            return 0;
        }
        final int stereoFrameBytes = bytesPerSample * 2;
        final int want = monoFrames * stereoFrameBytes - carryLength;
        if (scratch.length < carryLength + want) {
            scratch = new byte[carryLength + want];
        }
        System.arraycopy(carry, 0, scratch, 0, carryLength);
        final int n = source.read(scratch, carryLength, want);
        if (n < 0) {
            carryLength = 0; // 終わりに残った frame の端数は捨てる
            return -1;
        }
        final int available = carryLength + n;
        final int frames = available / stereoFrameBytes;
        for (int i = 0; i < frames; i++) {
            final int in = i * stereoFrameBytes;
            final long left = sampleAt(scratch, in);
            final long right = sampleAt(scratch, in + bytesPerSample);
            writeSample(dst, off + i * bytesPerSample, (left + right) >> 1);
        }
        carryLength = available - frames * stereoFrameBytes;
        System.arraycopy(scratch, frames * stereoFrameBytes, carry, 0, carryLength);
        return frames * bytesPerSample;
    }

    private long sampleAt(byte[] buf, int pos) {
        long value = 0;
        for (int b = 0; b < bytesPerSample; b++) {
            final int index = bigEndian ? pos + b : pos + bytesPerSample - 1 - b;
            value = (value << 8) | (buf[index] & 0xFF);
        }
        final int shift = 64 - bytesPerSample * 8;
        return (value << shift) >> shift; // 符号拡張
    }

    private void writeSample(byte[] buf, int pos, long value) {
        for (int b = 0; b < bytesPerSample; b++) {
            final int index = bigEndian ? pos + bytesPerSample - 1 - b : pos + b;
            buf[index] = (byte) (value >> (8 * b));
        }
    }
}
