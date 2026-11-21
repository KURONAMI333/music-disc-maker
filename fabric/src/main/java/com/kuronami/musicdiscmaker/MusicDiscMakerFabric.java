package com.kuronami.musicdiscmaker;

import com.kuronami.musicdiscmaker.event.ActiveDiscRegistry;
import com.kuronami.musicdiscmaker.event.FabricJukeboxEvents;
//? if >=1.21.2 {
import com.kuronami.musicdiscmaker.network.ModPayloadTypes;
//?} else {
/*import com.kuronami.musicdiscmaker.network.ConfigureJukeboxPayload;
*/
//?}
import com.kuronami.musicdiscmaker.network.ModNetwork;
import com.kuronami.musicdiscmaker.network.NavigateJukeboxPayload;
import com.kuronami.musicdiscmaker.network.ShuffleJukeboxPayload;
import com.kuronami.musicdiscmaker.network.ControlBoomboxPayload;
//? if >=26.1 {
import com.kuronami.musicdiscmaker.register.ModCreativeTab;
//?} elif >=1.21.2 {
/*import com.kuronami.musicdiscmaker.platform.Services;
import com.kuronami.musicdiscmaker.register.ModCreativeTab;
*/
//?} elif >=1.21 {
/*import com.kuronami.musicdiscmaker.network.PlayDiscPayload;
import com.kuronami.musicdiscmaker.network.ResolveUrlPayload;
import com.kuronami.musicdiscmaker.network.SeekJukeboxPayload;
import com.kuronami.musicdiscmaker.network.StopDiscPayload;
*/
//?} else {
/*import com.kuronami.musicdiscmaker.network.ResolveUrlPayload;
import com.kuronami.musicdiscmaker.network.SeekJukeboxPayload;
*/
//?}
import com.kuronami.musicdiscmaker.register.ModRegistries;

import net.fabricmc.api.ModInitializer;
//? if >=26.1 {
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
//?} elif >=1.21.2 {
/*import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
*/
//?} else {
//?}
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
//? if >=26.1 {
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
//?} elif >=1.21.2 {
/*import net.fabricmc.fabric.api.event.lifecycle.v1.ServerWorldEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
*/
//?} elif >=1.21 {
/*import net.fabricmc.fabric.api.event.lifecycle.v1.ServerWorldEvents;
import com.kuronami.musicdiscmaker.network.ModPayloadTypes;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
*/
//?} else {
/*import net.fabricmc.fabric.api.event.lifecycle.v1.ServerWorldEvents;
*/
//?}
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
//? if >=1.21.2 {
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.CreativeModeTab;
//?} else {
//?}

/**
 * Fabric entry。common ホルダ ({@code Mod*}) を {@code ModRegistries.init()} で touch して即時登録し
 * (onInitialize 中はレジストリが開いている)、payload 型の登録・受信配線・creative タブ内容・jukebox
 * イベント・server 停止フックを設定する。
 */
public class MusicDiscMakerFabric implements ModInitializer {

    @Override
    public void onInitialize() {
        // common ホルダの static 初期化を依存順に touch → Registry.register で即時登録される。
        ModRegistries.init();

        //? if >=26.1 {
        // payload 型を登録する。
        // 26.2 fabric-networking: playC2S/playS2C は serverboundPlay/clientboundPlay に rename。
        PayloadTypeRegistry.serverboundPlay().register(ModPayloadTypes.LocalAudio.TYPE, ModPayloadTypes.LocalAudio.STREAM_CODEC);
        PayloadTypeRegistry.serverboundPlay().register(ModPayloadTypes.ResolveUrl.TYPE, ModPayloadTypes.ResolveUrl.STREAM_CODEC);
        PayloadTypeRegistry.serverboundPlay().register(ModPayloadTypes.RenameDisc.TYPE, ModPayloadTypes.RenameDisc.STREAM_CODEC);
        PayloadTypeRegistry.serverboundPlay().register(ModPayloadTypes.CancelDisc.TYPE, ModPayloadTypes.CancelDisc.STREAM_CODEC);
        PayloadTypeRegistry.serverboundPlay().register(ModPayloadTypes.ClientResolvedTrack.TYPE, ModPayloadTypes.ClientResolvedTrack.STREAM_CODEC);
        PayloadTypeRegistry.serverboundPlay().register(ModPayloadTypes.AudioLag.TYPE, ModPayloadTypes.AudioLag.STREAM_CODEC);
        PayloadTypeRegistry.serverboundPlay().register(ModPayloadTypes.BoomboxAudioLag.TYPE, ModPayloadTypes.BoomboxAudioLag.STREAM_CODEC);
        PayloadTypeRegistry.serverboundPlay().register(ModPayloadTypes.ConfigureJukebox.TYPE, ModPayloadTypes.ConfigureJukebox.STREAM_CODEC);
        PayloadTypeRegistry.serverboundPlay().register(ModPayloadTypes.SeekJukebox.TYPE, ModPayloadTypes.SeekJukebox.STREAM_CODEC);
        PayloadTypeRegistry.serverboundPlay().register(ModPayloadTypes.NavigateJukebox.TYPE, ModPayloadTypes.NavigateJukebox.STREAM_CODEC);
        PayloadTypeRegistry.serverboundPlay().register(ModPayloadTypes.ShuffleJukebox.TYPE, ModPayloadTypes.ShuffleJukebox.STREAM_CODEC);
        PayloadTypeRegistry.serverboundPlay().register(ModPayloadTypes.ControlBoombox.TYPE, ModPayloadTypes.ControlBoombox.STREAM_CODEC);
        // Curios 用 wire 型は Curios 型を持たないので Fabric でも表だけは同一に保つ
        // (送信は Curios 導入 Forge/NeoForge client だけで、受信時の再解決は provider 未 install なら no-op)。
        PayloadTypeRegistry.serverboundPlay().register(ModPayloadTypes.OpenEquippedBoombox.TYPE, ModPayloadTypes.OpenEquippedBoombox.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(ModPayloadTypes.LocalAudio.TYPE, ModPayloadTypes.LocalAudio.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(ModPayloadTypes.Play.TYPE, ModPayloadTypes.Play.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(ModPayloadTypes.PlayVanilla.TYPE, ModPayloadTypes.PlayVanilla.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(ModPayloadTypes.Stop.TYPE, ModPayloadTypes.Stop.STREAM_CODEC);
        // 受け口を付ける前に型を登録する。登録していない型に client が受け口を付けると
        // Fabric は entrypoint で IllegalArgumentException を投げ、ゲームが起動しない。
        PayloadTypeRegistry.clientboundPlay().register(ModPayloadTypes.Version.TYPE, ModPayloadTypes.Version.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(ModPayloadTypes.BoomboxPlay.TYPE, ModPayloadTypes.BoomboxPlay.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(ModPayloadTypes.BoomboxStop.TYPE, ModPayloadTypes.BoomboxStop.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(ModPayloadTypes.BoomboxState.TYPE, ModPayloadTypes.BoomboxState.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(ModPayloadTypes.SpeakerSet.TYPE, ModPayloadTypes.SpeakerSet.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(ModPayloadTypes.GoldenCartPlay.TYPE, ModPayloadTypes.GoldenCartPlay.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(ModPayloadTypes.GoldenCartStop.TYPE, ModPayloadTypes.GoldenCartStop.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(ModPayloadTypes.GoldenCartSync.TYPE, ModPayloadTypes.GoldenCartSync.STREAM_CODEC);
        //?} elif >=1.21.2 {
        /*        // payload 型を登録する。
        PayloadTypeRegistry.playC2S().register(ModPayloadTypes.LocalAudio.TYPE, ModPayloadTypes.LocalAudio.STREAM_CODEC);
        PayloadTypeRegistry.playC2S().register(ModPayloadTypes.ResolveUrl.TYPE, ModPayloadTypes.ResolveUrl.STREAM_CODEC);
        PayloadTypeRegistry.playC2S().register(ModPayloadTypes.RenameDisc.TYPE, ModPayloadTypes.RenameDisc.STREAM_CODEC);
        PayloadTypeRegistry.playC2S().register(ModPayloadTypes.CancelDisc.TYPE, ModPayloadTypes.CancelDisc.STREAM_CODEC);
        PayloadTypeRegistry.playC2S().register(ModPayloadTypes.ClientResolvedTrack.TYPE, ModPayloadTypes.ClientResolvedTrack.STREAM_CODEC);
        PayloadTypeRegistry.playC2S().register(ModPayloadTypes.AudioLag.TYPE, ModPayloadTypes.AudioLag.STREAM_CODEC);
        PayloadTypeRegistry.playC2S().register(ModPayloadTypes.BoomboxAudioLag.TYPE, ModPayloadTypes.BoomboxAudioLag.STREAM_CODEC);
        PayloadTypeRegistry.playC2S().register(ModPayloadTypes.ConfigureJukebox.TYPE, ModPayloadTypes.ConfigureJukebox.STREAM_CODEC);
        PayloadTypeRegistry.playC2S().register(ModPayloadTypes.SeekJukebox.TYPE, ModPayloadTypes.SeekJukebox.STREAM_CODEC);
        PayloadTypeRegistry.playC2S().register(ModPayloadTypes.NavigateJukebox.TYPE, ModPayloadTypes.NavigateJukebox.STREAM_CODEC);
        PayloadTypeRegistry.playC2S().register(ModPayloadTypes.ShuffleJukebox.TYPE, ModPayloadTypes.ShuffleJukebox.STREAM_CODEC);
        PayloadTypeRegistry.playC2S().register(ModPayloadTypes.ControlBoombox.TYPE, ModPayloadTypes.ControlBoombox.STREAM_CODEC);
        PayloadTypeRegistry.playC2S().register(ModPayloadTypes.OpenEquippedBoombox.TYPE, ModPayloadTypes.OpenEquippedBoombox.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(ModPayloadTypes.LocalAudio.TYPE, ModPayloadTypes.LocalAudio.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(ModPayloadTypes.Play.TYPE, ModPayloadTypes.Play.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(ModPayloadTypes.PlayVanilla.TYPE, ModPayloadTypes.PlayVanilla.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(ModPayloadTypes.Stop.TYPE, ModPayloadTypes.Stop.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(ModPayloadTypes.Version.TYPE, ModPayloadTypes.Version.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(ModPayloadTypes.BoomboxPlay.TYPE, ModPayloadTypes.BoomboxPlay.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(ModPayloadTypes.BoomboxStop.TYPE, ModPayloadTypes.BoomboxStop.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(ModPayloadTypes.BoomboxState.TYPE, ModPayloadTypes.BoomboxState.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(ModPayloadTypes.SpeakerSet.TYPE, ModPayloadTypes.SpeakerSet.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(ModPayloadTypes.GoldenCartPlay.TYPE, ModPayloadTypes.GoldenCartPlay.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(ModPayloadTypes.GoldenCartStop.TYPE, ModPayloadTypes.GoldenCartStop.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(ModPayloadTypes.GoldenCartSync.TYPE, ModPayloadTypes.GoldenCartSync.STREAM_CODEC);
        */
        //?} elif >=1.21 {
        /*        // payload 型を登録する。
        // SB Fabric port の backpack jukebox 用 (port 非依存。port が無ければ送信されないだけ)。
        // server 受信: URL コミット (main thread へ enqueue して BlockEntity に保存)。
        // server 受信: 強化版ジュークボックスの設定適用。
        // Additional Additions 互換: ロードされていればアルバムを強化版ジュークボックスで再生できるようにする。
        // AA の型に触れるのはガード通過後の呼び出しだけ (AlbumProvider がこの時点で初めて class-load される)。
        PayloadTypeRegistry.playC2S().register(ModPayloadTypes.LocalAudio.TYPE, ModPayloadTypes.LocalAudio.STREAM_CODEC);
        PayloadTypeRegistry.playC2S().register(ModPayloadTypes.ResolveUrl.TYPE, ModPayloadTypes.ResolveUrl.STREAM_CODEC);
        PayloadTypeRegistry.playC2S().register(ModPayloadTypes.RenameDisc.TYPE, ModPayloadTypes.RenameDisc.STREAM_CODEC);
        PayloadTypeRegistry.playC2S().register(ModPayloadTypes.CancelDisc.TYPE, ModPayloadTypes.CancelDisc.STREAM_CODEC);
        PayloadTypeRegistry.playC2S().register(ModPayloadTypes.ClientResolvedTrack.TYPE, ModPayloadTypes.ClientResolvedTrack.STREAM_CODEC);
        PayloadTypeRegistry.playC2S().register(ModPayloadTypes.AudioLag.TYPE, ModPayloadTypes.AudioLag.STREAM_CODEC);
        PayloadTypeRegistry.playC2S().register(ModPayloadTypes.BoomboxAudioLag.TYPE, ModPayloadTypes.BoomboxAudioLag.STREAM_CODEC);
        PayloadTypeRegistry.playC2S().register(ModPayloadTypes.ConfigureJukebox.TYPE, ModPayloadTypes.ConfigureJukebox.STREAM_CODEC);
        PayloadTypeRegistry.playC2S().register(ModPayloadTypes.SeekJukebox.TYPE, ModPayloadTypes.SeekJukebox.STREAM_CODEC);
        PayloadTypeRegistry.playC2S().register(ModPayloadTypes.NavigateJukebox.TYPE, ModPayloadTypes.NavigateJukebox.STREAM_CODEC);
        PayloadTypeRegistry.playC2S().register(ModPayloadTypes.ShuffleJukebox.TYPE, ModPayloadTypes.ShuffleJukebox.STREAM_CODEC);
        PayloadTypeRegistry.playC2S().register(ModPayloadTypes.ControlBoombox.TYPE, ModPayloadTypes.ControlBoombox.STREAM_CODEC);
        PayloadTypeRegistry.playC2S().register(ModPayloadTypes.OpenEquippedBoombox.TYPE, ModPayloadTypes.OpenEquippedBoombox.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(ModPayloadTypes.LocalAudio.TYPE, ModPayloadTypes.LocalAudio.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(ModPayloadTypes.Play.TYPE, ModPayloadTypes.Play.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(ModPayloadTypes.PlayVanilla.TYPE, ModPayloadTypes.PlayVanilla.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(ModPayloadTypes.Stop.TYPE, ModPayloadTypes.Stop.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(ModPayloadTypes.Version.TYPE, ModPayloadTypes.Version.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(ModPayloadTypes.BoomboxPlay.TYPE, ModPayloadTypes.BoomboxPlay.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(ModPayloadTypes.BoomboxStop.TYPE, ModPayloadTypes.BoomboxStop.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(ModPayloadTypes.BoomboxState.TYPE, ModPayloadTypes.BoomboxState.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(ModPayloadTypes.SpeakerSet.TYPE, ModPayloadTypes.SpeakerSet.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(ModPayloadTypes.GoldenCartPlay.TYPE, ModPayloadTypes.GoldenCartPlay.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(ModPayloadTypes.GoldenCartStop.TYPE, ModPayloadTypes.GoldenCartStop.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(ModPayloadTypes.GoldenCartSync.TYPE, ModPayloadTypes.GoldenCartSync.STREAM_CODEC);
        com.kuronami.musicdiscmaker.compat.sophisticatedcore.SophisticatedCoreCompat.registerPayload();
        */
        //?} else {
/*        ServerPlayNetworking.registerGlobalReceiver(com.kuronami.musicdiscmaker.network.LegacyPayloadIds.of(ResolveUrlPayload.PATH),
                (server, player, handler, buf, responseSender) -> {
                    final ResolveUrlPayload payload = ResolveUrlPayload.read(buf);
                    server.execute(() -> ModNetwork.handleResolveUrl(payload, player));
                });
        ServerPlayNetworking.registerGlobalReceiver(com.kuronami.musicdiscmaker.network.LegacyPayloadIds.of(
                        com.kuronami.musicdiscmaker.network.RenameDiscPayload.PATH),
                (server, player, handler, buf, responseSender) -> {
                    final com.kuronami.musicdiscmaker.network.RenameDiscPayload payload =
                            com.kuronami.musicdiscmaker.network.RenameDiscPayload.read(buf);
                    server.execute(() -> ModNetwork.handleRenameDisc(payload, player));
                });
        ServerPlayNetworking.registerGlobalReceiver(com.kuronami.musicdiscmaker.network.LegacyPayloadIds.of(
                        com.kuronami.musicdiscmaker.network.CancelDiscPayload.PATH),
                (server, player, handler, buf, responseSender) -> {
                    final com.kuronami.musicdiscmaker.network.CancelDiscPayload payload =
                            com.kuronami.musicdiscmaker.network.CancelDiscPayload.read(buf);
                    server.execute(() -> ModNetwork.handleCancelDisc(payload, player));
                });
        ServerPlayNetworking.registerGlobalReceiver(com.kuronami.musicdiscmaker.network.LegacyPayloadIds.of(
                        com.kuronami.musicdiscmaker.network.ClientResolvedTrackPayload.PATH),
                (server, player, handler, buf, responseSender) -> {
                    final com.kuronami.musicdiscmaker.network.ClientResolvedTrackPayload payload =
                            com.kuronami.musicdiscmaker.network.ClientResolvedTrackPayload.read(buf);
                    server.execute(() -> ModNetwork.handleClientResolvedTrack(payload, player));
                });
        ServerPlayNetworking.registerGlobalReceiver(com.kuronami.musicdiscmaker.network.LegacyPayloadIds.of(
                        com.kuronami.musicdiscmaker.network.AudioLagPayload.PATH),
                (server, player, handler, buf, responseSender) -> {
                    final com.kuronami.musicdiscmaker.network.AudioLagPayload payload =
                            com.kuronami.musicdiscmaker.network.AudioLagPayload.read(buf);
                    server.execute(() -> ModNetwork.handleAudioLag(payload, player));
                });
        ServerPlayNetworking.registerGlobalReceiver(com.kuronami.musicdiscmaker.network.LegacyPayloadIds.of(
                        com.kuronami.musicdiscmaker.network.BoomboxAudioLagPayload.PATH),
                (server, player, handler, buf, responseSender) -> {
                    final com.kuronami.musicdiscmaker.network.BoomboxAudioLagPayload payload =
                            com.kuronami.musicdiscmaker.network.BoomboxAudioLagPayload.read(buf);
                    server.execute(() -> ModNetwork.handleBoomboxAudioLag(payload, player));
                });
        */
        //?}

        //? if >=1.21.2 {
        // server 受信: URL コミット (main thread へ enqueue して BlockEntity に保存)。
        ServerPlayNetworking.registerGlobalReceiver(ModPayloadTypes.ResolveUrl.TYPE,
                (msg, ctx) -> ctx.server().execute(() -> ModNetwork.handleResolveUrl(msg.inner(), ctx.player())));
        ServerPlayNetworking.registerGlobalReceiver(ModPayloadTypes.RenameDisc.TYPE,
                (msg, ctx) -> ctx.server().execute(() -> ModNetwork.handleRenameDisc(msg.inner(), ctx.player())));
        ServerPlayNetworking.registerGlobalReceiver(ModPayloadTypes.CancelDisc.TYPE,
                (msg, ctx) -> ctx.server().execute(() -> ModNetwork.handleCancelDisc(msg.inner(), ctx.player())));
        // server 受信: クライアントが代わりに引いた曲情報。信頼確認は ModNetwork 側で行う。
        ServerPlayNetworking.registerGlobalReceiver(ModPayloadTypes.ClientResolvedTrack.TYPE,
                (msg, ctx) -> ctx.server().execute(() -> ModNetwork.handleClientResolvedTrack(msg.inner(), ctx.player())));
        ServerPlayNetworking.registerGlobalReceiver(ModPayloadTypes.AudioLag.TYPE,
                (msg, ctx) -> ctx.server().execute(() -> ModNetwork.handleAudioLag(msg.inner(), ctx.player())));
        ServerPlayNetworking.registerGlobalReceiver(ModPayloadTypes.BoomboxAudioLag.TYPE,
                (msg, ctx) -> ctx.server().execute(() -> ModNetwork.handleBoomboxAudioLag(msg.inner(), ctx.player())));
        // server 受信: 強化版ジュークボックスの設定適用。
        ServerPlayNetworking.registerGlobalReceiver(ModPayloadTypes.ConfigureJukebox.TYPE,
                (msg, ctx) -> ctx.server().execute(() -> ModNetwork.handleConfigureJukebox(msg.inner(), ctx.player())));
        //?} elif >=1.21 {
/*        ServerPlayNetworking.registerGlobalReceiver(ModPayloadTypes.ResolveUrl.TYPE,
                (payload, ctx) -> ctx.server().execute(() -> ModNetwork.handleResolveUrl(payload.inner(), ctx.player())));
        ServerPlayNetworking.registerGlobalReceiver(ModPayloadTypes.RenameDisc.TYPE,
                (payload, ctx) -> ctx.server().execute(() -> ModNetwork.handleRenameDisc(payload.inner(), ctx.player())));
        ServerPlayNetworking.registerGlobalReceiver(ModPayloadTypes.CancelDisc.TYPE,
                (payload, ctx) -> ctx.server().execute(() -> ModNetwork.handleCancelDisc(payload.inner(), ctx.player())));
        // server 受信: クライアントが代わりに引いた曲情報。信頼確認は ModNetwork 側で行う。
        ServerPlayNetworking.registerGlobalReceiver(ModPayloadTypes.ClientResolvedTrack.TYPE,
                (payload, ctx) -> ctx.server().execute(() -> ModNetwork.handleClientResolvedTrack(payload.inner(), ctx.player())));
        ServerPlayNetworking.registerGlobalReceiver(ModPayloadTypes.AudioLag.TYPE,
                (payload, ctx) -> ctx.server().execute(() -> ModNetwork.handleAudioLag(payload.inner(), ctx.player())));
        ServerPlayNetworking.registerGlobalReceiver(ModPayloadTypes.BoomboxAudioLag.TYPE,
                (payload, ctx) -> ctx.server().execute(() -> ModNetwork.handleBoomboxAudioLag(payload.inner(), ctx.player())));
        ServerPlayNetworking.registerGlobalReceiver(ModPayloadTypes.ConfigureJukebox.TYPE,
                (payload, ctx) -> ctx.server().execute(() -> ModNetwork.handleConfigureJukebox(payload.inner(), ctx.player())));
        */
        //?} else {
        /*        // server 受信: URL コミット (main thread へ enqueue して BlockEntity に保存)。
        // server 受信: 強化版ジュークボックスの設定適用。
        ServerPlayNetworking.registerGlobalReceiver(com.kuronami.musicdiscmaker.network.LegacyPayloadIds.of(ConfigureJukeboxPayload.PATH),
                (server, player, handler, buf, responseSender) -> {
                    final ConfigureJukeboxPayload payload = ConfigureJukeboxPayload.read(buf);
                    server.execute(() -> ModNetwork.handleConfigureJukebox(payload, player));
                });
        */
        //?}
        //? if >=1.21 {
        ServerPlayNetworking.registerGlobalReceiver(ModPayloadTypes.LocalAudio.TYPE,
                (msg, ctx) -> ctx.server().execute(() -> ModNetwork.handleLocalAudio(msg.inner(), ctx.player())));
        //?} else {
        /*ServerPlayNetworking.registerGlobalReceiver(com.kuronami.musicdiscmaker.network.LegacyPayloadIds.of("local_audio"),
                (server, player, handler, buf, responseSender) -> {
                    var msg = com.kuronami.musicdiscmaker.network.LocalAudioPayload.read(buf);
                    server.execute(() -> ModNetwork.handleLocalAudio(msg, player));
                });
        *///?}
        // server 受信: 強化版ジュークボックスのシークバー頭出し。
        //? if >=26.1 {
        ServerPlayNetworking.registerGlobalReceiver(ModPayloadTypes.SeekJukebox.TYPE,
                (msg, ctx) -> ctx.server().execute(() -> ModNetwork.handleSeekJukebox(msg.inner(), ctx.player())));
        ServerPlayNetworking.registerGlobalReceiver(ModPayloadTypes.NavigateJukebox.TYPE,
                (msg, ctx) -> ctx.server().execute(() -> ModNetwork.handleNavigateJukebox(msg.inner(), ctx.player())));
        ServerPlayNetworking.registerGlobalReceiver(ModPayloadTypes.ShuffleJukebox.TYPE,
                (msg, ctx) -> ctx.server().execute(() -> ModNetwork.handleShuffleJukebox(msg.inner(), ctx.player())));
        ServerPlayNetworking.registerGlobalReceiver(ModPayloadTypes.ControlBoombox.TYPE,
                (msg, ctx) -> ctx.server().execute(() -> ModNetwork.handleControlBoombox(msg.inner(), ctx.player())));
        // Curios 専用 slot の機体を開く要求。Fabric では provider 未 install なので常に no-op。
        ServerPlayNetworking.registerGlobalReceiver(ModPayloadTypes.OpenEquippedBoombox.TYPE,
                (msg, ctx) -> ctx.server().execute(() -> ModNetwork.handleOpenEquippedBoombox(msg.inner(), ctx.player())));

        // creative タブ内容: common は tab の identity のみ作る (26.2 の Output が protected)。
        // 26.2 fabric-api は旧 ItemGroupEvents を廃し CreativeModeTabEvents に統合。表示順で displayStacks() を流す。
        CreativeModeTabEvents.modifyOutputEvent(
                        ResourceKey.create(Registries.CREATIVE_MODE_TAB, ModCreativeTab.MAIN.getId()))
                .register(output -> ModCreativeTab.displayStacks().forEach(stack -> output.accept(stack)));

        // Additional Additions 互換: ロードされていればアルバムを強化版ジュークボックスで再生できるようにする。
        // AA の型に触れるのはガード通過後の呼び出しだけ (AlbumProvider がこの時点で初めて class-load される)。
        if (com.kuronami.musicdiscmaker.platform.Services.PLATFORM.isModLoaded("additionaladditions")) {
            com.kuronami.musicdiscmaker.compat.additionaladditions.AlbumProvider.install();
        }
        //?} elif >=1.21.2 {
        /*        // creative タブ内容: common は tab の identity のみ作る。fabric-item-group の
        // ItemGroupEvents.modifyEntriesEvent で表示順に displayStacks() を流す。
        // Additional Additions 互換: ロードされていればアルバムを強化版ジュークボックスで再生できるようにする。
        // AA の型に触れるのはガード通過後の呼び出しだけ (AlbumProvider がこの時点で初めて class-load される)。
        ServerPlayNetworking.registerGlobalReceiver(ModPayloadTypes.SeekJukebox.TYPE,
                (msg, ctx) -> ctx.server().execute(() -> ModNetwork.handleSeekJukebox(msg.inner(), ctx.player())));
        ServerPlayNetworking.registerGlobalReceiver(ModPayloadTypes.NavigateJukebox.TYPE,
                (msg, ctx) -> ctx.server().execute(() -> ModNetwork.handleNavigateJukebox(msg.inner(), ctx.player())));
        ServerPlayNetworking.registerGlobalReceiver(ModPayloadTypes.ShuffleJukebox.TYPE,
                (msg, ctx) -> ctx.server().execute(() -> ModNetwork.handleShuffleJukebox(msg.inner(), ctx.player())));
        ServerPlayNetworking.registerGlobalReceiver(ModPayloadTypes.ControlBoombox.TYPE,
                (msg, ctx) -> ctx.server().execute(() -> ModNetwork.handleControlBoombox(msg.inner(), ctx.player())));
        ServerPlayNetworking.registerGlobalReceiver(ModPayloadTypes.OpenEquippedBoombox.TYPE,
                (msg, ctx) -> ctx.server().execute(() -> ModNetwork.handleOpenEquippedBoombox(msg.inner(), ctx.player())));

        ItemGroupEvents.modifyEntriesEvent(
                        ResourceKey.create(Registries.CREATIVE_MODE_TAB, ModCreativeTab.MAIN.getId()))
                .register(output -> ModCreativeTab.displayStacks().forEach(stack -> output.accept(stack)));

        if (Services.PLATFORM.isModLoaded("additionaladditions")) {
            com.kuronami.musicdiscmaker.compat.additionaladditions.AlbumProvider.install();
        }
        */
        //?} elif >=1.21 {
/*        ServerPlayNetworking.registerGlobalReceiver(ModPayloadTypes.SeekJukebox.TYPE,
                (payload, ctx) -> ctx.server().execute(() -> ModNetwork.handleSeekJukebox(payload.inner(), ctx.player())));
        ServerPlayNetworking.registerGlobalReceiver(ModPayloadTypes.NavigateJukebox.TYPE,
                (payload, ctx) -> ctx.server().execute(() -> ModNetwork.handleNavigateJukebox(payload.inner(), ctx.player())));
        ServerPlayNetworking.registerGlobalReceiver(ModPayloadTypes.ShuffleJukebox.TYPE,
                (payload, ctx) -> ctx.server().execute(() -> ModNetwork.handleShuffleJukebox(payload.inner(), ctx.player())));
        ServerPlayNetworking.registerGlobalReceiver(ModPayloadTypes.ControlBoombox.TYPE,
                (payload, ctx) -> ctx.server().execute(() -> ModNetwork.handleControlBoombox(payload.inner(), ctx.player())));
        ServerPlayNetworking.registerGlobalReceiver(ModPayloadTypes.OpenEquippedBoombox.TYPE,
                (payload, ctx) -> ctx.server().execute(() -> ModNetwork.handleOpenEquippedBoombox(payload.inner(), ctx.player())));

        if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("additionaladditions")) {
            com.kuronami.musicdiscmaker.compat.additionaladditions.AlbumProvider.install();
        }
        */
        //?} else {
/*        ServerPlayNetworking.registerGlobalReceiver(com.kuronami.musicdiscmaker.network.LegacyPayloadIds.of(SeekJukeboxPayload.PATH),
                (server, player, handler, buf, responseSender) -> {
                    final SeekJukeboxPayload payload = SeekJukeboxPayload.read(buf);
                    server.execute(() -> ModNetwork.handleSeekJukebox(payload, player));
                });
        ServerPlayNetworking.registerGlobalReceiver(com.kuronami.musicdiscmaker.network.LegacyPayloadIds.of(NavigateJukeboxPayload.PATH),
                (server, player, handler, buf, responseSender) -> {
                    final NavigateJukeboxPayload payload = NavigateJukeboxPayload.read(buf);
                    server.execute(() -> ModNetwork.handleNavigateJukebox(payload, player));
                });
        ServerPlayNetworking.registerGlobalReceiver(com.kuronami.musicdiscmaker.network.LegacyPayloadIds.of(ShuffleJukeboxPayload.PATH),
                (server, player, handler, buf, responseSender) -> {
                    final ShuffleJukeboxPayload payload = ShuffleJukeboxPayload.read(buf);
                    server.execute(() -> ModNetwork.handleShuffleJukebox(payload, player));
                });
        ServerPlayNetworking.registerGlobalReceiver(com.kuronami.musicdiscmaker.network.LegacyPayloadIds.of(ControlBoomboxPayload.PATH),
                (server, player, handler, buf, responseSender) -> {
                    final ControlBoomboxPayload payload = ControlBoomboxPayload.read(buf);
                    server.execute(() -> ModNetwork.handleControlBoombox(payload, player));
                });
        // Curios 専用 slot の機体を開く要求。wire 表を他 loader と揃えるため受け口だけは付ける。
        // provider 未 install なのでハンドラ内部の再解決が落ちて常に no-op。
        ServerPlayNetworking.registerGlobalReceiver(
                com.kuronami.musicdiscmaker.network.LegacyPayloadIds.of(
                        com.kuronami.musicdiscmaker.network.OpenEquippedBoomboxPayload.PATH),
                (server, player, handler, buf, responseSender) -> {
                    final var payload = com.kuronami.musicdiscmaker.network.OpenEquippedBoomboxPayload.read(buf);
                    server.execute(() -> ModNetwork.handleOpenEquippedBoombox(payload, player));
                });
        */
        //?}

        // jukebox 出し入れ / 破壊イベント。
        FabricJukeboxEvents.register();

        // B5/C12: fabric 版ゲート (参加直後に wire 版を送る・canSend で盲送り回避)。詳細は FabricProtocolHandshake。
        //? if >=1.21 {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
                com.kuronami.musicdiscmaker.network.FabricProtocolHandshake.sendTo(handler.getPlayer()));
        //?} else {
        /*// 1.20.1 の Fabric API は JOIN を相手の channel 宣言より先に撃つので、JOIN では canSend が偽で
        // 版が一度も届かなかった。相手が版の channel を宣言した時に送る。
        // 送信はイベントの sender で行い canSend を呼ばない。login 中に届いた宣言は ServerPlayNetworkAddon の
        // コンストラクタ内で REGISTER を撃つので、その時点では addon が handler に未登録で canSend が NPE になり、
        // 参加が "Couldn't place player in world" で落ちた (3.1.3/3.1.4、MOD の多い環境)。宣言の有無は channels で確認済み。
        net.fabricmc.fabric.api.networking.v1.S2CPlayChannelEvents.REGISTER.register((handler, sender, server, channels) -> {
            if (channels.contains(com.kuronami.musicdiscmaker.network.LegacyPayloadIds.of(
                    com.kuronami.musicdiscmaker.network.VersionPayload.PATH))) {
                com.kuronami.musicdiscmaker.network.FabricProtocolHandshake.sendDeclared(sender);
            }
        });
        */
        //?}

        // server 停止で再生中状態を破棄 (シングルプレイのワールド退出含む)。
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            ActiveDiscRegistry.clear();
            com.kuronami.musicdiscmaker.event.SpeakerPlayback.clear(server);
            com.kuronami.musicdiscmaker.event.SpeakerNetwork.clear(server);
        });

        // 携帯ブームボックスの走査。END (tick の後半) で呼ぶ — 設置してある機体の打刻は
        // BlockEntity の ticker が行うので、先に呼ぶとその tick の打刻を見ずに掃除してしまう。
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(
                com.kuronami.musicdiscmaker.event.BoomboxPlayback::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(
                server -> com.kuronami.musicdiscmaker.event.BoomboxPlayback.clear());

        //? if >=26.1 {
        // 次元がアンロードされたらその次元のエントリを捨てる。次元が落ちると chunk はもう誰にも
        // watch されず、chunk 再入を待つ掃除には二度と届かない (server 停止まで残り続ける)。
        // 26.2 fabric-api: ServerWorldEvents は ServerLevelEvents に rename。
        ServerLevelEvents.UNLOAD.register((server, level) -> ActiveDiscRegistry.clear(level.dimension()));
        //?} else {
        /*        // 次元がアンロードされたらその次元のエントリを捨てる。次元が落ちると chunk はもう誰にも
        // watch されず、chunk 再入を待つ掃除には二度と届かない (server 停止まで残り続ける)。
        ServerWorldEvents.UNLOAD.register((server, world) -> ActiveDiscRegistry.clear(world.dimension()));
        */
        //?}

        MusicDiscMaker.LOGGER.info("Music Disc Maker (Fabric) initialized");
    }
}



