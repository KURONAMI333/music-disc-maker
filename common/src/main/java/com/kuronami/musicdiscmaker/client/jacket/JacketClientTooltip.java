package com.kuronami.musicdiscmaker.client.jacket;

import net.minecraft.client.gui.Font;
//? if >=26.1 {
import net.minecraft.client.gui.GuiGraphicsExtractor;
//?} else {
/*import net.minecraft.client.gui.GuiGraphics;
*///?}
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.network.chat.Component;
//? if >=1.21.11 {
import com.kuronami.musicdiscmaker.client.GuiPipelineCompat;
//?} elif >=1.21.4 {
/*import net.minecraft.client.renderer.RenderType;
*///?} else {
//?}

/**
 * ツールチップにジャケット画像を描く {@link ClientTooltipComponent}。
 * {@link JacketCache} から準備できた texture を取り、アスペクト比を保って固定枠に収める。
 * 準備前・失敗時は 0 サイズ (領域を確保しない = 空箱が残らない fail-soft)。
 *
 * <p>26.1.2: 描画は {@link #extractImage} (旧 {@code renderImage} は廃止) で {@link GuiGraphicsExtractor}
 * に対して行う。サイズ確定は {@link #getWidth}/{@link #getHeight} (どちらも Font を取る)。
 */
public class JacketClientTooltip implements ClientTooltipComponent {

    /** 収める最大枠 (px)。64 では小さいという声 (HappyMeek、2026-10-09) で 96 に広げた。 */
    private static final int MAX = 96;
    /** テキストとの上下余白。 */
    private static final int PAD = 2;

    private final String url;
    private final Component name;

    public JacketClientTooltip(JacketTooltip tooltip) {
        this.url = tooltip.url();
        this.name = tooltip.name();
    }

    /** ツールチップ先頭行に出る盤の名前。 */
    public Component name() {
        return name;
    }

    private JacketCache.Jacket jacket() {
        return JacketCache.get(url);
    }

    private static boolean usable(JacketCache.Jacket j) {
        return j != null && j.width() > 0 && j.height() > 0;
    }

    /** 元サイズを MAX×MAX に収めた表示幅。 */
    private static int fittedWidth(JacketCache.Jacket j) {
        final double scale = Math.min((double) MAX / j.width(), (double) MAX / j.height());
        return Math.max(1, (int) Math.round(j.width() * scale));
    }

    /** 元サイズを MAX×MAX に収めた表示高さ。 */
    private static int fittedHeight(JacketCache.Jacket j) {
        final double scale = Math.min((double) MAX / j.width(), (double) MAX / j.height());
        return Math.max(1, (int) Math.round(j.height() * scale));
    }

    @Override
    //? if >=1.21.4 {
    public int getHeight(Font font) {
    //?} else {
    /*public int getHeight() {
    *///?}
        final JacketCache.Jacket j = jacket();
        return usable(j) ? fittedHeight(j) + PAD * 2 : 0;
    }

    @Override
    public int getWidth(Font font) {
        final JacketCache.Jacket j = jacket();
        return usable(j) ? fittedWidth(j) : 0;
    }

    @Override
    //? if >=26.1 {
    public void extractImage(Font font, int x, int y, int w, int h, GuiGraphicsExtractor graphics) {
    //?} elif >=1.21.4 {
    /*public void renderImage(Font font, int x, int y, int w, int h, GuiGraphics graphics) {
    *///?} else {
    /*public void renderImage(Font font, int x, int y, GuiGraphics g) {
    *///?}
        final JacketCache.Jacket j = jacket();
        if (!usable(j)) {
            return;
        }
        final int fitW = fittedWidth(j);
        final int fitH = fittedHeight(j);
        //? if >=1.21.11 {
        // 全体をアスペクト比維持で fitW×fitH の枠に縮小描画する (srcWidth/Height = 元寸法)。
        graphics.blit(GuiPipelineCompat.TEXTURED, j.texture(), x, y + PAD, 0.0F, 0.0F,
                fitW, fitH, j.width(), j.height(), j.width(), j.height());
        //?} elif >=1.21.4 {
        /*graphics.blit(RenderType::guiTextured, j.texture(), x, y + PAD,
                0.0F, 0.0F, fitW, fitH, j.width(), j.height(), j.width(), j.height());
        *///?} else {
        /*g.blit(j.texture(), x, y + PAD, fitW, fitH, 0.0F, 0.0F, j.width(), j.height(), j.width(), j.height());
        *///?}
    }
}
