package com.hexvane.aetherhaven.projects;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import com.hexvane.aetherhaven.plugin.AetherhavenFeatures;
import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hexvane.aetherhaven.plugin.GameTimeTickListener;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownMemberBlockAccess;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.BlockPosition;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.OpenCustomUIInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Entry points of the Town Projects feature. The plugin calls these three methods; keep their signatures. */
public final class TownProjectsBootstrap {
    public static final String PAGE_ID = "AetherhavenProjectsBoard";
    public static final String BOARD_ITEM_ID = "Aetherhaven_Project_Board";

    private TownProjectsBootstrap() {}

    /**
     * Runs once during plugin setup, when the catalogs are still empty. Register components, systems, interaction
     * codecs, pages, commands and dialogue actions here.
     */
    public static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {
        OpenCustomUIInteraction.registerCustomPageSupplier(
            core,
            TownProjectsPage.class,
            PAGE_ID,
            (ref, componentAccessor, playerRef, context) -> {
                if (!AetherhavenFeatures.isLoaded(AetherhavenPluginIds.TOWN_PROJECTS)) return null;
                BlockPosition target = context.getTargetBlock();
                if (target == null) return null;
                Store<EntityStore> store = ref.getStore();
                World world = store.getExternalData().getWorld();
                BlockType bt = ChunkSectionBlockUtil.blockType(world, target.x, target.y, target.z);
                if (bt == null || bt == BlockType.EMPTY || !BOARD_ITEM_ID.equals(bt.getId())) return null;
                UUID playerUuid = playerRef.getUuid();
                AetherhavenPlugin plugin = AetherhavenPlugin.get();
                if (playerUuid == null || plugin == null) return null;
                TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
                TownRecord town = tm.findTownContainingBlock(world.getName(), target.x, target.z);
                if (TownMemberBlockAccess.denyIfNotMember(playerRef, town, playerUuid) || town == null) return null;
                // The board is retired: the Community Center took its place. Old boards stay as decoration and say so.
                playerRef.sendMessage(com.hypixel.hytale.server.core.Message.translation("aetherhaven_projects.board.retired"));
                return null;
            }
        );
        core.registerAetherhavenSubcommand(new TownProjectsCommand());
        com.hexvane.aetherhaven.communitycenter.CommunityCenterBootstrap.register(core, host);
        AetherhavenTestCommand.addFeatureCheck(new TownProjectsCheckCommand());
    }

    /** This feature's game-time listener, or null when it needs none. */
    @Nullable
    public static GameTimeTickListener createGameTimeListener(@Nonnull AetherhavenPlugin core) {
        return null;
    }

    /** Runs on every asset catalog reload: server start, /ah reload and a pack registering. Load this feature's JSON here. */
    public static void reloadCatalogs(@Nonnull ClassLoader loader) {
        TownProjectCatalog.reload(loader);
        com.hexvane.aetherhaven.communitycenter.CommunityCenterBootstrap.reloadCatalogs(loader);
    }
}
