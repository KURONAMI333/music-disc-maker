package com.kuronami.musicdiscmaker.lavaplayer;

import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import com.kuronami.musicdiscmaker.lavaplayer.api.FailureReason;
import com.kuronami.musicdiscmaker.lavaplayer.api.ResolveException;
import com.sedmelluq.discord.lavaplayer.natives.mp3.Mp3Decoder;

/**
 * ローカル MP3 のframe索引。
 *
 * <p>lavaplayer 2.2.4 の Xing seeker は MPEG-1 stereo 固定の offset 36 と
 * 1152 samples/frame を使う。MPEG-1 mono と MPEG-2/2.5 では Xing を見落とし、特に
 * 576 samples/frame の音源は尺とseek位置がずれる。持込ファイルだけ実frameを走査し、
 * 公開メタ情報の尺と、既存seekerへ渡す補正済み時刻を求める。
 * 走査は FileChannel の 8KB バッファで header だけを順に読み、ファイル全体は memory へ載せない。
 * 索引は (path, size, lastModified, fileKey) キーで小容量キャッシュし、保存時と再生時の二重走査を避ける。
 */
final class LocalMp3Index {

    private static final int HEADER_BYTES = 4;
    private static final int MAX_FRAME_SYNC_SCAN = 2_048;
    private static final int XING_REQUIRED_FLAGS = 0x7;
    private static final long LAVA_SAMPLES_PER_FRAME = 1_152L;
    private static final int ID3V1_BYTES = 128;

    /** キャッシュする索引の上限。保存時と再生時で同じ曲を二重走査しないための小容量 LRU。 */
    private static final int MAX_CACHED_INDEXES = 16;

    /** (path, size, lastModified, fileKey) ごとの索引。同じファイルが書き換われば stamp で外れる。 */
    private record CacheKey(Path path, long size, FileTime lastModified, Object fileKey) {
        @Override
        public boolean equals(Object other) {
            if (this == other) return true;
            if (!(other instanceof CacheKey that)) return false;
            return size == that.size
                    && Objects.equals(path, that.path)
                    && Objects.equals(lastModified, that.lastModified)
                    && Objects.equals(fileKey, that.fileKey);
        }

        @Override
        public int hashCode() {
            return Objects.hash(path, size, lastModified, fileKey);
        }
    }

    private static final Map<CacheKey, LocalMp3Index> INDEX_CACHE =
            new LinkedHashMap<CacheKey, LocalMp3Index>(MAX_CACHED_INDEXES, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<CacheKey, LocalMp3Index> eldest) {
                    return size() > MAX_CACHED_INDEXES;
                }
            };

    private final long[] offsets;
    private final int audioStartIndex;
    private final int audioFrameCount;
    private final int sampleRate;
    private final long samplesPerFrame;
    private final long encoderDelay;
    private final long encoderPadding;
    private final double lavaAverageFrameSize;
    private final boolean lavaRecognizesXing;
    private final long durationMs;

    private LocalMp3Index(long[] offsets, int audioStartIndex, int sampleRate, long samplesPerFrame,
            long encoderDelay, long encoderPadding, double lavaAverageFrameSize,
            boolean lavaRecognizesXing) {
        this.offsets = offsets;
        this.audioStartIndex = audioStartIndex;
        this.audioFrameCount = offsets.length - audioStartIndex;
        this.sampleRate = sampleRate;
        this.samplesPerFrame = samplesPerFrame;
        this.encoderDelay = encoderDelay;
        this.encoderPadding = encoderPadding;
        this.lavaAverageFrameSize = lavaAverageFrameSize;
        this.lavaRecognizesXing = lavaRecognizesXing;
        final long encodedSamples = Math.multiplyExact((long) audioFrameCount, samplesPerFrame);
        final long audibleSamples = Math.max(0L, encodedSamples - encoderDelay - encoderPadding);
        this.durationMs = Math.round(audibleSamples * 1_000.0D / sampleRate);
    }

    static LocalMp3Index read(Path file) {
        final Path normalized = file.toAbsolutePath().normalize();
        final CacheKey key;
        try {
            key = cacheKey(normalized, Files.readAttributes(normalized, BasicFileAttributes.class));
        } catch (final IOException ex) {
            throw new ResolveException(FailureReason.UNKNOWN,
                    "could not inspect the local MP3 frames");
        }
        synchronized (INDEX_CACHE) {
            final LocalMp3Index cached = INDEX_CACHE.get(key);
            if (cached != null) {
                return cached;
            }
        }
        final LocalMp3Index parsed = parse(normalized);
        // parse 中にファイルが入れ替わっていれば、その索引を古い stamp でキャッシュしない。
        try {
            if (cacheKey(normalized, Files.readAttributes(normalized, BasicFileAttributes.class)).equals(key)) {
                synchronized (INDEX_CACHE) {
                    INDEX_CACHE.put(key, parsed);
                }
            }
        } catch (final IOException ignored) {
            // 再検証できない場合はキャッシュせず、今回の索引だけ返す。
        }
        return parsed;
    }

    private static CacheKey cacheKey(Path normalized, BasicFileAttributes attrs) {
        return new CacheKey(normalized, attrs.size(), attrs.lastModifiedTime(), attrs.fileKey());
    }

    private static LocalMp3Index parse(Path file) {
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ)) {
            final long actualSize = channel.size();
            if (actualSize > Integer.MAX_VALUE) {
                throw new ResolveException(FailureReason.UNKNOWN,
                        "could not inspect the local MP3 frames");
            }
            final int length = (int) actualSize;
            final int first = firstFrame(channel, length);
            if (first < 0) {
                throw new ResolveException(FailureReason.UNKNOWN,
                        "the local file does not contain MP3 frames");
            }

            long[] offsets = new long[256];
            int count = 0;
            int cursor = first;
            int sampleRate = -1;
            int channelCount = -1;
            long samplesPerFrame = -1L;
            final byte[] header = new byte[HEADER_BYTES];
            final HeaderReader headers = new HeaderReader(channel);
            while (cursor + HEADER_BYTES <= length) {
                if (!headers.readHeader(cursor, header)) {
                    break;
                }
                if (!isFrameHeader(header, 0)) {
                    break;
                }
                final int frameSize = Mp3Decoder.getFrameSize(header, 0);
                final int frameRate = Mp3Decoder.getFrameSampleRate(header, 0);
                final int frameChannels = Mp3Decoder.getFrameChannelCount(header, 0);
                final long frameSamples = Mp3Decoder.getSamplesPerFrame(header, 0);
                if (frameSize <= HEADER_BYTES || cursor + frameSize > length
                        || frameRate <= 0 || frameChannels <= 0 || frameSamples <= 0L) {
                    break;
                }
                if (sampleRate < 0) {
                    sampleRate = frameRate;
                    channelCount = frameChannels;
                    samplesPerFrame = frameSamples;
                } else if (sampleRate != frameRate || channelCount != frameChannels
                        || samplesPerFrame != frameSamples) {
                    throw new ResolveException(FailureReason.UNKNOWN,
                            "the local MP3 changes format between frames");
                }
                if (count == offsets.length) {
                    offsets = Arrays.copyOf(offsets, offsets.length * 2);
                }
                offsets[count++] = cursor;
                cursor += frameSize;
            }
            if (count == 0) {
                throw new ResolveException(FailureReason.UNKNOWN,
                        "the local file does not contain complete MP3 frames");
            }
            if (!isSupportedTrailer(channel, length, cursor)) {
                throw new ResolveException(FailureReason.UNKNOWN,
                        "the local MP3 is truncated or has unsupported trailing data");
            }

            // 最初の frame だけを丸ごと読む (Xing / LAME tag の元の位置はその中にある)。
            // Mp3Decoder の各種計算は header 4 byte だけを見るため、平均 frame size も header で足りる。
            final byte[] firstHeader = new byte[HEADER_BYTES];
            if (readAt(channel, first, firstHeader, 0, HEADER_BYTES) < HEADER_BYTES) {
                throw new EOFException("truncated first MP3 frame");
            }
            final int firstFrameSize = Mp3Decoder.getFrameSize(firstHeader, 0);
            final byte[] firstFrame = new byte[firstFrameSize];
            if (readAt(channel, first, firstFrame, 0, firstFrameSize) < firstFrameSize) {
                throw new EOFException("truncated first MP3 frame");
            }
            final Gapless gapless = gapless(firstFrame, samplesPerFrame * Math.max(0L, count - 1L));
            final int audioStartIndex = gapless.metadataFrame() ? 1 : 0;
            if (count <= audioStartIndex) {
                throw new ResolveException(FailureReason.UNKNOWN,
                        "the local MP3 does not contain an audio frame");
            }
            return new LocalMp3Index(Arrays.copyOf(offsets, count), audioStartIndex,
                    sampleRate, samplesPerFrame,
                    gapless.delay(), gapless.padding(),
                    Mp3Decoder.getAverageFrameSize(firstHeader, 0), gapless.lavaRecognizesXing());
        } catch (final IOException ex) {
            throw new ResolveException(FailureReason.UNKNOWN,
                    "could not inspect the local MP3 frames");
        }
    }

    long durationMs() {
        return durationMs;
    }

    /**
     * lavaplayerの既存seekerが目的frameへ着くように時刻を翻訳する。
     * MPEG-1 stereoの正規Xingだけは既存実装が正しく読めるため、そのまま返す。
     */
    long lavaSeekMs(long audibleMs) {
        if (audibleMs <= 0L || durationMs <= 1L) {
            return 0L;
        }
        final long clampedMs = Math.min(audibleMs, durationMs - 1L);
        if (lavaRecognizesXing) {
            // Xing seekerはpercent=100で100要素のTOCを範囲外参照する。公開durationの丸めが
            // seeker内部の切り捨て値を1ms上回る場合もあるため、内部duration未満へ抑える。
            final long lavaDurationMs = (long) (audioFrameCount * LAVA_SAMPLES_PER_FRAME
                    * 1_000.0D / sampleRate);
            return Math.min(clampedMs, Math.max(0L, lavaDurationMs - 1L));
        }
        final long targetSample = Math.min(samplesPerFrame * audioFrameCount - 1L,
                encoderDelay + Math.round(clampedMs * (double) sampleRate / 1_000.0D));
        final int targetFrame = (int) Math.min(audioFrameCount - 1L,
                targetSample / samplesPerFrame);
        final long withinFrame = targetSample - targetFrame * samplesPerFrame;
        final long byteDistance = offsets[audioStartIndex + targetFrame] - offsets[0];

        // Mp3ConstantRateSeeker: byte = frameIndex * averageFrameSize - 8。
        // seek先が目的offsetを越すとframe scanは後ろへしか進めないため、floorで手前へ置く。
        final long lavaFrame = Math.max(0L,
                (long) Math.floor((byteDistance + 8.0D) / lavaAverageFrameSize));
        // seeker側で同じfake frameを選ぶ最小ms。frame内discard分を足しても次frameへ
        // 進まないよう上限を置く。
        final long lavaFrameMs = ceilDiv(lavaFrame * LAVA_SAMPLES_PER_FRAME * 1_000L,
                sampleRate);
        final long nextLavaFrameMs = ceilDiv((lavaFrame + 1L) * LAVA_SAMPLES_PER_FRAME * 1_000L,
                sampleRate);
        final long withinMs = withinFrame * 1_000L / sampleRate;
        return Math.min(lavaFrameMs + withinMs, nextLavaFrameMs - 1L);
    }

    private static int firstFrame(FileChannel channel, int length) throws IOException {
        int cursor = skipId3v2(channel, length);
        int end = (int) Math.min((long) length - HEADER_BYTES, (long) cursor + MAX_FRAME_SYNC_SCAN);
        if (end < cursor) {
            return -1;
        }
        final int windowStart = cursor;
        final int windowLength = (int) (Math.min((long) length,
                (long) cursor + MAX_FRAME_SYNC_SCAN + HEADER_BYTES) - windowStart);
        final byte[] window = new byte[windowLength];
        final int windowRead = readAt(channel, windowStart, window, 0, windowLength);
        if (windowRead < windowLength) {
            end = Math.min(end, windowStart + windowRead - HEADER_BYTES);
        }
        for (; cursor <= end; cursor++) {
            final int offset = cursor - windowStart;
            if (!isFrameHeader(window, offset)) {
                continue;
            }
            final int frameSize = Mp3Decoder.getFrameSize(window, offset);
            if (frameSize > HEADER_BYTES && cursor + frameSize <= length) {
                return cursor;
            }
        }
        return -1;
    }

    /** 実際のMp3FrameReaderと同じ3条件でheaderを判定する。 */
    private static boolean isFrameHeader(byte[] bytes, int offset) {
        return Mp3Decoder.hasFrameSync(bytes, offset)
                && !Mp3Decoder.isUnsupportedVersion(bytes, offset)
                && Mp3Decoder.isValidFrame(bytes, offset);
    }

    private static int skipId3v2(FileChannel channel, int length) throws IOException {
        int cursor = 0;
        final byte[] header = new byte[10];
        for (int tags = 0; tags < 3 && cursor + 10 <= length; tags++) {
            if (readAt(channel, cursor, header, 0, header.length) < header.length) {
                break;
            }
            if (header[0] != 'I' || header[1] != 'D' || header[2] != '3') {
                break;
            }
            if ((header[3] & 0xff) == 0xff || (header[4] & 0xff) == 0xff
                    || (header[6] & 0x80) != 0 || (header[7] & 0x80) != 0
                    || (header[8] & 0x80) != 0 || (header[9] & 0x80) != 0) {
                throw new ResolveException(FailureReason.UNKNOWN,
                        "the local MP3 has a malformed ID3 header");
            }
            final int size = ((header[6] & 0x7f) << 21)
                    | ((header[7] & 0x7f) << 14)
                    | ((header[8] & 0x7f) << 7)
                    | (header[9] & 0x7f);
            final boolean footer = (header[5] & 0x10) != 0;
            final long next = (long) cursor + 10L + size + (footer ? 10L : 0L);
            if (next > length) {
                return length;
            }
            cursor = (int) next;
        }
        return cursor;
    }

    /**
     * 途中で壊れたframeを「そこまでの短い曲」として受理しない。音声frameの後ろで許すのは
     * 何も無い場合、ID3v1、または一般的なAPEv2だけに絞る。
     */
    private static boolean isSupportedTrailer(FileChannel channel, int length, int cursor)
            throws IOException {
        if (cursor == length) {
            return true;
        }
        int audioEnd = length;
        if (audioEnd - cursor >= ID3V1_BYTES && asciiAt(channel, audioEnd - ID3V1_BYTES, "TAG")) {
            audioEnd -= ID3V1_BYTES;
        }
        if (cursor == audioEnd) {
            return true;
        }
        if (audioEnd - cursor < 32 || !asciiAt(channel, audioEnd - 32, "APETAGEX")) {
            return false;
        }
        final long apeSize = uint32LeAt(channel, audioEnd - 20);
        if (apeSize < 32L || apeSize > audioEnd - cursor) {
            return false;
        }
        final long tagStart = audioEnd - apeSize;
        if (tagStart == cursor) {
            return true;
        }
        // APEv2 headerは任意で、footerと同じ32byte構造をtag本体の直前に持つ。
        return tagStart - 32L == cursor && asciiAt(channel, cursor, "APETAGEX");
    }

    /** 最初の frame の中から Xing/Info と LAME/Lavc の gapless 情報を読む。 */
    private static Gapless gapless(byte[] frame, long encodedSamples) {
        final int frameEnd = frame.length;
        final int version = (frame[1] >>> 3) & 0x3;
        final boolean mono = ((frame[3] >>> 6) & 0x3) == 0x3;
        final boolean hasCrc = (frame[1] & 0x1) == 0;
        final int sideInfo = version == 0x3 ? (mono ? 17 : 32) : (mono ? 9 : 17);
        final int xing = HEADER_BYTES + (hasCrc ? 2 : 0) + sideInfo;
        final boolean xingTag = ascii(frame, xing, "Xing");
        final boolean infoTag = ascii(frame, xing, "Info");
        if (xing + 8 > frameEnd || !(xingTag || infoTag)) {
            return new Gapless(false, false, 0L, 0L);
        }

        final int flags = int32(frame, xing + 4);
        if ((flags & 0x1) != 0) {
            if (xing + 12 > frameEnd) {
                throw new ResolveException(FailureReason.UNKNOWN, "incomplete MP3 frame count");
            }
            final long declaredFrames = Integer.toUnsignedLong(int32(frame, xing + 8));
            final long scannedFrames = encodedSamples / Mp3Decoder.getSamplesPerFrame(frame, 0);
            // 本体のXing seekerは宣言値でdurationを計算する。実frame数と違う値を許すと、
            // こちらでclampしても本体ではpercent>=100となりTOCの範囲外へ進む。
            if (declaredFrames == 0L || declaredFrames != scannedFrames) {
                throw new ResolveException(FailureReason.UNKNOWN, "inconsistent MP3 frame count");
            }
        }
        final boolean requiredFields = (flags & XING_REQUIRED_FLAGS) == XING_REQUIRED_FLAGS;
        // Mp3XingSeekerはoffset 36の"Xing"かつflags 1/2/4が揃った時だけ使われる。
        // "Info"は同じ配置でもconstant-rate seekerへ落ちる。
        final boolean lavaRecognizesXing = xing == 36 && xingTag && requiredFields;
        int cursor = xing + 8;
        if ((flags & 0x1) != 0) cursor += 4;
        if ((flags & 0x2) != 0) cursor += 4;
        if ((flags & 0x4) != 0) cursor += 100;
        if ((flags & 0x8) != 0) cursor += 4;
        // LAME/Lavc tagのencoder delayとpaddingはencoder string先頭から21byte後の3byte。
        final int gaplessAt = cursor + 21;
        if (!requiredFields || cursor + 9 > frameEnd
                || !(ascii(frame, cursor, "LAME") || ascii(frame, cursor, "Lavc"))
                || gaplessAt + 3 > frameEnd) {
            return new Gapless(true, lavaRecognizesXing, 0L, 0L);
        }
        final long delay = ((frame[gaplessAt] & 0xffL) << 4) | ((frame[gaplessAt + 1] & 0xf0) >>> 4);
        final long padding = ((frame[gaplessAt + 1] & 0x0fL) << 8) | (frame[gaplessAt + 2] & 0xffL);
        if (delay + padding >= encodedSamples) {
            return new Gapless(true, lavaRecognizesXing, 0L, 0L);
        }
        return new Gapless(true, lavaRecognizesXing, delay, padding);
    }

    /**
     * 順方向に進む frame header だけを 8KB バッファから渡す読み手。frame ごとに syscall しないため、
     * バッファ境界で header が割れた時だけ、その位置から読み直す。
     */
    private static final class HeaderReader {
        private static final int BUFFER_BYTES = 8 * 1024;

        private final FileChannel channel;
        private final byte[] buffer = new byte[BUFFER_BYTES];
        private long bufferStart = -1L;
        private int bufferLength;

        HeaderReader(FileChannel channel) {
            this.channel = channel;
        }

        /** {@code position} の 4 byte を {@code out} へ読む。EOF で足りなければ {@code false}。 */
        boolean readHeader(long position, byte[] out) throws IOException {
            if (position < bufferStart || position + HEADER_BYTES > bufferStart + bufferLength) {
                refill(position);
            }
            final int offset = (int) (position - bufferStart);
            if (offset < 0 || offset + HEADER_BYTES > bufferLength) {
                return false;
            }
            System.arraycopy(buffer, offset, out, 0, HEADER_BYTES);
            return true;
        }

        private void refill(long position) throws IOException {
            int total = 0;
            while (total < buffer.length) {
                final int read = channel.read(
                        ByteBuffer.wrap(buffer, total, buffer.length - total), position + total);
                if (read < 0) {
                    break;
                }
                total += read;
            }
            bufferStart = position;
            bufferLength = total;
        }
    }

    /** 指定位置から最大 {@code length} byte 読む。読めたバイト数を返す。 */
    private static int readAt(FileChannel channel, long position, byte[] out, int outOffset,
            int length) throws IOException {
        int total = 0;
        while (total < length) {
            final int read = channel.read(
                    ByteBuffer.wrap(out, outOffset + total, length - total), position + total);
            if (read < 0) {
                break;
            }
            total += read;
        }
        return total;
    }

    private static boolean asciiAt(FileChannel channel, long position, String value)
            throws IOException {
        final byte[] bytes = new byte[value.length()];
        if (readAt(channel, position, bytes, 0, bytes.length) < bytes.length) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            if ((char) bytes[i] != value.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    private static long uint32LeAt(FileChannel channel, long position) throws IOException {
        final byte[] bytes = new byte[4];
        if (readAt(channel, position, bytes, 0, bytes.length) < bytes.length) {
            throw new EOFException("truncated MP3 trailer");
        }
        return (bytes[0] & 0xffL) | ((bytes[1] & 0xffL) << 8)
                | ((bytes[2] & 0xffL) << 16) | ((bytes[3] & 0xffL) << 24);
    }

    private static boolean ascii(byte[] bytes, int offset, String value) {
        if (offset + value.length() > bytes.length) return false;
        for (int i = 0; i < value.length(); i++) {
            if ((char) bytes[offset + i] != value.charAt(i)) return false;
        }
        return true;
    }

    private static int int32(byte[] bytes, int offset) {
        return ((bytes[offset] & 0xff) << 24) | ((bytes[offset + 1] & 0xff) << 16)
                | ((bytes[offset + 2] & 0xff) << 8) | (bytes[offset + 3] & 0xff);
    }

    private static long ceilDiv(long value, long divisor) {
        return value == 0L ? 0L : 1L + (value - 1L) / divisor;
    }

    private record Gapless(boolean metadataFrame, boolean lavaRecognizesXing,
            long delay, long padding) {
    }
}
