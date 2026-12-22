package com.kuronami.musicdiscmaker.platform;

import com.kuronami.musicdiscmaker.block.BoomboxBlockEntity;
import com.kuronami.musicdiscmaker.block.DiscDyeingTableBlockEntity;
import com.kuronami.musicdiscmaker.block.GoldenJukeboxBlockEntity;
import com.kuronami.musicdiscmaker.block.MusicDiscMakerBlockEntity;
import com.kuronami.musicdiscmaker.menu.BoomboxMenu;
import com.kuronami.musicdiscmaker.menu.AlbumMenu;
import com.kuronami.musicdiscmaker.menu.SpeakerMenu;
import com.kuronami.musicdiscmaker.block.SpeakerBlockEntity;
import com.kuronami.musicdiscmaker.menu.BoomboxSource;
import com.kuronami.musicdiscmaker.menu.DiscDyeingTableMenu;
import com.kuronami.musicdiscmaker.menu.GoldenJukeboxMenu;
import com.kuronami.musicdiscmaker.menu.MusicDiscMakerMenu;
import com.kuronami.musicdiscmaker.platform.services.IMenuHelper;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import java.util.function.Consumer;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
//? if >=26.4 {
/*import net.neoforged.neoforge.common.extensions.IMenuProviderExtension;
*///?}

/**
 * NeoForge 実装: extended menu (BlockPos を client ctor へ運ぶ)。
 * MenuType は {@code IMenuTypeExtension.create} で生成し、open 時は buf に BlockPos を載せる。
 * client ctor は {@code (id, inv, RegistryFriendlyByteBuf)} が buf から BlockPos を読む (menu 側で処理)。
 */
public class NeoForgeMenuHelper implements IMenuHelper {

    @Override
    public MenuType<MusicDiscMakerMenu> createMusicDiscMakerMenuType() {
        //? if >=1.21.2 {
        return IMenuTypeExtension.create(MusicDiscMakerMenu::new);
        //?} else {
        /*return IMenuTypeExtension.create(
                (id, inv, buf) -> new MusicDiscMakerMenu(id, inv, buf.readBlockPos()));
        *///?}
    }

    @Override
    public void openMusicDiscMakerMenu(ServerPlayer player, BlockPos pos) {
        openWithData(player, new SimpleMenuProvider((id, inv, p) -> {
            final BlockEntity be = player.level().getBlockEntity(pos);
            return be instanceof MusicDiscMakerBlockEntity maker
                    ? new MusicDiscMakerMenu(id, inv, maker)
                    : null;
        }, Component.translatable("gui.music_disc_maker.title")), buf -> buf.writeBlockPos(pos));
    }

    @Override
    public MenuType<GoldenJukeboxMenu> createGoldenJukeboxMenuType() {
        //? if >=1.21.2 {
        return IMenuTypeExtension.create(GoldenJukeboxMenu::new);
        //?} else {
        /*return IMenuTypeExtension.create(
                (id, inv, buf) -> new GoldenJukeboxMenu(id, inv, buf.readBlockPos()));
        *///?}
    }

    @Override
    public void openGoldenJukeboxMenu(ServerPlayer player, BlockPos pos) {
        openWithData(player, new SimpleMenuProvider((id, inv, p) -> {
            final BlockEntity be = player.level().getBlockEntity(pos);
            return be instanceof GoldenJukeboxBlockEntity jukebox
                    ? new GoldenJukeboxMenu(id, inv, jukebox)
                    : null;
        //? if >=1.21.2 {
        }, Component.translatable("block.music_disc_maker.golden_jukebox")), buf -> buf.writeBlockPos(pos));
        //?} else {
        /*}, Component.translatable("gui.music_disc_maker.golden_jukebox.title")), buf -> buf.writeBlockPos(pos));
        *///?}
    }

    @Override
    public MenuType<SpeakerMenu> createSpeakerMenuType() {
        //? if >=1.21.2 {
        return IMenuTypeExtension.create(SpeakerMenu::new);
        //?} else {
        /*return IMenuTypeExtension.create(
                (id, inv, buf) -> new SpeakerMenu(id, inv, buf.readBlockPos()));
        *///?}
    }

    @Override
    public void openSpeakerMenu(ServerPlayer player, BlockPos pos) {
        openWithData(player, new SimpleMenuProvider((id, inv, p) -> {
            final BlockEntity be = player.level().getBlockEntity(pos);
            return be instanceof SpeakerBlockEntity table
                    ? new SpeakerMenu(id, inv, table)
                    : null;
        }, Component.translatable("block.music_disc_maker.speaker")), buf -> buf.writeBlockPos(pos));
    }

    @Override
    public MenuType<DiscDyeingTableMenu> createDiscDyeingTableMenuType() {
        //? if >=1.21.2 {
        return IMenuTypeExtension.create(DiscDyeingTableMenu::new);
        //?} else {
        /*return IMenuTypeExtension.create(
                (id, inv, buf) -> new DiscDyeingTableMenu(id, inv, buf.readBlockPos()));
        *///?}
    }

    @Override
    public void openDiscDyeingTableMenu(ServerPlayer player, BlockPos pos) {
        openWithData(player, new SimpleMenuProvider((id, inv, p) -> {
            final BlockEntity be = player.level().getBlockEntity(pos);
            return be instanceof DiscDyeingTableBlockEntity table
                    ? new DiscDyeingTableMenu(id, inv, table)
                    : null;
        }, Component.translatable("block.music_disc_maker.disc_dyeing_table")), buf -> buf.writeBlockPos(pos));
    }

    @Override
    public MenuType<BoomboxMenu> createBoomboxMenuType() {
        return IMenuTypeExtension.create(BoomboxMenu::new);
    }

    @Override
    public void openBoomboxMenu(ServerPlayer player, BoomboxSource source) {
        // 設置した機体は BE が実在する時だけ開く。手持ちは常に開く (スタックは menu 側が持たない)。
        if (source.isPlaced()
                && !(player.level().getBlockEntity(source.pos()) instanceof BoomboxBlockEntity)) {
            return;
        }
        openWithData(player, new SimpleMenuProvider(
                (id, inv, p) -> new BoomboxMenu(id, inv, source),
                Component.translatable("block.music_disc_maker.boombox")),
                buf -> BoomboxSource.STREAM_CODEC.encode(buf, source));
    }

    @Override
    public MenuType<AlbumMenu> createAlbumMenuType() { return IMenuTypeExtension.create(AlbumMenu::new); }

    @Override
    public MenuType<AlbumMenu> createGoldenAlbumMenuType() { return IMenuTypeExtension.create(AlbumMenu::golden); }

    @Override
    public void openAlbumMenu(ServerPlayer player, BoomboxSource source) {
        openWithData(player, new SimpleMenuProvider((id, inv, p) -> AlbumMenu.forHeld(id, inv, source),
                AlbumMenu.title(player, source)),
                buf -> BoomboxSource.STREAM_CODEC.encode(buf, source));
    }

    @Override
    public MenuType<com.kuronami.musicdiscmaker.menu.GoldenJukeboxMenu> createGoldenJukeboxCartMenuType() {
        // client ctor が buf を直接受け、entityId を読んで level().getEntity で引く。
        return IMenuTypeExtension.create(com.kuronami.musicdiscmaker.menu.GoldenJukeboxMenu::forCartBuf);
    }

    @Override
    public void openGoldenJukeboxCartMenu(ServerPlayer player,
            com.kuronami.musicdiscmaker.entity.GoldenJukeboxMinecartEntity cart) {
        if (cart.isRemoved()) {
            return;
        }
        openWithData(player, new SimpleMenuProvider(
                (id, inv, p) -> new com.kuronami.musicdiscmaker.menu.GoldenJukeboxMenu(id, inv, cart.jukebox()),
                Component.translatable("entity.music_disc_maker.golden_jukebox_minecart")),
                buf -> buf.writeVarInt(cart.getId()));
    }

    //? if >=26.4 {
    /*/^*
     * 26.4 は {@code ServerPlayer#openMenu(MenuProvider, Consumer)} が無くなり、
     * client へ渡す追加データは {@link IMenuProviderExtension#writeClientSideData} を
     * 実装した MenuProvider が書く形になった。呼び出し側は従来どおり consumer を渡せる。
     ^/
    private static void openWithData(ServerPlayer player, MenuProvider provider,
            Consumer<RegistryFriendlyByteBuf> writer) {
        player.openMenu(new WithClientData(provider, writer));
    }

    private record WithClientData(MenuProvider delegate, Consumer<RegistryFriendlyByteBuf> writer)
            implements MenuProvider, IMenuProviderExtension {
        @Override
        public Component getDisplayName() {
            return delegate.getDisplayName();
        }

        @Override
        public AbstractContainerMenu createMenu(int id, Inventory inventory, Player player) {
            return delegate.createMenu(id, inventory, player);
        }

        @Override
        public void writeClientSideData(AbstractContainerMenu menu, RegistryFriendlyByteBuf buffer) {
            writer.accept(buffer);
        }
    }
    *///?} else {
    private static void openWithData(ServerPlayer player, MenuProvider provider,
            Consumer<RegistryFriendlyByteBuf> writer) {
        player.openMenu(provider, writer);
    }
    //?}
}
