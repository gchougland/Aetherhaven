package com.hexvane.aetherhaven.outpost;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.ModScheduler;
import com.hexvane.aetherhaven.landmark.LandmarksFeature;
import com.hexvane.aetherhaven.plugin.CuriosityEvents;
import com.hexvane.aetherhaven.posting.PostingPlace;
import com.hexvane.aetherhaven.posting.PostingPlaceResolver;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.events.AddWorldEvent;
import com.hypixel.hytale.server.core.universe.world.events.ChunkPreLoadProcessEvent;
import com.hypixel.hytale.server.core.universe.world.events.RemoveWorldEvent;
import com.hypixel.hytale.server.core.universe.world.events.StartWorldEvent;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * Claiming, outpost land and boundary posts. Called once from {@code LandmarksBootstrap.register}; owned by one stage 3 role.
 *
 * <p>What is registered here only ever acts for a town that has an outpost or a landmark that had one: the
 * interactions belong to the Town Standard item and the raised standard block, the resolver is asked only for
 * postings at an outpost, the chunk load hook is one empty-map check, and the world start reconcile does nothing
 * while the Landmarks feature is off.
 */
public final class OutpostBootstrap {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    /** After a world starts, once towns and landmarks are settled. */
    private static final long RECONCILE_DELAY_MS = 4_000L;

    private OutpostBootstrap() {}

    public static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {
        core.getCodecRegistry(Interaction.CODEC)
            .register(RaiseStandardInteraction.TYPE_ID, RaiseStandardInteraction.class, RaiseStandardInteraction.CODEC);
        core.getCodecRegistry(Interaction.CODEC)
            .register(LowerStandardInteraction.TYPE_ID, LowerStandardInteraction.class, LowerStandardInteraction.CODEC);
        core.registerAetherhavenSubcommand(new OutpostCommand());
        // Repairs: the driver, and the floating list's lines (seen by the town's members only).
        host.getEntityRegistry().registerEntity(
            "AetherhavenOutpostListLabel",
            OutpostListLabelEntity.class,
            world -> {
                OutpostListLabelEntity e = new OutpostListLabelEntity();
                if (world != null) {
                    e.loadIntoWorld(world);
                }
                return e;
            },
            OutpostListLabelEntity.CODEC);
        host.getEntityStoreRegistry().registerSystem(new OutpostRepairSystem(core));
        // Residents and resources (stage 5): production on game time, the stockpile, and the resident page behind
        // the standard's Residents, Specialty and Stockpile rows.
        core.getCodecRegistry(Interaction.CODEC)
            .register(UseStockpileInteraction.TYPE_ID, UseStockpileInteraction.class, UseStockpileInteraction.CODEC);
        host.getEntityStoreRegistry().registerSystem(new OutpostProductionSystem(core));
        for (String row : List.of("Residents", "Specialty", "Stockpile")) {
            OutpostStandardPage.setRowOpener(row, (ref, store, townId, outpostId) -> OutpostResidentsPage.open(ref, store, townId, outpostId, null));
        }
        // Upgrades (stage 9): the Upgrade row opens the page that starts the next stage.
        OutpostStandardPage.setRowOpener("Upgrade", (ref, store, townId, outpostId) -> OutpostUpgradePage.open(ref, store, townId, outpostId));
        // Whoever finishes a repair plot (the crew, or an admin's instant finish) leaves the standard's cells alone.
        com.hexvane.aetherhaven.construction.assembly.PlotAssemblyService.setCompletionKeepProvider(OutpostRepairService::keepCellsOf);
        PostingPlaceResolver.register(PostingPlace.Kind.OUTPOST, new OutpostResolver());
        // Using a landmark's socket raises a Town Standard there. Every answer, a refusal included, is ours to give.
        com.hexvane.aetherhaven.landmark.recognise.LandmarkSockets.setUseHandler((world, player, landmark, socket) -> {
            AetherhavenPlugin plugin = AetherhavenPlugin.get();
            if (plugin == null || !player.isValid()) {
                return false;
            }
            com.hypixel.hytale.component.Store<com.hypixel.hytale.server.core.universe.world.storage.EntityStore> store = player.getStore();
            com.hypixel.hytale.server.core.entity.UUIDComponent uuid =
                store.getComponent(player, com.hypixel.hytale.server.core.entity.UUIDComponent.getComponentType());
            com.hypixel.hytale.server.core.universe.PlayerRef identity =
                store.getComponent(player, com.hypixel.hytale.server.core.universe.PlayerRef.getComponentType());
            if (uuid == null || identity == null) {
                return false;
            }
            identity.sendMessage(OutpostClaimService
                .raise(world, plugin, store, player, uuid.getUuid(), socket.x(), socket.y(), socket.z(), true).message());
            return true;
        });

        // A new town may be founded over a wild landmark: the landmark then counts as town land (design 5).
        CuriosityEvents.subscribe(CuriosityEvents.TOWN_CREATED, event -> onTownLandGrew(event.townId()));
        // A claimed landmark that an admin forgets takes its outpost with it.
        CuriosityEvents.subscribe(CuriosityEvents.LANDMARK_FORGOTTEN, event -> onLandmarkForgotten(event.get("landmarkId")));

        // Core prepares a world on both events (a world made or loaded at run time may only get the second).
        host.getEventRegistry().registerGlobal(StartWorldEvent.class, e -> scheduleReconcile(e.getWorld()));
        host.getEventRegistry().registerGlobal(AddWorldEvent.class, e -> scheduleReconcile(e.getWorld()));
        host.getEventRegistry().registerGlobal(RemoveWorldEvent.class, e -> OutpostPending.forgetWorld(e.getWorld().getName()));
        host.getEventRegistry().registerGlobal(
            ChunkPreLoadProcessEvent.class, e -> OutpostPending.onChunkLoading(e.getWorld(), e.getChunk().getIndex()));
    }

    private static void scheduleReconcile(@Nonnull World world) {
        if (!LandmarksFeature.enabled()) {
            return;
        }
        ModScheduler.schedule(() -> {
            if (!world.isAlive()) {
                return;
            }
            world.execute(() -> {
                AetherhavenPlugin plugin = AetherhavenPlugin.get();
                if (plugin == null || !LandmarksFeature.enabled()) {
                    return;
                }
                try {
                    OutpostClaimService.reconcile(world, plugin);
                    OutpostPending.process(world, plugin);
                    // Outposts claimed before repairs existed get their plot now.
                    OutpostRepairService.ensurePlots(world, plugin);
                } catch (RuntimeException e) {
                    LOG.atWarning().withCause(e).log("Outpost reconcile failed for world %s", world.getName());
                }
            });
        }, RECONCILE_DELAY_MS, TimeUnit.MILLISECONDS);
    }

    /** Runs on the thread of the world the town was founded in (where the event is posted). */
    private static void onTownLandGrew(@Nullable UUID townId) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null || townId == null || !LandmarksFeature.enabled()) {
            return;
        }
        World world = worldOfTown(townId);
        if (world != null) {
            onWorldThread(world, () -> OutpostClaimService.markLandmarksInsideTowns(world, plugin));
        }
    }

    private static void onLandmarkForgotten(@Nonnull String landmarkId) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        UUID id;
        try {
            id = UUID.fromString(landmarkId);
        } catch (IllegalArgumentException e) {
            return;
        }
        if (plugin == null) {
            return;
        }
        for (TownManager tm : AetherhavenWorldRegistries.allLoadedTownManagers()) {
            OutpostClaimService.Found found = OutpostClaimService.findByLandmark(tm, id);
            if (found == null) {
                continue;
            }
            World world = Universe.get().getWorld(found.town().getWorldName());
            if (world != null) {
                onWorldThread(world, () -> OutpostClaimService.abandon(
                    world, plugin, found.town(), found.outpost(), null, "landmark_forgotten", true));
            }
            return;
        }
    }

    @Nullable
    private static World worldOfTown(@Nonnull UUID townId) {
        for (TownManager tm : AetherhavenWorldRegistries.allLoadedTownManagers()) {
            TownRecord town = tm.getTown(townId);
            if (town != null) {
                return Universe.get().getWorld(town.getWorldName());
            }
        }
        return null;
    }

    private static void onWorldThread(@Nonnull World world, @Nonnull Runnable task) {
        if (world.isInThread()) {
            task.run();
        } else {
            world.execute(task);
        }
    }

    /**
     * Where an NPC posted at an outpost appears: beside its standard. The interface's defaults then answer "is it
     * loaded" and "is a player near" from that spot. An outpost the town no longer has cannot be found, which the
     * reconciler treats as not loaded and leaves alone.
     */
    static final class OutpostResolver implements PostingPlaceResolver {
        @Nullable
        @Override
        public Vector3d position(@Nonnull World world, @Nonnull TownRecord town, @Nonnull PostingPlace place) {
            List<OutpostRecord> outposts = town.peekOutposts();
            if (outposts == null) {
                return null;
            }
            for (OutpostRecord o : outposts) {
                if (o.id().equalsIgnoreCase(place.id())) {
                    return besideStandard(o);
                }
            }
            return null;
        }
    }

    /** One block east of the standard, at its foot; the ring centre when the row has no standard cell. */
    @Nullable
    static Vector3d besideStandard(@Nonnull OutpostRecord outpost) {
        int[] at = outpost.standardPos();
        return at == null ? null : new Vector3d(at[0] + 1.5, at[1], at[2] + 0.5);
    }
}
