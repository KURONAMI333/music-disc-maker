package com.kuronami.musicdiscmaker.client;

/**
 * GUI のテクスチャ描画に使うパイプライン定数の差を吸収する。
 * 26.4 で {@code GuiGraphicsExtractor} の blit 系が {@code RenderPipeline} から
 * {@code GuiPipeline} を取り、{@code RenderPipelines.GUI_TEXTURED} は {@code GuiPipeline.TEXTURED} に移った。
 * それ以前も 26.3 で型が renderpearl 版へ変わっており、定数の型名を帯ごとに書かずに済ませる。
 */
public final class GuiPipelineCompat {

    //? if >=26.4 {
    /*public static final net.minecraft.client.gui.GuiPipeline TEXTURED =
            net.minecraft.client.gui.GuiPipeline.TEXTURED;
    *///?} elif >=26.3 {
    /*public static final com.mojang.renderpearl.api.pipeline.RenderPipeline TEXTURED =
            net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED;
    *///?} elif >=1.21.11 {
    public static final com.mojang.blaze3d.pipeline.RenderPipeline TEXTURED =
            net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED;
    //?}

    private GuiPipelineCompat() {}
}
