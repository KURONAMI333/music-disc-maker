package com.kuronami.musicdiscmaker.client;

import com.kuronami.musicdiscmaker.MusicDiscMaker;
import com.kuronami.musicdiscmaker.client.audio.ClientPlaybackManager;
import com.kuronami.musicdiscmaker.client.render.SpeakerLinkOutlineRenderer;
import com.kuronami.musicdiscmaker.platform.Services;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
//? if >=26.1 {
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;
//?} else {
/*import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
*///?}

/** client game-bus events。サーバ離脱時に全再生を止める。 */
@EventBusSubscriber(modid = MusicDiscMaker.MODID, value = Dist.CLIENT)
public final class ClientGameEvents {

    private ClientGameEvents() {
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        com.kuronami.musicdiscmaker.client.audio.ClientPlaybackHandler.resetProtocolMismatchOnDisconnect();
        // 接続が変われば製作機の位置は別物を指す。client 解決の記録を捨てる。
        ClientTrackFallback.clearAll();
        ClientPlaybackManager.get().stopAll();
        //? if <1.21.2 {
/*        if (Services.PLATFORM.isModLoaded("create")) {
            com.kuronami.musicdiscmaker.compat.create.CreateAudioClient.stopAll();
        }
        if (com.kuronami.musicdiscmaker.compat.aeronautics.SableCompat.isLoaded()) {
            com.kuronami.musicdiscmaker.compat.aeronautics.SableAudioClient.stopAll();
        }
*///?}
        if (Services.PLATFORM.isModLoaded("sophisticatedcore")) {
            com.kuronami.musicdiscmaker.compat.sophisticatedcore.SophisticatedCoreCompatClient.stopAll();
        }
        if (Services.PLATFORM.isModLoaded("travelersbackpack")) {
            com.kuronami.musicdiscmaker.compat.travelersbackpack.TravelersBackpackCompatClient.stopAll();
        }
        if (Services.PLATFORM.isModLoaded("additionaladditions")) {
            com.kuronami.musicdiscmaker.compat.pocketjukebox.PocketJukeboxClient.stopAll();
        }
    }

    @SubscribeEvent
    //? if >=26.1 {
    public static void onSubmitSpeakerLink(SubmitCustomGeometryEvent event) {
        SpeakerLinkOutlineRenderer.submitModern(event.getPoseStack(), event.getSubmitNodeCollector(),
                event.getLevelRenderState().cameraRenderState.pos);
    }
    //?} elif >=1.21.11 {
    /*public static void onSubmitSpeakerLink(RenderLevelStageEvent.AfterTranslucentBlocks event) {
        SpeakerLinkOutlineRenderer.renderIntermediateWithSharedBuffer(event.getPoseStack(),
                event.getLevelRenderState().cameraRenderState.pos);
    }
    */
    //?} else {
    /*public static void onSubmitSpeakerLink(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        SpeakerLinkOutlineRenderer.renderLegacy(event.getPoseStack());
    }
    *///?}

}
