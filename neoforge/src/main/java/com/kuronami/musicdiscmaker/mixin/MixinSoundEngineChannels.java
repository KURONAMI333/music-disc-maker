package com.kuronami.musicdiscmaker.mixin;

import java.util.Map;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.kuronami.musicdiscmaker.client.audio.StreamingChannelPool;
import com.kuronami.musicdiscmaker.client.audio.SoundEngineChannelAccess;
import com.kuronami.musicdiscmaker.client.audio.DiscSoundInstance;
import com.kuronami.musicdiscmaker.client.audio.NativeCursorAccess;
import com.kuronami.musicdiscmaker.client.audio.PlaybackSessionRegistry;
import com.mojang.blaze3d.audio.Library;

//? if >=26.4 {
/*import net.minecraft.client.gui.components.debug.DebugFact;
*///?}
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.ChannelAccess;
import net.minecraft.client.sounds.SoundEngine;

/**
 * SoundEngine の private {@code instanceToChannel} を経由して、再生中チャンネルの線形減衰半径と
 * 相対座標フラグを ライブ更新する ({@link SoundEngineChannelAccess})。強化版ジュークボックスの範囲
 * スライダーと指向性トグルを、音量と同様に再ストリームなしで即反映するために使う。
 *
 * <p>{@code @Shadow} フィールド読み + duck メソッド追加のみ = {@code play}/{@code tickNonPaused} の
 * bytecode には触れない。旧 {@code MixinSoundEngine} の {@code @Redirect} が 26.2 で streaming を
 * 壊した型とは別系統。
 */
@Mixin(SoundEngine.class)
public abstract class MixinSoundEngineChannels implements SoundEngineChannelAccess {

    @Shadow
    private Map<SoundInstance, ChannelAccess.ChannelHandle> instanceToChannel;

    @Shadow
    private Library library;

    // 1.21.11 までに tickNonPaused は tickInGameSound に改名された (tick(false) から毎 tick 呼ばれる同じ処理)。
    //? if >=1.21.11 {
    @Inject(method = "tickInGameSound", at = @At("TAIL"))
    //?} else {
    /*@Inject(method = "tickNonPaused", at = @At("TAIL"))
    *///?}
    private void mdm$sampleExtensionPlaybackCursors(CallbackInfo ci) {
        if (!PlaybackSessionRegistry.hasActiveSessions()) return;
        this.instanceToChannel.forEach((instance, handle) -> {
            if (instance instanceof DiscSoundInstance disc && disc.playbackSessionId() != null) {
                handle.execute(channel -> ((NativeCursorAccess) channel).mdm$publishPlaybackPosition());
            }
        });
    }

    @Override
    public void mdm$updateLinearAttenuation(SoundInstance instance, float linearAttenuation) {
        final ChannelAccess.ChannelHandle handle = this.instanceToChannel.get(instance);
        if (handle != null) {
            handle.execute(channel -> channel.linearAttenuation(linearAttenuation));
        }
    }

    @Override
    public void mdm$setRelative(SoundInstance instance, boolean relative) {
        final ChannelAccess.ChannelHandle handle = this.instanceToChannel.get(instance);
        if (handle != null) {
            handle.execute(channel -> channel.setRelative(relative));
        }
    }

    //? if >=26.4 {
    /*/^* 26.4 の Library は debug 文字列を返さず、DebugFact へ書き込む。既存の文字列 parse へ戻す。 ^/
    private String mdm$channelDebugString() {
        final DebugFact fact = new DebugFact();
        this.library.getChannelDebugString(fact);
        return fact.result().getString();
    }
    *///?}

    @Override
    public int mdm$streamingPoolLimit() {
        //? if >=26.4 {
        /*return StreamingChannelPool.actualStreamingLimit(mdm$channelDebugString());
        *///?} elif >=26.1 {
        return StreamingChannelPool.actualStreamingLimit(this.library.getChannelDebugString());
        //?} else {
        /*return StreamingChannelPool.actualStreamingLimit(this.library.getDebugString());
        *///?}
    }

    @Override
    public int mdm$streamingPoolUsed() {
        //? if >=26.4 {
        /*return StreamingChannelPool.actualStreamingUsed(mdm$channelDebugString());
        *///?} elif >=26.1 {
        return StreamingChannelPool.actualStreamingUsed(this.library.getChannelDebugString());
        //?} else {
        /*return StreamingChannelPool.actualStreamingUsed(this.library.getDebugString());
        *///?}
    }
}
