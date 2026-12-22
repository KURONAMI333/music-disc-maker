package com.kuronami.musicdiscmaker.menu;

import net.minecraft.world.Container;
import net.minecraft.world.inventory.Slot;

/**
 * 26.4 で {@code Slot} のコンストラクタに {@code Slot.Section} が必須になった差を吸収する。
 * Section はバニラの画面レイアウトが枠を分類するために使う区分 (プレイヤー在庫/ホットバー/機械の枠)。
 */
final class SlotCompat {

    //? if >=26.4 {
    /*static Slot inventory(Container container, int slot, int x, int y) {
        return new Slot(container, slot, x, y, Slot.Section.INVENTORY);
    }

    static Slot hotbar(Container container, int slot, int x, int y) {
        return new Slot(container, slot, x, y, Slot.Section.HOTBAR);
    }

    static Slot container(Container container, int slot, int x, int y) {
        return new Slot(container, slot, x, y, Slot.Section.CONTAINER);
    }
    *///?} else {
    static Slot inventory(Container container, int slot, int x, int y) {
        return new Slot(container, slot, x, y);
    }

    static Slot hotbar(Container container, int slot, int x, int y) {
        return new Slot(container, slot, x, y);
    }

    static Slot container(Container container, int slot, int x, int y) {
        return new Slot(container, slot, x, y);
    }
    //?}

    private SlotCompat() {}
}
