package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/**
 * {@code /ah test museumplan} (DESIGN 4.5 rule 9, 7.4 gate 4): the generated plan of this server, built for a fixture
 * town and read back from the WORLD: every mount's block, turn and filler cells, every doorway, a walk from the
 * arrival cell to the landing cell of every room, stray blocks outside the plan, the refusals and the entity budget.
 * OWNER: m2-plan.
 *
 * <p>{@code /ah test museumspine} is proof P1 (the hub with three arms on a fresh town, and the colliding corner
 * rooms refused), {@code museumspineswap} proof P12 (a rebuild of an interior woken from disk with a changed
 * signature), {@code museumspinestraight} forces the straight hall for this server run and {@code museumspineserver}
 * goes back to the server's own plan.
 */
public final class MuseumModularCheck extends AbstractAsyncCommand {
    /** Every line this command prints starts with this, then PASS or FAIL. */
    public static final String LINE = "Museum plan check: ";
    static final String SPINE_LINE = "Museum spine check: ";
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final List<String> FACINGS = List.of("south", "east", "north", "west");

    public MuseumModularCheck() {
        super("museumplan", "Walk-in Museum: print the generated plan, the first six wrong slots, refusals and the entity budget");
        setPermissionGroups("hytale:WorldEditor");
    }

    /** Called once from MuseumBootstrap.register. m2-plan: add this role's other test commands here too. */
    static void register() {
        AetherhavenTestCommand.addFeatureCheck(new MuseumModularCheck());
        AetherhavenTestCommand.addFeatureCheck(new Arms());
        AetherhavenTestCommand.addFeatureCheck(new Swap());
        AetherhavenTestCommand.addFeatureCheck(new Force("museumspinestraight", "straight"));
        AetherhavenTestCommand.addFeatureCheck(new Force("museumspinehub", "hub"));
        AetherhavenTestCommand.addFeatureCheck(new Force("museumspineserver", null));
    }

    private static Throwable root(Throwable error) {
        Throwable cause = error;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause;
    }

    private static void say(CommandContext ctx, String text) {
        ctx.sendMessage(Message.raw(text));
        LOGGER.atInfo().log(text);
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

    private static String at(int[] cell) {
        return cell[0] + "," + cell[1] + "," + cell[2];
    }

    /** Home thread. A town that exists only to own a Museum interior; found again on a later boot through {@code marker}. */
    private static UUID fixtureTown(World home, AetherhavenPlugin plugin, String marker, int x, List<String> facts) {
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
        Path file = marker == null ? null : plugin.getDataDirectory().resolve(marker);
        try {
            if (file != null && Files.exists(file)) {
                UUID known = UUID.fromString(Files.readString(file).trim());
                if (tm.getTown(known) != null) {
                    facts.add("fixture town found again");
                    return known;
                }
            }
            UUID townId = UUID.randomUUID();
            TownRecord town = new TownRecord(townId, UUID.randomUUID(), home.getName(), x, 128, x, 1, 1, System.currentTimeMillis());
            town.setDisplayName("Museum Plan Fixture " + townId.toString().substring(0, 8));
            tm.putTown(town);
            if (file != null) {
                Files.createDirectories(file.getParent());
                Files.writeString(file, townId.toString());
            }
            facts.add("fixture town made");
            return townId;
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** What a plan is, in one line. */
    static String describe(MuseumPlanGenerator.Generated made) {
        MuseumPlanGenerator.Plan plan = made.plan();
        Map<String, Integer> byShow = new TreeMap<>();
        int spare = 0;
        int seats = 0;
        for (MuseumSeat seat : plan.seats()) {
            if (seat.spare()) {
                spare++;
            } else {
                seats++;
                byShow.merge(seat.show(), 1, Integer::sum);
            }
        }
        int live = byShow.getOrDefault(MuseumShows.CREATURE, 0) + byShow.getOrDefault(MuseumShows.HABITAT, 0);
        List<String> modules = new ArrayList<>();
        for (MuseumInteriorLayout.Module module : made.modules()) {
            modules.add(module.id() + "@" + module.x() + "," + module.y() + "," + module.z() + (module.rotation() == 0 ? "" : " r" + module.rotation()));
        }
        return "PLAN " + (made.spine().isHub() ? "hub" : "straight") + " signature " + plan.signature() + ", " + made.roomFiles() + " room files, "
            + plan.rooms().size() + " rooms " + made.placed() + ", " + made.modules().size() + " modules, " + plan.mounts().size() + " mounts, "
            + seats + " exhibits with a seat " + byShow + ", " + spare + " spare seats, " + plan.habitats().size() + " habitats, "
            + plan.setPieces().size() + " set pieces, " + plan.inStorage().size() + " in storage; ENTITY BUDGET " + seats + " exhibit entities at most, "
            + live + " of them live creatures (cap " + MuseumSettings.maxLiveCreatures() + ", rooms cap " + MuseumSettings.maxRooms() + ")"
            + " | MODULES " + modules
            + " | REFUSALS " + plan.refusals().size() + (plan.refusals().isEmpty() ? "" : " " + plan.refusals());
    }

    /** Pure: no two rooms of a plan may share a cell. Returns the pairs that do. */
    static List<String> overlaps(MuseumPlanGenerator.Plan plan) {
        List<String> found = new ArrayList<>();
        List<MuseumPlanGenerator.Room> rooms = plan.rooms();
        for (int a = 0; a < rooms.size(); a++) {
            for (int b = a + 1; b < rooms.size(); b++) {
                if (MuseumPlanGenerator.overlap(rooms.get(a).box(), rooms.get(b).box())) {
                    found.add(rooms.get(a).id() + "+" + rooms.get(b).id());
                }
            }
        }
        return found;
    }

    /**
     * Interior thread, sections already woken. Reads the plan back from the world; returns how many things are wrong.
     */
    static int readback(World interior, MuseumPlanGenerator.Generated made, List<int[]> padded, List<String> facts) {
        MuseumPlanGenerator.Plan plan = made.plan();
        int failures = 0;
        // 1. Every mount: its own block at its anchor, turned the way its facing says, and its other cells its fillers.
        Map<String, java.util.Set<Integer>> turns = new TreeMap<>();
        List<String> wrong = new ArrayList<>();
        int fillers = 0;
        for (MuseumMount mount : plan.mounts()) {
            MuseumFixtureKind kind = MuseumFixtureKinds.of(mount.kind());
            BlockType block = ChunkSectionBlockUtil.blockType(interior, mount.x(), mount.y(), mount.z());
            String id = block == null ? "nothing" : block.getId();
            int filler = ChunkSectionBlockUtil.filler(interior, mount.x(), mount.y(), mount.z());
            int turn = ChunkSectionBlockUtil.rotationIndex(interior, mount.x(), mount.y(), mount.z());
            if (kind == null || !kind.blocks().contains(id) || filler != 0 || turn != FACINGS.indexOf(mount.facing())) {
                wrong.add(mount.key() + "@" + mount.x() + "," + mount.y() + "," + mount.z() + " holds " + id + " filler " + filler + " turn " + turn
                    + ", wanted " + (kind == null ? mount.kind() : kind.block()) + " facing " + mount.facing());
                continue;
            }
            turns.computeIfAbsent(mount.kind() + "/" + mount.facing(), key -> new java.util.TreeSet<>()).add(turn);
            for (int index = 1; index < mount.cells().size(); index++) {
                int[] c = mount.cells().get(index);
                BlockType part = ChunkSectionBlockUtil.blockType(interior, c[0], c[1], c[2]);
                int partFiller = ChunkSectionBlockUtil.filler(interior, c[0], c[1], c[2]);
                if (part == null || !part.getId().equals(id) || partFiller == 0) {
                    wrong.add(mount.key() + " cell " + at(c) + " holds " + (part == null ? "nothing" : part.getId()) + " filler " + partFiller + ", wanted a filler of " + id);
                } else {
                    fillers++;
                }
            }
        }
        failures += wrong.size();
        facts.add("READBACK " + (plan.mounts().size() - Math.min(plan.mounts().size(), wrong.size())) + " of " + plan.mounts().size()
            + " mounts hold their own block at the anchor with the turn of their facing; " + fillers + " filler cells present; turn by kind/facing " + turns
            + (wrong.isEmpty() ? "" : "; WRONG (first six) " + wrong.subList(0, Math.min(6, wrong.size()))));
        // 2. Doorways: the room's wall and the hall's wall are open three wide and three high, over a floor.
        List<String> doors = new ArrayList<>();
        int open = 0;
        for (MuseumPlanGenerator.Room room : plan.rooms()) {
            int[] door = made.doors().get(room.id());
            if (door == null) {
                continue;
            }
            int blocked = 0;
            for (int along = -1; along <= 1; along++) {
                int ax = door[3] == 0 ? along : 0;
                int az = door[4] == 0 ? along : 0;
                for (int step = 0; step <= 1; step++) {
                    int x = door[0] + ax + door[3] * step;
                    int z = door[2] + az + door[4] * step;
                    for (int y = 1; y <= 3; y++) {
                        if (ChunkSectionBlockUtil.blockId(interior, x, door[1] + y, z) != BlockType.EMPTY_ID) {
                            blocked++;
                        }
                    }
                    if (ChunkSectionBlockUtil.blockId(interior, x, door[1], z) == BlockType.EMPTY_ID) {
                        blocked++;
                    }
                }
            }
            if (blocked == 0) {
                open++;
            } else {
                failures++;
                doors.add(room.id() + " at " + door[0] + "," + door[1] + "," + door[2] + ": " + blocked + " cells wrong");
            }
        }
        // A plugged doorway is a wall: all nine cells of the plug stand.
        int plugs = 0;
        int plugged = 0;
        for (MuseumInteriorLayout.Module module : made.modules()) {
            if (!module.id().contains("plug_")) {
                continue;
            }
            plugs++;
            int solid = 0;
            for (int along = 0; along <= 2; along++) {
                int[] t = MuseumPlanGenerator.turnCell(module.rotation(), 0, along);
                for (int y = 1; y <= 3; y++) {
                    if (ChunkSectionBlockUtil.blockId(interior, module.x() + t[0], module.y() + y, module.z() + t[1]) != BlockType.EMPTY_ID) {
                        solid++;
                    }
                }
            }
            if (solid == 9) {
                plugged++;
            } else {
                failures++;
                doors.add(module.id() + " is not a wall (" + solid + " of 9 cells)");
            }
        }
        facts.add("DOORWAYS " + open + " of " + plan.rooms().size() + " rooms open into their hall (room wall and hall wall, 3 wide, 3 high, over a floor); "
            + plugged + " of " + plugs + " unused doorways walled up" + (doors.isEmpty() ? "" : "; WRONG " + doors));
        // 3. The walk: from the arrival cell to the landing cell of every room (where travel lands, P15).
        int[] o = made.spine().origin();
        int[] a = made.spine().arrival();
        int[] start = {o[0] + a[0], o[1] + a[1], o[2] + a[2]};
        List<int[]> targets = new ArrayList<>();
        List<String> noLanding = new ArrayList<>();
        for (MuseumPlanGenerator.Room room : plan.rooms()) {
            int[] land = plan.travelCell(room.id());
            if (land == null) {
                noLanding.add(room.id());
            } else {
                targets.add(land);
            }
        }
        List<int[]> missed = MuseumPlanGenerator.unreachable(
            c -> ChunkSectionBlockUtil.blockId(interior, c[0], c[1], c[2]) != BlockType.EMPTY_ID, start, targets, 400000);
        List<String> missedText = new ArrayList<>();
        for (int[] cell : missed) {
            MuseumPlanGenerator.Room room = plan.roomAt(cell[0], cell[1], cell[2]);
            missedText.add((room == null ? "?" : room.id()) + "@" + at(cell));
        }
        failures += missed.size() + noLanding.size();
        facts.add("WALK from the arrival cell " + at(start) + ": " + (targets.size() - missed.size()) + " of " + plan.rooms().size()
            + " travel cells reached on foot, each a floor with two cells of air" + (missed.isEmpty() ? "" : "; NOT REACHED " + missedText)
            + (noLanding.isEmpty() ? "" : "; NO LANDING CELL " + noLanding));
        // 4. Strays: any block within 24 cells of the plan that is in no module's box.
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (int[] box : padded) {
            minX = Math.min(minX, box[0]);
            minY = Math.min(minY, box[1]);
            minZ = Math.min(minZ, box[2]);
            maxX = Math.max(maxX, box[3]);
            maxY = Math.max(maxY, box[4]);
            maxZ = Math.max(maxZ, box[5]);
        }
        int inside = 0;
        int stray = 0;
        String firstStray = null;
        // m2-glue2 review: water is a fluid, not a block; a rebuild that moved a room must not leave its pond behind.
        int strayWater = 0;
        int insideWater = 0;
        String firstWater = null;
        for (int x = minX - 24; x <= maxX + 24; x++) {
            for (int z = minZ - 24; z <= maxZ + 24; z++) {
                for (int y = minY - 2; y <= maxY + 4; y++) {
                    boolean empty = ChunkSectionBlockUtil.blockId(interior, x, y, z) == BlockType.EMPTY_ID;
                    int fluid = MuseumFixtures.fluidAt(interior, x, y, z);
                    if (empty && fluid == 0) {
                        continue;
                    }
                    boolean in = false;
                    for (int[] box : padded) {
                        if (x >= box[0] && x <= box[3] && y >= box[1] && y <= box[4] && z >= box[2] && z <= box[5]) {
                            in = true;
                            break;
                        }
                    }
                    if (fluid != 0 && in) {
                        insideWater++;
                    }
                    if (fluid != 0 && !in) {
                        strayWater++;
                        if (firstWater == null) {
                            firstWater = x + "," + y + "," + z;
                        }
                    }
                    if (empty) {
                        continue;
                    }
                    if (in) {
                        inside++;
                    } else {
                        stray++;
                        if (firstStray == null) {
                            BlockType type = ChunkSectionBlockUtil.blockType(interior, x, y, z);
                            firstStray = (type == null ? "?" : type.getId()) + "@" + x + "," + y + "," + z;
                        }
                    }
                }
            }
        }
        if (stray > 0 || inside == 0 || strayWater > 0) {
            failures++;
        }
        facts.add("BLOCKS " + inside + " inside the " + padded.size() + " modules, " + stray + " stray blocks within 24 cells of them (x " + (minX - 24) + ".." + (maxX + 24)
            + ", z " + (minZ - 24) + ".." + (maxZ + 24) + ")" + (firstStray == null ? "" : ", first " + firstStray)
            + "; " + strayWater + " stray water cells" + (firstWater == null ? "" : ", first " + firstWater) + ", " + insideWater + " water cells inside the modules");
        return failures;
    }

    /** Opens a town's interior under the plan in force and reads it back. Completes with the number of problems. */
    static CompletableFuture<Integer> openAndRead(World home, UUID townId, List<String> facts) {
        World[] box = new World[1];
        long began = System.nanoTime();
        MuseumPlanGenerator.Generated[] made = new MuseumPlanGenerator.Generated[1];
        List<int[]> padded = new ArrayList<>();
        return CompletableFuture.supplyAsync(() -> MuseumInteriorService.open(home, townId, new Transform(0.5, 130.0, 0.5)), home)
            .thenCompose(future -> future)
            .thenCompose(interior -> {
                box[0] = interior;
                made[0] = MuseumPlanGenerator.generated();
                MuseumInteriorLayout layout = MuseumInteriorLayout.current();
                padded.addAll(MuseumInteriorService.moduleBounds(layout));
                long[] build = MuseumInteriorService.LAST_BUILD.get(townId);
                facts.add("OPEN " + MuseumInteriorService.lastOpen(townId) + " in " + (System.nanoTime() - began) / 1_000_000L + " ms"
                    + (build == null ? "" : " (last paste: " + build[0] + " modules, " + build[1] + " prefab cells, " + build[2] + " ms)"));
                List<int[]> cells = new ArrayList<>();
                int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE, minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
                for (int[] b : padded) {
                    minX = Math.min(minX, b[0]);
                    minY = Math.min(minY, b[1]);
                    minZ = Math.min(minZ, b[2]);
                    maxX = Math.max(maxX, b[3]);
                    maxY = Math.max(maxY, b[4]);
                    maxZ = Math.max(maxZ, b[5]);
                }
                cells.addAll(MuseumDisplayService.sectionCells(minX - 24, minY - 2, minZ - 24, maxX + 24, maxY + 4, maxZ + 24));
                return MuseumDisplayService.wake(interior, cells);
            })
            .thenCompose(ignored -> CompletableFuture.supplyAsync(() -> {
                if (made[0] == null) {
                    facts.add("no generated plan on this server");
                    return 1;
                }
                // The Door lets a visitor in when a show throws; the check must not.
                String showError = MuseumInteriorService.SHOW_ERRORS.get(townId);
                int showFailed = 0;
                if (showError != null) {
                    facts.add("SHOWS threw during the open: " + showError);
                    showFailed = 1;
                }
                return showFailed + readback(box[0], made[0], padded, facts);
            }, box[0]));
    }

    @Override
    protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        World home = Universe.get().getDefaultWorld();
        List<String> facts = new ArrayList<>();
        int[] failures = new int[1];
        return CompletableFuture.supplyAsync(() -> {
            MuseumPlanGenerator.Generated made = MuseumPlanGenerator.generated();
            if (made == null || !made.checked()) {
                throw new IllegalStateException("no checked plan: " + (made == null ? "no room file in any pack" : "the game's items or packs are not loaded"));
            }
            facts.add(describe(made));
            List<String> overlapping = overlaps(made.plan());
            if (!overlapping.isEmpty()) {
                failures[0]++;
                facts.add("OVERLAP " + overlapping);
            }
            return fixtureTown(home, plugin, "museum-plan-fixture.txt", 4608, facts);
        }, home)
            .thenCompose(townId -> openAndRead(home, townId, facts).thenCompose(found -> {
                failures[0] += found;
                return CompletableFuture.supplyAsync(() -> {
                    TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
                    TownRecord town = tm.getTown(townId);
                    TownMuseum museum = town == null ? null : town.peekMuseum();
                    facts.add("RECORD built layout " + (museum == null ? -1 : museum.builtInteriorLayout()) + ", built signature "
                        + (museum == null ? null : museum.builtInteriorSignature()) + ", " + (museum == null ? 0 : museum.builtInteriorBounds().size()) + " built boxes");
                    tm.saveToDisk();
                    return null;
                }, home);
            }))
            .orTimeout(200, TimeUnit.SECONDS)
            .handle((done, error) -> {
                say(ctx, LINE + (error != null ? "FAIL at " + root(error) + " (before that: " + String.join(" | ", facts) + ")"
                    : (failures[0] == 0 ? "PASS. " : "FAIL (" + failures[0] + " problems). ") + String.join(" | ", facts)));
                return null;
            });
    }

    /** {@code /ah test museumspine}: proof P1, the hub with three arms and hall bays at a quarter turn. */
    static final class Arms extends AbstractAsyncCommand {
        Arms() {
            super("museumspine", "Walk-in Museum, proof P1 (arms): the hub with three arms on a fresh town, read back; colliding corner rooms refused");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
            AetherhavenPlugin plugin = AetherhavenPlugin.get();
            World home = Universe.get().getDefaultWorld();
            List<String> facts = new ArrayList<>();
            int[] failures = new int[1];
            return CompletableFuture.supplyAsync(() -> {
                // The colliding case first, on paper: the same hub with no neck bay on any arm.
                MuseumPlanGenerator.Generated tight = MuseumPlanGenerator.variant(spine -> spine.withShape("hub").withNecks(0));
                List<String> moved = new ArrayList<>();
                for (String line : tight.plan().refusals()) {
                    if (line.contains("it would overlap")) {
                        moved.add(line);
                    }
                }
                List<String> tightOverlaps = overlaps(tight.plan());
                if (moved.isEmpty() || !tightOverlaps.isEmpty()) {
                    failures[0]++;
                }
                facts.add("CORNERS with no neck bay " + moved.size() + " colliding rooms were refused their doorway and moved on, " + tightOverlaps.size()
                    + " overlaps left; first line: " + (moved.isEmpty() ? "none" : moved.get(0)));
                MuseumPlanGenerator.Generated hub = MuseumPlanGenerator.variant(spine -> spine.withShape("hub"));
                if (!hub.checked() || !hub.spine().isHub()) {
                    throw new IllegalStateException("the hub plan could not be made and checked");
                }
                MuseumPlanGenerator.force(hub);
                facts.add(describe(hub));
                Map<String, Integer> perArm = new TreeMap<>();
                Map<Integer, Integer> perTurn = new TreeMap<>();
                for (MuseumPlanGenerator.Room room : hub.plan().rooms()) {
                    perArm.merge(room.arm(), 1, Integer::sum);
                    perTurn.merge(room.rotation(), 1, Integer::sum);
                }
                Map<Integer, Integer> bayTurns = new TreeMap<>();
                for (MuseumInteriorLayout.Module module : hub.modules()) {
                    if (module.id().contains("bay_")) {
                        bayTurns.merge(module.rotation(), 1, Integer::sum);
                    }
                }
                List<String> overlapping = overlaps(hub.plan());
                if (!overlapping.isEmpty() || perArm.size() < 3 || bayTurns.size() < 3) {
                    failures[0]++;
                }
                facts.add("ARMS rooms per arm " + perArm + ", rooms per quarter turn " + perTurn + ", hall bays per quarter turn " + bayTurns
                    + ", overlapping rooms " + overlapping);
                return fixtureTown(home, plugin, null, 5632, facts);
            }, home)
                .thenCompose(townId -> openAndRead(home, townId, facts))
                .orTimeout(200, TimeUnit.SECONDS)
                .handle((found, error) -> {
                    MuseumPlanGenerator.force(null);
                    int total = failures[0] + (found == null ? 0 : found);
                    say(ctx, SPINE_LINE + (error != null ? "FAIL at " + root(error) + " (before that: " + String.join(" | ", facts) + ")"
                        : (total == 0 ? "PASS (P1 arms). " : "FAIL (" + total + " problems). ") + String.join(" | ", facts)));
                    return null;
                });
        }
    }

    /** {@code /ah test museumspineswap}: proof P12, a rebuild of an interior woken from disk with a changed signature. */
    static final class Swap extends AbstractAsyncCommand {
        Swap() {
            super("museumspineswap", "Walk-in Museum, proof P12: build, sleep, change the plan, wake from disk, rebuild, read back");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
            AetherhavenPlugin plugin = AetherhavenPlugin.get();
            World home = Universe.get().getDefaultWorld();
            List<String> facts = new ArrayList<>();
            int[] failures = new int[1];
            UUID[] town = new UUID[1];
            String[] name = new String[1];
            String[] first = new String[1];
            return CompletableFuture.supplyAsync(() -> {
                MuseumPlanGenerator.Generated before = MuseumPlanGenerator.variant(spine -> spine.withShape("hub"));
                MuseumPlanGenerator.force(before);
                first[0] = before.plan().signature();
                town[0] = fixtureTown(home, plugin, null, 6656, facts);
                name[0] = MuseumInteriorService.worldName(town[0]);
                // m2-fix-packs review: the three exhibits of the Field Lodge's beast, so its still stands under the hub
                // plan and the swap shows whether the one left at the hub's point is removed.
                TownRecord fixture = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin).getTown(town[0]);
                for (String item : List.of("Ingredient_Hide_Heavy", "Ingredient_Hide_Medium", "Ingredient_Bone_Fragment")) {
                    fixture.getMuseum().wing("bestiary").donated().putIfAbsent(item, new TownMuseum.Donation("SwapCheck", null, 1L, null));
                }
                return town[0];
            }, home)
                .thenCompose(townId -> openAndRead(home, townId, facts))
                .thenCompose(found -> {
                    failures[0] += found;
                    facts.add("FIRST PLAN hub " + first[0] + " built and read back with " + found + " problems");
                    MuseumPlanGenerator.Generated hubNow = MuseumPlanGenerator.generated();
                    return specimenStills("under the hub", name[0], hubNow.plan(), facts, failures);
                })
                .thenCompose(ignored -> {
                    MuseumInteriorLifecycle.setIdleSecondsForCheck(5);
                    return until(() -> Universe.get().getWorld(name[0]) == null, System.currentTimeMillis() + 120000);
                })
                .thenCompose(asleep -> {
                    if (!asleep || !Universe.get().isWorldLoadable(name[0])) {
                        throw new IllegalStateException("sleep: the empty interior did not go to sleep on disk within 120 s");
                    }
                    MuseumPlanGenerator.Generated after = MuseumPlanGenerator.variant(spine -> spine.withShape("straight"));
                    MuseumPlanGenerator.force(after);
                    facts.add("ASLEEP on disk; the plan is now straight " + after.plan().signature());
                    if (after.plan().signature().equals(first[0])) {
                        failures[0]++;
                    }
                    List<String> second = new ArrayList<>();
                    return openAndRead(home, town[0], second).thenApply(found -> {
                        MuseumInteriorService.OpenReport report = MuseumInteriorService.lastOpen(town[0]);
                        boolean right = report != null && report.source() == MuseumInteriorService.Source.FROM_DISK && report.rebuilt() && report.cleared() > 0;
                        if (!right) {
                            failures[0]++;
                        }
                        failures[0] += found;
                        facts.add("WOKEN " + (right ? "from disk and rebuilt: " : "NOT AS EXPECTED: ") + report);
                        facts.addAll(second);
                        return null;
                    }).thenCompose(ignored -> specimenStills("after the change", name[0], after.plan(), facts, failures));
                })
                .orTimeout(230, TimeUnit.SECONDS)
                .handle((done, error) -> {
                    MuseumInteriorLifecycle.restoreIdleSeconds();
                    MuseumPlanGenerator.force(null);
                    say(ctx, SPINE_LINE + (error != null ? "FAIL at " + root(error) + " (before that: " + String.join(" | ", facts) + ")"
                        : (failures[0] == 0 ? "PASS (P12 swap). " : "FAIL (" + failures[0] + " problems). ") + String.join(" | ", facts)));
                    return null;
                });
        }
    }

    /**
     * m2-fix-packs review: after the plan changed under a built interior, every still prop of a specimen set piece's
     * model (the Field Lodge's bear) stands at that piece's point in the NEW plan, none is left where the old plan had
     * the room, and none is doubled. Interior thread.
     */
    static CompletableFuture<Void> specimenStills(String label, String worldName, MuseumPlanGenerator.Plan plan, List<String> facts, int[] failures) {
        World interior = Universe.get().getWorld(worldName);
        if (interior == null) {
            facts.add("SPECIMEN STILLS not read: the interior is not loaded");
            failures[0]++;
            return CompletableFuture.completedFuture(null);
        }
        return CompletableFuture.runAsync(() -> {
            List<double[]> points = new ArrayList<>();
            java.util.Set<String> models = new java.util.HashSet<>();
            for (MuseumFixturePolicy.ReadPiece read : MuseumFixtures.readPieces()) {
                MuseumSetPiece piece = read.piece();
                if (piece.specimen() == null) {
                    continue;
                }
                models.add(piece.specimen().model());
                for (MuseumFixtures.Placement place : MuseumFixtures.placements(piece, plan)) {
                    points.add(MuseumFixtures.specimenPoint(piece.specimen(), place));
                }
            }
            List<String> atPoint = new ArrayList<>();
            List<String> elsewhere = new ArrayList<>();
            for (String still : com.hexvane.aetherhaven.museum.show.ShowSpecimen.allStills(interior)) {
                int at = still.lastIndexOf('@');
                if (at < 0 || !models.contains(still.substring(0, at))) {
                    continue;
                }
                String[] p = still.substring(at + 1).split(",");
                boolean near = false;
                for (double[] point : points) {
                    near |= Math.abs(Double.parseDouble(p[0]) - point[0]) <= 0.6 && Math.abs(Double.parseDouble(p[1]) - point[1]) <= 0.6
                        && Math.abs(Double.parseDouble(p[2]) - point[2]) <= 0.6;
                }
                (near ? atPoint : elsewhere).add(still);
            }
            // The fixture town holds the beast's three exhibits, so every placement must show exactly one still.
            if (!elsewhere.isEmpty() || atPoint.size() != points.size() || points.isEmpty()) {
                failures[0]++;
            }
            facts.add("SPECIMEN STILLS of set pieces " + label + ": " + atPoint.size() + " of " + points.size() + " at their point in this plan " + atPoint + ", "
                + elsewhere.size() + " anywhere else " + elsewhere);
        }, interior);
    }

    /** Forces the straight hall or the hub for this server run, or goes back to the server's own plan. Test servers only. */
    static final class Force extends AbstractAsyncCommand {
        private final String shape;

        Force(String name, String shape) {
            super(name, "Walk-in Museum: " + (shape == null ? "go back to the server's own plan" : "force the " + shape + " spine for this server run (test servers only)"));
            this.shape = shape;
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
            World home = Universe.get().getDefaultWorld();
            return CompletableFuture.supplyAsync(() -> {
                if (shape == null) {
                    MuseumPlanGenerator.force(null);
                    MuseumPlanGenerator.Generated own = MuseumPlanGenerator.generated();
                    return "the server's own plan again: " + (own == null ? "none" : describe(own));
                }
                MuseumPlanGenerator.Generated made = MuseumPlanGenerator.variant(spine -> spine.withShape(shape));
                MuseumPlanGenerator.force(made);
                return "forced for this server run: " + describe(made);
            }, home).handle((text, error) -> {
                say(ctx, SPINE_LINE + (error != null ? "FAIL at " + root(error) : "PASS. " + text));
                return null;
            });
        }
    }
}
