package com.kuronami.musicdiscmaker.client;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

/** {@link DiscTooltipLines#countLetters} の文字数カウント (空白除去・サロゲート対応) の回帰テスト。 */
class DiscTooltipLinesTest {

    private static FormattedCharSequence plain(String text) {
        return sink -> {
            int index = 0;
            for (int i = 0; i < text.length();) {
                final int cp = text.codePointAt(i);
                if (!sink.accept(index++, Style.EMPTY, cp)) {
                    return false;
                }
                i += Character.charCount(cp);
            }
            return true;
        };
    }

    @Test
    void countsNonWhitespaceOnly() {
        assertEquals(3, DiscTooltipLines.countLetters(plain("ab c")));
        assertEquals(0, DiscTooltipLines.countLetters(plain("   ")));
        assertEquals(0, DiscTooltipLines.countLetters(plain("")));
        assertEquals(2, DiscTooltipLines.countLetters(plain("a\tb\n")));
    }

    @Test
    void countsSupplementaryCodePointsOnce() {
        // 🎵 (U+1F3B5) はサロゲート対で 1 文字。
        assertEquals(2, DiscTooltipLines.countLetters(plain("a\uD83C\uDFB5")));
        assertEquals(1, DiscTooltipLines.countLetters(plain("\uD83C\uDFB5")));
    }
}
