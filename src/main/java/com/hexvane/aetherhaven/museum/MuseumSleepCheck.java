package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import com.hexvane.aetherhaven.museum.show.MuseumShow;
import com.hexvane.aetherhaven.museum.show.ShowBlock;
import com.hexvane.aetherhaven.museum.show.ShowFigure;
import com.hexvane.aetherhaven.museum.show.ShowSpecimen;
import com.hexvane.aetherhaven.museum.show.ShowStage;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The fixer wave's checks for sleeping, waking and parked sections (the check museumsleep). Owner: m2-fix-sleep. It
 * adds its test commands inside {@link #register} with {@code AetherhavenTestCommand.addFeatureCheck(...)};
 * MuseumBootstrap already calls this.
 *
 * <p>{@code /ah test museumsleep}, console only, on the REAL plan in a fixture town of its own. Each part is judged on
 * its own and every wrong thing is listed, so one run shows every part:
 * <ol>
 *   <li>the Door's hand-over of kept stacks (hunt2_saves 1 and 6): a stack that rebuilds, one that does not, one whose
 *       give throws, one that half fits and one after the throw; every saved text ends in the pack or kept, exactly
 *       once, and the player is saved before the record changes back and is saved;</li>
 *   <li>the rooms leave every block seat's cell free (contract 4.3): a fresh build empties no foreign block;</li>
 *   <li>a placing in one room while another room's sections are parked (hunt2_worlds 4): after the wake there is
 *       exactly one figure on the far dais and one still on the far specimen mount, on several looks, before any full
 *       reconcile;</li>
 *   <li>an older snapshot replayed after a newer one (hunt2_worlds 8): a placing never empties another placing's block
 *       or lowers another placing's stage;</li>
 *   <li>two real placings a moment apart both stand;</li>
 *   <li>a block seat whose exhibit moved is emptied, and a seat whose cell holds another block gets its own
 *       (hunt2_saves 2).</li>
 * </ol>
 */
public final class MuseumSleepCheck {
    static final String LINE = "Museum sleep check: ";
    private static final String DONOR = "SleepCheck";

    private MuseumSleepCheck() {}

    /** Called once from MuseumBootstrap.register. */
    static void register() {
        AetherhavenTestCommand.addFeatureCheck(new Sleep());
        AetherhavenTestCommand.addFeatureCheck(new DoorKill("museumsleepowe", "Walk-in Museum: the Door kill test, step 1: two kept stacks for the caller"));
        AetherhavenTestCommand.addFeatureCheck(new DoorKill("museumsleepdoor", "Walk-in Museum: the Door kill test, step 2: the caller uses the Door"));
        AetherhavenTestCommand.addFeatureCheck(new DoorKill("museumsleepowed", "Walk-in Museum: the Door kill test, step 3 after the hard kill: each stack in the pack or kept, once"));
    }

    // ------------------------------------------------------------------------------------------- the Door kill test

    /** The two stacks the Door kill test keeps for its player. */
    static final List<String> KILL_ITEMS = List.of("Deco_Starfish", "Weapon_Spear_Crude");
    static final String KILL_LINE = "Museum door kill check: ";

    /**
     * The three player commands of the Door kill test (for the coordinator, on the merged jar, with a headless player
     * standing in its own town): {@code museumsleepowe} keeps one of each {@link #KILL_ITEMS} for the caller,
     * {@code museumsleepdoor} uses the town's Door for the caller (the owed stacks are handed over there), and after a
     * hard kill and a new boot {@code museumsleepowed} reads the record and the pack: each item must be in exactly one
     * of them, never both, never neither.
     */
    static final class DoorKill extends AbstractAsyncCommand {
        private final String step;

        DoorKill(String step, String description) {
            super(step, description);
            this.step = step;
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
            Consumer<String> report = MuseumFixtureCheck.reporter(ctx);
            com.hypixel.hytale.component.Ref<com.hypixel.hytale.server.core.universe.world.storage.EntityStore> player = ctx.isPlayer() ? ctx.senderAsPlayerRef() : null;
            if (player == null || !player.isValid()) {
                report.accept(KILL_LINE + "FAIL at setup: type " + step + " as a player standing in their town.");
                return CompletableFuture.completedFuture(null);
            }
            World home = player.getStore().getExternalData().getWorld();
            AetherhavenPlugin plugin = AetherhavenPlugin.get();
            if ("museumsleepowed".equals(step) && MuseumInteriorService.isInterior(home)) {
                // After the kill the player may wake up inside the galleries: the pack is read here, the record at home.
                UUID townId = MuseumInteriorService.townIdOf(home);
                return CompletableFuture.supplyAsync(() -> {
                    var store = home.getEntityStore().getStore();
                    com.hypixel.hytale.server.core.universe.PlayerRef playerRef = store.getComponent(player, com.hypixel.hytale.server.core.universe.PlayerRef.getComponentType());
                    MuseumFixtureCheck.require(playerRef != null && townId != null, "setup", "no player or no town for these galleries");
                    var pack = com.hypixel.hytale.server.core.inventory.InventoryComponent.getCombined(store, player,
                        com.hypixel.hytale.server.core.inventory.InventoryComponent.EVERYTHING);
                    int[] inPack = counts(new TownMuseum(), "", pack);
                    return new Object[] {playerRef.getUuid().toString(), inPack};
                }, home).thenCompose(read -> {
                    TownRecord town = AetherhavenWorldRegistries.getTownAcrossWorlds(townId, null);
                    World townWorld = town == null ? null : Universe.get().getWorld(town.getWorldName());
                    MuseumFixtureCheck.require(townWorld != null, "setup", "the town of these galleries is not loaded");
                    return CompletableFuture.supplyAsync(() -> verdict(town.getMuseum(), (String) read[0], (int[]) read[1]), townWorld);
                }).handle((line, error) -> {
                    report.accept(error == null ? line : KILL_LINE + "FAIL at " + MuseumFixtureCheck.root(error).getMessage());
                    return null;
                });
            }
            return CompletableFuture.supplyAsync(() -> {
                MuseumFixtureCheck.require(!MuseumInteriorService.isInterior(home), "setup", "the caller is inside the galleries");
                var store = home.getEntityStore().getStore();
                com.hypixel.hytale.server.core.universe.PlayerRef playerRef = store.getComponent(player, com.hypixel.hytale.server.core.universe.PlayerRef.getComponentType());
                TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
                TownRecord town = com.hexvane.aetherhaven.town.TownPlayerResolution.resolveActiveTown(home, store, player, tm);
                MuseumFixtureCheck.require(playerRef != null && town != null, "setup", "the caller has no town here");
                String uuid = playerRef.getUuid().toString();
                var pack = com.hypixel.hytale.server.core.inventory.InventoryComponent.getCombined(store, player,
                    com.hypixel.hytale.server.core.inventory.InventoryComponent.EVERYTHING);
                switch (step) {
                    case "museumsleepowe": {
                        for (String item : KILL_ITEMS) {
                            town.getMuseum().owe(uuid, MuseumStacks.encode(new ItemStack(item, 1)));
                        }
                        tm.updateTown(town);
                        return KILL_LINE + "OWED. " + state(town.getMuseum(), uuid, pack) + " Wait five seconds for the record to be written, then museumsleepdoor.";
                    }
                    case "museumsleepdoor": {
                        String before = state(town.getMuseum(), uuid, pack);
                        MuseumBlockUse.doorAtPlayer(home, player, false);
                        return KILL_LINE + "DOOR used at " + System.currentTimeMillis() + " ms. Before: " + before;
                    }
                    default: {
                        return verdict(town.getMuseum(), uuid, counts(new TownMuseum(), "", pack));
                    }
                }
            }, home).handle((line, error) -> {
                report.accept(error == null ? line : KILL_LINE + "FAIL at " + MuseumFixtureCheck.root(error).getMessage());
                return null;
            });
        }

        /** Home thread. The verdict from the record and pack counts read before: each stack in exactly one place. */
        private static String verdict(TownMuseum museum, String uuid, int[] inPack) {
            int[] kept = counts(museum, uuid, null);
            boolean right = true;
            List<String> words = new ArrayList<>();
            for (int index = 0; index < KILL_ITEMS.size(); index++) {
                int pack = inPack[index * 2];
                int owed = kept[index * 2 + 1];
                right &= pack + owed == 1;
                words.add(KILL_ITEMS.get(index) + ": in the pack " + pack + ", kept " + owed);
            }
            return KILL_LINE + (right ? "PASS. " : "FAIL. ") + String.join("; ", words) + "."
                + (right ? " Each stack is in exactly one place." : " A stack is in both places or in neither.");
        }

        /** {pack count, kept count} for each kill item, in order; a null pack counts nothing there. */
        private static int[] counts(TownMuseum museum, String uuid, com.hypixel.hytale.server.core.inventory.container.ItemContainer pack) {
            int[] counts = new int[KILL_ITEMS.size() * 2];
            List<String> kept = museum.takeOwed(uuid);
            for (String saved : kept) {
                museum.owe(uuid, saved); // read only: everything goes back in the same order
            }
            for (int index = 0; index < KILL_ITEMS.size(); index++) {
                String item = KILL_ITEMS.get(index);
                for (short slot = 0; pack != null && slot < pack.getCapacity(); slot++) {
                    ItemStack stack = pack.getItemStack(slot);
                    if (stack != null && !stack.isEmpty() && item.equals(stack.getItemId())) {
                        counts[index * 2] += stack.getQuantity();
                    }
                }
                for (String saved : kept) {
                    ItemStack stack = MuseumStacks.decode(saved);
                    if (stack != null && item.equals(stack.getItemId())) {
                        counts[index * 2 + 1] += stack.getQuantity();
                    }
                }
            }
            return counts;
        }

        private static String state(TownMuseum museum, String uuid, com.hypixel.hytale.server.core.inventory.container.ItemContainer pack) {
            int[] counts = counts(museum, uuid, pack);
            List<String> words = new ArrayList<>();
            for (int index = 0; index < KILL_ITEMS.size(); index++) {
                words.add(KILL_ITEMS.get(index) + ": in the pack " + counts[index * 2] + ", kept " + counts[index * 2 + 1]);
            }
            return String.join("; ", words) + ".";
        }
    }

    private static CompletableFuture<Void> pause(long millis) {
        return CompletableFuture.runAsync(() -> {}, CompletableFuture.delayedExecutor(millis, TimeUnit.MILLISECONDS));
    }

    private static String at(double x, double y, double z) {
        return String.format(Locale.ROOT, "%.1f,%.1f,%.1f", x, y, z);
    }

    // ------------------------------------------------------------------------------------------- part 1, the Door

    /** Part 1: no world, no player. Returns its fact; adds to {@code wrong} what is wrong. */
    static String handOverPart(@Nonnull List<String> wrong) {
        TownMuseum museum = new TownMuseum();
        String uuid = UUID.randomUUID().toString();
        String good = MuseumStacks.encode(new ItemStack("Deco_Starfish", 1));
        String broken = "{not a stack this server can read";
        String throwing = MuseumStacks.encode(new ItemStack("Armor_Wood_Head", 1));
        String half = MuseumStacks.encode(new ItemStack("Ingredient_Hide_Light", 3));
        String after = MuseumStacks.encode(new ItemStack("Weapon_Spear_Crude", 1));
        for (String text : List.of(good, broken, throwing, half, after)) {
            museum.owe(uuid, text);
        }
        List<String> pack = new ArrayList<>();
        List<String> order = new ArrayList<>();
        int[] owedWhenPlayerSaved = {-1};
        int[] owedWhenTownSaved = {-1};
        MuseumInteriorLifecycle.Handed handed = MuseumInteriorLifecycle.handOver(museum, uuid, MuseumStacks::decode, stack -> {
            order.add("give " + stack.getItemId());
            if ("Armor_Wood_Head".equals(stack.getItemId())) {
                throw new IllegalStateException("a give that throws, on purpose");
            }
            if ("Ingredient_Hide_Light".equals(stack.getItemId())) {
                pack.add(stack.getItemId() + " x" + (stack.getQuantity() - 1));
                return new ItemStack(stack.getItemId(), 1);
            }
            pack.add(stack.getItemId() + " x" + stack.getQuantity());
            return null;
        }, () -> {
            order.add("player saved");
            owedWhenPlayerSaved[0] = museum.owedCount(uuid);
        }, () -> {
            order.add("record saved");
            owedWhenTownSaved[0] = museum.owedCount(uuid);
        });
        List<String> keptNow = museum.takeOwed(uuid);
        List<String> keptReadable = new ArrayList<>();
        for (String text : keptNow) {
            ItemStack stack = MuseumStacks.decode(text);
            keptReadable.add(stack == null ? "(unreadable text kept as saved)" : stack.getItemId() + " x" + stack.getQuantity());
        }
        boolean packRight = pack.equals(List.of("Deco_Starfish x1", "Ingredient_Hide_Light x2", "Weapon_Spear_Crude x1"));
        boolean keptRight = keptNow.size() == 3 && keptNow.contains(broken) && keptNow.contains(throwing)
            && keptReadable.contains("Ingredient_Hide_Light x1");
        int playerAt = order.indexOf("player saved");
        int townAt = order.indexOf("record saved");
        boolean orderRight = playerAt > order.lastIndexOf("give Weapon_Spear_Crude") && townAt == order.size() - 1 && playerAt < townAt
            && owedWhenPlayerSaved[0] == 0 && owedWhenTownSaved[0] == 3;
        if (!packRight || !keptRight || handed.given() != 2) {
            wrong.add("[door] pack " + pack + ", kept " + keptReadable + ", given " + handed.given()
                + "; wanted pack [Deco_Starfish x1, Ingredient_Hide_Light x2, Weapon_Spear_Crude x1], kept the unreadable text, the helmet and Hide x1, given 2");
        }
        if (!orderRight) {
            wrong.add("[door] order " + order + ", kept in the record when the player was saved " + owedWhenPlayerSaved[0] + " and when the record was saved "
                + owedWhenTownSaved[0] + "; wanted every give, then the player, then the record with 3 kept");
        }
        return "Door hand-over of five kept stacks (one rebuilds, one unreadable, one whose give throws, one that half fits, one after the throw): pack "
            + pack + ", kept again " + keptReadable + ", order " + order + " (kept in the record when the player was saved: " + owedWhenPlayerSaved[0]
            + ", when the record was saved: " + owedWhenTownSaved[0] + ").";
    }

    // ------------------------------------------------------------------------------------------- the world parts

    private record Picks(MuseumMount figureNear, MuseumSeat figureSeat, MuseumMount figureFar, MuseumSeat specimenFar, MuseumSeat specimenNear,
                         List<MuseumSeat> blocks, MuseumSeat stageA, MuseumSeat stageB) {}

    private static long section(double x, double y, double z) {
        return ((long) Math.floorDiv((int) Math.floor(x), 32) & 0xFFFFF) << 40 | ((long) Math.floorDiv((int) Math.floor(y), 32) & 0xFFFFF) << 20
            | ((long) Math.floorDiv((int) Math.floor(z), 32) & 0xFFFFF);
    }

    private static double far(double x1, double z1, double x2, double z2) {
        return Math.abs(x1 - x2) + Math.abs(z1 - z2);
    }

    @Nullable
    private static String blockOf(@Nonnull MuseumSeat seat) {
        return seat.itemId() == null ? null : MuseumDisplayService.blockOf(seat.wingId(), seat.itemId(), seat.itemId());
    }

    private static Picks pick(MuseumPlanGenerator.Plan plan) {
        MuseumMount figureNear = null;
        MuseumSeat figureSeat = null;
        for (MuseumMount mount : plan.mounts()) {
            if (figureSeat != null || !ShowFigure.isFigureMount(mount)) {
                continue;
            }
            for (MuseumSeat seat : mount.seats()) {
                if (seat.itemId() != null && ShowFigure.slotOf(seat.itemId()) >= 0 && MuseumCatalog.current().wing(seat.wingId()) != null) {
                    figureNear = mount;
                    figureSeat = seat;
                    break;
                }
            }
        }
        MuseumMount figureFar = null;
        if (figureNear != null) {
            double best = -1;
            long near = section(figureNear.x(), figureNear.y() + 1, figureNear.z());
            for (MuseumMount mount : plan.mounts()) {
                if (mount == figureNear || !ShowFigure.isFigureMount(mount) || mount.seats().isEmpty()) {
                    continue;
                }
                MuseumSeat first = mount.seats().get(0);
                double d = far(first.x(), first.z(), figureNear.x(), figureNear.z());
                if (section(first.x(), first.y(), first.z()) != near && d > best) {
                    best = d;
                    figureFar = mount;
                }
            }
        }
        List<MuseumSeat> specimens = new ArrayList<>();
        List<MuseumSeat> blocks = new ArrayList<>();
        List<MuseumSeat> stages = new ArrayList<>();
        for (MuseumSeat seat : plan.seats()) {
            if (seat.itemId() == null || seat.mountId() == null || MuseumCatalog.current().wing(seat.wingId()) == null) {
                continue;
            }
            if (MuseumShows.SPECIMEN.equals(seat.show())) {
                specimens.add(seat);
            } else if (MuseumShows.BLOCK.equals(seat.show()) && blockOf(seat) != null) {
                // m2-tests5: a block seat with a pose entry for (its kind, its item) is shown as an item display, not a
                // real block: the block steps below take only the seats that stand as real blocks.
                MuseumMount mount = plan.mount(seat.roomId(), seat.mountId());
                if (mount != null && MuseumPoses.entry(mount.kind(), seat.itemId()) == null) {
                    blocks.add(seat);
                }
            } else if (MuseumShows.STAGE.equals(seat.show())) {
                MuseumMount mount = plan.mount(seat.roomId(), seat.mountId());
                MuseumFixtureKind kind = mount == null ? null : MuseumFixtureKinds.of(mount.kind());
                if (kind != null && kind.statesByItem().containsKey(seat.itemId()) && mount.seats().size() == 1) {
                    stages.add(seat);
                }
            }
        }
        MuseumSeat specimenFar = null;
        MuseumSeat specimenNear = null;
        double best = -1;
        for (MuseumSeat a : specimens) {
            for (MuseumSeat b : specimens) {
                if (a.mountId().equals(b.mountId()) && a.roomId().equals(b.roomId())) {
                    continue;
                }
                double d = far(a.x(), a.z(), b.x(), b.z());
                if (section(a.x(), a.y(), a.z()) != section(b.x(), b.y(), b.z()) && d > best) {
                    best = d;
                    specimenFar = a;
                    specimenNear = b;
                }
            }
        }
        // Block seats on mounts of their own, one per mount, so no two share a fixture.
        List<MuseumSeat> oneEach = new ArrayList<>();
        List<String> mounts = new ArrayList<>();
        for (MuseumSeat seat : blocks) {
            String key = seat.roomId() + "/" + seat.mountId();
            if (!mounts.contains(key)) {
                mounts.add(key);
                oneEach.add(seat);
            }
        }
        MuseumSeat stageA = stages.isEmpty() ? null : stages.get(0);
        MuseumSeat stageB = null;
        for (MuseumSeat seat : stages) {
            if (stageA != null && !(seat.roomId().equals(stageA.roomId()) && seat.mountId().equals(stageA.mountId()))) {
                stageB = seat;
                break;
            }
        }
        return new Picks(figureNear, figureSeat, figureFar, specimenFar, specimenNear, oneEach, stageA, stageB);
    }

    private static List<int[]> boxCells(List<int[]> boxes) {
        List<int[]> cells = new ArrayList<>();
        for (int[] box : boxes) {
            cells.addAll(MuseumDisplayService.sectionCells(box[0], box[1], box[2], box[3], box[4], box[5]));
        }
        return cells;
    }

    /**
     * m2-tests5: the block in a seat's cell as the plan places it: a block seat with a pose entry had the entry's
     * offset added to its point, and its cell is worked out without it (ShowBlock.cellOf with the plan).
     */
    @Nullable
    private static String blockAt(World world, MuseumPlanGenerator.Plan plan, MuseumSeat seat) {
        int[] cell = ShowBlock.cellOf(plan, seat);
        return blockAt(world, cell[0], cell[1], cell[2]);
    }

    @Nullable
    private static String blockAt(World world, MuseumSeat seat) {
        int[] cell = ShowBlock.cellOf(seat);
        if (ChunkSectionBlockUtil.blockSectionAt(world, cell[0], cell[1], cell[2]) == null) {
            return null;
        }
        BlockType type = ChunkSectionBlockUtil.blockType(world, cell[0], cell[1], cell[2]);
        return type == null ? null : type.getId();
    }

    @Nullable
    private static String blockAt(World world, int x, int y, int z) {
        if (ChunkSectionBlockUtil.blockSectionAt(world, x, y, z) == null) {
            return null;
        }
        BlockType type = ChunkSectionBlockUtil.blockType(world, x, y, z);
        return type == null ? null : type.getId();
    }

    private static boolean air(@Nullable String id) {
        return id != null && (id.equals(BlockType.EMPTY.getId()) || id.equals("Empty"));
    }

    /** Interior thread. Figures standing within half a block of this mount's figure point. */
    private static int figuresOn(World world, MuseumMount mount) {
        MuseumSeat first = mount.seats().get(0);
        int n = 0;
        for (ShowFigure.Found found : ShowFigure.findAll(world)) {
            if (Math.abs(found.x() - first.x()) <= 0.5 && Math.abs(found.z() - first.z()) <= 0.5 && Math.abs(found.y() - first.y()) <= 1.0) {
                n++;
            }
        }
        return n;
    }

    /** Interior thread. Still models of this model within 0.6 of this point. */
    private static int stillsAt(World world, String model, double x, double y, double z) {
        int n = 0;
        for (String still : ShowSpecimen.allStills(world)) {
            int sign = still.lastIndexOf('@');
            if (sign < 0 || !still.substring(0, sign).equals(model)) {
                continue;
            }
            String[] p = still.substring(sign + 1).split(",");
            double sx = Double.parseDouble(p[0]);
            double sy = Double.parseDouble(p[1]);
            double sz = Double.parseDouble(p[2]);
            if (Math.abs(sx - x) <= 0.6 && Math.abs(sy - y) <= 0.6 && Math.abs(sz - z) <= 0.6) {
                n++;
            }
        }
        return n;
    }

    static final class Sleep extends AbstractAsyncCommand {
        Sleep() {
            super("museumsleep", "Walk-in Museum: Door hand-over, block seats, placings beside parked sections and older snapshots (m2-fix-sleep)");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
            Consumer<String> report = MuseumFixtureCheck.reporter(ctx);
            if (ctx.isPlayer()) {
                report.accept(LINE + "run it from the server console; it makes its own fixture town.");
                return CompletableFuture.completedFuture(null);
            }
            List<String> facts = new ArrayList<>();
            List<String> wrong = new ArrayList<>();
            return run(facts, wrong).orTimeout(200, TimeUnit.SECONDS).handle((done, error) -> {
                if (error == null && wrong.isEmpty()) {
                    report.accept(LINE + "PASS. " + String.join(" ", facts));
                } else {
                    String cause = error == null ? "" : "FAIL at " + MuseumFixtureCheck.root(error).getMessage() + ". ";
                    report.accept(LINE + (error == null ? "FAIL. " : cause) + (wrong.isEmpty() ? "" : "WRONG " + wrong + ". ") + String.join(" ", facts));
                }
                return null;
            });
        }

        private static CompletableFuture<Void> run(List<String> facts, List<String> wrong) {
            AetherhavenPlugin plugin = AetherhavenPlugin.get();
            World home = Universe.get().getDefaultWorld();
            if (plugin == null || home == null) {
                return CompletableFuture.failedFuture(new IllegalStateException("setup: no plugin or no default world"));
            }
            UUID townId = UUID.randomUUID();
            UUID owner = UUID.randomUUID();
            World[] interior = new World[1];
            Picks[] picks = new Picks[1];
            MuseumPlanGenerator.Plan[] plan = new MuseumPlanGenerator.Plan[1];
            TownMuseum[] older = new TownMuseum[1];
            TownMuseum[] newer = new TownMuseum[1];

            CompletableFuture<Void> chain = CompletableFuture.supplyAsync(() -> {
                MuseumFixtureCheck.require(MuseumService.available(), "setup", "the Museum pack is not loaded");
                facts.add("1. " + handOverPart(wrong));
                plan[0] = MuseumInteriorLayout.current().plan();
                MuseumFixtureCheck.require(!plan[0].isEmpty(), "setup", "no generated plan");
                picks[0] = pick(plan[0]);
                Picks p = picks[0];
                MuseumFixtureCheck.require(p.figureNear() != null && p.figureFar() != null && p.specimenFar() != null && p.specimenNear() != null
                    && p.blocks().size() >= 6 && p.stageA() != null && p.stageB() != null, "setup",
                    "the plan lacks two figure mounts, two specimen mounts, six block mounts whose exhibit stands as a real block (no pose entry; found "
                        + p.blocks().size() + ") or two Hide Frames in different places: " + p);
                TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
                TownRecord town = new TownRecord(townId, owner, home.getName(), 6144, 128, 6144, 1, 1, System.currentTimeMillis());
                town.setDisplayName("Museum Sleep Fixture");
                tm.putTown(town);
                // The far specimen is on show from the first open, so the parked room holds a still to be twinned.
                MuseumSeat far = p.specimenFar();
                MuseumFixtureCheck.require(MuseumPolicy.record(town.getMuseum(), MuseumCatalog.current().wing(far.wingId()), far.itemId(), DONOR, owner.toString(), 1L),
                    "setup", "the record refused " + far.key());
                tm.updateTown(town);
                ShowBlock.clearForeign();
                return null;
            }, home)
                .thenCompose(ignored -> MuseumInteriorService.open(home, townId, new Transform(0.5, 130.0, 0.5)))
                .thenCompose(world -> {
                    interior[0] = world;
                    MuseumInteriorService.requireNoShowError(townId);
                    return boxesFuture(home, townId).thenCompose(b -> MuseumDisplayService.wake(world, boxCells(b)));
                })
                .thenCompose(ignored -> MuseumInteriorService.reconcile(home, interior[0], townId))
                .thenCompose(ignored -> CompletableFuture.supplyAsync(() -> {
                    // ---- 2. the rooms leave every block seat's cell free
                    List<String> foreign = ShowBlock.foreignEmptied();
                    int seats = 0;
                    int free = 0;
                    List<String> held = new ArrayList<>();
                    for (MuseumSeat seat : plan[0].seats()) {
                        if (!MuseumShows.BLOCK.equals(seat.show())) {
                            continue;
                        }
                        seats++;
                        String now = blockAt(interior[0], plan[0], seat);
                        if (air(now)) {
                            free++;
                        } else {
                            held.add(seat.roomId() + "/" + seat.mountId() + "#" + seat.seat() + " " + now);
                        }
                    }
                    if (!foreign.isEmpty() || !held.isEmpty()) {
                        wrong.add("[rooms] a fresh build found blocks in block seats' cells: emptied " + foreign + ", still held " + held);
                    }
                    facts.add("2. Rooms: " + free + " of " + seats + " block seats in " + plan[0].rooms().size()
                        + " rooms have an empty cell after a fresh build and its reconcile; foreign blocks emptied: " + foreign.size() + ". "
                        + picks[0].blocks().size() + " block mounts stand as real blocks (no pose entry) for the steps below.");
                    return null;
                }, interior[0]));

            // ---- 3. a placing beside parked sections
            long[] parkedAfter = {-1};
            chain = chain.thenCompose(ignored -> parked(interior[0], picks[0], System.currentTimeMillis(), System.currentTimeMillis() + 60000))
                .thenCompose(waited -> {
                    parkedAfter[0] = waited;
                    if (waited < 0) {
                        wrong.add("[parked] the far dais and the far specimen were not both parked within 60 s; the case was not reached");
                    }
                    Picks p = picks[0];
                    SimpleItemContainer pack = new SimpleItemContainer((short) 18);
                    MuseumDonations.PackDonor donor = new MuseumDonations.PackDonor(owner, DONOR, pack);
                    pack.addItemStack(new ItemStack(p.figureSeat().itemId(), 1));
                    pack.addItemStack(new ItemStack(p.specimenNear().itemId(), 1));
                    return CompletableFuture.supplyAsync(() -> {
                        boolean farDais = !MuseumDisplayService.entitiesAwake(interior[0], p.figureFar().seats().get(0).x(), p.figureFar().seats().get(0).y(),
                            p.figureFar().seats().get(0).z());
                        boolean farStill = !MuseumDisplayService.entitiesAwake(interior[0], p.specimenFar().x(), p.specimenFar().y(), p.specimenFar().z());
                        facts.add("3. Parked " + (waited < 0 ? "never" : "after " + waited / 1000 + " s alone") + ": far dais " + p.figureFar().key() + " parked "
                            + farDais + ", far specimen " + p.specimenFar().key() + " parked " + farStill + " at the placing.");
                        if (!farDais || !farStill) {
                            wrong.add("[parked] at the placing the far dais was parked " + farDais + " and the far specimen " + farStill + "; the case was not reached");
                        }
                        donor.hold(p.figureSeat().itemId());
                        MuseumMount m = p.figureNear();
                        return MuseumDonations.useDisplay(interior[0], donor, m.x(), m.y(), m.z());
                    }, interior[0]).thenCompose(future -> future).thenCompose(result -> {
                        if (result.kind() != MuseumDonations.Kind.DONATED) {
                            wrong.add("[parked] the armour on " + p.figureNear().key() + " got " + result.kind() + " " + result.detail());
                        }
                        donor.hold(p.specimenNear().itemId());
                        MuseumMount m = plan[0].mount(p.specimenNear().roomId(), p.specimenNear().mountId());
                        return CompletableFuture.supplyAsync(() -> MuseumDonations.useDisplay(interior[0], donor, m.x(), m.y(), m.z()), interior[0])
                            .thenCompose(future -> future);
                    }).thenAccept(result -> {
                        if (result.kind() != MuseumDonations.Kind.DONATED) {
                            wrong.add("[parked] the specimen on " + p.specimenNear().key() + " got " + result.kind() + " " + result.detail());
                        }
                    });
                })
                .thenCompose(ignored -> looks(home, townId, interior[0], picks[0], plan[0], 0, new ArrayList<>()))
                .thenAccept(seen -> {
                    Picks p = picks[0];
                    boolean right = !seen.isEmpty();
                    for (int[] look : seen) {
                        right &= look[0] <= 1 && look[1] <= 1;
                    }
                    int[] last = seen.isEmpty() ? new int[] {-1, -1, -1, -1} : seen.get(seen.size() - 1);
                    right &= last[0] == 1 && last[1] == 1 && last[2] == 1 && last[3] == 1;
                    List<String> words = new ArrayList<>();
                    for (int[] look : seen) {
                        words.add("far dais " + look[0] + " figures, far mount " + look[1] + " stills, near dais " + look[2] + ", near mount " + look[3]);
                    }
                    if (!right) {
                        wrong.add("[parked] after the wake, before any full reconcile: " + words + "; wanted one figure and one still on each mount at every look");
                    }
                    facts.add("After the placings (" + p.figureSeat().itemId() + " on " + p.figureNear().key() + ", " + p.specimenNear().itemId() + " on "
                        + p.specimenNear().key() + ") every section woken and looked at four times, no full reconcile: " + words + ".");
                });

            // ---- 4. an older snapshot replayed after a newer one
            chain = chain.thenCompose(ignored -> CompletableFuture.supplyAsync(() -> {
                Picks p = picks[0];
                TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
                TownRecord town = tm.getTown(townId);
                MuseumSeat a = p.blocks().get(0);
                MuseumSeat b = p.blocks().get(1);
                record(town, a, owner);
                record(town, p.stageA(), owner);
                older[0] = town.getMuseum().snapshot();
                record(town, b, owner);
                record(town, p.stageB(), owner);
                newer[0] = town.getMuseum().snapshot();
                tm.updateTown(town);
                return null;
            }, home))
                .thenCompose(ignored -> boxesFuture(home, townId))
                .thenCompose(b -> MuseumDisplayService.wake(interior[0], boxCells(b)).thenApply(ignored -> b))
                .thenCompose(boxes -> CompletableFuture.supplyAsync(() -> {
                    Picks p = picks[0];
                    World world = interior[0];
                    MuseumSeat a = p.blocks().get(0);
                    MuseumSeat b = p.blocks().get(1);
                    MuseumShows.reconcile(new MuseumShow.Context(townId, world, plan[0], newer[0], boxes, b));
                    MuseumShows.reconcile(new MuseumShow.Context(townId, world, plan[0], newer[0], boxes, p.stageB()));
                    // The older placings run second, as a placing whose section needed a load does.
                    MuseumShows.reconcile(new MuseumShow.Context(townId, world, plan[0], older[0], boxes, a));
                    MuseumShows.reconcile(new MuseumShow.Context(townId, world, plan[0], older[0], boxes, p.stageA()));
                    MuseumShow.Context now = new MuseumShow.Context(townId, world, plan[0], newer[0], boxes, null);
                    String atA = blockAt(world, a);
                    String atB = blockAt(world, b);
                    MuseumMount ha = plan[0].mount(p.stageA().roomId(), p.stageA().mountId());
                    MuseumMount hb = plan[0].mount(p.stageB().roomId(), p.stageB().mountId());
                    String wantA = ShowStage.wanted(now, ha, MuseumFixtureKinds.of(ha.kind()));
                    String wantB = ShowStage.wanted(now, hb, MuseumFixtureKinds.of(hb.kind()));
                    String stageA = blockAt(world, ha.x(), ha.y(), ha.z());
                    String stageB = blockAt(world, hb.x(), hb.y(), hb.z());
                    boolean right = blockOf(a).equals(atA) && blockOf(b).equals(atB) && wantA.equals(stageA) && wantB.equals(stageB);
                    String said = "block " + a.key() + " holds " + atA + ", block " + b.key() + " holds " + atB + ", frame " + ha.key() + " is " + stageA + " (wanted "
                        + wantA + "), frame " + hb.key() + " is " + stageB + " (wanted " + wantB + ")";
                    if (!right) {
                        wrong.add("[snapshot] after the newer placings and then the older ones: " + said);
                    }
                    facts.add("4. Older snapshot replayed after the newer one: " + said + ".");
                    return null;
                }, interior[0]));

            // ---- 5. two real placings a moment apart
            chain = chain.thenCompose(ignored -> {
                Picks p = picks[0];
                MuseumSeat c = p.blocks().get(2);
                MuseumSeat d = p.blocks().get(3);
                SimpleItemContainer packA = new SimpleItemContainer((short) 9);
                SimpleItemContainer packB = new SimpleItemContainer((short) 9);
                packA.addItemStack(new ItemStack(c.itemId(), 1));
                packB.addItemStack(new ItemStack(d.itemId(), 1));
                MuseumDonations.PackDonor first = new MuseumDonations.PackDonor(owner, DONOR + "A", packA).hold(c.itemId());
                MuseumDonations.PackDonor second = new MuseumDonations.PackDonor(owner, DONOR + "B", packB).hold(d.itemId());
                MuseumMount mc = plan[0].mount(c.roomId(), c.mountId());
                MuseumMount md = plan[0].mount(d.roomId(), d.mountId());
                return CompletableFuture.supplyAsync(() -> List.of(MuseumDonations.useDisplay(interior[0], first, mc.x(), mc.y(), mc.z()),
                    MuseumDonations.useDisplay(interior[0], second, md.x(), md.y(), md.z())), interior[0])
                    .thenCompose(both -> both.get(0).thenCombine(both.get(1), (r1, r2) -> List.of(r1, r2)))
                    .thenCompose(results -> pause(1500).thenCompose(ignored2 -> boxesFuture(home, townId)).thenCompose(b -> MuseumDisplayService.wake(interior[0], boxCells(b)))
                        .thenCompose(ignored2 -> CompletableFuture.supplyAsync(() -> {
                            String atC = blockAt(interior[0], c);
                            String atD = blockAt(interior[0], d);
                            boolean right = results.get(0).kind() == MuseumDonations.Kind.DONATED && results.get(1).kind() == MuseumDonations.Kind.DONATED
                                && blockOf(c).equals(atC) && blockOf(d).equals(atD);
                            String said = c.itemId() + " -> " + results.get(0).kind() + ", " + c.key() + " holds " + atC + "; " + d.itemId() + " -> "
                                + results.get(1).kind() + ", " + d.key() + " holds " + atD;
                            if (!right) {
                                wrong.add("[two placings] " + said);
                            }
                            facts.add("5. Two placings sent in one tick: " + said + ".");
                            return null;
                        }, interior[0])));
            });

            // ---- 6. a block seat whose exhibit moved, and a seat whose cell holds another block
            chain = chain.thenCompose(ignored -> CompletableFuture.supplyAsync(() -> {
                Picks p = picks[0];
                MuseumSeat moved = p.blocks().get(4);
                MuseumSeat given = p.blocks().get(5);
                int[] mc = ShowBlock.cellOf(moved);
                int[] gc = ShowBlock.cellOf(given);
                String strayA = blockOf(p.blocks().get(0));
                String strayB = blockOf(p.blocks().get(1));
                boolean wrote = ChunkSectionBlockUtil.setBlockByKey(interior[0], mc[0], mc[1], mc[2], strayA, 0)
                    & ChunkSectionBlockUtil.setBlockByKey(interior[0], gc[0], gc[1], gc[2], strayB, 0);
                MuseumFixtureCheck.require(wrote, "moved seat", "the stray blocks could not be written");
                return null;
            }, interior[0]).thenCompose(ignored2 -> CompletableFuture.supplyAsync(() -> {
                TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
                TownRecord town = tm.getTown(townId);
                record(town, picks[0].blocks().get(5), owner);
                tm.updateTown(town);
                ShowBlock.clearForeign();
                return null;
            }, home)))
                .thenCompose(ignored -> MuseumInteriorService.reconcile(home, interior[0], townId))
                .thenCompose(result -> CompletableFuture.supplyAsync(() -> {
                    Picks p = picks[0];
                    MuseumSeat moved = p.blocks().get(4);
                    MuseumSeat given = p.blocks().get(5);
                    String atMoved = blockAt(interior[0], moved);
                    String atGiven = blockAt(interior[0], given);
                    boolean right = air(atMoved) && blockOf(given).equals(atGiven);
                    String said = "the empty seat " + moved.key() + " was given " + blockOf(p.blocks().get(0)) + " and now holds " + atMoved + "; the seat "
                        + given.key() + " was given " + blockOf(p.blocks().get(1)) + ", then its own exhibit was recorded, and now holds " + atGiven
                        + " (full reconcile " + result + ", foreign blocks emptied " + ShowBlock.foreignEmptied() + ")";
                    if (!right) {
                        wrong.add("[moved seat] " + said);
                    }
                    facts.add("6. " + said + ".");
                    return null;
                }, interior[0]));

            // ---- the end: a full reconcile does nothing more, one figure on the far dais, the census is right
            return chain.thenCompose(ignored -> MuseumInteriorService.reconcile(home, interior[0], townId))
                .thenCompose(again -> MuseumInteriorService.census(home, interior[0], townId).thenCompose(census -> CompletableFuture.supplyAsync(() -> {
                    int farFigures = figuresOn(interior[0], picks[0].figureFar());
                    if (again.spawned() != 0 || again.removed() != 0 || !census.wrong().isEmpty() || farFigures != 1) {
                        wrong.add("[end] a second full reconcile got " + again + ", far dais " + farFigures + " figures, census " + census.line());
                    }
                    facts.add("End: a second full reconcile " + again + "; far dais " + farFigures + " figure; " + census.line() + ". "
                        + MuseumInteriorLifecycle.sleepStats() + ".");
                    return null;
                }, interior[0])));
        }

        private static void record(TownRecord town, MuseumSeat seat, UUID owner) {
            MuseumWing wing = MuseumCatalog.current().wing(seat.wingId());
            MuseumFixtureCheck.require(wing != null && MuseumPolicy.record(town.getMuseum(), wing, seat.itemId(), DONOR, owner.toString(), 1L,
                MuseumStacks.encode(new ItemStack(seat.itemId(), 1))), "record", "the record refused " + seat.key());
        }

        /** Home thread only: the recorded build boxes. */
        private static List<int[]> boxes(World home, UUID townId) {
            TownRecord town = AetherhavenWorldRegistries.getOrCreateTownManager(home, AetherhavenPlugin.get()).getTown(townId);
            return town == null ? List.of() : new ArrayList<>(town.getMuseum().builtInteriorBounds());
        }

        private static CompletableFuture<List<int[]>> boxesFuture(World home, UUID townId) {
            return CompletableFuture.supplyAsync(() -> boxes(home, townId), home);
        }

        /** Completes with the ms waited until the far dais and far specimen are both parked, or -1 at the deadline. */
        private static CompletableFuture<Long> parked(World world, Picks p, long began, long deadline) {
            return CompletableFuture.supplyAsync(() -> {
                MuseumSeat dais = p.figureFar().seats().get(0);
                return !MuseumDisplayService.entitiesAwake(world, dais.x(), dais.y(), dais.z())
                    && !MuseumDisplayService.entitiesAwake(world, p.specimenFar().x(), p.specimenFar().y(), p.specimenFar().z());
            }, world).thenCompose(both -> {
                if (both) {
                    return CompletableFuture.completedFuture(System.currentTimeMillis() - began);
                }
                if (System.currentTimeMillis() >= deadline) {
                    return CompletableFuture.completedFuture(-1L);
                }
                return pause(500).thenCompose(ignored -> parked(world, p, began, deadline));
            });
        }

        /** Four looks a second apart, each after waking every section: {far figures, far stills, near figures, near stills}. */
        private static CompletableFuture<List<int[]>> looks(World home, UUID townId, World world, Picks p, MuseumPlanGenerator.Plan plan, int done,
                                                            List<int[]> seen) {
            if (done >= 4) {
                return CompletableFuture.completedFuture(seen);
            }
            return pause(done == 0 ? 500 : 1000)
                .thenCompose(ignored -> CompletableFuture.supplyAsync(() -> boxes(home, townId), home))
                .thenCompose(boxes -> MuseumDisplayService.wake(world, boxCells(boxes)).thenApply(ignored -> boxes))
                .thenCompose(boxes -> CompletableFuture.supplyAsync(() -> {
                    TownRecord town = AetherhavenWorldRegistries.getOrCreateTownManager(home, AetherhavenPlugin.get()).getTown(townId);
                    return town.getMuseum().snapshot();
                }, home).thenCompose(snapshot -> CompletableFuture.supplyAsync(() -> {
                    MuseumShow.Context context = new MuseumShow.Context(townId, world, plan, snapshot, boxes, null);
                    int[] look = new int[4];
                    look[0] = figuresOn(world, p.figureFar());
                    look[2] = figuresOn(world, p.figureNear());
                    for (ShowSpecimen.Wanted want : ShowSpecimen.wanted(context)) {
                        if (want.seatKey().equals(p.specimenFar().key())) {
                            look[1] = stillsAt(world, want.model(), want.x(), want.y(), want.z());
                        } else if (want.seatKey().equals(p.specimenNear().key())) {
                            look[3] = stillsAt(world, want.model(), want.x(), want.y(), want.z());
                        }
                    }
                    seen.add(look);
                    return seen;
                }, world)))
                .thenCompose(list -> looks(home, townId, world, p, plan, done + 1, list));
        }
    }
}
