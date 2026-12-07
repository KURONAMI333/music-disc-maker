package com.kuronami.musicdiscmaker.lavaplayer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

/**
 * static Pattern へ寄せた各経路 (引用・客演・区切り・説明欄) が従来どおり動くことを確かめる。
 * 期待値は {@code HeadingDisplayTest} 等の既存ケースと同じ入力・出力を流用し、
 * パターンの転記ミスだけを検出できる形にしてある。
 */
class MetadataCleanerHoistedPatternsTest {

    @Test
    void quotedSongAndArtistBeforeStillResolve() {
        assertDisplay("米津玄師 MV「Lemon」", "Kenshi Yonezu 米津玄師", "Lemon", "米津玄師");
        assertDisplay("Eve Music Video「ドラマツルギー」", "Eve", "ドラマツルギー", "Eve");
    }

    @Test
    void slashCoverStillCreditsTheUploader() {
        assertDisplay("【歌ってみた】死神/米津玄師【cover】", "Raden Ch. 儒烏風亭らでん",
                "死神", "Raden Ch. 儒烏風亭らでん");
    }

    @Test
    void descriptionSongStillReadsLinesAndCredits() {
        assertDisplay("TVアニメ「彼女の友達」【ノンクレジットED】", "デレギュラ【新アニメレーベル】",
                "TVアニメ「彼女の友達」ノンクレジットEDを公開\n\n▼エンディングテーマ\n「False Love」\n歌：Ceui \n作詞：UiNA \n",
                "False Love", "Ceui");
        assertNull(MetadataCleaner.descriptionSong("TVアニメ『X』2026年10月より放送開始！\n公式サイト"));
    }

    @Test
    void nonBreakingSpacesAreNormalizedBeforeParsing() {
        // NBSP を普通の空白へそろえる spaces() が寄せた Pattern でも効くこと。
        // そろわないと引用直後のアーティスト名の前に NBSP が残る。
        assertArrayEquals(new String[] {"Unbroken", "MADKID"},
                MetadataCleaner.descriptionSong("オープニングテーマ：「Unbroken」\u00A0MADKID"));
    }

    private static void assertDisplay(String title, String author, String expectedTitle,
            String expectedAuthor) {
        final String[] result = MetadataCleaner.display(title, author);
        assertEquals(expectedTitle, result[0], "title of " + title);
        assertEquals(expectedAuthor, result[1], "artist of " + title);
    }

    private static void assertDisplay(String title, String author, String description,
            String expectedTitle, String expectedAuthor) {
        final String[] result = MetadataCleaner.display(title, author, description);
        assertEquals(expectedTitle, result[0], "title of " + title);
        assertEquals(expectedAuthor, result[1], "artist of " + title);
    }
}
