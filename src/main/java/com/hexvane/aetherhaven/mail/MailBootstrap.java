package com.hexvane.aetherhaven.mail;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import com.hexvane.aetherhaven.plugin.AetherhavenFeatures;
import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hexvane.aetherhaven.plugin.CuriosityEvents;
import com.hexvane.aetherhaven.plugin.GameTimeTickListener;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.BlockPosition;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.player.PlayerReadyEvent;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.OpenCustomUIInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Entry points of the Mail feature. The plugin calls these three methods; keep their signatures. */
public final class MailBootstrap {
    public static final String PAGE_ID = "AetherhavenMailbox";
    public static final String MAILBOX_ITEM_ID = "Aetherhaven_Mailbox";
    /** Letters arrive from this hour of the game day. */
    static final int DAWN_HOUR = 6;

    private MailBootstrap() {}

    /**
     * Runs once during plugin setup, when the catalogs are still empty. Register components, systems, interaction
     * codecs, pages, commands and dialogue actions here.
     */
    public static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {
        OpenCustomUIInteraction.registerCustomPageSupplier(
            host,
            MailboxPage.class,
            PAGE_ID,
            (ref, componentAccessor, playerRef, context) -> {
                if (!AetherhavenFeatures.isLoaded(AetherhavenPluginIds.MAIL)) {
                    return null;
                }
                UUID playerUuid = playerRef.getUuid();
                AetherhavenPlugin plugin = AetherhavenPlugin.get();
                if (playerUuid == null || plugin == null) {
                    return null;
                }
                Store<EntityStore> store = ref.getStore();
                World world = store.getExternalData().getWorld();
                TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
                TownRecord town = null;
                BlockPosition target = context.getTargetBlock();
                if (target != null) {
                    BlockType bt = ChunkSectionBlockUtil.blockType(world, target.x, target.y, target.z);
                    if (!com.hexvane.aetherhaven.post.MailboxOwner.isMailbox(bt)) {
                        return null;
                    }
                    TownRecord here = tm.findTownContainingBlock(world.getName(), target.x, target.z);
                    if (here != null && here.hasMemberOrOwner(playerUuid)) {
                        town = here;
                    }
                }
                if (town == null) {
                    town = tm.findTownForPlayerInWorld(playerUuid);
                }
                return new MailboxPage(playerRef, town == null ? null : town.getTownId(), target);
            }
        );
        CuriosityEvents.subscribe(CuriosityEvents.ANY, MailService::onEvent);
        host.getEventRegistry().registerGlobal(PlayerReadyEvent.class, MailBootstrap::onReady);
        AetherhavenTestCommand.addFeatureCheck(new MailTestCheck());
        AetherhavenTestCommand.addFeatureCheck(new MailOpenCommand());
        com.hexvane.aetherhaven.post.PlayerMailBootstrap.register(core);
        VillagerMailFlags.register();
        AetherhavenTestCommand.addFeatureCheck(new MailFlagCheck());
        AetherhavenTestCommand.addFeatureCheck(new MailPostOpenCommand());
    }

    private static void onReady(@Nonnull PlayerReadyEvent event) {
        Player player = event.getPlayer();
        if (player == null || player.getWorld() == null) {
            return;
        }
        World world = player.getWorld();
        world.execute(() -> {
            Ref<EntityStore> ref = player.getReference();
            if (ref == null || !ref.isValid()) {
                return;
            }
            PlayerRef playerRef = ref.getStore().getComponent(ref, PlayerRef.getComponentType());
            if (playerRef != null) {
                MailService.remindOnJoin(world, playerRef);
            }
        });
    }

    /** This feature's game-time listener, or null when it needs none. */
    @Nullable
    public static GameTimeTickListener createGameTimeListener(@Nonnull AetherhavenPlugin core) {
        return new GameTimeTickListener() {
            @Override
            public void onSmoothGameMinuteAdvanced(
                @Nonnull Store<EntityStore> store,
                @Nonnull World world,
                @Nonnull WorldTimeResource wtr,
                long prevEpochMinute,
                long newEpochMinute
            ) {
                if (wtr.getGameDateTime().getHour() >= DAWN_HOUR) {
                    MailService.morningRound(world, store, core);
                }
            }

            @Override
            public void onGameTimeDiscontinuity(
                @Nonnull Store<EntityStore> store,
                @Nonnull World world,
                @Nonnull WorldTimeResource wtr,
                @Nonnull Instant from,
                @Nonnull Instant to,
                @Nonnull LocalDateTime toDateTime,
                boolean backward
            ) {
                if (!backward && toDateTime.getHour() >= DAWN_HOUR) {
                    MailService.morningRound(world, store, core);
                }
            }
        };
    }

    /** Runs on every asset catalog reload: server start, /ah reload and a pack registering. Load this feature's JSON here. */
    public static void reloadCatalogs(@Nonnull ClassLoader loader) {
        MailCatalog.reload(loader);
    }
}
