package com.kuronami.musicdiscmaker.client;

import com.kuronami.musicdiscmaker.menu.AlbumMenu;
import com.kuronami.musicdiscmaker.menu.AlbumMenuLayout;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Inventory;
//? if >=26.1 {
import net.minecraft.client.gui.GuiGraphicsExtractor;
//?} else {
/*import net.minecraft.client.gui.GuiGraphics;
*///?}
//? if >=1.21.11 {
import net.minecraft.resources.Identifier;
//?} else {
/*import net.minecraft.resources.ResourceLocation;
*///?}

/**
 * Album (2段18枠) と Golden Album (6段54枠) の収納操作面。バニラのチェスト画面と同じく
 * generic_54 の上側を段数分だけ切り出し、下側にプレイヤーインベントリを描画する。
 * 背景はリソースパックから差し替えられる。
 */
public class AlbumScreen extends AbstractContainerScreen<AlbumMenu> {
    //? if >=1.21.11 {
    private static final Identifier BACKGROUND = Identifier.withDefaultNamespace("textures/gui/container/generic_54.png");
    //?} elif >=1.21 {
    /*private static final ResourceLocation BACKGROUND = ResourceLocation.withDefaultNamespace("textures/gui/container/generic_54.png");
    *///?} else {
    /*private static final ResourceLocation BACKGROUND = new ResourceLocation("minecraft", "textures/gui/container/generic_54.png");
    *///?}

    private boolean openedSoundPlayed;
    private boolean closedSoundPlayed;

    public AlbumScreen(AlbumMenu menu, Inventory inventory, Component title) {
        //? if >=26.1 {
        super(menu, inventory, title, AlbumMenuLayout.IMAGE_WIDTH, AlbumMenuLayout.imageHeight(menu.rows()));
        //?} else {
        /*super(menu, inventory, title);
        this.imageWidth = AlbumMenuLayout.IMAGE_WIDTH;
        this.imageHeight = AlbumMenuLayout.imageHeight(menu.rows());
        *///?}
        this.inventoryLabelY = AlbumMenuLayout.inventoryLabelY(menu.rows());
    }

    @Override
    protected void init() {
        super.init();
        // resize は同じ Screen に再度 init を掛けるため、初回だけに限定する。
        if (!openedSoundPlayed) {
            openedSoundPlayed = true;
            playBinderSound(SoundEvents.BUNDLE_INSERT);
        }
    }

    @Override
    public void removed() {
        // Esc・インベントリキー・サーバーによる終了を同じ経路で扱う。resize はここを通らない。
        if (openedSoundPlayed && !closedSoundPlayed) {
            closedSoundPlayed = true;
            playBinderSound(SoundEvents.BOOK_PUT);
        }
        super.removed();
    }

    /** 開く時は革袋、閉じる時は本を置く短いバニラ音を使う。 */
    private static void playBinderSound(SoundEvent sound) {
        //? if >=26.4 {
        /*Minecraft.getInstance().getSoundManager().play(
                SimpleSoundInstance.forUI(net.minecraft.core.Holder.direct(sound), 1.0F, 0.6F));
        *///?} else {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(sound, 1.0F, 0.6F));
        //?}
    }

    //? if >=26.4 {
    /*@Override
    public void extractBackground(GuiGraphicsExtractor graphics) {
        super.extractBackground(graphics);
        graphics.blit(GuiPipelineCompat.TEXTURED, BACKGROUND, leftPos, topPos, 0.0F, 0.0F,
                AlbumMenuLayout.IMAGE_WIDTH, topHeight(), 256, 256);
        graphics.blit(GuiPipelineCompat.TEXTURED, BACKGROUND, leftPos,
                topPos + topHeight(), 0.0F,
                AlbumMenuLayout.PLAYER_INVENTORY_TEXTURE_Y, AlbumMenuLayout.IMAGE_WIDTH,
                AlbumMenuLayout.PLAYER_INVENTORY_HEIGHT, 256, 256);
    }

    @Override
    protected void extractLabels(GuiGraphicsExtractor graphics) {
        graphics.text(font, visibleTitle(), titleLabelX, titleLabelY, 0xFF404040, false);
        graphics.text(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, 0xFF404040, false);
    }
    *///?} elif >=26.1 {
    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        super.extractBackground(graphics, mouseX, mouseY, partialTick);
        graphics.blit(GuiPipelineCompat.TEXTURED, BACKGROUND, leftPos, topPos, 0.0F, 0.0F,
                AlbumMenuLayout.IMAGE_WIDTH, topHeight(), 256, 256);
        graphics.blit(GuiPipelineCompat.TEXTURED, BACKGROUND, leftPos,
                topPos + topHeight(), 0.0F,
                AlbumMenuLayout.PLAYER_INVENTORY_TEXTURE_Y, AlbumMenuLayout.IMAGE_WIDTH,
                AlbumMenuLayout.PLAYER_INVENTORY_HEIGHT, 256, 256);
    }

    @Override
    protected void extractLabels(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        graphics.text(font, visibleTitle(), titleLabelX, titleLabelY, 0xFF404040, false);
        graphics.text(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, 0xFF404040, false);
    }
    //?} elif >=1.21.11 {
    /*@Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        graphics.blit(GuiPipelineCompat.TEXTURED, BACKGROUND, leftPos, topPos, 0.0F, 0.0F,
                AlbumMenuLayout.IMAGE_WIDTH, topHeight(), 256, 256);
        graphics.blit(GuiPipelineCompat.TEXTURED, BACKGROUND, leftPos,
                topPos + topHeight(), 0.0F,
                AlbumMenuLayout.PLAYER_INVENTORY_TEXTURE_Y, AlbumMenuLayout.IMAGE_WIDTH,
                AlbumMenuLayout.PLAYER_INVENTORY_HEIGHT, 256, 256);
    }
    *///?} else {
    /*@Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        GuiTextureBlit.blit(graphics, BACKGROUND, leftPos, topPos, 0.0F, 0.0F,
                AlbumMenuLayout.IMAGE_WIDTH, topHeight(), 256, 256);
        GuiTextureBlit.blit(graphics, BACKGROUND, leftPos, topPos + topHeight(), 0.0F,
                AlbumMenuLayout.PLAYER_INVENTORY_TEXTURE_Y, AlbumMenuLayout.IMAGE_WIDTH,
                AlbumMenuLayout.PLAYER_INVENTORY_HEIGHT, 256, 256);
    }
    *///?}

    //? if <26.1 {
    /*@Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        renderTooltip(graphics, mouseX, mouseY);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, visibleTitle(), titleLabelX, titleLabelY, 0xFF404040, false);
        graphics.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, 0xFF404040, false);
    }
    *///?}

    private int topHeight() {
        return AlbumMenuLayout.containerTopHeight(menu.rows());
    }

    private String visibleTitle() {
        final String text = title.getString();
        final int available = imageWidth - titleLabelX - 8;
        return font.width(text) <= available ? text : font.plainSubstrByWidth(text, available - font.width("…")) + "…";
    }
}
