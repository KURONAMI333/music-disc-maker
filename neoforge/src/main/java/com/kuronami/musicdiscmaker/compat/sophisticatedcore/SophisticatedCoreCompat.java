package com.kuronami.musicdiscmaker.compat.sophisticatedcore;

import com.kuronami.musicdiscmaker.MusicDiscMaker;

import net.neoforged.fml.ModList;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Sophisticated Core 互換のソフト配線。{@code sophisticatedcore} がロードされている時だけ
 * {@link MdmDiscHandler} を SC の {@code DiscHandlerRegistry} へ登録する。
 *
 * <p>MOD の存在だけでは API の存在を保証しない。SC 1.3.89 (NeoForge 1.21.1) には
 * {@code DiscHandlerRegistry} が無く、無条件の登録は common setup で NoClassDefFoundError を起こして
 * 起動が止まった (GitHub #12)。Forge 版と同じく API の有無をクラス名で確かめ、SC の型は内部クラスに閉じる。
 */
public final class SophisticatedCoreCompat {

    public static final String SC_MODID = "sophisticatedcore";

    private SophisticatedCoreCompat() {
    }

    public static boolean isLoaded() {
        return ModList.get().isLoaded(SC_MODID);
    }

    /** mod event bus に無条件登録してよい (内部で isLoaded ガード)。 */
    public static void onCommonSetup(FMLCommonSetupEvent event) {
        if (!isLoaded()) {
            return;
        }
        if (!hasDiscHandlerApi()) {
            MusicDiscMaker.LOGGER.info("Sophisticated Core disc handler API is unavailable; skipping its streaming adapter");
            return;
        }
        event.enqueueWork(DiscHandlerRegistration::register);
    }

    public static boolean hasDiscHandlerApi() {
        final ClassLoader loader = SophisticatedCoreCompat.class.getClassLoader();
        try {
            Class.forName("net.p3pp3rf1y.sophisticatedcore.api.IDiscHandler", false, loader);
            Class.forName("net.p3pp3rf1y.sophisticatedcore.upgrades.jukebox.DiscHandlerRegistry", false, loader);
            return true;
        } catch (ClassNotFoundException | LinkageError unavailable) {
            return false;
        }
    }

    /** API 判定を通過するまでロードしない。外側のクラスには SC 型を要求させない。 */
    private static final class DiscHandlerRegistration {

        private static void register() {
            // v1.1.0 から custom disc は JUKEBOX_PLAYABLE component を持つため、SC の VanillaDiscHandler
            // も我々の disc を supports する。findHandler は登録順の先勝ちなので、先頭 (index 0) に割り込んで
            // 必ず我々が先勝ちする (= backpack で無音 silent song でなく実ストリームが鳴る)。
            net.p3pp3rf1y.sophisticatedcore.upgrades.jukebox.DiscHandlerRegistry.getHandlers().add(0, new MdmDiscHandler());
        }
    }

    /**
     * backpack 再生ペイロードの client 受信を登録する。ペイロード自体は SC 非依存なので無条件でよい
     * (SC 未導入なら送信されないだけ)。受信ハンドラ内の SC 参照は invoke 時のみ class-load される。
     */
    public static void registerPayload(PayloadRegistrar registrar) {
        registrar.playToClient(BackpackPlayDiscPayload.TYPE, BackpackPlayDiscPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> SophisticatedCoreCompatClient.play(payload)));
    }
}

