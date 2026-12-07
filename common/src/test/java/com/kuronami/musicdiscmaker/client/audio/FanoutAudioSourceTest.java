package com.kuronami.musicdiscmaker.client.audio;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kuronami.musicdiscmaker.lavaplayer.api.IAudioSource;
import com.kuronami.musicdiscmaker.lavaplayer.api.PlaybackFault;
import org.junit.jupiter.api.Test;

class FanoutAudioSourceTest {

    @Test
    void everyBranchReceivesTheSamePcmEvenWhenOneVoiceRunsAhead() {
        final BytesSource upstream = new BytesSource(new byte[] {1, 2, 3, 4, 5, 6});
        final FanoutAudioSource fanout = new FanoutAudioSource(upstream);
        final IAudioSource source = fanout.openMasterBranch();
        final IAudioSource speaker = fanout.openInitialBranch();

        assertArrayEquals(new byte[] {1, 2, 3, 4}, readExactly(source, 4));
        assertArrayEquals(new byte[] {1, 2}, readExactly(speaker, 2));
        assertArrayEquals(new byte[] {3, 4, 5, 6}, readExactly(speaker, 4));
        assertArrayEquals(new byte[] {5, 6}, readExactly(source, 2));
        assertEquals(-1, source.read(new byte[1], 0, 1));
        assertEquals(-1, speaker.read(new byte[1], 0, 1));
    }

    @Test
    void closingOneSpeakerDoesNotCloseTheSharedDecoderUntilTheLastVoiceStops() {
        final BytesSource upstream = new BytesSource(new byte[] {9, 8});
        final FanoutAudioSource fanout = new FanoutAudioSource(upstream);
        final IAudioSource source = fanout.openMasterBranch();
        final IAudioSource speaker = fanout.openInitialBranch();
        speaker.close();

        assertTrue(!upstream.closed);
        assertArrayEquals(new byte[] {9, 8}, readExactly(source, 2));
        source.close();
        assertTrue(upstream.closed);
    }

    @Test
    void closedChildNeedsRecreationAndReplacementJoinsTheCurrentMasterCursor() {
        final BytesSource upstream = new BytesSource(new byte[] {0, 1, 2, 3, 4, 5}, 1, 1, 8);
        final FanoutAudioSource fanout = new FanoutAudioSource(upstream);
        final FanoutAudioSource.Branch master = fanout.openMasterBranch();
        readExactly(master, 6);
        final long[] audible = {2L};
        master.attachNativePlayback(() -> audible[0]);
        final FanoutAudioSource.Branch lost = fanout.openInitialBranch();
        lost.attachNativePlayback(() -> 0L);
        final int[] desyncCallbacks = {0};
        final int[] closeCallbacks = {0};
        lost.onDesynchronised(() -> desyncCallbacks[0]++);
        lost.onUnexpectedClose(() -> closeCallbacks[0]++);
        lost.close(); // SoundEngine の通常 channel disposal は desync 通知を出さない。
        lost.close();

        assertEquals(0, desyncCallbacks[0]);
        assertEquals(1, closeCallbacks[0]);
        assertTrue(lost.needsRecreation());
        assertFalse(master.needsRecreation());
        assertFalse(upstream.closed);
        audible[0] = 4L;
        final FanoutAudioSource.Branch replacement = fanout.openLateBranch();
        assertEquals(4L, replacement.attachNativePlayback(() -> 0L));
        assertArrayEquals(new byte[] {4, 5}, readExactly(replacement, 2));
        assertFalse(replacement.needsRecreation());
        assertFalse(upstream.closed);
        replacement.close();
        master.close();
        assertTrue(upstream.closed);
    }

    @Test
    void naturalChildEofDoesNotRequestRecreationWhileTheMasterStillOwnsTheTail() {
        final BytesSource upstream = new BytesSource(new byte[] {1, 2}, 1, 1, 8);
        final FanoutAudioSource fanout = new FanoutAudioSource(upstream);
        final FanoutAudioSource.Branch master = fanout.openMasterBranch();
        readExactly(master, 2);
        master.attachNativePlayback(() -> 0L);
        final FanoutAudioSource.Branch child = fanout.openLateBranch();
        child.attachNativePlayback(() -> 0L);
        readExactly(child, 2);
        final int[] closeCallbacks = {0};
        child.onUnexpectedClose(() -> closeCallbacks[0]++);
        assertEquals(-1, child.read(new byte[1], 0, 1));
        child.close();

        assertFalse(child.needsRecreation());
        assertTrue(child.isClosed());
        assertEquals(0, closeCallbacks[0]);
        assertFalse(upstream.closed);
        master.close();
    }

    @Test
    void decoderFaultDoesNotRequestChildRecreation() {
        final IAudioSource upstream = new IAudioSource() {
            @Override public int sampleRate() { return 1; }
            @Override public int channels() { return 1; }
            @Override public int bitsPerSample() { return 8; }
            @Override public boolean bigEndian() { return false; }
            @Override public int read(byte[] dst, int off, int len) { return 0; }
            @Override public void close() {}
            @Override public void onPlaybackFault(java.util.function.Consumer<PlaybackFault> sink) {
                sink.accept(new PlaybackFault(null, "decoder ended with a fault"));
            }
        };
        final FanoutAudioSource fanout = new FanoutAudioSource(upstream);
        final FanoutAudioSource.Branch master = fanout.openMasterBranch();
        final FanoutAudioSource.Branch child = fanout.openInitialBranch();
        final int[] closeCallbacks = {0};
        child.onUnexpectedClose(() -> closeCallbacks[0]++);
        child.close();
        assertFalse(child.needsRecreation());
        assertEquals(0, closeCallbacks[0]);
        master.close();
    }

    @Test
    void ordinaryBurstPrefetchKeepsTheWholeStreamForTheLaterVoice() {
        final byte[] pcm = new byte[480_000];
        for (int i = 0; i < pcm.length; i++) pcm[i] = (byte) i;
        final FanoutAudioSource fanout = new FanoutAudioSource(new BytesSource(pcm));
        final IAudioSource master = fanout.openMasterBranch();
        final IAudioSource speaker = fanout.openInitialBranch();

        // SoundEngine is allowed to prebuffer the master before asking the next OpenAL voice.
        assertArrayEquals(java.util.Arrays.copyOfRange(pcm, 0, 384_000), readExactly(master, 384_000));
        assertArrayEquals(pcm, readExactly(speaker, pcm.length));
    }

    @Test
    void speakerMayRefillFirstWithoutChangingTheGoldenTimeline() {
        final byte[] pcm = new byte[] {1, 2, 3, 4, 5, 6};
        final FanoutAudioSource fanout = new FanoutAudioSource(new BytesSource(pcm));
        final IAudioSource master = fanout.openMasterBranch();
        final IAudioSource speaker = fanout.openInitialBranch();

        assertArrayEquals(pcm, readExactly(speaker, pcm.length));
        assertArrayEquals(pcm, readExactly(master, pcm.length));
    }

    @Test
    void cachedTailIsToppedUpBeforeReturningToTheSilencePaddingStream() {
        final byte[] pcm = new byte[9_000];
        for (int i = 0; i < pcm.length; i++) pcm[i] = (byte) i;
        final FanoutAudioSource fanout = new FanoutAudioSource(new BytesSource(pcm));
        final IAudioSource master = fanout.openMasterBranch();
        final IAudioSource speaker = fanout.openInitialBranch();

        // Leave a 1,000-byte cache tail, then ask the other stream for one full LavaPlayer scratch buffer.
        assertArrayEquals(java.util.Arrays.copyOfRange(pcm, 0, 1_000), readExactly(master, 1_000));
        assertArrayEquals(java.util.Arrays.copyOfRange(pcm, 0, 8_192), readExactly(speaker, 8_192));
    }

    @Test
    void postStartUnderrunIsOneSharedTimelineGapRatherThanPerVoiceSilence() {
        // 実 PCM が出た後だけ、各 branch に同じ underrun を渡す。
        final FanoutAudioSource fanout = new FanoutAudioSource(new OneChunkThenEmptySource());
        final IAudioSource master = fanout.openMasterBranch();
        final IAudioSource speaker = fanout.openInitialBranch();
        fanout.markPcmStarted();

        assertArrayEquals(new byte[] {1, 2, 3, 4, 0, 0, 0, 0}, readExactly(master, 8));
        assertArrayEquals(new byte[] {1, 2, 3, 4, 0, 0, 0, 0}, readExactly(speaker, 8));
    }

    @Test
    void shortPositiveUpstreamReadsAreJoinedBeforeTheyReachLavaPlayer() {
        final byte[] pcm = new byte[8_192];
        for (int i = 0; i < pcm.length; i++) pcm[i] = (byte) i;
        final FanoutAudioSource fanout = new FanoutAudioSource(new ScriptedSource(pcm, 1_000, 1_000, 1_000, 1_000,
                1_000, 1_000, 1_000, 1_000, 192));
        final IAudioSource master = fanout.openMasterBranch();
        final IAudioSource speaker = fanout.openInitialBranch();
        assertArrayEquals(pcm, readExactly(master, pcm.length));
        assertArrayEquals(pcm, readExactly(speaker, pcm.length));
    }

    @Test
    void preStartEmptyReadDoesNotInventTimelineSilence() {
        final FanoutAudioSource fanout = new FanoutAudioSource(new ScriptedSource(new byte[] {7, 8}, 0, 2));
        final IAudioSource master = fanout.openMasterBranch();
        assertEquals(0, master.read(new byte[2], 0, 2));
        assertArrayEquals(new byte[] {7, 8}, readExactly(master, 2));
    }

    @Test
    void goldenOutputPaddingKeepsNativeAndSharedTimelinesInTheSameCoordinates() {
        final FanoutAudioSource fanout = new FanoutAudioSource(
                new ScriptedSource(new byte[] {1, 2, 3, 4}, 0, 4));
        final FanoutAudioSource.Branch master = fanout.openMasterBranch();
        assertEquals(0, master.read(new byte[4], 0, 4));

        // LavaPlayerAudioStream が最初の OpenAL buffer を埋めたのと同じ処理。
        master.shareOutputPadding(4);
        assertArrayEquals(new byte[] {1, 2, 3, 4}, readExactly(master, 4));

        // native cursor=6 は「無音4 + 実PCM2」。late Speaker も同じ座標の3バイト目から読む。
        master.attachNativePlayback(() -> 6L);
        final FanoutAudioSource.Branch speaker = fanout.openLateBranch();
        assertEquals(6L, speaker.attachNativePlayback(() -> 0L));
        assertArrayEquals(new byte[] {3, 4}, readExactly(speaker, 2));
    }

    @Test
    void underrunSilenceIsCountedSoTheNaturalEndCanWaitForIt() {
        // 金ジュークの音は fanout から読む。読み込みの詰まりは fanout が無音で埋めるので、LavaPlayerAudioStream
        // の数え (paddedSilenceMs) には出ない。曲の終わりの待ちの上限 (NaturalEndHandoff.tailCapMs) はこちらを足す。
        final FanoutAudioSource fanout = new FanoutAudioSource(new OneChunkThenEmptySource());
        final IAudioSource master = fanout.openMasterBranch();
        assertArrayEquals(new byte[] {1, 2, 3, 4}, readExactly(master, 4));
        assertEquals(0L, fanout.underrunSilenceMs(), "nothing is padded before the sound starts");
        fanout.markPcmStarted();
        readExactly(master, 96_000); // 48 kHz mono 16 bit = 1 秒
        assertEquals(1_000L, fanout.underrunSilenceMs());
    }

    @Test
    void sharedUnderrunKeepsTheFollowingRealPcmAligned() {
        final FanoutAudioSource fanout = new FanoutAudioSource(
                new ScriptedSource(new byte[] {1, 2, 3, 4, 5, 6, 7, 8}, 4, 0, 4));
        final IAudioSource master = fanout.openMasterBranch();
        final IAudioSource speaker = fanout.openInitialBranch();
        fanout.markPcmStarted();
        assertArrayEquals(new byte[] {1, 2, 3, 4, 0, 0, 0, 0}, readExactly(master, 8));
        assertArrayEquals(new byte[] {1, 2, 3, 4, 0, 0, 0, 0}, readExactly(speaker, 8));
        assertArrayEquals(new byte[] {5, 6, 7, 8}, readExactly(master, 4));
        assertArrayEquals(new byte[] {5, 6, 7, 8}, readExactly(speaker, 4));
    }

    @Test
    void lateSpeakerStartsAtNativeCursorAndAccountsForItsOwnBufferPreparationDelay() {
        final byte[] pcm = new byte[20];
        for (int i = 0; i < pcm.length; i++) pcm[i] = (byte) i;
        final FanoutAudioSource fanout = new FanoutAudioSource(new BytesSource(pcm, 1, 1, 8));
        final FanoutAudioSource.Branch master = fanout.openMasterBranch();
        readExactly(master, pcm.length); // 先読み位置は実出音位置とは異なる。
        final long[] audible = {6L};
        assertEquals(0L, master.attachNativePlayback(() -> audible[0]));
        final FanoutAudioSource.Branch speaker = fanout.openLateBranch();
        final long base = speaker.attachNativePlayback(() -> 0L);
        assertEquals(6L, base);
        assertArrayEquals(new byte[] {6, 7, 8, 9}, readExactly(speaker, 4));
        // PCM を queue へ用意する間にも master が進む。play 直前の offset で追いつく。
        audible[0] = 8L;
        assertEquals(2L, speaker.playbackOffsetBytes(base, 4L));
    }

    @Test
    void pausedMasterDoesNotAdvanceALateSpeakerWithWallTime() {
        final FanoutAudioSource fanout = new FanoutAudioSource(
                new BytesSource(new byte[] {0, 1, 2, 3, 4, 5}, 1, 1, 8));
        final FanoutAudioSource.Branch master = fanout.openMasterBranch();
        readExactly(master, 6);
        master.attachNativePlayback(() -> 2L);
        final FanoutAudioSource.Branch speaker = fanout.openInitialBranch();
        assertEquals(2L, speaker.attachNativePlayback(() -> 0L));
        assertArrayEquals(new byte[] {2, 3}, readExactly(speaker, 2));
        assertEquals(0L, speaker.playbackOffsetBytes(2L, 2L));
    }

    @Test
    void speakerWaitsForMasterNativeAttachmentAndStopsWaitingWhenMasterCloses() {
        final FanoutAudioSource fanout = new FanoutAudioSource(new BytesSource(new byte[] {1, 2}));
        final FanoutAudioSource.Branch master = fanout.openMasterBranch();
        final FanoutAudioSource.Branch speaker = fanout.openInitialBranch();
        assertTrue(!speaker.masterAttached().isDone());
        master.close();
        assertTrue(speaker.masterAttached().isDone());
        assertEquals(-1L, speaker.attachNativePlayback(() -> 0L));
        assertTrue(speaker.desynchronised());
        assertFalse(speaker.needsRecreation());
    }

    @Test
    void stalledSpeakerIsRecreatedInsteadOfSeekingBeyondItsNativeQueue() {
        final FanoutAudioSource fanout = new FanoutAudioSource(
                new BytesSource(new byte[] {0, 1, 2, 3, 4, 5}, 1, 1, 8));
        final FanoutAudioSource.Branch master = fanout.openMasterBranch();
        readExactly(master, 6);
        final long[] audible = {0L};
        master.attachNativePlayback(() -> audible[0]);
        final FanoutAudioSource.Branch speaker = fanout.openLateBranch();
        speaker.attachNativePlayback(() -> 0L);
        readExactly(speaker, 4);
        audible[0] = 5L;
        assertEquals(-1L, speaker.playbackOffsetBytes(0L, 4L));
        assertTrue(speaker.desynchronised());
        assertTrue(speaker.needsRecreation());
    }

    @Test
    void branchOutsideTheRetainedRingIsMarkedForRecreationWithoutEvictingMaster() {
        final byte[] pcm = new byte[9_000];
        for (int i = 0; i < pcm.length; i++) pcm[i] = (byte) i;
        final FanoutAudioSource fanout = new FanoutAudioSource(new BytesSource(pcm, 1, 1, 8));
        final IAudioSource master = fanout.openMasterBranch();
        final FanoutAudioSource.Branch speaker = fanout.openInitialBranch();
        final boolean[] notified = {false};
        speaker.onDesynchronised(() -> notified[0] = true);
        readExactly(speaker, 1); // native 接続/読出し前の branch は古い cursor をまだ持たない。

        assertArrayEquals(pcm, readExactly(master, pcm.length));
        assertTrue(notified[0]);
        assertEquals(-1, speaker.read(new byte[1], 0, 1));
        assertTrue(speaker.desynchronised());
    }

    @Test
    void waitingSpeakerIsNotEvictedBeforeItsNativeCursorIsChosen() {
        final byte[] pcm = new byte[9_000];
        for (int i = 0; i < pcm.length; i++) pcm[i] = (byte) i;
        final FanoutAudioSource fanout = new FanoutAudioSource(new BytesSource(pcm, 1, 1, 8));
        final FanoutAudioSource.Branch master = fanout.openMasterBranch();
        final FanoutAudioSource.Branch speaker = fanout.openLateBranch();
        readExactly(master, 9_000);
        master.attachNativePlayback(() -> 8_500L);
        assertTrue(!speaker.desynchronised());
        assertEquals(8_500L, speaker.attachNativePlayback(() -> 0L));
        assertArrayEquals(java.util.Arrays.copyOfRange(pcm, 8_500, 8_504), readExactly(speaker, 4));
    }

    @Test
    void lateSpeakerCanDrainRetainedTailAfterDecoderEof() {
        final FanoutAudioSource fanout = new FanoutAudioSource(
                new BytesSource(new byte[] {1, 2, 3, 4, 5, 6}, 1, 1, 8));
        final IAudioSource master = fanout.openMasterBranch();
        readExactly(master, 6);
        assertEquals(-1, master.read(new byte[1], 0, 1));
        fanout.markPcmStarted();
        ((FanoutAudioSource.Branch) master).attachNativePlayback(() -> 4L);
        final FanoutAudioSource.Branch speaker = fanout.openLateBranch();
        speaker.attachNativePlayback(() -> 0L);
        assertArrayEquals(new byte[] {5, 6}, readExactly(speaker, 2));
        assertEquals(-1, speaker.read(new byte[1], 0, 1));
    }

    @Test
    void RunawaySpeakerCannotEvictUnreadMasterPcm() {
        final byte[] pcm = new byte[9_000];
        for (int i = 0; i < pcm.length; i++) pcm[i] = (byte) i;
        final FanoutAudioSource fanout = new FanoutAudioSource(new BytesSource(pcm, 1, 1, 8));
        final IAudioSource master = fanout.openMasterBranch();
        final FanoutAudioSource.Branch speaker = fanout.openInitialBranch();
        readExactly(speaker, 8_192);
        assertEquals(-1, speaker.read(new byte[1], 0, 1));
        assertTrue(speaker.desynchronised());
        assertArrayEquals(pcm, readExactly(master, pcm.length));
    }

    @Test
    void appendAcrossRingWrapStaysBitExactForBothBranches() {
        // ring が 8192 byte の帯で、20,000 byte を wrap しながら両 branch へ交互に流す。
        final byte[] pcm = new byte[20_000];
        for (int i = 0; i < pcm.length; i++) pcm[i] = (byte) (i * 31 + 7);
        final FanoutAudioSource fanout = new FanoutAudioSource(new BytesSource(pcm, 1, 1, 8));
        final IAudioSource master = fanout.openMasterBranch();
        final IAudioSource speaker = fanout.openInitialBranch();
        final byte[] masterOut = new byte[pcm.length];
        final byte[] speakerOut = new byte[pcm.length];
        int m = 0;
        int s = 0;
        while (m < pcm.length || s < pcm.length) {
            if (m < pcm.length) {
                final int n = master.read(masterOut, m, Math.min(1_000, pcm.length - m));
                assertTrue(n > 0);
                m += n;
            }
            if (s < pcm.length) {
                final int n = speaker.read(speakerOut, s, Math.min(777, pcm.length - s));
                assertTrue(n > 0);
                s += n;
            }
        }
        assertArrayEquals(pcm, masterOut);
        assertArrayEquals(pcm, speakerOut);
    }

    @Test
    void underrunSilenceAcrossRingWrapStaysAlignedOnBothBranches() {
        final FanoutAudioSource fanout = new FanoutAudioSource(new OneChunkThenEmptySource());
        final IAudioSource master = fanout.openMasterBranch();
        final IAudioSource speaker = fanout.openInitialBranch();
        fanout.markPcmStarted();
        final byte[] expected = new byte[20_000];
        expected[0] = 1;
        expected[1] = 2;
        expected[2] = 3;
        expected[3] = 4;
        final byte[] masterOut = new byte[expected.length];
        final byte[] speakerOut = new byte[expected.length];
        int m = 0;
        int s = 0;
        while (m < expected.length || s < expected.length) {
            if (m < expected.length) {
                final int n = master.read(masterOut, m, Math.min(1_000, expected.length - m));
                assertTrue(n > 0);
                m += n;
            }
            if (s < expected.length) {
                final int n = speaker.read(speakerOut, s, Math.min(600, expected.length - s));
                assertTrue(n > 0);
                s += n;
            }
        }
        assertArrayEquals(expected, masterOut);
        assertArrayEquals(expected, speakerOut);
        // silence 19,996 byte / 96,000 byte/s = 208ms (整数除算)。
        assertEquals(208L, fanout.underrunSilenceMs());
    }

    @Test
    void desyncSinkThatClosesItsOwnBranchDoesNotBreakTheFanoutScan() {
        final byte[] pcm = new byte[9_000];
        for (int i = 0; i < pcm.length; i++) pcm[i] = (byte) i;
        final BytesSource upstream = new BytesSource(pcm, 1, 1, 8);
        final FanoutAudioSource fanout = new FanoutAudioSource(upstream);
        final IAudioSource master = fanout.openMasterBranch();
        final FanoutAudioSource.Branch speaker = fanout.openInitialBranch();
        final boolean[] notified = {false};
        // 通知の受け手がその場で branch を閉じる。一覧の走査中に閉じても例外なく辿れること。
        speaker.onDesynchronised(() -> {
            notified[0] = true;
            speaker.close();
        });
        readExactly(speaker, 1);
        assertArrayEquals(pcm, readExactly(master, pcm.length));
        assertTrue(notified[0]);
        assertTrue(speaker.desynchronised());
        assertTrue(speaker.isClosed());
        assertFalse(upstream.closed);
        master.close();
        assertTrue(upstream.closed);
    }

    @Test
    void appendSilenceLongerThanRingZeroFillsWholeRingWithoutOverflowing() throws Exception {
        final FanoutAudioSource fanout = new FanoutAudioSource(new BytesSource(new byte[0]));
        final FanoutAudioSource.Branch master = fanout.openMasterBranch();
        final byte[] ring = (byte[]) field(fanout, "ring");
        // ring 全体を超える無音は範囲外書き込み (ArrayIndexOutOfBoundsException) になっていた長さ。
        master.shareOutputPadding(ring.length + 100);

        assertArrayEquals(new byte[ring.length], ring, "リング全体が 0 埋めされること");
        assertEquals((long) ring.length + 100L, fieldLong(fanout, "producedCursor"),
                "producedCursor が無音分だけ進むこと");
        master.close();
    }

    private static Object field(Object target, String name) throws Exception {
        final java.lang.reflect.Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }

    private static long fieldLong(Object target, String name) throws Exception {
        return (Long) field(target, name);
    }

    private static byte[] readExactly(IAudioSource source, int length) {
        final byte[] result = new byte[length];
        int offset = 0;
        while (offset < length) {
            final int count = source.read(result, offset, length - offset);
            if (count < 0) throw new AssertionError("source ended early");
            offset += count;
        }
        return result;
    }

    private static final class BytesSource implements IAudioSource {
        private final byte[] bytes;
        private final int sampleRate;
        private final int channels;
        private final int bits;
        private int position;
        boolean closed;
        BytesSource(byte[] bytes) { this(bytes, 48_000, 1, 16); }
        BytesSource(byte[] bytes, int sampleRate, int channels, int bits) {
            this.bytes = bytes; this.sampleRate = sampleRate; this.channels = channels; this.bits = bits;
        }
        @Override public int sampleRate() { return sampleRate; }
        @Override public int channels() { return channels; }
        @Override public int bitsPerSample() { return bits; }
        @Override public boolean bigEndian() { return false; }
        @Override public int read(byte[] dst, int off, int len) {
            if (position == bytes.length) return -1;
            final int count = Math.min(len, bytes.length - position);
            System.arraycopy(bytes, position, dst, off, count);
            position += count;
            return count;
        }
        @Override public void close() { closed = true; }
    }

    private static final class OneChunkThenEmptySource implements IAudioSource {
        private boolean first = true;
        @Override public int sampleRate() { return 48_000; }
        @Override public int channels() { return 1; }
        @Override public int bitsPerSample() { return 16; }
        @Override public boolean bigEndian() { return false; }
        @Override public int read(byte[] dst, int off, int len) {
            if (!first) return 0;
            first = false;
            System.arraycopy(new byte[] {1, 2, 3, 4}, 0, dst, off, 4);
            return 4;
        }
        @Override public void close() {}
    }

    private static final class ScriptedSource implements IAudioSource {
        private final byte[] bytes; private final int[] results; private int cursor; private int step;
        ScriptedSource(byte[] bytes, int... results) { this.bytes = bytes; this.results = results; }
        @Override public int sampleRate() { return 48_000; }
        @Override public int channels() { return 1; }
        @Override public int bitsPerSample() { return 16; }
        @Override public boolean bigEndian() { return false; }
        @Override public int read(byte[] dst, int off, int len) {
            if (step >= results.length) return -1;
            final int scripted = results[step++];
            if (scripted <= 0) return scripted;
            final int count = Math.min(Math.min(scripted, len), bytes.length - cursor);
            System.arraycopy(bytes, cursor, dst, off, count); cursor += count; return count;
        }
        @Override public void close() {}
    }
}
