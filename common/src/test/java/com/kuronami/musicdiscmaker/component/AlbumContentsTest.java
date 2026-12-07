package com.kuronami.musicdiscmaker.component;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * {@link AlbumContents#discsView()} はコピーなしの読み取り専用ビューであることを固定する。
 * 所有確認の走査がこのビューへ寄っている (LocalAudioServer.canView 経路)。
 */
class AlbumContentsTest {

    @Test
    void discsViewOfEmptyAlbumIsEmptyAndUnmodifiable() {
        assertTrue(AlbumContents.EMPTY.discsView().isEmpty());
        assertThrows(UnsupportedOperationException.class,
                () -> AlbumContents.EMPTY.discsView().add(null));
    }

    @Test
    void discsCopyBehaviorIsUnchanged() {
        assertEquals(0, AlbumContents.EMPTY.size());
        assertTrue(AlbumContents.EMPTY.discs().isEmpty());
        assertTrue(AlbumContents.EMPTY.isEmpty());
    }
}
