package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import com.hexvane.aetherhaven.plugin.GameTimeTickListener;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hypixel.hytale.protocol.packets.interface_.Page;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Entry points of the Museum feature. The plugin calls these three methods; keep their signatures. */
public final class MuseumBootstrap {
    /** Dialogue action that opens the Museum page. The Curator uses it. */
    public static final String DIALOGUE_OPEN = "open_museum";

    private MuseumBootstrap() {}

    /**
     * Runs once during plugin setup, when the catalogs are still empty. Register components, systems, interaction
     * codecs, pages, commands and dialogue actions here.
     */
    public static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {
        MuseumPage.register(core); // m-ledger: page id AetherhavenMuseumLedger for the Ledger block
        core.getDialogueActionRegistry().register(DIALOGUE_OPEN, (action, playerRef, store, out, npcRef) -> {
            // The Curator's own town, so a member of two towns sees the Museum they are standing in.
            var binding = npcRef == null || !npcRef.isValid() ? null : store.getComponent(npcRef, TownVillagerBinding.getComponentType());
            UUID townId = binding == null ? null : binding.getTownId();
            out.setCloseDialogue(true);
            out.setAfterClose(() -> {
                if (!playerRef.isValid()) {
                    return;
                }
                PlayerRef player = store.getComponent(playerRef, PlayerRef.getComponentType());
                if (player != null && MuseumService.open(playerRef, store, player, true, townId)) {
                    return;
                }
                // Nothing opened to replace the dialogue, which was told to close: close it here.
                Player entity = store.getComponent(playerRef, Player.getComponentType());
                if (entity != null) {
                    entity.getPageManager().setPage(playerRef, store, Page.None);
                }
            });
        });
        core.registerAetherhavenSubcommand(new MuseumCommand());
        AetherhavenTestCommand.addFeatureCheck(new MuseumCheckCommand());
        AetherhavenTestCommand.addFeatureCheck(new MuseumCheckCommand.Open());
        // The walk-in Museum: the three block interactions and the in-server checks that count real displays.
        var interactions = core.getCodecRegistry(com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction.CODEC);
        interactions.register(MuseumBlockUse.DISPLAY_TYPE, MuseumBlockUse.Display.class, MuseumBlockUse.Display.CODEC);
        interactions.register(MuseumBlockUse.DOOR_TYPE, MuseumBlockUse.Door.class, MuseumBlockUse.Door.CODEC);
        interactions.register(MuseumBlockUse.CRATE_TYPE, MuseumBlockUse.Crate.class, MuseumBlockUse.Crate.CODEC);
        AetherhavenTestCommand.addFeatureCheck(new MuseumSliceCheck());
        AetherhavenTestCommand.addFeatureCheck(new MuseumSliceCheck.After());
        // Nobody digs up or builds in the galleries (Creative excepted).
        host.getEntityStoreRegistry().registerSystem(new MuseumInteriorProtection.Breaking());
        host.getEntityStoreRegistry().registerSystem(new MuseumInteriorProtection.Damaging());
        host.getEntityStoreRegistry().registerSystem(new MuseumInteriorProtection.Placing());
        AetherhavenTestCommand.addFeatureCheck(new MuseumProtectionCheck());
        // Each of these registers its own systems and checks, so this method need not change again.
        MuseumFixtures.register(core, host);
        MuseumInteriorLifecycle.register(core, host);
    }

    /** This feature's game-time listener, or null when it needs none. */
    @Nullable
    public static GameTimeTickListener createGameTimeListener(@Nonnull AetherhavenPlugin core) {
        return null;
    }

    /** Runs on every asset catalog reload: server start, /ah reload and a pack registering. Load this feature's JSON here. */
    public static void reloadCatalogs(@Nonnull ClassLoader loader) {
        MuseumCatalog.reload(loader);
        MuseumInteriorLayout.reload(loader);
    }
}
