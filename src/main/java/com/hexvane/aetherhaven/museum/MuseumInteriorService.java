package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.construction.ConstructionPasteOps;
import com.hexvane.aetherhaven.construction.ConstructionPrefabSequence;
import com.hexvane.aetherhaven.prefab.PrefabResolveUtil;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.builtin.instances.InstancesPlugin;
import com.hypixel.hytale.builtin.instances.config.InstanceWorldConfig;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.prefab.selection.buffer.impl.IPrefabBuffer;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.spawn.GlobalSpawnProvider;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/**
 * A town's walk-in Museum: one kept interior world per town, made from the {@code Aetherhaven_Museum} template and
 * named {@code instance-aetherhaven_museum-<townId>}. The interior holds only blocks and display entities; what is
 * donated stays in {@link TownMuseum} on the town's own world, and the displays are made to match it here.
 */
public final class MuseumInteriorService {
    public static final String WORLD_PREFIX = "instance-aetherhaven_museum-";
    private static final String STAND_IN_FLOOR = "Rock_Stone";
    private static final String PLINTH_BLOCK = "Aetherhaven_Museum_Plinth";
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    /** Opens under way, per town. Only touched on the town's home world thread and by the completion below. */
    private static final java.util.Map<UUID, CompletableFuture<World>> OPENING = new java.util.concurrent.ConcurrentHashMap<>();
    /** How long an open may take before it fails and frees the Door (hunt2 worlds 5). */
    static final long OPEN_TIMEOUT_SECONDS = 60L;
    /** How the last open of a town got its world and what it did to the displays. For the in-server checks. */
    private static final java.util.Map<UUID, OpenReport> LAST_OPEN = new java.util.concurrent.ConcurrentHashMap<>();
    /**
     * What layout version 1 built, as {minX, minY, minZ, maxX, maxY, maxZ} in the interior world. A town that built
     * its interior before bounds were recorded has no record of them, so they are kept here: rotunda, hall, Relics
     * wing as they were pasted (each one cell wider all round, as the paste woke them).
     */
    static final int[][] VERSION_1_BOUNDS = {
        {-1, 127, -1, 18, 139, 19},
        {4, 127, -13, 13, 137, 0},
        {-11, 127, -14, 5, 137, 0},
    };

    /** How an open got its world: made new, found in memory, or loaded from its folder after it slept. */
    public enum Source { NEW, IN_MEMORY, FROM_DISK }

    public record OpenReport(@Nonnull Source source, boolean rebuilt, int cleared, int spawned, int removed, int kept) {}

    /** The last finished open of a town on this server run, or null. */
    @Nullable
    public static OpenReport lastOpen(@Nonnull UUID townId) {
        return LAST_OPEN.get(townId);
    }

    /** An open of this town that is under way now, or null. */
    @Nullable
    static CompletableFuture<World> openingOf(@Nonnull UUID townId) {
        CompletableFuture<World> running = OPENING.get(townId);
        return running == null || running.isDone() ? null : running;
    }

    private MuseumInteriorService() {}

    @Nonnull
    public static String worldName(@Nonnull UUID townId) {
        return WORLD_PREFIX + townId;
    }

    /** The town an interior world belongs to, read from its name. Null for any other world. */
    @Nullable
    public static UUID townIdOf(@Nonnull World world) {
        String name = world.getName();
        if (name == null || !name.toLowerCase(Locale.ROOT).startsWith(WORLD_PREFIX)) {
            return null;
        }
        try {
            return UUID.fromString(name.substring(WORLD_PREFIX.length()));
        } catch (IllegalArgumentException notATown) {
            return null;
        }
    }

    public static boolean isInterior(@Nonnull World world) {
        if (townIdOf(world) == null) {
            return false;
        }
        InstanceWorldConfig instance = InstanceWorldConfig.get(world.getWorldConfig());
        return instance != null;
    }

    /** The loaded interior of a town, or null when it was never made or is not loaded. */
    @Nullable
    public static World loadedInterior(@Nonnull UUID townId) {
        return Universe.get().getWorld(worldName(townId));
    }

    /**
     * The world a town's record lives in. Works cold after a restart: the town is looked up by id across the loaded
     * town managers. Null when no loaded world knows the town.
     */
    @Nullable
    public static World homeOf(@Nonnull UUID townId) {
        TownRecord town = AetherhavenWorldRegistries.getTownAcrossWorlds(townId, null);
        if (town == null || town.getWorldName() == null) {
            return null;
        }
        return Universe.get().getWorld(town.getWorldName());
    }

    /** What the town record shows, as slot keys. Any thread; the record is read on the home world's thread. */
    @Nonnull
    public static CompletableFuture<Set<String>> shownKeys(@Nonnull World home, @Nonnull UUID townId) {
        return CompletableFuture.supplyAsync(() -> shownKeysNow(home, townId), home);
    }

    /** Home world thread. */
    @Nonnull
    public static Set<String> shownKeysNow(@Nonnull World home, @Nonnull UUID townId) {
        Set<String> keys = new HashSet<>();
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return keys;
        }
        TownRecord town = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin).getTown(townId);
        TownMuseum museum = town == null ? null : town.peekMuseum();
        if (museum == null) {
            return keys;
        }
        for (var wing : museum.wings().entrySet()) {
            for (String itemId : wing.getValue().donated().keySet()) {
                keys.add(wing.getKey() + ":" + itemId);
            }
        }
        return keys;
    }

    /**
     * Home world thread. Gives the town's interior, making it on the first call: creates or loads the world, pastes
     * the gallery modules when the world is new or the layout is newer than the one this town built, then makes the
     * displays match the town record. Safe to call again and again.
     */
    @Nonnull
    public static CompletableFuture<World> open(@Nonnull World home, @Nonnull UUID townId, @Nonnull Transform returnPoint) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        MuseumInteriorLayout layout = MuseumInteriorLayout.current();
        if (plugin == null) {
            return CompletableFuture.failedFuture(new IllegalStateException("Aetherhaven is not loaded"));
        }
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
        TownRecord town = tm.getTown(townId);
        if (town == null) {
            return CompletableFuture.failedFuture(new IllegalStateException("No town " + townId + " in " + home.getName()));
        }
        if (!InstancesPlugin.doesInstanceAssetExist(layout.template())) {
            return CompletableFuture.failedFuture(new IllegalStateException("No instance template named " + layout.template()));
        }
        if (MuseumInteriorLifecycle.dissolved(townId)) {
            return CompletableFuture.failedFuture(new IllegalStateException("Town " + townId + " was dissolved"));
        }
        String name = worldName(townId);
        Universe universe = Universe.get();
        // A second open while one is under way (two players at the door, a double press) joins it: spawning the same
        // world name twice, or pasting twice at once, must never happen.
        CompletableFuture<World> running = OPENING.get(townId);
        if (running != null && !running.isDone()) {
            return running;
        }
        // An interior that is being put to sleep this moment is still in the universe's map until its world has
        // stopped: wait for the sleep to end, then open again and load it from its folder.
        CompletableFuture<Void> sleeping = MuseumInteriorLifecycle.beginOpen(townId);
        if (sleeping != null) {
            return sleeping.handle((done, error) -> null)
                .thenCompose(ignored -> CompletableFuture.supplyAsync(() -> open(home, townId, returnPoint), home))
                .thenCompose(again -> again);
        }
        // From here the sweep leaves this interior alone until endOpen.
        CompletableFuture<World> opened;
        try {
            World loaded = universe.getWorld(name);
            boolean onDisk = loaded == null && universe.isWorldLoadable(name);
            boolean fresh = loaded == null && !onDisk;
            TownMuseum museum = town.peekMuseum();
            int built = fresh || museum == null ? -1 : museum.builtInteriorLayout();
            String builtSignature = fresh || museum == null ? null : museum.builtInteriorSignature();
            List<int[]> oldBounds = fresh || museum == null ? List.of() : museum.builtInteriorBounds();
            CompletableFuture<World> world;
            Source source;
            if (loaded != null) {
                world = CompletableFuture.completedFuture(loaded);
                source = Source.IN_MEMORY;
            } else if (onDisk) {
                // Kept from an earlier run, or put to sleep: load it as it is, never copy the template over it.
                world = universe.loadWorld(name);
                source = Source.FROM_DISK;
                LOG.atInfo().log("Museum interior %s: woken from its folder", name);
            } else {
                world = InstancesPlugin.get().spawnInstance(layout.template(), name, home, returnPoint, config -> {
                    config.setDeleteOnRemove(false);
                    if (com.hypixel.hytale.server.core.asset.type.gameplay.GameplayConfig.getAssetMap().getAsset(GAMEPLAY_CONFIG) != null) {
                        config.setGameplayConfig(GAMEPLAY_CONFIG);
                    }
                    config.setSpawnProvider(new GlobalSpawnProvider(arrivalTransform(layout)));
                });
                source = Source.NEW;
            }
            opened = world.thenCompose(interior -> prepare(home, interior, townId, layout, built, builtSignature, oldBounds, source));
        } catch (RuntimeException e) {
            MuseumInteriorLifecycle.endOpen(townId);
            return CompletableFuture.failedFuture(e);
        }
        // m2-fix-guard (hunt2 worlds 5): an open whose world or section load never answers must not keep the Door and
        // the lifecycle for good. After OPEN_TIMEOUT_SECONDS the open fails (the player at the Door is sent back and
        // told), the next press tries again, and the sweep may put the interior to sleep. A real open takes well under
        // a second for the 16 rooms (the build logs about 50 to 150 ms), plus up to about 11 s of settling.
        opened.orTimeout(OPEN_TIMEOUT_SECONDS, java.util.concurrent.TimeUnit.SECONDS);
        OPENING.put(townId, opened);
        opened.whenComplete((done, error) -> {
            OPENING.remove(townId, opened);
            MuseumInteriorLifecycle.endOpen(townId);
            if (error instanceof java.util.concurrent.TimeoutException) {
                LOG.atWarning().log("Museum interior %s: the open did not finish within %s s; the Door is free again", name, OPEN_TIMEOUT_SECONDS);
            }
        });
        return opened;
    }

    @Nonnull
    private static Transform arrivalTransform(@Nonnull MuseumInteriorLayout layout) {
        int[] at = layout.arrival();
        return new Transform(
            new Vector3d(at[0] + 0.5, at[1], at[2] + 0.5),
            new Rotation3f(0f, (float) Math.toRadians(layout.arrivalYawDegrees()), 0f));
    }

    private static CompletableFuture<World> prepare(
        World home, World interior, UUID townId, MuseumInteriorLayout layout, int built, @Nullable String builtSignature, List<int[]> recordedBounds, Source source) {
        // A generated layout is rebuilt when the identity of what is pasted changed (a room came or went, a prefab
        // was edited), not only when a number rose (DESIGN 4.2 step 5).
        String signature = layout.signature();
        boolean changed = signature != null && !signature.isEmpty() && !signature.equals(builtSignature);
        boolean due = built < layout.layoutVersion() || changed;
        // m2-fix-guard: also a build recorded as partial (one version under the current, see below) is never redone
        // under a visitor; within one run nobody can stand in galleries of an older version otherwise.
        if (due && built >= layout.layoutVersion() - 1 && interior.getPlayerCount() > 0) {
            // A reload changed the plan while somebody is inside: they keep the galleries they stand in until the
            // interior next sleeps.
            LOG.atInfo().log("Museum interior %s: the plan changed (%s, built %s) but %s players are inside; it is rebuilt at its next opening",
                interior.getName(), signature, builtSignature, interior.getPlayerCount());
            due = false;
        }
        boolean build = due;
        if (signature != null) {
            LOG.atInfo().log("Museum interior %s: plan signature %s, built signature %s, built version %s -> %s", interior.getName(), signature, builtSignature, built, build ? "BUILD" : "keep");
        }
        List<Paste> pastes = build ? resolveModules(layout) : List.of();
        // What an older layout built here and must be cleared before the new one is pasted.
        List<int[]> oldBounds = !build || built < 0 ? List.<int[]>of()
            : !recordedBounds.isEmpty() ? recordedBounds
            : built == 1 ? List.of(VERSION_1_BOUNDS) : List.<int[]>of();
        int[] cleared = new int[1];
        List<int[]> cells = new ArrayList<>(MuseumDisplayService.cellsOf(layout.slots()));
        int[] arrival = layout.arrival();
        cells.add(arrival);
        cells.add(new int[] {arrival[0], arrival[1] - 1, arrival[2]});
        for (Paste paste : pastes) {
            cells.addAll(MuseumDisplayService.sectionCells(paste.minX, paste.minY, paste.minZ, paste.maxX, paste.maxY, paste.maxZ));
        }
        List<int[]> newBounds = new ArrayList<>();
        for (Paste paste : pastes) {
            newBounds.add(new int[] {paste.minX, paste.minY, paste.minZ, paste.maxX, paste.maxY, paste.maxZ});
        }
        if (build && pastes.isEmpty()) {
            int[] floor = standInFloor(layout);
            cells.addAll(MuseumDisplayService.sectionCells(floor[0], floor[1], floor[2], floor[3], floor[1] + 2, floor[4]));
            newBounds.add(new int[] {floor[0], floor[1], floor[2], floor[3], floor[1] + 2, floor[4]});
        }
        // The old room is woken too: its blocks are cleared, and its displays must be in memory to be found and
        // moved (a display in a sleeping section is invisible to the reconcile and would be left behind as a twin).
        for (int[] box : oldBounds) {
            cells.addAll(MuseumDisplayService.sectionCells(box[0], box[1], box[2], box[3], box[4], box[5]));
        }
        // Every open, not only a build: an interior made from the first template has a world config of its own that
        // says players are not saved while inside, which let a donated relic come back into the pack after a logout.
        CompletableFuture<Void> ready = CompletableFuture.runAsync(() -> savePlayersInside(interior), interior)
            .thenCompose(ignored -> MuseumDisplayService.wake(interior, cells));
        if (build) {
            ready = ready
                .thenCompose(ignored -> oldBounds.isEmpty()
                    ? CompletableFuture.<Void>completedFuture(null)
                    : MuseumDisplayService.settle(interior, -1, 6000).thenAccept(found -> {}))
                .thenCompose(ignored -> CompletableFuture.runAsync(() -> {
                    cleared[0] = clear(interior, oldBounds);
                    if (!oldBounds.isEmpty()) {
                        LOG.atInfo().log("Museum interior %s: layout %s replaces %s, %s blocks of the old room cleared", interior.getName(), layout.layoutVersion(), built, cleared[0]);
                    }
                    long began = System.nanoTime();
                    build(interior, layout, pastes);
                    long millis = (System.nanoTime() - began) / 1_000_000L;
                    int blocks = 0;
                    for (Paste paste : pastes) {
                        blocks += paste.sequence.pendingBlocks().size();
                    }
                    LAST_BUILD.put(townId, new long[] {pastes.size(), blocks, millis});
                    LOG.atInfo().log("Museum interior %s: pasted %s modules, %s prefab cells in %s ms", interior.getName(), pastes.size(), blocks, millis);
                }, interior))
                .thenCompose(ignored -> CompletableFuture.runAsync(() -> {
                    AetherhavenPlugin plugin = AetherhavenPlugin.get();
                    if (plugin == null) {
                        return;
                    }
                    TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
                    TownRecord town = tm.getTown(townId);
                    if (pastes.size() < layout.modules().size()) {
                        // m2-fix-guard (the stale lockout of the m2-glue review, finding 1): a module's prefab did not
                        // resolve. Leaving the OLD signature recorded made the galleries stale for good (every Use
                        // refused, every rebuild failing the same way). Now what was pasted is recorded with the plan's
                        // signature, so the galleries work, but one version under the current, so the next open with
                        // nobody inside builds again and may pick the missing room up.
                        LOG.atWarning().log("Museum interior %s: %s of %s modules pasted, recorded as a partial build (version %s) so it is built again at the next empty opening",
                            interior.getName(), pastes.size(), layout.modules().size(), layout.layoutVersion() - 1);
                        if (town != null) {
                            town.getMuseum().markInteriorBuilt(layout.layoutVersion() - 1, newBounds);
                            if (signature != null && !signature.isEmpty()) {
                                town.getMuseum().markInteriorSignature(signature);
                            }
                            tm.updateTown(town);
                        }
                        return;
                    }
                    if (town != null) {
                        town.getMuseum().markInteriorBuilt(layout.layoutVersion(), newBounds);
                        if (signature != null && !signature.isEmpty()) {
                            town.getMuseum().markInteriorSignature(signature);
                        }
                        tm.updateTown(town);
                    }
                }, home));
        }
        // m2-glue: under a generated plan the eight ways of showing are the ONE path (the first museum's slot
        // reconcile and fixture refresh stand aside; their stray sweep would take every Museum 2 display for a stray).
        // What an older layout built is swept too, so a display left at an old place does not outlive an upgrade.
        boolean planned = !layout.plan().isEmpty();
        List<int[]> alsoSwept = build ? oldBounds : List.<int[]>of();
        return ready
            .thenCompose(ignored -> planned
                ? shows(home, interior, townId, layout, source != Source.NEW, alsoSwept)
                    .thenApply(shown -> new MuseumDisplayService.Result(shown.spawned(), shown.removed(), shown.kept()))
                : shownKeys(home, townId)
                    .thenCompose(shown -> MuseumDisplayService.reconcile(interior, layout.slots(), slot -> shown.contains(slot.key()), true))
                    .thenCompose(result -> MuseumFixtures.refresh(home, interior, townId).thenApply(ignored2 -> result)))
            .thenApply(result -> {
                if (result.spawned() > 0 || result.removed() > 0) {
                    LOG.atInfo().log("Museum interior %s: %s displays spawned, %s removed, %s kept", interior.getName(), result.spawned(), result.removed(), result.kept());
                }
                LAST_OPEN.put(townId, new OpenReport(source, build, cleared[0], result.spawned(), result.removed(), result.kept()));
                return interior;
            });
    }

    /**
     * Interior thread. A player's pack must be saved while they are in the galleries: what they donate is recorded in
     * the town at once, so a pack that was last saved at the Door would bring every donated relic back after a
     * logout, and lose the reward they were paid.
     */
    private static void savePlayersInside(World interior) {
        if (!interior.getWorldConfig().isSavingPlayers()) {
            interior.getWorldConfig().setSavingPlayers(true);
            interior.getWorldConfig().markChanged();
            LOG.atInfo().log("Museum interior %s: players are saved while inside from now on", interior.getName());
        }
        guardFluids(interior);
    }

    /**
     * The interior's own gameplay config: the parent {@code Aetherhaven} with block breaking, placement and gathering
     * off, and the hoe's till root blocked (m2-play-code: no player action changes a block inside, Creative too; the
     * museum's own writes use setBlock and are not gated).
     */
    public static final String GAMEPLAY_CONFIG = "Aetherhaven_Museum";

    /**
     * Interior thread. m2-fix-guard (hunt2 rules 1, worlds 1; decision D3): nobody pours or scoops a fluid in the
     * galleries. The engine's bucket interactions (PlaceFluid, RefillContainer) raise no event; their only gate is
     * {@code World.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()}, and {@code World.getGameplayConfig()}
     * looks the config up by its id on every call (javap, 0.7.7), so setting the id here takes effect at once. The
     * template names this config for new interiors; an interior made from an older template keeps the id it was made
     * with until this runs on its first open with this jar, before anyone is let in. A missing asset is never set (the
     * engine would fall back to its own default, which allows everything).
     */
    static boolean guardFluids(World interior) {
        String now = interior.getWorldConfig().getGameplayConfig();
        if (GAMEPLAY_CONFIG.equals(now)) {
            return false;
        }
        if (com.hypixel.hytale.server.core.asset.type.gameplay.GameplayConfig.getAssetMap().getAsset(GAMEPLAY_CONFIG) == null) {
            LOG.atWarning().log("Museum interior %s: no gameplay config %s is loaded; the interior keeps %s", interior.getName(), GAMEPLAY_CONFIG, now);
            return false;
        }
        interior.getWorldConfig().setGameplayConfig(GAMEPLAY_CONFIG);
        interior.getWorldConfig().markChanged();
        LOG.atInfo().log("Museum interior %s: gameplay config %s -> %s (no fluid placing or scooping inside)", interior.getName(), now, GAMEPLAY_CONFIG);
        return true;
    }

    /**
     * Interior thread. Empties every cell of the boxes an older layout built, its water too. Displays are entities and
     * stay. m2-glue2 review: water lives in the fluid section, which an emptied block leaves as it was, and a cell of
     * water alone holds no block at all; without the fluid pass a rebuild that moved a pond or a tank (hub to straight
     * hall: 264 cells) left it standing in the void or inside whatever room now stands there.
     */
    private static int clear(World interior, List<int[]> boxes) {
        int cleared = 0;
        for (int[] box : boxes) {
            for (int y = box[4]; y >= box[1]; y--) {
                for (int x = box[0]; x <= box[3]; x++) {
                    for (int z = box[2]; z <= box[5]; z++) {
                        if (MuseumFixtures.fluidAt(interior, x, y, z) != 0) {
                            ConstructionPasteOps.applyPrefabFluidForCell(interior, x, y, z, 0, 0);
                        }
                        if (ChunkSectionBlockUtil.blockId(interior, x, y, z) != BlockType.EMPTY_ID
                            && ChunkSectionBlockUtil.setBlockEmpty(interior, x, y, z, 0)) {
                            cleared++;
                        }
                    }
                }
            }
        }
        return cleared;
    }

    /** The cells the current layout's modules cover (as pasted, one cell wider all round). For the in-server checks. */
    @Nonnull
    static List<int[]> moduleBounds(@Nonnull MuseumInteriorLayout layout) {
        List<int[]> boxes = new ArrayList<>();
        for (Paste paste : resolveModules(layout)) {
            boxes.add(new int[] {paste.minX, paste.minY, paste.minZ, paste.maxX, paste.maxY, paste.maxZ});
        }
        return boxes;
    }

    /** Any thread. Makes the displays of a town's loaded interior match its record again. */
    @Nonnull
    public static CompletableFuture<MuseumDisplayService.Result> reconcile(@Nonnull World home, @Nonnull World interior, @Nonnull UUID townId) {
        MuseumInteriorLayout layout = MuseumInteriorLayout.current();
        MuseumInteriorLifecycle.touch(townId);
        if (!layout.plan().isEmpty()) {
            return shows(home, interior, townId, layout, true, List.of())
                .thenApply(shown -> new MuseumDisplayService.Result(shown.spawned(), shown.removed(), shown.kept()));
        }
        return shownKeys(home, townId)
            .thenCompose(shown -> MuseumDisplayService.reconcile(interior, layout.slots(), slot -> shown.contains(slot.key()), true))
            .thenCompose(result -> MuseumFixtures.refresh(home, interior, townId).thenApply(ignored -> result));
    }

    /**
     * Home thread. Whether a town's galleries were built from another plan than the one this server has now (a
     * reload or a pack change while somebody was inside). DECISION (m2-glue, m2-plan review finding 4): nothing is
     * rebuilt under a visitor's feet and the new plan is never laid over the old galleries: no reconcile and no
     * placing happens there until the interior is next opened with nobody inside, which rebuilds it.
     */
    static boolean stale(@Nullable TownMuseum museum) {
        if (museum == null) {
            return false;
        }
        String built = museum.builtInteriorSignature();
        String now = MuseumInteriorLayout.current().signature();
        return built != null && !built.isEmpty() && now != null && !now.isEmpty() && !built.equals(now);
    }

    /** Interior thread. Every museum entity of any way that is in the entity store now (for the settle below). */
    private static int entitiesInMemory(World world) {
        int count = MuseumDisplayService.list(world).size() + MuseumDisplayService.displays(world).size();
        count += com.hexvane.aetherhaven.museum.show.ShowHabitat.allHabitatCreatures(world).size();
        count += com.hexvane.aetherhaven.museum.show.ShowSpecimen.allStills(world).size();
        count += com.hexvane.aetherhaven.museum.show.ShowFigure.findAll(world).size();
        return count;
    }

    /**
     * Any thread. Completes when the saved entities of the woken sections have come back into the store: the count of
     * museum entities (displays, creatures, figures, still specimens) read the same three times a quarter second
     * apart, or the time is up. A reconcile that runs before this stands a second set up beside the one still loading
     * (m2-habitats' review, REQUEST 9).
     */
    @Nonnull
    private static CompletableFuture<Void> entitiesSettled(World world, long deadline, int last, int same) {
        return CompletableFuture.supplyAsync(() -> entitiesInMemory(world), world).thenCompose(count -> {
            int steady = count == last ? same + 1 : 0;
            if (steady >= 2 || System.currentTimeMillis() >= deadline) {
                return CompletableFuture.<Void>completedFuture(null);
            }
            return CompletableFuture.runAsync(() -> {}, CompletableFuture.delayedExecutor(250, java.util.concurrent.TimeUnit.MILLISECONDS))
                .thenCompose(ignored -> entitiesSettled(world, deadline, count, steady));
        });
    }

    /**
     * For the checks (m2-glue2): what the town's record asks of the plan's seats, by the way each is really shown, and
     * what each way shows in the world right now. {@code wrong} is empty when they agree. The eight ways do not count
     * the same thing (a figure counts its pieces, {@code stage} counts fixtures in a changed state, a creature over
     * the live cap stands as a still), so: item, posed, figure and block are compared one by one, the three living
     * ways (creature, habitat, specimen) as one sum, and {@code stage} only as "at least".
     */
    record Census(int records, int seated, @Nonnull java.util.Map<String, Integer> wanted, @Nonnull java.util.Map<String, Integer> shown,
        @Nonnull List<String> wrong) {
        @Nonnull
        String line() {
            return records + " exhibits in the town record, " + seated + " with a seat in this plan" + (records == seated ? "" : " (" + (records - seated) + " in storage)")
                + "; wanted by way " + wanted + ", shown in the world by way " + shown + (wrong.isEmpty() ? "" : "; WRONG " + wrong);
        }
    }

    /** Any thread. The show context the reconcile itself would use now: recorded boxes woken, saved entities back, a snapshot. Null when the town is gone. */
    @Nonnull
    static CompletableFuture<com.hexvane.aetherhaven.museum.show.MuseumShow.Context> checkContext(@Nonnull World home, @Nonnull World interior, @Nonnull UUID townId) {
        MuseumPlanGenerator.Plan plan = MuseumInteriorLayout.current().plan();
        List<int[]> boxes = new ArrayList<>();
        return CompletableFuture.supplyAsync(() -> {
            AetherhavenPlugin plugin = AetherhavenPlugin.get();
            TownRecord town = plugin == null ? null : AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin).getTown(townId);
            if (town == null) {
                throw new IllegalStateException("census: the town " + townId + " is gone");
            }
            boxes.addAll(town.getMuseum().builtInteriorBounds());
            return town.getMuseum().snapshot();
        }, home).thenCompose(snapshot -> {
            List<int[]> cells = new ArrayList<>();
            for (int[] box : boxes) {
                cells.addAll(MuseumDisplayService.sectionCells(box[0], box[1], box[2], box[3], box[4], box[5]));
            }
            for (MuseumMount mount : plan.mounts()) {
                cells.addAll(mount.cells());
            }
            return MuseumDisplayService.wake(interior, cells)
                .thenCompose(ignored -> entitiesSettled(interior, System.currentTimeMillis() + 5000, -1, 0))
                .thenApply(ignored -> new com.hexvane.aetherhaven.museum.show.MuseumShow.Context(townId, interior, plan, snapshot, boxes, null));
        });
    }

    /**
     * How many things a wake may stand up again without anything having been wrong: every figure (a bare one stands
     * on every dais and form) and every posed model is saved without its movement state or model and is replaced by
     * itself at the first reconcile after its section came back (m2-figures, m2-mounts; both reviewed). A wake that
     * spawned exactly as many as it removed, and no more than this, repaired nothing.
     */
    static int restandCeiling(@Nonnull MuseumPlanGenerator.Plan plan, @Nonnull Census census) {
        return figureMounts(plan) + census.wanted().getOrDefault(MuseumShows.POSED, 0);
    }

    /** The daises and forms of a plan: each carries a figure, bare or dressed. */
    static int figureMounts(@Nonnull MuseumPlanGenerator.Plan plan) {
        int figures = 0;
        for (MuseumMount mount : plan.mounts()) {
            figures += !mount.seats().isEmpty() && MuseumShows.FIGURE.equals(mount.seats().get(0).show()) ? 1 : 0;
        }
        return figures;
    }

    /** Whether an open that kept the galleries only stood figures and posed models up again (see {@link #restandCeiling}). */
    static boolean onlyRestood(@Nonnull OpenReport open, @Nonnull MuseumPlanGenerator.Plan plan, @Nonnull Census census) {
        return !open.rebuilt() && open.spawned() == open.removed() && open.spawned() <= restandCeiling(plan, census);
    }

    /** Any thread. Reads, never spawns or removes. */
    @Nonnull
    static CompletableFuture<Census> census(@Nonnull World home, @Nonnull World interior, @Nonnull UUID townId) {
        return checkContext(home, interior, townId).thenCompose(context -> CompletableFuture.supplyAsync(() -> {
            java.util.Map<String, Integer> wanted = new java.util.TreeMap<>();
            int seated = 0;
            // m2-extras REQUEST 2: a stage fixture shows several exhibits in one block (a Series Shelf holds up to six
            // notes), so the stage way is compared by the distinct mounts holding a shown stage exhibit.
            Set<String> stageMounts = new HashSet<>();
            for (MuseumSeat seat : context.plan().seats()) {
                if (seat.itemId() != null && context.shown(seat)) {
                    seated++;
                    String way = MuseumDisplayService.wayOf(context, seat);
                    wanted.merge(way, 1, Integer::sum);
                    if (MuseumShows.STAGE.equals(way)) {
                        stageMounts.add(seat.roomId() + "/" + seat.mountId());
                    }
                }
            }
            int records = 0;
            for (TownMuseum.WingState wing : context.record().wings().values()) {
                records += wing.donated().size();
            }
            java.util.Map<String, Integer> shown = new java.util.TreeMap<>(MuseumShows.count(context));
            List<String> wrong = new ArrayList<>();
            for (String way : List.of(MuseumShows.ITEM, MuseumShows.POSED, MuseumShows.FIGURE, MuseumShows.BLOCK)) {
                if (!wanted.getOrDefault(way, 0).equals(shown.getOrDefault(way, 0))) {
                    wrong.add(way + " shows " + shown.getOrDefault(way, 0) + " against " + wanted.getOrDefault(way, 0) + " in the record");
                }
            }
            int livingWanted = 0;
            int livingShown = 0;
            for (String way : List.of(MuseumShows.CREATURE, MuseumShows.HABITAT, MuseumShows.SPECIMEN)) {
                livingWanted += wanted.getOrDefault(way, 0);
                livingShown += shown.getOrDefault(way, 0);
            }
            if (livingWanted != livingShown) {
                List<String> seats = new ArrayList<>();
                for (MuseumHabitat habitat : context.plan().habitats()) {
                    for (MuseumSeat seat : habitat.residents()) {
                        if (context.shown(seat)) {
                            String role = com.hexvane.aetherhaven.museum.show.ShowHabitat.roleFor(seat, habitat);
                            seats.add(seat.key() + " in " + habitat.key() + " (" + habitat.mode() + ", box " + java.util.Arrays.toString(habitat.boxes().get(0)) + ") role " + role
                                + (com.hexvane.aetherhaven.museum.show.ShowHabitat.loaded(role) ? "" : " NOT LOADED"));
                        }
                    }
                }
                wrong.add("creature + habitat + specimen show " + livingShown + " against " + livingWanted + " in the record; living seats " + seats
                    + "; habitat creatures in memory " + com.hexvane.aetherhaven.museum.show.ShowHabitat.allHabitatCreatures(context.interior()));
            }
            if (shown.getOrDefault(MuseumShows.STAGE, 0) < stageMounts.size()) {
                wrong.add("stage shows " + shown.getOrDefault(MuseumShows.STAGE, 0) + " fixtures in a changed state against " + stageMounts.size()
                    + " mounts holding " + wanted.get(MuseumShows.STAGE) + " stage exhibits in the record");
            }
            return new Census(records, seated, wanted, shown, wrong);
        }, interior));
    }

    /**
     * THE reconcile of DESIGN 4.2 step 6 for a generated plan, after every build, every wake and every later call: the
     * recorded boxes are woken, the saved entities are given time to come back ({@code afterWake}), then on the home
     * thread the record's sticky state is settled and a snapshot taken, and straight after that every way of showing
     * makes the interior match it. The snapshot is taken AFTER the wake so that a placing cannot land between the
     * picture and the sweep. Nothing happens for a fixed layout, nor for galleries built from another plan.
     */
    @Nonnull
    private static CompletableFuture<com.hexvane.aetherhaven.museum.show.MuseumShow.Result> shows(
        World home, World interior, UUID townId, MuseumInteriorLayout layout, boolean afterWake, List<int[]> alsoSwept) {
        MuseumPlanGenerator.Plan plan = layout.plan();
        com.hexvane.aetherhaven.museum.show.MuseumShow.Result none = com.hexvane.aetherhaven.museum.show.MuseumShow.Result.NONE;
        if (plan.isEmpty()) {
            return CompletableFuture.completedFuture(none);
        }
        List<int[]> boxes = new ArrayList<>();
        SHOW_ERRORS.remove(townId);
        return CompletableFuture.supplyAsync(() -> {
            AetherhavenPlugin plugin = AetherhavenPlugin.get();
            TownRecord town = plugin == null ? null : AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin).getTown(townId);
            if (town == null) {
                return Boolean.FALSE;
            }
            MuseumWanted.noteHomeDay(townId, com.hexvane.aetherhaven.reputation.VillagerReputationService.currentGameEpochDay(home.getEntityStore().getStore()));
            TownMuseum museum = town.peekMuseum();
            if (stale(museum)) {
                LOG.atInfo().log("Museum interior %s: built from plan %s, the server now has %s; nothing is shown or moved until it is opened empty and rebuilt",
                    interior.getName(), museum.builtInteriorSignature(), layout.signature());
                return Boolean.FALSE;
            }
            if (museum != null) {
                boxes.addAll(museum.builtInteriorBounds());
            }
            boxes.addAll(alsoSwept);
            return Boolean.TRUE;
        }, home).thenCompose(go -> {
            if (!go) {
                return CompletableFuture.completedFuture(none);
            }
            List<int[]> cells = new ArrayList<>();
            for (int[] box : boxes) {
                cells.addAll(MuseumDisplayService.sectionCells(box[0], box[1], box[2], box[3], box[4], box[5]));
            }
            for (MuseumMount mount : plan.mounts()) {
                cells.addAll(mount.cells());
            }
            return MuseumDisplayService.wake(interior, cells)
                .thenCompose(ignored -> afterWake
                    // m2-glue2: waiting for the saved entities can take seconds; the timers are started again right
                    // before the reconcile so that no section or column runs out in between.
                    ? entitiesSettled(interior, System.currentTimeMillis() + 5000, -1, 0).thenCompose(settled -> MuseumDisplayService.wake(interior, cells))
                    : CompletableFuture.<Void>completedFuture(null))
                .thenCompose(ignored -> CompletableFuture.supplyAsync(() -> {
                    AetherhavenPlugin plugin = AetherhavenPlugin.get();
                    if (plugin == null) {
                        return (TownMuseum) null;
                    }
                    TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
                    TownRecord town = tm.getTown(townId);
                    if (town == null) {
                        return (TownMuseum) null;
                    }
                    TownMuseum museum = town.getMuseum();
                    // Contract 6: settle on every open and wake, right before the snapshot (donor null: nobody is paid).
                    MuseumFixtures.Settled settled = MuseumFixtures.settle(townId, museum, plan, null);
                    if (!settled.raised().isEmpty() || !settled.setsCompleted().isEmpty()) {
                        tm.updateTown(town);
                    }
                    return museum.snapshot();
                }, home))
                .thenCompose(snapshot -> snapshot == null
                    ? CompletableFuture.completedFuture(none)
                    : CompletableFuture.supplyAsync(() -> {
                        // m2-fix-guard: every reconcile also makes sure of the interior's config, so an interior that
                        // the boot loaded from an older save (and that is reconciled without an open) is guarded too.
                        guardFluids(interior);
                        // p3-rotate: grass is tinted by its column; an interior built from the old template has black columns.
                        MuseumTint.ensure(interior, boxes);
                        return MuseumShows.reconcile(new com.hexvane.aetherhaven.museum.show.MuseumShow.Context(townId, interior, plan, snapshot, boxes, null));
                    }, interior));
        }).exceptionally(error -> {
            // One way of showing that fails must never lock the Door: the galleries are built and the record is
            // untouched by a show, so the visitor goes in and the next wake tries again.
            LOG.atWarning().withCause(error).log("Museum interior %s: the shows could not be reconciled; the visitor enters anyway", interior.getName());
            Throwable cause = error;
            while (cause.getCause() != null) {
                cause = cause.getCause();
            }
            SHOW_ERRORS.put(townId, cause.toString());
            return none;
        });
    }

    /** The last error a town's shows threw on this server run (cleared at each reconcile). The checks fail on it. */
    static final java.util.Map<UUID, String> SHOW_ERRORS = new java.util.concurrent.ConcurrentHashMap<>();

    /** The error a town's shows threw at their last reconcile on this server run, or null. */
    @Nullable
    static String showError(@Nonnull UUID townId) {
        return SHOW_ERRORS.get(townId);
    }

    /** {@code town: error} of any town whose shows threw at their last reconcile on this server run, or null. */
    @Nullable
    static String anyShowError() {
        for (java.util.Map.Entry<UUID, String> entry : SHOW_ERRORS.entrySet()) {
            return entry.getKey() + ": " + entry.getValue();
        }
        return null;
    }

    /**
     * What a museum check prints (m2-plan REQUEST 12): its own line, unless a way of showing threw during the last
     * reconcile of any town on this server run; then a line that said PASS says FAIL and why.
     */
    @Nonnull
    static String checkLine(@Nonnull String text) {
        String error = anyShowError();
        if (error == null || !text.contains("PASS")) {
            return text;
        }
        return text.replaceFirst("PASS", java.util.regex.Matcher.quoteReplacement(
            "FAIL at shows: a way of showing threw during the last reconcile of town " + error + " (the rest of this check said PASS)"));
    }

    /** Throws when a town's shows threw at their last reconcile: the last step of every museum check (m2-plan REQUEST 12). */
    static void requireNoShowError(@Nullable UUID townId) {
        String error = townId == null ? null : SHOW_ERRORS.get(townId);
        if (error != null) {
            throw new IllegalStateException("shows: a way of showing threw during the last reconcile of town " + townId + ": " + error);
        }
    }

    /**
     * The room task's listener (m2-mounts review REQUEST R1): while somebody is inside, the full reconcile runs again
     * every ten seconds. It is idempotent and leaves parked sections alone; it is what stands up a far room's posed
     * model or a Prep Desk placing once that room is awake, and it keeps every built box awake.
     */
    static final class KeepShown implements MuseumRoomTask.Listener {
        static final int KEEP_SECONDS = 10;
        private final java.util.Map<UUID, Integer> ticks = new java.util.concurrent.ConcurrentHashMap<>();

        @Override
        public void tick(@Nonnull World interior, @Nonnull UUID townId) {
            if (interior.getPlayerCount() <= 0 || MuseumInteriorLayout.current().plan().isEmpty()) {
                ticks.remove(townId);
                return;
            }
            int count = ticks.merge(townId, 1, Integer::sum);
            if (count * MuseumRoomTask.PERIOD_SECONDS < KEEP_SECONDS) {
                return;
            }
            ticks.put(townId, 0);
            World home = homeOf(townId);
            if (home == null) {
                return;
            }
            try {
                // Always after the settle: a far room this wake has just un-parked gets its entities back a moment later.
                shows(home, interior, townId, MuseumInteriorLayout.current(), true, List.of());
            } catch (RuntimeException e) {
                LOG.atFine().withCause(e).log("Museum interior %s: the periodic reconcile could not start", interior.getName());
            }
        }

        @Override
        public void asleep(@Nonnull UUID townId) {
            ticks.remove(townId);
        }
    }

    /** {modules, prefab cells, milliseconds} of a town's last build on this server run. For the in-server checks. */
    static final java.util.Map<UUID, long[]> LAST_BUILD = new java.util.concurrent.ConcurrentHashMap<>();

    private record Paste(MuseumInteriorLayout.Module module, IPrefabBuffer prefab, ConstructionPrefabSequence sequence,
        int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {}

    /** The modules whose prefabs this server has, with the cells each one covers. A missing prefab is logged and left out. */
    private static List<Paste> resolveModules(MuseumInteriorLayout layout) {
        List<Paste> pastes = new ArrayList<>();
        for (MuseumInteriorLayout.Module module : layout.modules()) {
            try {
                IPrefabBuffer prefab = PrefabResolveUtil.resolvePrefabBuffer(module.prefab());
                if (prefab == null) {
                    LOG.atWarning().log("Museum interior: module %s has no prefab %s in any pack", module.id(), module.prefab());
                    continue;
                }
                ConstructionPrefabSequence sequence = ConstructionPasteOps.buildSequence(prefab, module.yaw());
                var blocks = sequence.pendingBlocks();
                if (blocks.isEmpty()) {
                    continue;
                }
                int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
                int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
                for (ConstructionPasteOps.PendingBlock block : blocks) {
                    minX = Math.min(minX, block.x());
                    minY = Math.min(minY, block.y());
                    minZ = Math.min(minZ, block.z());
                    maxX = Math.max(maxX, block.x());
                    maxY = Math.max(maxY, block.y());
                    maxZ = Math.max(maxZ, block.z());
                }
                pastes.add(new Paste(module, prefab, sequence,
                    module.x() + minX - 1, module.y() + minY - 1, module.z() + minZ - 1,
                    module.x() + maxX + 1, module.y() + maxY + 1, module.z() + maxZ + 1));
            } catch (RuntimeException e) {
                LOG.atWarning().withCause(e).log("Museum interior: module %s could not be read", module.id());
            }
        }
        return pastes;
    }

    /** Interior thread. Pastes the modules the way buildings are pasted; without any, lays the stand-in floor. */
    private static void build(World interior, MuseumInteriorLayout layout, List<Paste> pastes) {
        Store<EntityStore> store = interior.getEntityStore().getStore();
        int index = 0;
        for (Paste paste : pastes) {
            Vector3i origin = new Vector3i(paste.module.x(), paste.module.y(), paste.module.z());
            ConstructionPasteOps.forcePasteAllSolids(interior, origin, paste.module.yaw(), false, paste.prefab);
            ConstructionPasteOps.placeInteractiveBlockEntitiesFromPrefab(interior, origin, paste.module.yaw(), paste.prefab);
            ConstructionPasteOps.finishFluidsAndEntities(
                interior, origin, paste.sequence.prefabRotation(), index++, false, paste.prefab, paste.sequence.prefabEntitiesInOrder(), store);
        }
        if (pastes.isEmpty()) {
            int[] floor = standInFloor(layout);
            for (int x = floor[0]; x <= floor[3]; x++) {
                for (int z = floor[2]; z <= floor[4]; z++) {
                    ChunkSectionBlockUtil.setBlockByKey(interior, x, floor[1], z, STAND_IN_FLOOR, 0);
                }
            }
            if (BlockType.getAssetMap().getAsset(PLINTH_BLOCK) != null) {
                for (MuseumInteriorLayout.Slot slot : layout.slots()) {
                    ChunkSectionBlockUtil.setBlockByKey(interior, slot.x(), slot.y(), slot.z(), PLINTH_BLOCK, 0);
                }
            }
            LOG.atInfo().log("Museum interior %s: no gallery module could be pasted, a bare floor was laid instead", interior.getName());
        }
        interior.getWorldConfig().setSpawnProvider(new GlobalSpawnProvider(arrivalTransform(layout)));
        interior.getWorldConfig().markChanged();
    }

    /** {minX, y, minZ, maxX, maxZ} of a floor under the arrival cell and every slot, two cells wider all round. */
    private static int[] standInFloor(MuseumInteriorLayout layout) {
        int[] arrival = layout.arrival();
        int minX = arrival[0], maxX = arrival[0], minZ = arrival[2], maxZ = arrival[2];
        for (MuseumInteriorLayout.Slot slot : layout.slots()) {
            minX = Math.min(minX, slot.x());
            maxX = Math.max(maxX, slot.x());
            minZ = Math.min(minZ, slot.z());
            maxZ = Math.max(maxZ, slot.z());
        }
        return new int[] {minX - 2, arrival[1] - 1, minZ - 2, maxX + 2, maxZ + 2};
    }

    // ------------------------------------------------------------------------------------------- the way in and out

    /**
     * Thread of the world the player is in. Sends the player into the town's interior; the way back out is where they
     * stand now. Members and visitors alike.
     */
    @Nonnull
    public static CompletableFuture<World> enter(@Nonnull World from, @Nonnull Ref<EntityStore> player, @Nonnull UUID townId) {
        Store<EntityStore> store = from.getEntityStore().getStore();
        TransformComponent transform = store.getComponent(player, TransformComponent.getComponentType());
        if (transform == null) {
            return CompletableFuture.failedFuture(new IllegalStateException("The player has no position"));
        }
        Transform back = new Transform(new Vector3d(transform.getPosition()), new Rotation3f(transform.getRotation()));
        CompletableFuture<World> ready = open(from, townId, back);
        InstancesPlugin.teleportPlayerToLoadingInstance(player, store, ready, back);
        return ready;
    }

    /** Interior thread. Sends the player back to where they stood when they came in. */
    @Nonnull
    public static CompletableFuture<Void> exit(@Nonnull World interior, @Nonnull Ref<EntityStore> player) {
        return InstancesPlugin.exitInstance(player, interior.getEntityStore().getStore());
    }
}
