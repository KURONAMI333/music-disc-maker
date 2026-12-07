package com.kuronami.musicdiscmaker.client;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.junit.jupiter.api.Test;

import com.kuronami.musicdiscmaker.color.DiscDye;
import com.kuronami.musicdiscmaker.color.DiscPalette;
import com.kuronami.musicdiscmaker.component.CustomTrackData;
import com.kuronami.musicdiscmaker.component.TrackKey;

/**
 * 部分染色 (board のみ / accent のみ) の色づけがキャッシュされ、2 回目以降は同一配列を返し、
 * 色値が従来の組み立てと一致することの回帰テスト (MR-01 相当)。
 */
class DiscDyeTintTest {

    private static int opaque(int rgb) {
        return 0xFF000000 | rgb;
    }

    /** accent のみ: 未染色の確定盤面 + その染料のアクセント。 */
    private static int[] expectedAccentOnly(DiscDye accent) {
        final DiscPalette.Board board = DiscPalette.defaultBoard();
        final DiscPalette.Accent acc = DiscPalette.accent(accent, null, board);
        final int[] built = new int[DiscDyeTint.LAYERS];
        for (int i = 0; i < board.size(); i++) {
            built[i] = opaque(board.step(i));
        }
        for (int i = 0; i < acc.size(); i++) {
            built[board.size() + i] = opaque(acc.step(i));
        }
        return built;
    }

    @Test
    void accentOnlyIsCachedAndValuesUnchanged() {
        for (final DiscDye dye : new DiscDye[] {DiscDye.RED, DiscDye.CYAN, DiscDye.WHITE, DiscDye.BLACK}) {
            final int[] first = DiscDyeTint.accentOnlyColors(dye);
            final int[] second = DiscDyeTint.accentOnlyColors(dye);
            assertSame(first, second, dye + " はキャッシュヒットして同一配列を返す");
            assertArrayEquals(expectedAccentOnly(dye), first, dye.name());
        }
    }

    /** board のみ (曲入り): 盤面 5 段は染料、アクセント 7 段は曲の自動アクセント。 */
    private static int[] expectedBoardOnlyWithTrack(DiscDye boardDye, CustomTrackData track) {
        final int index = TrackKey.automaticDyeIndex(track);
        final DiscPalette.Board defaultBoard = DiscPalette.defaultBoard();
        final DiscPalette.Accent auto = DiscPalette.automaticAccent(DiscDye.values()[index], defaultBoard);
        final DiscPalette.Board board = DiscPalette.board(boardDye);
        final int[] built = new int[DiscDyeTint.LAYERS];
        for (int i = 0; i < board.size(); i++) {
            built[i] = opaque(board.step(i));
        }
        for (int i = 0; i < auto.size(); i++) {
            built[board.size() + i] = opaque(auto.step(i));
        }
        return built;
    }

    @Test
    void boardOnlyWithTrackIsCachedAndValuesUnchanged() {
        final CustomTrackData track = new CustomTrackData("https://example.com/a", "Alpha", "Artist", 1000L, "", false);
        final int slot = TrackKey.automaticDyeIndex(track);
        for (final DiscDye dye : new DiscDye[] {DiscDye.BLUE, DiscDye.PINK, DiscDye.GRAY}) {
            final int[] first = DiscDyeTint.boardOnlyColors(dye, slot);
            final int[] second = DiscDyeTint.boardOnlyColors(dye, slot);
            assertSame(first, second, dye + " はキャッシュヒットして同一配列を返す");
            assertArrayEquals(expectedBoardOnlyWithTrack(dye, track), first, dye.name());
        }
    }

    @Test
    void boardOnlyEmptyKeepsDefaultAccent() {
        final int emptySlot = DiscDye.values().length;
        final DiscDye dye = DiscDye.GREEN;
        final int[] first = DiscDyeTint.boardOnlyColors(dye, emptySlot);
        final int[] second = DiscDyeTint.boardOnlyColors(dye, emptySlot);
        assertSame(first, second);
        // 盤面 5 段は染料の盤面。
        final DiscPalette.Board board = DiscPalette.board(dye);
        for (int i = 0; i < board.size(); i++) {
            org.junit.jupiter.api.Assertions.assertEquals(opaque(board.step(i)), first[i], "board step " + i);
        }
        // アクセント 7 段は未染色 (空盤) の確定アクセントそのまま。
        final int[] defaultAccent = {
                opaque(0x062225), opaque(0x0A373B), opaque(0x0C4449), opaque(0x0F575D),
                opaque(0x17808A), opaque(0x188C96), opaque(0x1C9DA9)};
        for (int i = 0; i < defaultAccent.length; i++) {
            org.junit.jupiter.api.Assertions.assertEquals(defaultAccent[i], first[board.size() + i],
                    "accent step " + i);
        }
    }
}
