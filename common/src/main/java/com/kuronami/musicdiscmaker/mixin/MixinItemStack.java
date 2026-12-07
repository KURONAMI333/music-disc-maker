package com.kuronami.musicdiscmaker.mixin;

//? if >=1.21 {
import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.kuronami.musicdiscmaker.client.DiscTooltipLines;
import com.kuronami.musicdiscmaker.item.CustomMusicDiscItem;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

/**
 * custom music disc のツールチップ各行を一定幅で折り返す。曲名は disc の表示名 (tooltip 先頭行) や
 * 補足行に入るため、長い曲名 (全角 30 文字超など) では既定のツールチップが画面幅レベルに横長になる。
 * 全テキスト行 (名前・アーティスト・長さ) を {@link DiscTooltipLines#MAX_WIDTH}px で複数行へ折り返し、
 * バニラのツールチップ折り返し慣行に近づける。名前が折り返されたときのジャケット画像の位置は
 * {@code MixinTooltipJacketOrder} が直す。
 *
 * <p>{@code getTooltipLines} は vanilla の基底経路で両ローダーが最終的に通るため、単一の common mixin で
 * 足りる (client 専用: font 幅計算に client font を使う)。custom disc 以外・折り返し不要な短い行は素通し、
 * 短い行は元 Component をそのまま残して sub-span のスタイルを保つ。
 */
@Mixin(ItemStack.class)
public abstract class MixinItemStack {

    @Inject(method = "getTooltipLines", at = @At("RETURN"), cancellable = true)
    private void musicdiscmaker$wrapDiscTooltip(Item.TooltipContext context, @Nullable Player player,
            TooltipFlag flag, CallbackInfoReturnable<List<Component>> cir) {
        final ItemStack self = (ItemStack) (Object) this;
        if (!(self.getItem() instanceof CustomMusicDiscItem)) {
            return;
        }
        final List<Component> original = cir.getReturnValue();
        if (original == null || original.isEmpty()) {
            return;
        }

        final Font font = Minecraft.getInstance().font;
        // 折り返しが要らない行だけならリスト自体を作らない (毎フレームの確保を避ける)。
        List<Component> out = null;
        for (int i = 0; i < original.size(); i++) {
            final Component line = original.get(i);
            if (font.width(line) <= DiscTooltipLines.MAX_WIDTH) {
                if (out != null) {
                    out.add(line);
                }
                continue;
            }
            final List<Component> wrapped = DiscTooltipLines.wrap(line, font);
            if (wrapped.size() <= 1) {
                // 1 行にしかならなかった場合は元の Component を残し、sub-span のスタイルを保つ。
                if (out != null) {
                    out.add(line);
                }
                continue;
            }
            if (out == null) {
                out = new ArrayList<>(original.size() + 2);
                out.addAll(original.subList(0, i));
            }
            out.addAll(wrapped);
        }
        if (out != null) {
            cir.setReturnValue(out);
        }
    }
}
//?} else {
/*import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.kuronami.musicdiscmaker.client.DiscTooltipLines;
import com.kuronami.musicdiscmaker.item.CustomMusicDiscItem;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

@Mixin(ItemStack.class)
public abstract class MixinItemStack {

    @Inject(method = "getTooltipLines", at = @At("RETURN"), cancellable = true)
    private void musicdiscmaker$wrapDiscTooltip(@Nullable Player player, TooltipFlag flag,
            CallbackInfoReturnable<List<Component>> cir) {
        final ItemStack self = (ItemStack) (Object) this;
        if (!(self.getItem() instanceof CustomMusicDiscItem)) {
            return;
        }
        final List<Component> original = cir.getReturnValue();
        if (original == null || original.isEmpty()) {
            return;
        }

        final Font font = Minecraft.getInstance().font;
        // 折り返しが要らない行だけならリスト自体を作らない (毎フレームの確保を避ける)。
        List<Component> out = null;
        for (int i = 0; i < original.size(); i++) {
            final Component line = original.get(i);
            if (font.width(line) <= DiscTooltipLines.MAX_WIDTH) {
                if (out != null) {
                    out.add(line);
                }
                continue;
            }
            final List<Component> wrapped = DiscTooltipLines.wrap(line, font);
            if (wrapped.size() <= 1) {
                // 1 行にしかならなかった場合は元の Component を残し、sub-span のスタイルを保つ。
                if (out != null) {
                    out.add(line);
                }
                continue;
            }
            if (out == null) {
                out = new ArrayList<>(original.size() + 2);
                out.addAll(original.subList(0, i));
            }
            out.addAll(wrapped);
        }
        if (out != null) {
            cir.setReturnValue(out);
        }
    }
}
*///?}
