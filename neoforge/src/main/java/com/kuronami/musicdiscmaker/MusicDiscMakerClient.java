package com.kuronami.musicdiscmaker;

//? if >=1.21.2 {
import com.kuronami.musicdiscmaker.client.BoomboxPlayingItemModelProperty;
import com.kuronami.musicdiscmaker.client.BoomboxScreen;
import com.kuronami.musicdiscmaker.client.CuriosBoomboxKey;
import com.kuronami.musicdiscmaker.client.AlbumScreen;
import com.kuronami.musicdiscmaker.client.SpeakerScreen;
import com.kuronami.musicdiscmaker.client.DiscDyeingTableScreen;
import com.kuronami.musicdiscmaker.client.GoldenJukeboxScreen;
import com.kuronami.musicdiscmaker.client.MusicDiscMakerScreen;
import com.kuronami.musicdiscmaker.client.DiscDyeTintSource;
import com.kuronami.musicdiscmaker.client.VariantItemModelProperty;
import com.kuronami.musicdiscmaker.client.audio.ClientPlaybackManager;
import com.kuronami.musicdiscmaker.client.jacket.JacketClientTooltip;
import com.kuronami.musicdiscmaker.client.jacket.JacketTooltip;
import com.kuronami.musicdiscmaker.client.render.BoomboxBlockRenderer;
import com.kuronami.musicdiscmaker.client.render.DeviceModelPoses;
import com.kuronami.musicdiscmaker.client.render.DevicePartModels;
import com.kuronami.musicdiscmaker.client.render.DiscPedestalRenderer;
import com.kuronami.musicdiscmaker.client.render.SpeakerBlockRenderer;
import com.kuronami.musicdiscmaker.register.ModBlockEntities;
import com.kuronami.musicdiscmaker.register.ModMenus;

import net.minecraft.client.Minecraft;
//? if >=1.21.11 {
import net.minecraft.resources.Identifier;
//?} else {
/*import net.minecraft.resources.ResourceLocation;
*///?}
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.AddClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterClientTooltipComponentFactoriesEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
//? if <26.4 {
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.client.event.RegisterRangeSelectItemModelPropertyEvent;
//?}
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
//? if >=1.21.11 {
import net.neoforged.neoforge.client.model.standalone.SimpleUnbakedStandaloneModel;
import net.neoforged.neoforge.client.model.standalone.StandaloneModelKey;
//?}

// This class will not load on dedicated servers. Accessing client side code from here is safe.
@Mod(value = MusicDiscMaker.MODID, dist = Dist.CLIENT)
// You can use EventBusSubscriber to automatically register all static methods in the class annotated with @SubscribeEvent
@EventBusSubscriber(modid = MusicDiscMaker.MODID, value = Dist.CLIENT)
public class MusicDiscMakerClient {
    //? if >=1.21.11 {
    //? if >=26.1 {
    private static final java.util.Map<DevicePartModels.Part,
            StandaloneModelKey<net.minecraft.client.renderer.block.dispatch.BlockStateModel>> PART_KEYS =
            partKeys();

    private static java.util.Map<DevicePartModels.Part,
            StandaloneModelKey<net.minecraft.client.renderer.block.dispatch.BlockStateModel>> partKeys() {
        final var keys = new java.util.EnumMap<DevicePartModels.Part,
                StandaloneModelKey<net.minecraft.client.renderer.block.dispatch.BlockStateModel>>(
                DevicePartModels.Part.class);
        for (final DevicePartModels.Part part : DevicePartModels.Part.values()) {
            keys.put(part, new StandaloneModelKey<>(
                    () -> MusicDiscMaker.MODID + ":" + part.path()));
        }
        return keys;
    }
    //?} else {
    /*private static final java.util.Map<DevicePartModels.Part,
            StandaloneModelKey<net.minecraft.client.renderer.block.model.BlockStateModel>> PART_KEYS =
            partKeys();

    private static java.util.Map<DevicePartModels.Part,
            StandaloneModelKey<net.minecraft.client.renderer.block.model.BlockStateModel>> partKeys() {
        final var keys = new java.util.EnumMap<DevicePartModels.Part,
                StandaloneModelKey<net.minecraft.client.renderer.block.model.BlockStateModel>>(
                DevicePartModels.Part.class);
        for (final DevicePartModels.Part part : DevicePartModels.Part.values()) {
            keys.put(part, new StandaloneModelKey<>(
                    () -> MusicDiscMaker.MODID + ":" + part.path()));
        }
        return keys;
    }
    *///?}
    //?} else {
    /*private static ResourceLocation partLocation(DevicePartModels.Part part) {
        return ResourceLocation.fromNamespaceAndPath(MusicDiscMaker.MODID, part.path());
    }
    *///?}

    //? if >=1.21.11 {
    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(MusicDiscMaker.MODID, path);
    }
    //?} else {
    /*private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MusicDiscMaker.MODID, path);
    }
    *///?}

    //? if >=26.4 {
    /*// 26.4 は client 側の登録がレジストリ方式になった (イベントではなく DeferredRegister を mod bus へ bind する)。
    private static final net.neoforged.neoforge.client.registries.DependentDeferredRegister.MenuScreen MENU_SCREENS =
            net.neoforged.neoforge.client.registries.DependentDeferredRegister.createMenuScreens(MusicDiscMaker.MODID);
    private static final net.neoforged.neoforge.client.registries.DependentDeferredRegister.BlockEntityRenderers BLOCK_ENTITY_RENDERERS =
            net.neoforged.neoforge.client.registries.DependentDeferredRegister.createBlockEntityRenderers(MusicDiscMaker.MODID);
    private static final net.neoforged.neoforge.client.registries.DependentDeferredRegister.EntityRenderers ENTITY_RENDERERS =
            net.neoforged.neoforge.client.registries.DependentDeferredRegister.createEntityRenderers(MusicDiscMaker.MODID);
    private static final net.neoforged.neoforge.registries.DeferredRegister<com.mojang.serialization.MapCodec<? extends net.minecraft.client.renderer.item.properties.numeric.RangeSelectItemModelProperty>> RANGE_PROPERTIES =
            net.neoforged.neoforge.registries.DeferredRegister.create(
                    net.minecraft.client.core.registries.ClientRegistries.RANGE_SELECT_ITEM_MODEL_PROPERTY_TYPE,
                    MusicDiscMaker.MODID);
    private static final net.neoforged.neoforge.registries.DeferredRegister<com.mojang.serialization.MapCodec<? extends net.minecraft.client.color.item.ItemTintSource>> ITEM_TINT_SOURCES =
            net.neoforged.neoforge.registries.DeferredRegister.create(
                    net.minecraft.client.core.registries.ClientRegistries.ITEM_TINT_SOURCE_TYPE,
                    MusicDiscMaker.MODID);

    public MusicDiscMakerClient(ModContainer container, net.neoforged.bus.api.IEventBus modBus) {
        // Allows NeoForge to create a config screen for this mod's configs.
        container.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);
        MENU_SCREENS.register(modBus);
        BLOCK_ENTITY_RENDERERS.register(modBus);
        ENTITY_RENDERERS.register(modBus);
        RANGE_PROPERTIES.register(modBus);
        ITEM_TINT_SOURCES.register(modBus);
        registerScreen(ModMenus.MUSIC_DISC_MAKER.getId().getPath(), MusicDiscMakerScreen::new);
        registerScreen(ModMenus.GOLDEN_JUKEBOX.getId().getPath(), GoldenJukeboxScreen::new);
        registerScreen(ModMenus.GOLDEN_JUKEBOX_CART.getId().getPath(), GoldenJukeboxScreen::new);
        registerScreen(ModMenus.DISC_DYEING_TABLE.getId().getPath(), DiscDyeingTableScreen::new);
        registerScreen(ModMenus.BOOMBOX.getId().getPath(), BoomboxScreen::new);
        registerScreen(ModMenus.ALBUM.getId().getPath(), AlbumScreen::new);
        registerScreen(ModMenus.GOLDEN_ALBUM.getId().getPath(), AlbumScreen::new);
        registerScreen(ModMenus.SPEAKER.getId().getPath(), SpeakerScreen::new);
        registerBer(ModBlockEntities.BOOMBOX.getId().getPath(), BoomboxBlockRenderer::new);
        registerBer(ModBlockEntities.DISC_PEDESTAL.getId().getPath(), DiscPedestalRenderer::new);
        registerBer(ModBlockEntities.SPEAKER.getId().getPath(), SpeakerBlockRenderer::new);
        registerEntityRenderer(com.kuronami.musicdiscmaker.register.ModEntities.GOLDEN_JUKEBOX_MINECART.getId().getPath(),
                com.kuronami.musicdiscmaker.client.render.GoldenJukeboxMinecartRenderer::new);
        RANGE_PROPERTIES.register("variant", () -> VariantItemModelProperty.MAP_CODEC);
        RANGE_PROPERTIES.register("playing", () -> BoomboxPlayingItemModelProperty.MAP_CODEC);
        ITEM_TINT_SOURCES.register("disc_dye", () -> DiscDyeTintSource.MAP_CODEC);
        ITEM_TINT_SOURCES.register("album_dye", () -> com.kuronami.musicdiscmaker.client.AlbumDyeTintSource.MAP_CODEC);
    }
    *///?} else {
    public MusicDiscMakerClient(ModContainer container) {
        // Allows NeoForge to create a config screen for this mod's configs.
        container.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);
    }
    //?}

    //? if >=26.4 {
    /*private static <M extends net.minecraft.world.inventory.AbstractContainerMenu,
            S extends net.minecraft.client.gui.screens.Screen
            & net.minecraft.client.gui.screens.inventory.MenuAccess<M>> void registerScreen(
            String name, net.minecraft.client.gui.screens.MenuScreens.ScreenConstructor<M, S> ctor) {
        MENU_SCREENS.register(name, () -> ctor);
    }

    private static <B extends net.minecraft.world.level.block.entity.BlockEntity,
            S extends net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState> void registerBer(
            String name, net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider<B, S> provider) {
        BLOCK_ENTITY_RENDERERS.register(name, () -> provider);
    }

    private static <E extends net.minecraft.world.entity.Entity> void registerEntityRenderer(
            String name, net.minecraft.client.renderer.entity.EntityRendererProvider<E> provider) {
        ENTITY_RENDERERS.register(name, () -> provider);
    }
    *///?}

    //? if >=1.21.11 {
    @SubscribeEvent
    static void onRegisterStandaloneModels(ModelEvent.RegisterStandalone event) {
        for (final DevicePartModels.Part part : DevicePartModels.Part.values()) {
            event.register(PART_KEYS.get(part), SimpleUnbakedStandaloneModel.blockStateModel(
                    Identifier.fromNamespaceAndPath(MusicDiscMaker.MODID, part.path())));
        }
        DevicePartModels.installProvider(part -> Minecraft.getInstance().getModelManager()
                .getStandaloneModel(PART_KEYS.get(part)));
    }
    //?} else {
    /*@SubscribeEvent
    static void onRegisterAdditionalModels(ModelEvent.RegisterAdditional event) {
        for (final DevicePartModels.Part part : DevicePartModels.Part.values()) {
            event.register(partLocation(part));
        }
        DevicePartModels.installProvider(part ->
                Minecraft.getInstance().getModelManager().getStandaloneModel(partLocation(part)));
    }
    *///?}

    @SubscribeEvent
    static void onAddClientReloadListeners(AddClientReloadListenersEvent event) {
        event.addListener(
                id("device_model_poses"),
                DeviceModelPoses.INSTANCE);
    }

    //? if <26.4 {
    @SubscribeEvent
    static void onRegisterMenuScreens(RegisterMenuScreensEvent event) {
        event.register(ModMenus.MUSIC_DISC_MAKER.get(), MusicDiscMakerScreen::new);
        event.register(ModMenus.GOLDEN_JUKEBOX.get(), GoldenJukeboxScreen::new);
        event.register(ModMenus.GOLDEN_JUKEBOX_CART.get(), GoldenJukeboxScreen::new);
        event.register(ModMenus.DISC_DYEING_TABLE.get(), DiscDyeingTableScreen::new);
        event.register(ModMenus.BOOMBOX.get(), BoomboxScreen::new);
        event.register(ModMenus.ALBUM.get(), AlbumScreen::new);
        event.register(ModMenus.GOLDEN_ALBUM.get(), AlbumScreen::new);
        event.register(ModMenus.SPEAKER.get(), SpeakerScreen::new);
    }
    //?}

    /** ディスクのツールチップにジャケット画像を出すための factory (JacketTooltip→JacketClientTooltip)。 */
    @SubscribeEvent
    static void onRegisterTooltipFactories(RegisterClientTooltipComponentFactoriesEvent event) {
        event.register(JacketTooltip.class, JacketClientTooltip::new);
    }

    /**
     * custom disc の texture variant (12 色) を曲名+アーティストから決定的に選ぶ range_dispatch プロパティを登録する。
     * 26.1: 旧 {@code ItemProperties} は廃止され、items モデル JSON の range_dispatch +
     * カスタムプロパティ ({@link VariantItemModelProperty}) で表現する。
     */
    //? if <26.4 {
    @SubscribeEvent
    static void onRegisterRangeProperties(RegisterRangeSelectItemModelPropertyEvent event) {
        event.register(id("variant"),
                VariantItemModelProperty.MAP_CODEC);
        // ブームボックスの ON (肩に担ぐ・取っ手が倒れる) / OFF (提げる・取っ手が立つ) の出し分け。
        event.register(id("playing"),
                BoomboxPlayingItemModelProperty.MAP_CODEC);
    }
    //?}

    /**
     * 染色ディスクの tint 源。{@code items} モデル JSON の {@code tints} がこの id を引く。
     * <b>登録し忘れると色が出ないだけで、例外もログも出ない</b> (未登録の tintindex は
     * 白として扱われ、未染色と同じ見た目になる)。
     */
    //? if <26.4 {
    @SubscribeEvent
    static void onRegisterItemTintSources(RegisterColorHandlersEvent.ItemTintSources event) {
        event.register(id("disc_dye"),
                DiscDyeTintSource.MAP_CODEC);
        event.register(id("album_dye"),
                com.kuronami.musicdiscmaker.client.AlbumDyeTintSource.MAP_CODEC);
    }
    //?}

    /**
     * 設置されたブームボックスの取っ手を描く BER。<b>ここを登録し忘れると取っ手が消える</b>
     * (ブロックの模型は取っ手を持たない) が、例外もログも出ない。
     */
    //? if <26.4 {
    @SubscribeEvent
    static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(ModBlockEntities.BOOMBOX.get(), BoomboxBlockRenderer::new);
        event.registerBlockEntityRenderer(ModBlockEntities.DISC_PEDESTAL.get(), DiscPedestalRenderer::new);
        event.registerBlockEntityRenderer(ModBlockEntities.SPEAKER.get(), SpeakerBlockRenderer::new);
        // 金ジューク付きトロッコ。entity の renderer が無いと視界に入った瞬間に client が落ちる
        // (EntityRenderDispatcher は未登録型で null を返し、そのまま使う)。
        event.registerEntityRenderer(com.kuronami.musicdiscmaker.register.ModEntities.GOLDEN_JUKEBOX_MINECART.get(),
                com.kuronami.musicdiscmaker.client.render.GoldenJukeboxMinecartRenderer::new);
    }
    //?}

    /**
     * B5 (混在アルバムの先読み): MDM 再生が無い区間 (vanilla / 他 MOD ディスクの再生中) でも
     * 先読み判定を回すための client tick 源。先読みを持たない帯では口が no-op になる。
     */
    @SubscribeEvent
    static void onClientTick(ClientTickEvent.Post event) {
        ClientPlaybackManager.mixedAlbumTick();
        CuriosBoomboxKey.tick();
    }

    /**
     * Curios 専用 slot に装備したブームボックスを開く key。Curios 未導入では登録しない
     * (押しても何も起きない dead keybind を操作設定へ並べないため)。
     */
    @SubscribeEvent
    static void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
        if (CuriosBoomboxKey.isAvailable()) {
            event.register(CuriosBoomboxKey.mapping());
        }
    }
}

//?} else {
//?}
