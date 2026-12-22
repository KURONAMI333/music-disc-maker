package com.kuronami.musicdiscmaker.client;

import java.nio.file.Path;
import java.util.List;

//? if >=1.21.11 {
//?} else {

/*import org.lwjgl.glfw.GLFW;
*///?}

import com.kuronami.musicdiscmaker.MusicDiscMaker;
import com.kuronami.musicdiscmaker.client.audio.LocalAudioClient;
import com.kuronami.musicdiscmaker.lavaplayer.api.FailureReason;
import com.kuronami.musicdiscmaker.menu.MusicDiscMakerMenu;
import com.kuronami.musicdiscmaker.menu.MusicDiscMakerLayout;
import com.kuronami.musicdiscmaker.network.ResolveUrlPayload;
//? if >=1.21.11 {
//?} else {
/*import com.kuronami.musicdiscmaker.platform.Services;
*///?}

//? if >=26.1 {
import net.minecraft.client.gui.GuiGraphicsExtractor;
//?} else {
/*import net.minecraft.client.gui.GuiGraphics;
*///?}
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
//? if >=1.21.11 {
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.ChatFormatting;
//?} else {
//?}
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
//? if >=1.21.11 {
import net.minecraft.resources.Identifier;
//?} else {
/*import net.minecraft.resources.ResourceLocation;
*///?}
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Inventory;
//? if >=1.21.11 {
import com.kuronami.musicdiscmaker.platform.Services;
//?} else {
//?}

import net.minecraft.client.Minecraft;

/**
 * URL と空ディスクが揃うと自動で生成する。主経路は画面のスロット配置で示す。
 */
public class MusicDiscMakerScreen extends AbstractContainerScreen<MusicDiscMakerMenu> {

    //? if >=1.21.11 {
    private static final Identifier TEXTURE =
            Identifier.fromNamespaceAndPath(MusicDiscMaker.MODID, "textures/gui/music_disc_maker.png");
    private static final int TEXT = 0xFF404040;
    //?} elif >=1.21 {
    /*private static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath(MusicDiscMaker.MODID, "textures/gui/music_disc_maker.png");
    private static final int TEXT = 0x404040;
    *///?} else {
    /*private static final ResourceLocation TEXTURE =
            new ResourceLocation(MusicDiscMaker.MODID, "textures/gui/music_disc_maker.png");
    private static final int TEXT = 0x404040;
    *///?}
    // 取得失敗の理由を帯に出す時の文字色。
    //? if >=1.21.11 {
    // 出所: 正リポ mod-047 branding/b1-legibility (design review 却下後の候補シート「配置B・色4」)。
    private static final int ERROR = 0xFFB02020;
    //?} else {
    /*// 出所: branding/b1-legibility (design review 却下後の候補シート「配置B・色4」)。
    private static final int ERROR = 0xB02020;
    *///?}

    /**
     * 入力スロットが空の時に置く白紙の盤の影 (2026-11-02)。入れ方を文字で書かず、盤の形で示す。
     * バニラの鍛冶台と同じく、GUI の画像を空スロットへ重ねるだけなので、リソースパックがこの
     * パスを差し替えれば見た目を変えられる。
     */
    //? if >=1.21.11 {
    private static final Identifier EMPTY_DISC_SHADOW =
            Identifier.fromNamespaceAndPath(MusicDiscMaker.MODID,
                    "textures/gui/music_disc_maker/blank_disc_slot.png");
    //?} elif >=1.21 {
    /*private static final ResourceLocation EMPTY_DISC_SHADOW =
            ResourceLocation.fromNamespaceAndPath(MusicDiscMaker.MODID,
                    "textures/gui/music_disc_maker/blank_disc_slot.png");
    *///?} else {
    /*private static final ResourceLocation EMPTY_DISC_SHADOW =
            new ResourceLocation(MusicDiscMaker.MODID,
                    "textures/gui/music_disc_maker/blank_disc_slot.png");
    *///?}

    private EditBox urlField;
    private IconButton pasteButton;
    private IconButton folderButton;
    private IconButton clearButton;
    /** clearButton のツールチップを最後に作った種別。同じ間は毎 tick 作り直さない。 */
    private boolean clearTooltipSnapValid;
    private boolean clearTooltipCancel;
    private boolean urlWasFocused;
    /** 取込中のファイル名を URL 欄へ出している間は、欄の文字を URL として送らない。 */
    private boolean localNameShown;
    private String localName = "";
    private String lastSentUrl = "";
    /**
     * URL 欄に出している出力の盤の曲名。{@code null} なら URL 欄として使っている。作った盤を取り出す前は
     * 欄に曲名を出し、そこで付け直せる (2026-10-10 本人要望)。
     */
    private String shownTitle;
    /** 送った曲名と、サーバーからの反映を待つ期限 (ms)。拒否された時に欄を実際の曲名へ戻す。 */
    private String pendingName;
    private long pendingUntilMs;
    /** 送った URL がサーバーに届いたと分かるまで欄を巻き戻さないための印 (送信時の出力の曲名と期限)。 */
    private String awaitingUrl;
    private String awaitingOutput;
    private long awaitingUntilMs;
    private static final long CONFIRM_WAIT_MS = 3_000L;
    private static final java.util.regex.Pattern BARE_URL =
            java.util.regex.Pattern.compile("^([a-z0-9-]+\\.)+[a-z]{2,}(:\\d+)?/\\S*$");
    /** ytsearch: / scsearch: などの検索。「Research: X」のような曲名は拾わない。 */
    private static final java.util.regex.Pattern SEARCH =
            java.util.regex.Pattern.compile("^[a-z]{2,5}search:\\S");

    public MusicDiscMakerScreen(MusicDiscMakerMenu menu, Inventory playerInventory, Component title) {
        //? if >=26.1 {
        //?} else {
        /*super(menu, playerInventory, title);
        this.imageWidth = MusicDiscMakerLayout.PANEL_WIDTH;
        *///?}
        // 持ち物ラベルはバニラ標準式 (H-94)、在庫スロットとホットバーはこの画面が元から持って
        // いる間隔のまま +16 する (MusicDiscMakerMenu 側の addSlot と必ず一致させる)。
        //? if >=26.1 {
        super(menu, playerInventory, title,
                MusicDiscMakerLayout.PANEL_WIDTH, MusicDiscMakerLayout.PANEL_HEIGHT);
        //?} else {
        /*this.imageHeight = MusicDiscMakerLayout.PANEL_HEIGHT;
        *///?}
        this.inventoryLabelX = MusicDiscMakerLayout.INVENTORY_X;
        this.inventoryLabelY = MusicDiscMakerLayout.INVENTORY_LABEL_Y;
    }

    @Override
    protected void init() {
        super.init();
        // リサイズ/F11 では同一インスタンスへ init が再実行されウィジェットが作り直される。
        // スナップショットを残すと新しい clearButton へツールチップが付け直されない。
        clearTooltipSnapValid = false;
        this.urlField = new EditBox(this.font, leftPos + MusicDiscMakerLayout.URL_X,
                topPos + MusicDiscMakerLayout.URL_Y, MusicDiscMakerLayout.URL_W,
                MusicDiscMakerLayout.URL_H,
                Component.translatable("gui.music_disc_maker.url_placeholder"));
        this.urlField.setMaxLength(2048);
        this.urlField.setBordered(false);
        // 取込中はファイル名を出すため欄を編集不可にする。既定の編集不可色 (0x707070) は影と
        // 重なって潰れるので、編集できる時と同じ文字色で描く (2026-11-02 本人の実画面指摘)。
        // 値は EditBox 自身の既定色を使う (1.21.4 以前は 0xE0E0E0、1.21.11 以降は 0xFFE0E0E0 と
        // ARGB の持ち方が違うため、直書きせず各版の定数に合わせる)。
        this.urlField.setTextColorUneditable(EditBox.DEFAULT_TEXT_COLOR);
        //? if >=1.21.11 {
        // 26.1: EditBox の hint 既定色が DARK_GRAY になり濃く見えるので、従来の薄いグレーを明示する。
        this.urlField.setHint(Component.translatable("gui.music_disc_maker.url_placeholder")
                .withStyle(ChatFormatting.GRAY));
        //?} else {
        /*this.urlField.setHint(Component.translatable("gui.music_disc_maker.url_placeholder"));
        *///?}
        this.urlField.setValue(menu.getBlockEntity().getCurrentUrl());
        this.urlField.setEditable(!LocalAudioClient.uploading());
        this.lastSentUrl = this.urlField.getValue();
        this.shownTitle = null; // 画面サイズの変更で欄を作り直した時も、次の tick で曲名を入れ直す
        this.localNameShown = false; // 取込中なら次の tick で新しい欄へファイル名を入れ直す
        this.localName = "";
        // 1 文字ごとに自動コミットすると部分 URL の解決失敗が GUI で点滅するので行わない。
        // コミット契機 = Enter / フォーカス喪失 / PASTE / CLEAR / GUI を閉じる時。
        addRenderableWidget(this.urlField);
        // URL 欄の右上に小さな3ボタン。左から 貼り付け / ファイル選択 / 消去+転送取消。
        this.pasteButton = new IconButton(leftPos + MusicDiscMakerLayout.TOOL_PASTE_X,
                topPos + MusicDiscMakerLayout.TOOL_Y,
                Component.translatable("gui.music_disc_maker.paste"),
                "textures/gui/music_disc_maker/paste.png", () -> pasteFromClipboard());
        this.pasteButton.setTooltip(Tooltip.create(Component.translatable("gui.music_disc_maker.paste")));
        addRenderableWidget(this.pasteButton);
        this.folderButton = new IconButton(leftPos + MusicDiscMakerLayout.TOOL_FOLDER_X,
                topPos + MusicDiscMakerLayout.TOOL_Y,
                Component.translatable("gui.music_disc_maker.local.select"),
                "textures/gui/music_disc_maker/folder.png", () -> {
                    if (clearForLocalImport()) LocalAudioClient.select(menu);
                });
        this.folderButton.setTooltip(Tooltip.create(Component.translatable("gui.music_disc_maker.local.select")));
        addRenderableWidget(this.folderButton);
        this.clearButton = new IconButton(leftPos + MusicDiscMakerLayout.TOOL_CLEAR_X,
                topPos + MusicDiscMakerLayout.TOOL_Y,
                Component.translatable("gui.music_disc_maker.clear"),
                "textures/gui/music_disc_maker/clear.png", () -> {
                    LocalAudioClient.cancel(menu);
                    clearUrl();
                });
        addRenderableWidget(this.clearButton);
    }

    /**
     * ローカル取込の直前に URL 欄を空へ戻す (フォルダのボタンと画面へのドロップで共通)。
     * 取込中は欄を触らず {@code false} を返す — 取込を重ねない。
     *
     * @return 取込を始めてよいなら {@code true}
     */
    private boolean clearForLocalImport() {
        if (LocalAudioClient.uploading()) return false;
        leaveRename();
        urlField.setValue("");
        commitUrl();
        return true;
    }

    /**
     * 画面へ音声ファイルをドロップした時の取込。OS のファイル選択画面を開かない経路で、
     * リソースパック画面と同じ {@code Screen#onFilesDrop} (GLFW のドロップ通知) を使うので、
     * ダイアログ実装の無い Linux でも全 OS と同じように働く。
     */
    @Override
    public void onFilesDrop(List<Path> dropped) {
        // 取り込める物が無いドロップ (フォルダだけ等) では、入っている URL を消さない。
        final String selected = LocalAudioClient.droppedFile(dropped);
        if (selected != null && clearForLocalImport()) LocalAudioClient.selectDropped(menu, selected);
    }

    private static boolean clipboardIsUrl() {
        final String clip = Minecraft.getInstance().keyboardHandler.getClipboard();
        return clip != null && looksLikeUrl(clip.strip());
    }

    private void pasteFromClipboard() {
        if (LocalAudioClient.uploading()) return;
        final String clip = Minecraft.getInstance().keyboardHandler.getClipboard();
        if (clip == null || clip.isBlank()) {
            return;
        }
        // 貼り付けは常に URL として扱う (曲名の付け直し中でも、次の盤の URL を入れる操作)。
        leaveRename();
        urlField.setValue(clip.trim());
        commitUrl();
    }

    private void clearUrl() {
        urlField.setFocused(false);
        urlWasFocused = false; // 書きかけの曲名を確定しない
        if (shownTitle != null) {
            // 取り出す前の盤がある時の × は、その盤を取りやめて空のディスクに戻す (2026-10-10 本人要望)。
            urlField.setValue(shownTitle);
            if (!com.kuronami.musicdiscmaker.client.audio.ClientPlaybackHandler.isProtocolMismatch()) {
                // 出力枠の盤の今の曲名 (付け直しの反映待ちでも、反映されるまでは元の曲名のまま)。
                Services.NETWORK.sendToServer(new com.kuronami.musicdiscmaker.network.CancelDiscPayload(
                        menu.getBlockEntity().getBlockPos(), rawOutputTitle() != null ? rawOutputTitle() : shownTitle));
            }
            return;
        }
        urlField.setValue("");
        commitUrl();
    }

    /** 出力枠にある作ったばかりの盤の曲名。付け直せる盤が無ければ {@code null}。 */
    private String outputTitle() {
        // 送った URL がまだサーバーに残っている間 (次の盤の取得待ち) は URL 欄のまま。
        if (!menu.getBlockEntity().getCurrentUrl().isEmpty() || !lastSentUrl.isEmpty()
                || LocalAudioClient.uploading()) {
            return null;
        }
        return rawOutputTitle();
    }

    /** 出力枠の盤の曲名 (URL 欄の状態を問わない)。盤が無ければ {@code null}。 */
    private String rawOutputTitle() {
        final net.minecraft.world.item.ItemStack output =
                menu.getSlot(com.kuronami.musicdiscmaker.block.MusicDiscMakerBlockEntity.SLOT_OUTPUT).getItem();
        if (!output.is(com.kuronami.musicdiscmaker.register.ModItems.CUSTOM_MUSIC_DISC.get())) {
            return null;
        }
        final com.kuronami.musicdiscmaker.component.CustomTrackData track =
                com.kuronami.musicdiscmaker.item.CustomMusicDiscItem.getTrack(output);
        return track == null || track.isEmpty() ? null : track.title();
    }

    /** 曲名の付け直しをやめて URL 欄に戻す (欄の文字は呼び出し側が入れる)。 */
    private void leaveRename() {
        if (shownTitle != null) {
            shownTitle = null;
            urlField.setValue("");
        }
    }

    /** 欄の内容を確定する。付け直し中は曲名の変更、それ以外は URL のコミット。 */
    private void commitField() {
        if (LocalAudioClient.uploading()) {
            // 取込中は欄がファイル名の表示専用。URL として送らない。
            urlField.setFocused(false);
            return;
        }
        if (shownTitle == null) {
            commitUrl();
            return;
        }
        String name = urlField.getValue().strip();
        if (looksLikeUrl(name)) {
            // 付け直し中の欄へ Ctrl+V などで次の盤の URL を入れた時は、曲名ではなく URL として送る。
            shownTitle = null;
            urlField.setValue(name);
            commitUrl();
            return;
        }
        if (name.isEmpty() || name.equals(shownTitle)) {
            urlField.setValue(shownTitle);
            return;
        }
        final int max = com.kuronami.musicdiscmaker.network.RenameDiscPayload.MAX_TITLE;
        if (name.length() > max) {
            // 上限を超えると送信側で例外になり、マルチでは切断される。サロゲート対は切らない。
            final int end = Character.isHighSurrogate(name.charAt(max - 1)) ? max - 1 : max;
            name = name.substring(0, end);
        }
        if (!com.kuronami.musicdiscmaker.client.audio.ClientPlaybackHandler.isProtocolMismatch()) {
            // 元の曲名を添え、その間に盤が入れ替わっていたらサーバーは付け直さない。
            Services.NETWORK.sendToServer(new com.kuronami.musicdiscmaker.network.RenameDiscPayload(
                    menu.getBlockEntity().getBlockPos(), pendingName != null ? pendingName : shownTitle, name));
            urlField.setValue(name);
            pendingName = name;
            pendingUntilMs = System.currentTimeMillis() + CONFIRM_WAIT_MS;
        }
    }

    /**
     * 曲名ではなく URL として扱う入力か。スキーム付き・www. 始まり・検索 (ytsearch: 等) と、
     * スキームを省いた小文字の「ホスト名.tld/パス」(youtu.be/… など、UrlGuard が https とみなす形)。
     * 「Mr.Children/HANABI」「Vol.2/3」のような曲名は曲名のまま。
     */
    private static boolean looksLikeUrl(String value) {
        return value.contains("://") || value.startsWith("www.")
                || SEARCH.matcher(value).find()
                || BARE_URL.matcher(value).matches();
    }

    /** URL をサーバへコミット (URL + 空ディスクが揃えば server が自動生成)。同じ URL は再送しない。 */
    private void commitUrl() {
        if (LocalAudioClient.uploading()) {
            return; // 取込中の欄はファイル名の表示専用
        }
        if (com.kuronami.musicdiscmaker.client.audio.ClientPlaybackHandler.isProtocolMismatch()) {
            return; // B5/C12: 版不一致で client 機能を無効化中
        }
        if (shownTitle != null) {
            return; // 欄は曲名を出している。URL として送らない
        }
        final String url = urlField.getValue().trim();
        if (url.equals(lastSentUrl)) {
            return;
        }
        LocalAudioClient.cancel(menu);
        lastSentUrl = url;
        Services.NETWORK.sendToServer(new ResolveUrlPayload(menu.getBlockEntity().getBlockPos(), url));
        if (url.isEmpty()) {
            awaitingUrl = null;
        } else {
            awaitingUrl = url;
            awaitingOutput = rawOutputTitle();
            awaitingUntilMs = System.currentTimeMillis() + CONFIRM_WAIT_MS;
        }
    }

    /**
     * サーバーの close・ブロック破壊・距離切れ・死亡など onClose を通らない閉じ方でも、保持した取込を片付ける。
     * menu を開いたまま画面だけが替わる場合 (JEI・EMI のレシピ画面) は取り消さない。
     */
    @Override
    public void removed() {
        try {
            LocalAudioClient.screenRemoved(menu);
        } finally {
            super.removed(); // 取消が失敗しても画面の後始末は必ず進める
        }
    }

    @Override
    public void onClose() {
        commitField(); // 入力したまま閉じた URL・曲名を取りこぼさない
        LocalAudioClient.cancel(menu);
        super.onClose();
    }

    /**
     * 1.21.11 の {@code AbstractContainerScreen#render} は {@code renderTooltip} を呼ばないので、
     * サブクラス側で明示的に呼ぶ (呼ばないとスロットのアイテムにホバーしても何も出ない)。
     */
    @Override
    //? if >=26.4 {
    /*public void extractBackground(GuiGraphicsExtractor graphics) {
        super.extractBackground(graphics);
        graphics.blit(GuiPipelineCompat.TEXTURED, TEXTURE, leftPos, topPos,
                0.0F, 0.0F, imageWidth, imageHeight, 256, 256);
        // 在庫帯はバニラの generic_54 slice を外枠 (左右3px・下3px) と右下の斜めの角だけ除いて重畳する。
        // スロット起点 (8,98) に slice 内セル (8,140) が一致する配置 (バニラと同じ幅 176)。
        VanillaPlayerInventoryBackground.draw(graphics, leftPos + 3, topPos + 84,
                3.0F, 126.0F, 170, 92);
    *///?} elif >=26.1 {
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        super.extractBackground(graphics, mouseX, mouseY, partialTick);
        graphics.blit(GuiPipelineCompat.TEXTURED, TEXTURE, leftPos, topPos,
                0.0F, 0.0F, imageWidth, imageHeight, 256, 256);
        // 在庫帯はバニラの generic_54 slice を外枠 (左右3px・下3px) と右下の斜めの角だけ除いて重畳する。
        // スロット起点 (8,98) に slice 内セル (8,140) が一致する配置 (バニラと同じ幅 176)。
        VanillaPlayerInventoryBackground.draw(graphics, leftPos + 3, topPos + 84,
                3.0F, 126.0F, 170, 92);
    //?} elif >=1.21.11 {
    /*public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        renderTooltip(g, mouseX, mouseY);
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        g.blit(GuiPipelineCompat.TEXTURED, TEXTURE, leftPos, topPos,
                0.0F, 0.0F, imageWidth, imageHeight, 256, 256);
        VanillaPlayerInventoryBackground.draw(g, leftPos + 3, topPos + 84,
                3.0F, 126.0F, 170, 92);
    *///?} else {
    /*protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        GuiTextureBlit.blit(g, TEXTURE, leftPos, topPos, 0.0F, 0.0F, imageWidth, imageHeight, 256, 256);
        VanillaPlayerInventoryBackground.draw(g, leftPos + 3, topPos + 84,
                3.0F, 126.0F, 170, 92);
    *///?}
        // 入力スロットが空の間は、白紙の盤の影を置く。入れ方を文字で案内しない代わりに、
        // ここへ何を入れるかを形で示す (2026-11-02)。
        if (menu.getSlot(com.kuronami.musicdiscmaker.block.MusicDiscMakerBlockEntity.SLOT_INPUT)
                .getItem().isEmpty()) {
            final int ghostX = leftPos + MusicDiscMakerLayout.INPUT_X;
            final int ghostY = topPos + MusicDiscMakerLayout.INPUT_Y;
            //? if >=26.1 {
            graphics.blit(GuiPipelineCompat.TEXTURED, EMPTY_DISC_SHADOW, ghostX, ghostY,
                    0.0F, 0.0F, 16, 16, 16, 16);
            //?} elif >=1.21.11 {
            /*g.blit(GuiPipelineCompat.TEXTURED, EMPTY_DISC_SHADOW, ghostX, ghostY,
                    0.0F, 0.0F, 16, 16, 16, 16);
            *///?} else {
            /*GuiTextureBlit.blit(g, EMPTY_DISC_SHADOW, ghostX, ghostY,
                    0.0F, 0.0F, 16, 16, 16, 16);
            *///?}
        }
    }

    // 取得中スピナー: 4 分の 1 回転を 120ms ごとに進める点棒。
    private static final String[] SPINNER = {"|", "/", "-", "\\"};

    @Override
    //? if >=26.4 {
    /*protected void extractLabels(GuiGraphicsExtractor graphics) {
        super.extractLabels(graphics); // title + Inventory ラベル (矢印はテクスチャ側)
    *///?} elif >=26.1 {
    protected void extractLabels(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        super.extractLabels(graphics, mouseX, mouseY); // title + Inventory ラベル (矢印はテクスチャ側)
    //?} elif >=1.21.11 {
    /*protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        super.renderLabels(graphics, mouseX, mouseY); // title + Inventory ラベル (矢印はテクスチャ側)
    *///?} else {
    /*protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        super.renderLabels(g, mouseX, mouseY); // title + Inventory ラベル (矢印はテクスチャ側)
    *///?}
        // ローカル取込の状態・URL の取得失敗の理由 (無ければ取得中表示) は入出力の下の帯へ。最大2行で折り返す。
        // 失敗の理由は印やホバーに隠さず、ここに文で出す (2026-11-02 本人「”！”マークなんて無くね？それは俺が以前却下した機能のはず」)。
        final List<FormattedCharSequence> statusLines = statusLines();
        final int statusY = statusLines.size() > 1
                ? MusicDiscMakerLayout.STATUS_TWO_LINE_Y : MusicDiscMakerLayout.STATUS_Y;
        // 帯の文はすべて矢印の下に中央揃え (URL の取得中は 2026-10-10、ローカル取込の状態と失敗の理由も
        // 2026-11-03 本人「真ん中に統一すべき」)。行ごとに自分の幅で揃える。URL の取得中だけは
        // 回る記号で幅が変わって揺れないよう、記号を除いた文の幅で位置を決める。
        final boolean fetching = !LocalAudioClient.hasStatus() && !showingFailure()
                && menu.getBlockEntity().isResolving();
        final int fetchingX = MusicDiscMakerLayout.ARROW_CENTER_X
                - font.width(Component.translatable("gui.music_disc_maker.fetching")) / 2;
        for (int i = 0; i < statusLines.size(); i++) {
            final int statusX = fetching ? fetchingX
                    : MusicDiscMakerLayout.ARROW_CENTER_X - font.width(statusLines.get(i)) / 2;
            //? if >=26.1 {
            graphics.text(font, statusLines.get(i), statusX, statusY + i * font.lineHeight,
                    showingFailure() ? ERROR : TEXT, false);
            //?} elif >=1.21.11 {
            /*graphics.drawString(font, statusLines.get(i), statusX,
                    statusY + i * font.lineHeight, showingFailure() ? ERROR : TEXT, false);
            *///?} else {
            /*g.drawString(font, statusLines.get(i), statusX,
                    statusY + i * font.lineHeight, showingFailure() ? ERROR : TEXT, false);
            *///?}
        }
    }

    private static final Component ELLIPSIS = Component.literal("…");

    /** 帯に出す文。ローカル取込の状態が優先で、無ければ URL の取得中表示。どちらも無ければ {@code null}。 */
    private Component statusMessage() {
        if (LocalAudioClient.hasStatus()) {
            return LocalAudioClient.status();
        }
        if (showingFailure()) {
            return failedMessage(menu.getBlockEntity().getFailureReason());
        }
        if (menu.getBlockEntity().isResolving()) {
            final String spin = SPINNER[(int) ((System.currentTimeMillis() / 120L) % SPINNER.length)];
            return Component.translatable("gui.music_disc_maker.fetching").copy().append(" " + spin);
        }
        return null;
    }

    /** URL の取得に失敗して、ローカル取込の状態も出ていない時。帯に理由を赤で出す。 */
    private boolean showingFailure() {
        return !LocalAudioClient.hasStatus() && menu.getBlockEntity().isResolveFailed()
                && !menu.getBlockEntity().isResolving();
    }

    private List<FormattedText> statusParts() {
        final Component status = statusMessage();
        return status == null ? List.of()
                : font.getSplitter().splitLines(status, MusicDiscMakerLayout.STATUS_MAX_W, Style.EMPTY);
    }

    /** 帯に描く行。2 行に収まらない文 (長いファイル名など) は 2 行目の末尾を「…」にし、ホバーで全文を出す。 */
    private List<FormattedCharSequence> statusLines() {
        final List<FormattedText> parts = statusParts();
        final Language language = Language.getInstance();
        if (parts.size() <= MusicDiscMakerLayout.STATUS_MAX_LINES) {
            return parts.stream().map(language::getVisualOrder).toList();
        }
        final FormattedText cut = FormattedText.composite(font.substrByWidth(parts.get(1),
                MusicDiscMakerLayout.STATUS_MAX_W - font.width(ELLIPSIS)), ELLIPSIS);
        return List.of(language.getVisualOrder(parts.get(0)), language.getVisualOrder(cut));
    }

    private boolean statusOverflows() {
        return statusParts().size() > MusicDiscMakerLayout.STATUS_MAX_LINES;
    }

    private boolean overStatus(int mouseX, int mouseY) {
        // 帯の文は矢印の下に中央揃えなので、ホバーの範囲も同じ中心から最大幅ぶん取る。
        final int left = leftPos + MusicDiscMakerLayout.ARROW_CENTER_X - MusicDiscMakerLayout.STATUS_MAX_W / 2;
        final int top = topPos + MusicDiscMakerLayout.STATUS_TWO_LINE_Y;
        return mouseX >= left && mouseX < left + MusicDiscMakerLayout.STATUS_MAX_W
                && mouseY >= top && mouseY < top + font.lineHeight * MusicDiscMakerLayout.STATUS_MAX_LINES;
    }

    /**
     * 失敗理由に対応する翻訳キーの文。未知は汎用の「取得失敗」。
     *
     * <p>対応表は {@link FailureReason#guiKey()} が持つ。ここに switch を戻さないこと —
     * 画面側に置くと {@code default} が要り、理由を 1 つ増やした時に黙って汎用の文面へ落ちる
     * (実際 {@code SOURCE_REFUSED} が汎用の「取得失敗」に落ちていた)。
     */
    private Component failedMessage(FailureReason reason) {
        return Component.translatable((reason == null ? FailureReason.UNKNOWN : reason).guiKey());
    }

    //? if >=26.4 {
    /*/^* 帯の文が 2 行に収まらない時、帯へホバーすると全文を予約する (26.4 は extractTooltip が無い)。 ^/
    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        super.extractRenderState(graphics);
        final int mouseX = (int) minecraft.mouseHandler.getScaledXPos(minecraft.getWindow());
        final int mouseY = (int) minecraft.mouseHandler.getScaledYPos(minecraft.getWindow());
    *///?} elif >=26.1 {
    /**
     * 帯の文が 2 行に収まらない時、帯へホバーすると全文を予約する。
     */
    @Override
    protected void extractTooltip(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        super.extractTooltip(graphics, mouseX, mouseY);
    //?} elif >=1.21.11 {
    /*/^*
     * 帯の文が 2 行に収まらない時、帯へホバーすると全文を描く。hover ツールチップのフックは
     * renderTooltip。
     ^/
    @Override
    protected void renderTooltip(GuiGraphics graphics, int mouseX, int mouseY) {
        super.renderTooltip(graphics, mouseX, mouseY);
    *///?} else {
    /*/^*
     * 失敗理由の文 (帯に出すものと同じ)。
     ^/
    private Component failedTooltip(FailureReason reason) {
        return failedMessage(reason);
    }

    /^*
     * 帯の文が 2 行に収まらない時、帯の上にマウスがあれば全文を描く (screen 座標で判定)。
     ^/
    private void renderFailedTooltip(GuiGraphics g, int mouseX, int mouseY) {
    *///?}
        if (statusOverflows() && overStatus(mouseX, mouseY)) {
            //? if >=1.21.11 {
            graphics.setTooltipForNextFrame(font.split(statusMessage(), 200), mouseX, mouseY);
            //?} else {
            /*g.renderTooltip(font, font.split(statusMessage(), 200), mouseX, mouseY);
            *///?}
            return;
        }
    }

    @Override
    //? if >=1.21.11 {
    public boolean keyPressed(KeyEvent event) {
        if (event.isEscape()) {
    //?} else {
    /*public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
    *///?}
            this.onClose();
            return true;
        }
        //? if >=1.21.11 {
        if (event.isConfirmation() && urlField.isFocused()) {
        //?} else {
        /*if ((keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) && urlField.isFocused()) {
        *///?}
            commitField();
            urlField.setFocused(false);
            urlWasFocused = false; // 次の tick のフォーカス喪失で同じ内容を二重に確定しない
            return true;
        }
        // 曲名を出している欄へ URL を貼った時は、曲名に足さずに次の盤の URL として扱う。
        //? if >=1.21.11 {
        if (shownTitle != null && urlField.isFocused() && event.isPaste() && clipboardIsUrl()) {
        //?} else {
        /*if (shownTitle != null && urlField.isFocused()
                && net.minecraft.client.gui.screens.Screen.isPaste(keyCode) && clipboardIsUrl()) {
        *///?}
            urlField.setFocused(false);
            urlWasFocused = false;
            pasteFromClipboard();
            return true;
        }
        //? if >=1.21.11 {
        if (this.urlField.keyPressed(event) || this.urlField.canConsumeInput()) {
        //?} else {
        /*if (this.urlField.keyPressed(keyCode, scanCode, modifiers) || this.urlField.canConsumeInput()) {
        *///?}
            return true;
        }
        //? if >=1.21.11 {
        return super.keyPressed(event);
        //?} else {
        /*return super.keyPressed(keyCode, scanCode, modifiers);
        *///?}
    }

    @Override
    //? if >=1.21.11 {
    public boolean charTyped(CharacterEvent event) {
    //?} else {
    /*public boolean charTyped(char codePoint, int modifiers) {
    *///?}
        if (this.urlField.canConsumeInput()) {
            //? if >=1.21.11 {
            return this.urlField.charTyped(event);
            //?} else {
            /*return this.urlField.charTyped(codePoint, modifiers);
            *///?}
        }
        //? if >=1.21.11 {
        return super.charTyped(event);
        //?} else {
        /*return super.charTyped(codePoint, modifiers);
        *///?}
    }

    @Override
    //? if >=1.21.11 {
    protected void containerTick() {
        super.containerTick();
    //?} else {
    /*public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
    *///?}
        // server の回線で解決できなかった時だけ、この client の回線で引き直す (焼く前に server が検める)。
        ClientTrackFallback.maybeResolve(menu.getBlockEntity());
        LocalAudioClient.tick(menu);
        final String serverUrl = menu.getBlockEntity().getCurrentUrl();
        final boolean localUpload = LocalAudioClient.uploading();
        // 取込中はファイル選択・貼り付けを止め、左上の欄はファイル名の表示専用にする。
        pasteButton.active = !localUpload;
        folderButton.active = !localUpload;
        if (localUpload) {
            final String name = LocalAudioClient.currentName();
            // 名前が空でも「取込中に欄を表示専用にした」ことを覚え、終了時に必ず編集可へ戻す。
            localNameShown = true;
            urlField.setEditable(false);
            if (urlField.isFocused()) urlField.setFocused(false);
            if (!name.isEmpty() && !name.equals(localName)) {
                localName = name;
                urlField.setValue(name);
                urlField.setCursorPosition(0);
                urlField.setHighlightPos(0);
            }
        } else if (localNameShown) {
            localNameShown = false;
            localName = "";
            urlField.setEditable(true);
            // 盤ができていなければ、表示専用にしていたファイル名を消して URL 欄へ戻す。
            if (outputTitle() == null && shownTitle == null) {
                urlField.setValue(serverUrl);
                lastSentUrl = serverUrl;
            }
        }
        // × は進行中だけ「取消」、それ以外は「消去」。種別が変わった時だけツールチップを作り直す。
        final boolean clearCancel = localUpload || shownTitle != null;
        if (!clearTooltipSnapValid || clearTooltipCancel != clearCancel) {
            clearTooltipSnapValid = true;
            clearTooltipCancel = clearCancel;
            clearButton.setTooltip(Tooltip.create(Component.translatable(
                    clearCancel ? "gui.music_disc_maker.local.cancel" : "gui.music_disc_maker.clear")));
        }
        final boolean focused = urlField.isFocused();
        if (urlWasFocused && !focused) {
            commitField(); // フォーカスを外した瞬間に URL (付け直し中は曲名) をコミット
        }
        urlWasFocused = focused;

        final long now = System.currentTimeMillis();
        if (awaitingUrl != null && (serverUrl.equals(awaitingUrl) || now > awaitingUntilMs
                || !java.util.Objects.equals(rawOutputTitle(), awaitingOutput))) {
            awaitingUrl = null; // サーバーが URL を受け取った (または盤ができた)
        }
        if (pendingName != null && now > pendingUntilMs) {
            // 付け直しが反映されなかった (拒否・盤の入れ替わり)。欄を実際の曲名へ戻す。
            pendingName = null;
            if (!focused && shownTitle != null) urlField.setValue(shownTitle);
        }
        if (!focused && !localNameShown && awaitingUrl == null) {
            // サーバーが URL をクリアした (ディスク生成後のニュートラル化) ら、欄も空に戻す。
            // 盤の生成と URL のクリアは同じ同期で届くので、曲名を出す判断より先に済ませる。
            if (!serverUrl.equals(lastSentUrl)) {
                leaveRename();
                lastSentUrl = serverUrl; // 先に更新 → 以後の commitUrl が dedup で再送しない
                urlField.setValue(serverUrl);
            }
            // 作った盤が出力枠にある間は、欄に曲名を出して付け直せるようにする。取り出したら URL 欄へ戻す。
            final String title = outputTitle();
            if (title != null && !title.equals(shownTitle)) {
                shownTitle = title;
                pendingName = null;
                urlField.setValue(title);
                urlField.setCursorPosition(0);
                urlField.setHighlightPos(0);
            } else if (title == null && shownTitle != null) {
                leaveRename();
            }
        }
        //? if >=1.21.11 {
        //?} else {

        /*super.render(g, mouseX, mouseY, partialTick);
        renderTooltip(g, mouseX, mouseY);
        renderFailedTooltip(g, mouseX, mouseY);
        *///?}
    }

    /** URL 欄右上の小ボタン。バニラのボタンの面の中央へ16px図を1枚だけ描く。 */
    private static final class IconButton extends AbstractButton {

        private final String icon;
        private final Runnable action;

        IconButton(int x, int y, Component narration, String icon, Runnable action) {
            super(x, y, MusicDiscMakerLayout.TOOL_SIZE, MusicDiscMakerLayout.TOOL_SIZE, narration);
            this.icon = icon;
            this.action = action;
        }

        @Override
        //? if >=1.21.11 {
        public void onPress(InputWithModifiers input) {
            action.run();
        //?} else {
        /*public void onPress() {
            action.run();
        *///?}
        }

        private boolean hasVisibleKeyboardFocus() {
            // マウスで押した後も focus は残る。枠はキーボードで選んだ時だけ出す（バニラの最後の入力で判定）。
            return isFocused() && net.minecraft.client.Minecraft.getInstance().getLastInputType().isKeyboard();
        }

        @Override
        //? if >=26.4 {
        /*protected void extractContents(GuiGraphicsExtractor graphics) {
        *///?} elif >=26.1 {
        protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        //?} elif >=1.21.11 {
        /*protected void renderContents(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        *///?} else {
        /*protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        *///?}
            // 面はバニラのボタンそのもの (3.0.5 の「貼り付け」「消去」と同じ見た目)。図は白に影で、
            // バニラのボタンの文字と同じ描き方 (影は図の PNG に焼いてある)。
            final boolean lit = isHovered() || hasVisibleKeyboardFocus();
            final String sprite = !active ? "widget/button_disabled" : lit ? "widget/button_highlighted" : "widget/button";
            //? if >=1.21.11 {
            graphics.blitSprite(GuiPipelineCompat.TEXTURED, Identifier.withDefaultNamespace(sprite),
                    getX(), getY(), width, height, net.minecraft.util.ARGB.white(this.alpha));
            //?} elif >=1.21.2 {
            /*graphics.blitSprite(net.minecraft.client.renderer.RenderType::guiTextured,
                    ResourceLocation.withDefaultNamespace(sprite), getX(), getY(), width, height);
            *///?} elif >=1.21 {
            /*com.mojang.blaze3d.systems.RenderSystem.enableBlend();
            graphics.blitSprite(ResourceLocation.withDefaultNamespace(sprite), getX(), getY(), width, height);
            *///?} else {
            /*com.mojang.blaze3d.systems.RenderSystem.enableBlend();
            graphics.blitNineSliced(WIDGETS_LOCATION, getX(), getY(), width, height, 20, 4, 200, 20, 0,
                    46 + (!active ? 0 : lit ? 2 : 1) * 20);
            *///?}
            final int iconSize = 16;
            final int iconX = getX() + (width - iconSize) / 2;
            final int iconY = getY() + (height - iconSize) / 2;
            //? if >=1.21.11 {
            graphics.blit(GuiPipelineCompat.TEXTURED,
                    Identifier.fromNamespaceAndPath(MusicDiscMaker.MODID, icon),
                    iconX, iconY, 0.0F, 0.0F, iconSize, iconSize, iconSize, iconSize);
            //?} elif >=1.21 {
            /*GuiTextureBlit.blit(graphics, ResourceLocation.fromNamespaceAndPath(MusicDiscMaker.MODID, icon),
                    iconX, iconY, 0.0F, 0.0F, iconSize, iconSize, iconSize, iconSize);
            *///?} else {
            /*GuiTextureBlit.blit(graphics, new ResourceLocation(MusicDiscMaker.MODID, icon),
                    iconX, iconY, 0.0F, 0.0F, iconSize, iconSize, iconSize, iconSize);
            *///?}
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }
}

