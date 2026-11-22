package com.hexvane.aetherhaven.noticeboard;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import com.hexvane.aetherhaven.plugin.AetherhavenFeatures;
import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hexvane.aetherhaven.plugin.GameTimeTickListener;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownPlayerResolution;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.BlockPosition;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.OpenCustomUIInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Entry points of the Town Notice Board feature. The plugin calls these three methods; keep their signatures. */
public final class NoticeBoardBootstrap {
    public static final String BLOCK_ID = "Aetherhaven_Notice_Board";

    private NoticeBoardBootstrap() {}

    /**
     * Runs once during plugin setup, when the catalogs are still empty. Register components, systems, interaction
     * codecs, pages, commands and dialogue actions here.
     */
    public static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {
        OpenCustomUIInteraction.registerCustomPageSupplier(core, NoticeBoardPage.class, NoticeBoardPage.PAGE_ID,
            (ref, componentAccessor, playerRef, context) -> {
                if (!AetherhavenFeatures.isLoaded(AetherhavenPluginIds.NOTICE_BOARD)) {
                    return null;
                }
                BlockPosition target = context.getTargetBlock();
                AetherhavenPlugin plugin = AetherhavenPlugin.get();
                if (target == null || plugin == null || playerRef.getUuid() == null) {
                    return null;
                }
                Store<EntityStore> store = ref.getStore();
                World world = store.getExternalData().getWorld();
                BlockType bt = ChunkSectionBlockUtil.blockType(world, target.x, target.y, target.z);
                if (bt == null || bt == BlockType.EMPTY || !BLOCK_ID.equals(bt.getId())) {
                    return null;
                }
                TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
                TownRecord town = tm.findTownContainingBlock(world.getName(), target.x, target.z);
                if (town == null) {
                    town = TownPlayerResolution.resolveActiveTown(world, store, ref, tm);
                }
                if (town == null) {
                    playerRef.sendMessage(Message.translation("aetherhaven_noticeboard.noTown"));
                    return null;
                }
                return new NoticeBoardPage(playerRef, town.getTownId());
            });
        AetherhavenTestCommand.addFeatureCheck(new NoticeBoardCheckCommand());
        AetherhavenTestCommand.addFeatureCheck(new NoticeBoardOpenCommand());
    }

    /** This feature's game-time listener, or null when it needs none. */
    @Nullable
    public static GameTimeTickListener createGameTimeListener(@Nonnull AetherhavenPlugin core) {
        return NoticeBoardService.listener(core);
    }

    /** Runs on every asset catalog reload: server start, /ah reload and a pack registering. Load this feature's JSON here. */
    public static void reloadCatalogs(@Nonnull ClassLoader loader) {
        NoticeBoardCatalog.reload(loader);
    }
}
