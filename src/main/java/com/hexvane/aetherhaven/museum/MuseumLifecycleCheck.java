package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownDissolutionService;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownPlayerResolution;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * {@code /ah test museumlifecycle}: the life of a town's interior as a world, proved on a real server from the console.
 * It takes the first town of the default world whose Museum holds something (run {@code /ah test museumslice} first,
 * or boot a run folder that has one), opens its interior, counts the real display entities against the town record,
 * looks for blocks standing outside the layout's modules, lets the real timer put the empty interior to sleep, opens
 * it again from its folder and counts once more, twice.
 * {@code /ah test museumlifecyclestate} says which interiors are in memory and which only on disk.
 * {@code /ah test museumlifecycledissolve} dissolves that town through the real dissolution and looks for the world
 * and its folder. For test servers only.
 */
final class MuseumLifecycleCheck extends AbstractAsyncCommand {
    static final String PREFIX = "Museum lifecycle check: ";
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    MuseumLifecycleCheck() {
        super("museumlifecycle", "Walk-in Museum: sleep when empty, wake from disk, displays counted, no blocks left behind");
        setPermissionGroups("hytale:WorldEditor");
    }

    private static void require(boolean ok, String stage, String cause) {
        if (!ok) {
            throw new IllegalStateException(stage + ": " + cause);
        }
    }

    private static Throwable root(Throwable error) {
        Throwable cause = error;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause;
    }

    private static Consumer<String> reporter(CommandContext ctx) {
        return said -> {
            String text = MuseumInteriorService.checkLine(said);
            ctx.sendMessage(Message.raw(text));
            LOGGER.atInfo().log(text);
        };
    }

    private static CompletableFuture<Void> pause(long ms) {
        return CompletableFuture.runAsync(() -> {}, CompletableFuture.delayedExecutor(ms, TimeUnit.MILLISECONDS));
    }

    private static CompletableFuture<Boolean> until(BooleanSupplier ok, long deadline) {
        if (ok.getAsBoolean()) {
            return CompletableFuture.completedFuture(true);
        }
        if (System.currentTimeMillis() >= deadline) {
            return CompletableFuture.completedFuture(false);
        }
        return pause(500).thenCompose(ignored -> until(ok, deadline));
    }

    private static Path folder(String name) {
        return Universe.get().getWorldsPath().resolve(name);
    }

    /** Home thread. The first town here whose Museum holds something. */
    private static TownRecord fixtureTown(World home, AetherhavenPlugin plugin) {
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
        for (TownRecord town : tm.allTowns()) {
            if (!MuseumInteriorService.shownKeysNow(home, town.getTownId()).isEmpty()) {
                return town;
            }
        }
        throw new IllegalStateException("setup: no town of " + home.getName() + " has anything in its Museum (run ah test museumslice first)");
    }

    private static CompletableFuture<World> open(World home, UUID townId) {
        return CompletableFuture.supplyAsync(() -> MuseumInteriorService.open(home, townId, new Transform(0.5, 130.0, 0.5)), home)
            .thenCompose(future -> future);
    }

    /**
     * Counts what the real rooms show against the town record, way by way (m2-glue2: {@link MuseumInteriorService#census},
     * every one of the eight ways, not only the first museum's item displays): wakes the recorded boxes, waits for
     * stored entities, never spawns. A wrong reading is read again for up to eight seconds (an entity just loaded).
     */
    private static CompletableFuture<String> count(World home, World interior, UUID townId, String when) {
        return count(home, interior, townId, when, System.currentTimeMillis() + 8000);
    }

    private static CompletableFuture<String> count(World home, World interior, UUID townId, String when, long deadline) {
        return MuseumInteriorService.census(home, interior, townId).thenCompose(census -> {
            if (!census.wrong().isEmpty() && System.currentTimeMillis() < deadline) {
                return pause(400).thenCompose(ignored -> count(home, interior, townId, when, deadline));
            }
            require(census.wrong().isEmpty(), "count " + when, "in " + interior.getName() + ": " + census.line());
            return CompletableFuture.completedFuture("Counted " + when + ": " + census.line() + ".");
        });
    }

    private static boolean inside(List<int[]> boxes, int x, int y, int z) {
        for (int[] box : boxes) {
            if (x >= box[0] && x <= box[3] && y >= box[1] && y <= box[4] && z >= box[2] && z <= box[5]) {
                return true;
            }
        }
        return false;
    }

    /**
     * Looks at every cell of a box well wider than anything any layout built (the old boxes, the new ones, eight
     * cells more all round) and counts the blocks standing outside the current layout's modules.
     */
    private static CompletableFuture<String> leftovers(World home, World interior, UUID townId) {
        MuseumInteriorLayout layout = MuseumInteriorLayout.current();
        List<int[]> modules = MuseumInteriorService.moduleBounds(layout);
        if (modules.isEmpty()) {
            return CompletableFuture.completedFuture("No module could be read (stand-in room), so no look for blocks left behind.");
        }
        return CompletableFuture.supplyAsync(() -> {
            TownRecord town = AetherhavenWorldRegistries.getOrCreateTownManager(home, AetherhavenPlugin.get()).getTown(townId);
            TownMuseum museum = town == null ? null : town.peekMuseum();
            require(museum != null, "record", "the town has no Museum record");
            return new Object[] {museum.builtInteriorLayout(), museum.builtInteriorBounds()};
        }, home).thenCompose(record -> {
            int built = (Integer) record[0];
            @SuppressWarnings("unchecked")
            List<int[]> recorded = (List<int[]>) record[1];
            require(built == layout.layoutVersion(), "record", "the town record says layout " + built + ", the pack has " + layout.layoutVersion());
            List<int[]> all = new ArrayList<>(modules);
            all.addAll(List.of(MuseumInteriorService.VERSION_1_BOUNDS));
            int[] scan = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
            for (int[] box : all) {
                for (int axis = 0; axis < 3; axis++) {
                    scan[axis] = Math.min(scan[axis], box[axis] - 8);
                    scan[axis + 3] = Math.max(scan[axis + 3], box[axis + 3] + 8);
                }
            }
            return MuseumDisplayService.wake(interior, MuseumDisplayService.sectionCells(scan[0], scan[1], scan[2], scan[3], scan[4], scan[5]))
                .thenCompose(ignored -> CompletableFuture.supplyAsync(() -> {
                    int insideCount = 0;
                    int outside = 0;
                    String firstOutside = null;
                    for (int x = scan[0]; x <= scan[3]; x++) {
                        for (int y = scan[1]; y <= scan[4]; y++) {
                            for (int z = scan[2]; z <= scan[5]; z++) {
                                if (ChunkSectionBlockUtil.blockId(interior, x, y, z) == BlockType.EMPTY_ID) {
                                    continue;
                                }
                                if (inside(modules, x, y, z)) {
                                    insideCount++;
                                } else {
                                    outside++;
                                    if (firstOutside == null) {
                                        BlockType block = ChunkSectionBlockUtil.blockType(interior, x, y, z);
                                        firstOutside = (block == null ? "?" : block.getId()) + " at " + x + ", " + y + ", " + z;
                                    }
                                }
                            }
                        }
                    }
                    require(insideCount > 0, "blocks", "no block at all inside the modules, so the look found nothing real");
                    require(outside == 0, "blocks", outside + " blocks stand outside the modules of layout " + layout.layoutVersion() + ", first " + firstOutside);
                    return "Looked at every cell from " + scan[0] + ", " + scan[1] + ", " + scan[2] + " to " + scan[3] + ", " + scan[4] + ", " + scan[5]
                        + ": " + insideCount + " blocks inside the " + modules.size() + " modules of layout " + layout.layoutVersion()
                        + ", 0 blocks outside them; " + recorded.size() + " built boxes in the town record.";
                }, interior));
        });
    }

    @Override
    protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
        Consumer<String> report = reporter(ctx);
        List<String> facts = new ArrayList<>();
        return run(facts).orTimeout(240, TimeUnit.SECONDS).handle((done, error) -> {
            MuseumInteriorLifecycle.restoreIdleSeconds();
            report.accept(error == null
                ? PREFIX + "PASS. " + String.join(" ", facts)
                : PREFIX + "FAIL at " + root(error) + (facts.isEmpty() ? "" : " (before that: " + String.join(" ", facts) + ")"));
            return null;
        });
    }

    private static CompletableFuture<Void> run(List<String> facts) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        World home = Universe.get().getDefaultWorld();
        if (plugin == null || home == null) {
            return CompletableFuture.failedFuture(new IllegalStateException("setup: no plugin or no default world"));
        }
        UUID[] townBox = new UUID[1];
        World[] interiorBox = new World[1];
        String[] nameBox = new String[1];
        long[] clock = new long[1];
        return CompletableFuture.supplyAsync(() -> fixtureTown(home, plugin), home).thenCompose(town -> {
            UUID townId = town.getTownId();
            townBox[0] = townId;
            nameBox[0] = MuseumInteriorService.worldName(townId);
            boolean loaded = Universe.get().getWorld(nameBox[0]) != null;
            boolean onDisk = Universe.get().isWorldLoadable(nameBox[0]);
            facts.add("Town " + townId + ": its interior was " + (loaded ? "in memory" : onDisk ? "asleep on disk" : "not made yet") + " when the check began, built from layout "
                + (town.peekMuseum() == null ? -1 : town.peekMuseum().builtInteriorLayout()) + "; the pack has layout " + MuseumInteriorLayout.current().layoutVersion() + ".");
            return open(home, townId);
        }).thenCompose(interior -> {
            interiorBox[0] = interior;
            MuseumInteriorService.OpenReport opened = MuseumInteriorService.lastOpen(townBox[0]);
            facts.add("First open: " + opened + ".");
            return count(home, interior, townBox[0], "after the first open");
        }).thenCompose(line -> {
            facts.add(line);
            return leftovers(home, interiorBox[0], townBox[0]);
        }).thenCompose(line -> {
            facts.add(line);
            // The real timer, with a short idle time. The hold after an open still applies.
            MuseumInteriorLifecycle.setIdleSecondsForCheck(5);
            clock[0] = System.currentTimeMillis();
            return until(() -> Universe.get().getWorld(nameBox[0]) == null, System.currentTimeMillis() + 120000);
        }).thenCompose(asleep -> {
            require(asleep, "sleep", "the empty interior was still in memory after 120 s");
            require(Universe.get().isWorldLoadable(nameBox[0]), "sleep", "the interior left memory but its folder is not loadable");
            require(!interiorBox[0].isAlive(), "sleep", "the world left the universe but is still alive");
            facts.add("Nobody inside: the timer put it to sleep after " + (System.currentTimeMillis() - clock[0]) / 1000
                + " s (world gone from the universe and stopped, folder " + folder(nameBox[0]).getFileName() + " kept).");
            return open(home, townBox[0]);
        }).thenCompose(interior -> {
            require(interior != interiorBox[0] && interior.isAlive(), "wake", "the open did not give a new live world");
            interiorBox[0] = interior;
            MuseumInteriorService.OpenReport opened = MuseumInteriorService.lastOpen(townBox[0]);
            require(opened != null && opened.source() == MuseumInteriorService.Source.FROM_DISK, "wake", "the open did not load the world from its folder: " + opened);
            // m2-glue2: on the real rooms a wake stands every figure and every posed model up again (saved without their
            // movement state or model; m2-figures, m2-mounts). That is spawned == removed and no more than there are
            // figures and posed exhibits; anything else is a repair. A reconcile right after it must find nothing to do.
            MuseumPlanGenerator.Plan plan = MuseumInteriorLayout.current().plan();
            return MuseumInteriorService.census(home, interior, townBox[0]).thenCompose(census -> {
                require(MuseumInteriorService.onlyRestood(opened, plan, census), "wake", "waking had to repair the room: " + opened + " (at most "
                    + MuseumInteriorService.restandCeiling(plan, census) + " figures and posed models may be stood up again)");
                facts.add("Opened again: " + opened + " (Universe.loadWorld; " + opened.spawned() + " figures and posed models stood up again, of at most "
                    + MuseumInteriorService.restandCeiling(plan, census) + "; nothing was missing and nothing extra).");
                return MuseumInteriorService.reconcile(home, interior, townBox[0]);
            }).thenCompose(again -> {
                require(again.spawned() == 0 && again.removed() == 0, "wake", "a second reconcile after waking got " + again);
                facts.add("A second reconcile did nothing.");
                return count(home, interior, townBox[0], "after waking");
            });
        }).thenCompose(line -> {
            facts.add(line);
            return pause(4000);
        }).thenCompose(ignored -> count(home, interiorBox[0], townBox[0], "four seconds later"))
            .thenCompose(line -> {
                facts.add(line);
                // Long enough for the engine to put the empty room's sections to sleep again: the count wakes them.
                return pause(12000);
            })
            // m2-glue2: after sixteen seconds alone the sections were parked; a posed model comes back from a parked
            // section without its model and a figure without its movement state, and the next reconcile (the Door's
            // open, or the ten-second pass while somebody is inside) stands them up again. So the check does what the
            // game does: one reconcile, which may only stand up again, then the count.
            .thenCompose(ignored -> MuseumInteriorService.census(home, interiorBox[0], townBox[0]))
            .thenCompose(before -> MuseumInteriorService.reconcile(home, interiorBox[0], townBox[0]).thenCompose(result -> {
                int ceiling = MuseumInteriorService.restandCeiling(MuseumInteriorLayout.current().plan(), before);
                require(result.spawned() == result.removed() && result.spawned() <= ceiling, "parked", "the reconcile after sixteen seconds alone repaired the room: " + result
                    + " (at most " + ceiling + " figures and posed models may be stood up again)");
                facts.add("Sixteen seconds alone: read before any reconcile, shown by way " + before.shown() + (before.wrong().isEmpty() ? "" : " (" + before.wrong() + ")")
                    + "; the reconcile stood " + result.spawned() + " up again.");
                return count(home, interiorBox[0], townBox[0], "sixteen seconds later, after that reconcile");
            }))
            .thenAccept(facts::add);
    }

    /** {@code /ah test museumlifecyclestate}: which interiors are in memory, which only on disk. Changes nothing. */
    static final class State extends AbstractAsyncCommand {
        State() {
            super("museumlifecyclestate", "Walk-in Museum: which interiors are loaded and which are asleep on disk");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
            List<String> lines = new ArrayList<>();
            int loaded = 0;
            int asleep = 0;
            try (Stream<Path> folders = Files.list(Universe.get().getWorldsPath())) {
                for (Path path : folders.toList()) {
                    String name = path.getFileName().toString();
                    if (!name.toLowerCase(Locale.ROOT).startsWith(MuseumInteriorService.WORLD_PREFIX)) {
                        continue;
                    }
                    World world = Universe.get().getWorld(name);
                    if (world != null) {
                        loaded++;
                        lines.add(name + " in memory with " + world.getPlayerCount() + " players");
                    } else {
                        asleep++;
                        lines.add(name + " asleep on disk");
                    }
                }
            } catch (IOException e) {
                lines.add("could not list the worlds folder: " + e);
            }
            int deleted = 0;
            try (Stream<Path> folders = Files.list(Universe.get().getWorldsDeletedPath())) {
                deleted = (int) folders.filter(path -> path.getFileName().toString().toLowerCase(Locale.ROOT).startsWith(MuseumInteriorService.WORLD_PREFIX)).count();
            } catch (IOException none) {
                // No such folder: nothing was ever deleted here.
            }
            long up = (System.currentTimeMillis() - java.lang.management.ManagementFactory.getRuntimeMXBean().getStartTime()) / 1000;
            reporter(ctx).accept("Museum lifecycle state: " + (loaded + asleep) + " interior folders, " + loaded + " in memory, " + asleep + " asleep, "
                + deleted + " in worlds-deleted, " + up + " s after the server process began. Room task: "
                + MuseumRoomTask.counters()[0] + " interior ticks, " + MuseumRoomTask.counters()[1] + " wakes, " + MuseumRoomTask.counters()[2]
                + " sleeps, " + MuseumRoomTask.listeners().size() + " listeners. " + String.join("; ", lines));
            return CompletableFuture.completedFuture(null);
        }
    }

    private record Who(UUID townId, World home, boolean inside) {}

    /**
     * {@code /ah test museumlifecyclerelic}, typed by a player. Says which relics of the layout the caller carries,
     * read from the real pack. Outside an interior it then gives one relic the caller's town does not show yet,
     * unless the caller holds it already. Inside it gives nothing and places that relic through
     * {@link MuseumDonations#useDisplay}, the handler the display block's Use calls.
     */
    static final class Relic extends AbstractAsyncCommand {
        private static final String RELIC = "Museum lifecycle relic: ";

        Relic() {
            super("museumlifecyclerelic", "Walk-in Museum: what relics the caller carries; outside gives one, inside places it on its display");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
            Consumer<String> report = reporter(ctx);
            Ref<EntityStore> player = ctx.isPlayer() ? ctx.senderAsPlayerRef() : null;
            AetherhavenPlugin plugin = AetherhavenPlugin.get();
            if (player == null || !player.isValid() || plugin == null) {
                report.accept(RELIC + "FAIL at setup: type this as a player.");
                return CompletableFuture.completedFuture(null);
            }
            World world = player.getStore().getExternalData().getWorld();
            return CompletableFuture.supplyAsync(() -> {
                Store<EntityStore> store = world.getEntityStore().getStore();
                require(player.isValid(), "setup", "the caller left");
                if (MuseumInteriorService.isInterior(world)) {
                    UUID townId = MuseumInteriorService.townIdOf(world);
                    World home = townId == null ? null : MuseumInteriorService.homeOf(townId);
                    require(home != null, "setup", "the town of this interior is in no loaded world");
                    return new Who(townId, home, true);
                }
                TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
                TownRecord town = TownPlayerResolution.resolveActiveTown(world, store, player, tm);
                require(town != null, "setup", "the caller has no town here");
                return new Who(town.getTownId(), world, false);
            }, world).thenCompose(who -> MuseumInteriorService.shownKeys(who.home(), who.townId()).thenCompose(shown -> {
                Supplier<CompletableFuture<String>> work = () -> {
                    Store<EntityStore> store = world.getEntityStore().getStore();
                    PlayerRef playerRef = player.isValid() ? store.getComponent(player, PlayerRef.getComponentType()) : null;
                    ItemContainer pack = playerRef == null ? null : InventoryComponent.getCombined(store, player, InventoryComponent.EVERYTHING);
                    require(playerRef != null && pack != null, "setup", "the caller left or has no pack");
                    MuseumDonations.Donor donor = new MuseumDonations.PlayerDonor(player, playerRef);
                    List<String> carried = new ArrayList<>();
                    // m2-glue2: the relics' seats of the generated plan (the Find Squares of the Dig).
                    record RelicSeat(String itemId, String key, int x, int y, int z) {}
                    MuseumPlanGenerator.Plan plan = MuseumInteriorLayout.current().plan();
                    RelicSeat next = null;
                    for (MuseumSeat seat : plan.seats()) {
                        MuseumMount mount = seat.itemId() == null || seat.mountId() == null || !"relics".equals(seat.wingId()) ? null : plan.mount(seat.roomId(), seat.mountId());
                        if (mount == null) {
                            continue;
                        }
                        int held = donor.count(seat.itemId());
                        if (held > 0) {
                            carried.add(seat.itemId() + " x" + held);
                        }
                        if (next == null && !shown.contains(seat.key())) {
                            next = new RelicSeat(seat.itemId(), seat.key(), mount.x(), mount.y(), mount.z());
                        }
                    }
                    String said = playerRef.getUsername() + " in " + world.getName() + " carries " + (carried.isEmpty() ? "no relic of the layout" : carried.toString())
                        + "; the town record shows " + shown.size() + " exhibits.";
                    if (next == null) {
                        return CompletableFuture.completedFuture(said + " Every relic is already shown.");
                    }
                    RelicSeat slot = next;
                    if (!who.inside()) {
                        if (donor.count(slot.itemId()) > 0) {
                            return CompletableFuture.completedFuture(said + " Nothing given.");
                        }
                        pack.addItemStack(new ItemStack(slot.itemId(), 1));
                        return CompletableFuture.completedFuture(said + " Gave one " + slot.itemId() + ", which the town does not show yet; carries " + donor.count(slot.itemId()) + " of it now.");
                    }
                    if (donor.count(slot.itemId()) == 0) {
                        return CompletableFuture.completedFuture(said + " Nothing to place: the caller does not carry " + slot.itemId() + ".");
                    }
                    return MuseumDonations.useDisplay(world, donor, slot.x(), slot.y(), slot.z())
                        .thenCompose(result -> CompletableFuture.supplyAsync(() -> said + " Used the display of " + slot.itemId() + " through the display handler: " + result.kind()
                            + "; carries " + donor.count(slot.itemId()) + " of it now; display entities in the room now: " + MuseumDisplayService.list(world).size() + ".", world));
                };
                return CompletableFuture.supplyAsync(work, world).thenCompose(future -> future);
            })).orTimeout(60, TimeUnit.SECONDS).handle((line, error) -> {
                report.accept(error == null ? RELIC + line : RELIC + "FAIL at " + root(error));
                return null;
            });
        }
    }

    /**
     * {@code /ah test museumlifecyclecount}: for every interior folder of this server, opens the interior (waking it
     * when it sleeps) and counts its real display entities against its town's record.
     */
    static final class Count extends AbstractAsyncCommand {
        Count() {
            super("museumlifecyclecount", "Walk-in Museum: count the real displays of every interior against its town record");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
            Consumer<String> report = reporter(ctx);
            List<CompletableFuture<String>> lines = new ArrayList<>();
            try (Stream<Path> folders = Files.list(Universe.get().getWorldsPath())) {
                for (Path path : folders.toList()) {
                    String name = path.getFileName().toString();
                    if (!name.toLowerCase(Locale.ROOT).startsWith(MuseumInteriorService.WORLD_PREFIX)) {
                        continue;
                    }
                    UUID townId;
                    try {
                        townId = UUID.fromString(name.substring(MuseumInteriorService.WORLD_PREFIX.length()));
                    } catch (IllegalArgumentException notATown) {
                        continue;
                    }
                    World home = MuseumInteriorService.homeOf(townId);
                    if (home == null) {
                        lines.add(CompletableFuture.completedFuture(name + ": its town is in no loaded world"));
                        continue;
                    }
                    boolean asleep = Universe.get().getWorld(name) == null;
                    lines.add(open(home, townId)
                        .thenCompose(interior -> count(home, interior, townId, "now")
                            .thenApply(line -> name + " (" + (asleep ? "was asleep, woken for the count" : "was in memory") + ", " + interior.getPlayerCount() + " players inside): " + line))
                        .exceptionally(error -> name + ": FAIL at " + root(error)));
                }
            } catch (IOException e) {
                lines.add(CompletableFuture.completedFuture("could not list the worlds folder: " + e));
            }
            return CompletableFuture.allOf(lines.toArray(CompletableFuture[]::new)).orTimeout(90, TimeUnit.SECONDS).handle((done, error) -> {
                report.accept("Museum lifecycle count: " + (error != null ? "FAIL at " + root(error)
                    : lines.isEmpty() ? "no interior on this server."
                    : lines.stream().map(CompletableFuture::join).collect(Collectors.joining(" | "))));
                return null;
            });
        }
    }

    /**
     * {@code /ah test museumlifecyclekill}, typed by a player standing in their town (not inside). With the galleries
     * closed for this run, presses the Door through the same handler a block Use calls and looks where the player is
     * and which interiors exist; a stack the town keeps for the player that this server cannot rebuild must still be
     * kept after the press. Then opens the galleries again and presses once more: the player must arrive inside.
     */
    static final class Kill extends AbstractAsyncCommand {
        private static final String MARK = "museum-life-check:not-a-stack";

        Kill() {
            super("museumlifecyclekill", "Walk-in Museum: the kill switch keeps the Door shut, and kept stacks are never lost at the Door");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
            Consumer<String> report = reporter(ctx);
            Ref<EntityStore> player = ctx.isPlayer() ? ctx.senderAsPlayerRef() : null;
            if (player == null || !player.isValid()) {
                report.accept("Museum kill switch check: FAIL at setup: type this as a player standing in their town.");
                return CompletableFuture.completedFuture(null);
            }
            World home = player.getStore().getExternalData().getWorld();
            AetherhavenPlugin plugin = AetherhavenPlugin.get();
            List<String> facts = new ArrayList<>();
            UUID[] townBox = new UUID[1];
            String[] uuidBox = new String[1];
            PlayerRef[] refBox = new PlayerRef[1];
            return CompletableFuture.supplyAsync(() -> {
                require(!MuseumInteriorService.isInterior(home), "setup", "the caller is inside the galleries");
                Store<EntityStore> store = home.getEntityStore().getStore();
                PlayerRef playerRef = store.getComponent(player, PlayerRef.getComponentType());
                TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
                TownRecord town = TownPlayerResolution.resolveActiveTown(home, store, player, tm);
                require(playerRef != null && town != null, "setup", "the caller has no town here");
                townBox[0] = town.getTownId();
                uuidBox[0] = playerRef.getUuid().toString();
                refBox[0] = playerRef;
                town.getMuseum().owe(uuidBox[0], MARK);
                tm.updateTown(town);
                MuseumInteriorLifecycle.closeForCheck(true);
                MuseumBlockUse.doorAtPlayer(home, player, false);
                return null;
            }, home).thenCompose(ignored -> pause(4000)).thenCompose(ignored -> CompletableFuture.supplyAsync(() -> {
                World now = player.isValid() ? player.getStore().getExternalData().getWorld() : null;
                require(now == home, "closed", "the player is no longer in " + home.getName() + " after pressing a closed Door");
                TownRecord town = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin).getTown(townBox[0]);
                int kept = town.getMuseum().owedCount(uuidBox[0]);
                facts.add("Galleries closed: the Door press left the player in " + home.getName() + ".");
                MuseumInteriorLifecycle.closeForCheck(false);
                boolean loadedBefore = Universe.get().getWorld(MuseumInteriorService.worldName(townBox[0])) != null;
                facts.add("Interior of the town in memory after the closed press: " + loadedBefore + ".");
                MuseumBlockUse.doorAtPlayer(home, player, false);
                return kept;
            }, home)).thenCompose(kept -> until(() -> {
                // Moving between worlds gives the player a new entity: ask the connection for the current one.
                Ref<EntityStore> now = refBox[0].getReference();
                return now != null && now.isValid() && MuseumInteriorService.isInterior(now.getStore().getExternalData().getWorld());
            },
                System.currentTimeMillis() + 30000).thenApply(inside -> {
                require(inside, "open", "the player did not arrive in the galleries within 30 s of pressing the open Door");
                facts.add("Galleries open again: the same press took the player inside.");
                return kept;
            })).thenCompose(kept -> CompletableFuture.supplyAsync(() -> {
                TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
                TownRecord town = tm.getTown(townBox[0]);
                List<String> after = town.getMuseum().takeOwed(uuidBox[0]);
                boolean markKept = after.contains(MARK);
                for (String saved : after) {
                    if (!MARK.equals(saved)) {
                        town.getMuseum().owe(uuidBox[0], saved);
                    }
                }
                tm.updateTown(town);
                require(kept >= 1 && markKept, "owed", "a kept stack this server cannot rebuild was dropped at the Door (kept after the closed press "
                    + kept + ", after the open press " + markKept + ")");
                facts.add("A kept stack that cannot be rebuilt here stayed kept through both presses, and was cleared by the check.");
                return null;
            }, home)).orTimeout(60, TimeUnit.SECONDS).handle((done, error) -> {
                MuseumInteriorLifecycle.closeForCheck(false);
                report.accept(error == null
                    ? "Museum kill switch check: PASS. " + String.join(" ", facts)
                    : "Museum kill switch check: FAIL at " + root(error) + (facts.isEmpty() ? "" : " (before that: " + String.join(" ", facts) + ")"));
                return null;
            });
        }
    }

    /** {@code /ah test museumlifecycleidle}: for this server run, empty interiors sleep after a few seconds. */
    static final class Idle extends AbstractAsyncCommand {
        Idle() {
            super("museumlifecycleidle", "Walk-in Museum: empty interiors sleep after five seconds on this test server run");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
            MuseumInteriorLifecycle.setIdleSecondsForCheck(5);
            reporter(ctx).accept("Museum lifecycle idle: empty interiors now sleep after 5 s until this server stops.");
            return CompletableFuture.completedFuture(null);
        }
    }

    /** {@code /ah test museumlifecycledissolve}: dissolves the fixture town for real and looks for its interior. */
    static final class Dissolve extends AbstractAsyncCommand {
        Dissolve() {
            super("museumlifecycledissolve", "Walk-in Museum: a dissolved town takes its interior world and folder with it");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
            Consumer<String> report = reporter(ctx);
            List<String> facts = new ArrayList<>();
            AetherhavenPlugin plugin = AetherhavenPlugin.get();
            // A player standing inside an interior dissolves the town it belongs to, to see where they are put.
            UUID inside = null;
            if (ctx.isPlayer()) {
                com.hypixel.hytale.component.Ref<com.hypixel.hytale.server.core.universe.world.storage.EntityStore> caller = ctx.senderAsPlayerRef();
                if (caller != null && caller.isValid()) {
                    inside = MuseumInteriorService.townIdOf(caller.getStore().getExternalData().getWorld());
                }
            }
            UUID insideTown = inside;
            World home = insideTown == null ? Universe.get().getDefaultWorld() : MuseumInteriorService.homeOf(insideTown);
            if (plugin == null || home == null) {
                report.accept("Museum lifecycle dissolve: FAIL at setup: no plugin or no home world");
                return CompletableFuture.completedFuture(null);
            }
            UUID[] townBox = new UUID[1];
            String[] nameBox = new String[1];
            return CompletableFuture.supplyAsync(() -> {
                TownRecord town = insideTown == null ? fixtureTown(home, plugin) : AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin).getTown(insideTown);
                require(town != null, "setup", "the town of this interior is not in " + home.getName());
                townBox[0] = town.getTownId();
                nameBox[0] = MuseumInteriorService.worldName(town.getTownId());
                boolean loaded = Universe.get().getWorld(nameBox[0]) != null;
                require(loaded || Universe.get().isWorldLoadable(nameBox[0]), "setup", "the town has no interior yet");
                facts.add("Town " + town.getTownId() + ": interior " + (loaded ? "in memory" : "asleep on disk") + " with its folder present, "
                    + (loaded ? Universe.get().getWorld(nameBox[0]).getPlayerCount() : 0) + " players inside.");
                TownDissolutionService.dissolveTown(home, plugin, town, home.getEntityStore().getStore());
                require(AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin).getTown(town.getTownId()) == null, "dissolve", "the town is still in its manager");
                return town;
            }, home)
                .thenCompose(town -> until(() -> Universe.get().getWorld(nameBox[0]) == null && !Files.exists(folder(nameBox[0])), System.currentTimeMillis() + 45000))
                .thenCompose(gone -> {
                    require(Universe.get().getWorld(nameBox[0]) == null, "world", "the interior world is still in the universe 45 s after the town was dissolved");
                    require(gone, "folder", "the folder " + folder(nameBox[0]) + " is still there 45 s after the town was dissolved");
                    facts.add("The town was dissolved through TownDissolutionService: the interior world left the universe and the folder " + nameBox[0] + " no longer exists.");
                    return open(home, townBox[0]).handle((world, error) -> error == null ? "an interior was opened again" : null);
                })
                .thenAccept(reopened -> {
                    require(reopened == null, "reopen", "an open for the dissolved town made a world again");
                    require(!Files.exists(folder(nameBox[0])), "reopen", "the folder came back");
                    facts.add("An open for the dissolved town is refused and makes nothing.");
                })
                .orTimeout(90, TimeUnit.SECONDS)
                .handle((done, error) -> {
                    report.accept(error == null
                        ? "Museum lifecycle dissolve: PASS. " + String.join(" ", facts)
                        : "Museum lifecycle dissolve: FAIL at " + root(error) + (facts.isEmpty() ? "" : " (before that: " + String.join(" ", facts) + ")"));
                    return null;
                });
        }
    }
}
