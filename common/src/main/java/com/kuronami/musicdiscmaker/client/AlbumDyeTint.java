package com.kuronami.musicdiscmaker.client;

import com.kuronami.musicdiscmaker.item.AlbumItem;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;

/** Cover and spine share one dye; the sleeves have no tint index. */
public final class AlbumDyeTint {
    public static final int LAYERS = 2;
    private static final int DEFAULT_COVER = 0x765640;

    private AlbumDyeTint() { }

    public static int color(ItemStack stack, int index) {
        if (index < 0 || index >= LAYERS) return 0xFFFFFFFF;
        final DyeColor dye = AlbumItem.getColor(stack);
        final int rgb = dye == null ? DEFAULT_COVER : textColor(dye);
        if (index == 0) return 0xFF000000 | rgb;
        // A darker spine preserves the same hue without a second dye input.
        final int r = ((rgb >> 16) & 255) * 3 / 4;
        final int g = ((rgb >> 8) & 255) * 3 / 4;
        final int b = (rgb & 255) * 3 / 4;
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private static int textColor(DyeColor dye) {
        //? if >=26.4 {
        /*// 26.4 で DyeColor から色の値が消えた (id と名前だけになった) ため、旧 getTextColor の値を保つ。
        return switch (dye) {
            case WHITE -> 0xFFFFFF;
            case ORANGE -> 16738335;
            case MAGENTA -> 0xFF00FF;
            case LIGHT_BLUE -> 10141901;
            case YELLOW -> 0xFFFF00;
            case LIME -> 12582656;
            case PINK -> 16738740;
            case GRAY -> 0x808080;
            case LIGHT_GRAY -> 13882323;
            case CYAN -> 0x00FFFF;
            case PURPLE -> 10494192;
            case BLUE -> 0xFF;
            case BROWN -> 9127187;
            case GREEN -> 0xFF00;
            case RED -> 0xFF0000;
            case BLACK -> 0x000000;
        };
        *///?} else {
        return dye.getTextColor();
        //?}
    }
}
