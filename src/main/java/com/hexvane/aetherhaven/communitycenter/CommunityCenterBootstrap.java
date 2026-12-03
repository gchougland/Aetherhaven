package com.hexvane.aetherhaven.communitycenter;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.ModScheduler;
import com.hexvane.aetherhaven.plugin.AetherhavenFeatures;
import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hexvane.aetherhaven.projects.ProjectDefinition;
import com.hexvane.aetherhaven.projects.TownProjectsPage;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownMemberBlockAccess;
import com.hexvane.aetherhaven.town.TownPopulation;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hexvane.aetherhaven.world.PersistentWorldSupport;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.BlockPosition;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.universe.world.events.AddWorldEvent;
import com.hypixel.hytale.server.core.universe.world.events.RemoveWorldEvent;
import com.hypixel.hytale.server.core.universe.world.events.StartWorldEvent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.OpenCustomUIInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import javax.annotation.Nonnull;

/** Entry points of the Community Center, registered as part of the Town Projects feature pack it replaces. */
public final class CommunityCenterBootstrap {
    public static final String PAGE_ID = "AetherhavenCommunityStation";
    /** Every this often each world checks its towns' Community Centers for rooms to restore and stations to put back. */
    private static final long RECONCILE_MS = 20_000L;
    private static final Map<String, ScheduledFuture<?>> TASKS = new ConcurrentHashMap<>();

    private CommunityCenterBootstrap() {}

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
                if (bt == null || !RoomRepairService.isAnyStation(bt.getId())) {
                    return null;
                }
                UUID playerUuid = playerRef.getUuid();
                AetherhavenPlugin plugin = AetherhavenPlugin.get();
                if (playerUuid == null || plugin == null) return null;
                TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
                TownRecord town = tm.findTownContainingBlock(world.getName(), target.x, target.z);
                if (TownMemberBlockAccess.denyIfNotMember(playerRef, town, playerUuid) || town == null) return null;
                ProjectDefinition bundle = RoomRepairService.bundleAt(plugin, town, target.x, target.y, target.z);
                CommunityRoom room = bundle == null ? null : CommunityCenterCatalog.get().roomOfBundle(bundle.id);
                if (room == null) return null;
                return new TownProjectsPage(playerRef, town.getTownId(), new RoomProjectSource(room.id), bundle.id);
            }
        );
        core.getDialogueConditionRegistry().register("town_level_at_least", (condition, player, store, npc) -> {
            int need = condition.has("level") ? condition.get("level").getAsInt() : 1;
            TownRecord town = townOf(player, store);
            return town != null && TownPopulation.levelFor(TownPopulation.count(town)) >= need;
        });
        host.getEventRegistry().registerGlobal(StartWorldEvent.class, e -> worldStarted(e.getWorld()));
        host.getEventRegistry().registerGlobal(AddWorldEvent.class, e -> worldStarted(e.getWorld()));
        host.getEventRegistry().registerGlobal(RemoveWorldEvent.class, e -> worldStopped(e.getWorld()));
        core.registerAetherhavenSubcommand(new CommunityCenterCommand());
    }

    public static void reloadCatalogs(@Nonnull ClassLoader loader) {
        CommunityCenterCatalog.reload(loader);
    }

    private static TownRecord townOf(com.hypixel.hytale.component.Ref<EntityStore> player, Store<EntityStore> store) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        UUIDComponent id = store.getComponent(player, UUIDComponent.getComponentType());
        if (plugin == null || id == null) return null;
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(store.getExternalData().getWorld(), plugin);
        return tm.findTownForPlayerInWorld(id.getUuid());
    }

    static void worldStarted(@Nonnull World world) {
        if (PersistentWorldSupport.isTemporaryInstance(world)) return;
        TASKS.computeIfAbsent(world.getName(), name -> ModScheduler.scheduleAtFixedRate(() -> {
            if (!world.isAlive()) {
                worldStopped(world);
                return;
            }
            world.execute(() -> reconcile(world));
        }, RECONCILE_MS, RECONCILE_MS, TimeUnit.MILLISECONDS));
    }

    static void worldStopped(@Nonnull World world) {
        ScheduledFuture<?> t = TASKS.remove(world.getName());
        if (t != null) t.cancel(false);
    }

    /** Restores rooms a swap still owes and puts missing stations back, for every town of this world. World thread. */
    static void reconcile(@Nonnull World world) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null || !AetherhavenFeatures.isLoaded(AetherhavenPluginIds.TOWN_PROJECTS)) return;
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        for (TownRecord town : tm.allTowns()) {
            if (!world.getName().equals(town.getWorldName())) continue;
            if (LegacyProjectsRefund.run(town)) tm.updateTown(town);
            if (RoomRepairService.plot(plugin, town) == null) continue;
            boolean owed = false;
            for (CommunityRoom room : CommunityCenterCatalog.get().rooms()) {
                if (CommunityCenterRules.needsSwap(town.peekProjects(), room)) owed = true;
            }
            if (owed) RoomRepairService.applyPending(world, plugin, town.getTownId());
            RoomRepairService.placeAllStations(world, plugin, town);
        }
    }
}
