package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.museum.show.MuseumShow;
import com.hexvane.aetherhaven.museum.show.ShowCreature;
import com.hexvane.aetherhaven.museum.show.ShowFigure;
import com.hexvane.aetherhaven.museum.show.ShowHabitat;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.particle.config.ParticleSystem;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * {@code /ah test museumeight} and {@code museumeightafter} (m2-glue): ONE exhibit of each of the eight ways of showing
 * (DESIGN 3.1) from a hand to the world and back out, through a restart. Console only, test servers only.
 *
 * <p>The check lays one stub room far from the galleries with one mount of each way (the real fixture blocks of the
 * art roles, their real {@code Fixtures/<kind>.json} seat points and sounds), publishes a plan for it, and then, for
 * each way: a Use on a cell of the mount with the find in the hand goes through {@link MuseumDonations#useDisplay}
 * (the method the block interaction calls after its tick); the thing is read back from the world (an item display, a
 * posed model, the real block, the swapped state block, the figure wearing the piece, the caged creature, the swimmer
 * in its water, the still specimen); the record holds the very stack; the set piece engine has settled; a full
 * reconcile changes nothing and sweeps nothing; a take-back (the record's line removed, then the reconcile with that
 * seat as {@code placed}, which is what the Placard's button will do) removes it; it is placed again by hand. The
 * restart twin opens the interior through the real open, counts what came back by itself, reconciles and counts again.
 */
final class MuseumEightWaysCheck extends AbstractAsyncCommand {
    static final String PREFIX = "Museum eight ways check: ";
    static final String AFTER_PREFIX = "Museum eight ways restart check: ";
    static final String ROOM = "eight_ways";
    private static final int[] ORIGIN = {520, 130, 520};
    private static final String[] IRON = {"Armor_Iron_Head", "Armor_Iron_Chest", "Armor_Iron_Hands", "Armor_Iron_Legs"};

    MuseumEightWaysCheck() {
        super("museumeight", "Walk-in Museum: one exhibit of each of the eight ways, hand to world, take-back, restart");
        setPermissionGroups("hytale:WorldEditor");
    }

    static void register() {
        com.hexvane.aetherhaven.command.AetherhavenTestCommand.addFeatureCheck(new MuseumEightWaysCheck());
        com.hexvane.aetherhaven.command.AetherhavenTestCommand.addFeatureCheck(new After());
    }

    private static void require(boolean ok, String stage, String cause) {
        MuseumFixtureCheck.require(ok, stage, cause);
    }

    private static Path marker() {
        return AetherhavenPlugin.get().getDataDirectory().resolve("museum-eight-fixture.txt");
    }

    /** One exhibit of one way: where it is used, the seat it fills and what it is. */
    private record Way(String word, String wing, String itemId, int[] useCell, MuseumSeat seat, String kind) {}

    private record Stub(MuseumPlanGenerator.Plan plan, List<int[]> boxes, Map<String, Way> ways, int[] habitatBox, String hideBlock) {}

    private static int[] cell(int x, int y, int z) {
        return new int[] {ORIGIN[0] + x, ORIGIN[1] + y, ORIGIN[2] + z};
    }

    private static String wingOf(String itemId) {
        for (MuseumWing wing : MuseumCatalog.current().wings()) {
            if (wing.has(itemId)) {
                return wing.id();
            }
        }
        return null;
    }

    /** A mount of {@code kindId} facing south at room cell x, 1, z; every seat at the kind's own seat points. */
    private static MuseumMount mount(String id, String kindId, int x, int z, String wing, List<String> items, String show, String pose, String poseComplete) {
        MuseumFixtureKind kind = MuseumFixtureKinds.of(kindId);
        require(kind != null, "stub", "no fixture kind " + kindId);
        int[] anchor = cell(x, 1, z);
        List<int[]> cells = new ArrayList<>();
        for (int[] c : kind.cells()) {
            cells.add(new int[] {anchor[0] + c[0], anchor[1] + c[1], anchor[2] + c[2]});
        }
        List<MuseumSeat> seats = new ArrayList<>();
        for (int index = 0; index < items.size(); index++) {
            double[] p = kind.seats().get(Math.min(index, kind.seats().size() - 1)).point();
            // m2-tests5: the plan's seat loop adds a Level 2 offset to the point (facing south: right +X, front +Z);
            // the stub does the same, so ShowBlock.cellOf(plan, seat) finds the cell a real plan would have.
            MuseumPoses.Entry level2 = MuseumPoses.offsetsSeat(show != null ? show : kind.show()) ? MuseumPoses.entry(kindId, items.get(index)) : null;
            if (level2 != null) {
                p = new double[] {p[0] + level2.offset()[0], p[1] + level2.offset()[1], p[2] + level2.offset()[2]};
            }
            seats.add(new MuseumSeat(ROOM, id, null, index, wing, items.get(index), List.of(), null, show != null ? show : kind.show(),
                anchor[0] + 0.5 + p[0], anchor[1] + p[1], anchor[2] + 0.5 + p[2], MuseumPlanGenerator.yawDegrees("south", 0), 0));
        }
        return new MuseumMount(ROOM, id, wing, anchor[0], anchor[1], anchor[2], kindId, "south", cells, List.of(), 0, pose, poseComplete, seats);
    }

    /** The stub plan. The same on every call for one catalogue, so the restart check builds it again. */
    private static Stub stub() {
        MuseumCatalog catalog = MuseumCatalog.current();
        List<MuseumMount> mounts = new ArrayList<>();
        Map<String, Way> ways = new LinkedHashMap<>();
        // item: a relic in the Packing Crate.
        MuseumWing relics = catalog.wing("relics");
        require(relics != null && !relics.exhibits().isEmpty(), "stub", "no relics wing");
        String relic = relics.exhibits().get(0).itemId();
        MuseumMount crate = mount("crate", "packing_crate", 2, 2, "relics", List.of(relic), MuseumShows.ITEM, null, null);
        mounts.add(crate);
        ways.put(MuseumShows.ITEM, new Way(MuseumShows.ITEM, "relics", relic, crate.cells().get(0), crate.seats().get(0), "packing_crate"));
        // posed: a sword on the Sword Hanger (used on its upper cell).
        require("armoury".equals(wingOf("Weapon_Sword_Crude")) && "armoury".equals(wingOf(IRON[0])), "stub", "the armoury lacks the crude sword or the iron helm");
        MuseumMount hanger = mount("hanger", "sword_hanger", 5, 2, "armoury", List.of("Weapon_Sword_Crude"), null, null, null);
        mounts.add(hanger);
        ways.put(MuseumShows.POSED, new Way(MuseumShows.POSED, "armoury", "Weapon_Sword_Crude", hanger.cells().get(hanger.cells().size() - 1), hanger.seats().get(0), "sword_hanger"));
        // block: copper ore in the Seam Frame. m2-tests5: a pose entry for (seam_frame, ore) shows the ore as an item
        // display, so the block way is shown by the first ore of the minerals wing that has none (copper first); when
        // every ore has one, copper stays and is read as that item display (standing).
        require("minerals".equals(wingOf("Ore_Copper")), "stub", "the minerals wing lacks copper ore");
        String ore = "Ore_Copper";
        if (MuseumPoses.entry("seam_frame", ore) != null) {
            for (MuseumWing.Exhibit exhibit : catalog.wing("minerals").exhibits()) {
                String id = exhibit.itemId();
                if (id.startsWith("Ore_") && MuseumPoses.entry("seam_frame", id) == null && MuseumDisplayService.blockOf("minerals", id, id) != null
                    && com.hypixel.hytale.server.core.asset.type.item.config.Item.getAssetMap().getAsset(id) != null) {
                    ore = id;
                    break;
                }
            }
        }
        MuseumMount seam = mount("seam", "seam_frame", 8, 2, "minerals", List.of(ore), null, null, null);
        mounts.add(seam);
        ways.put(MuseumShows.BLOCK, new Way(MuseumShows.BLOCK, "minerals", ore, seam.cells().get(0), seam.seats().get(0), "seam_frame"));
        // stage: a hide on the Hide Frame (the frame itself becomes that hide's block).
        MuseumFixtureKind hideKind = MuseumFixtureKinds.of("hide_frame");
        require(hideKind != null, "stub", "no hide_frame kind");
        String hide = null;
        for (String candidate : hideKind.statesByItem().keySet()) {
            if (hide == null && wingOf(candidate) != null) {
                hide = candidate;
            }
        }
        require(hide != null, "stub", "no hide of the Hide Frame's statesByItem " + hideKind.statesByItem().keySet() + " is an exhibit of any wing");
        MuseumMount frame = mount("frame", "hide_frame", 11, 2, wingOf(hide), List.of(hide), null, null, null);
        mounts.add(frame);
        ways.put(MuseumShows.STAGE, new Way(MuseumShows.STAGE, wingOf(hide), hide, frame.cells().get(0), frame.seats().get(0), "hide_frame"));
        // figure: the iron helm on the Figure Dais (four seats, one figure).
        MuseumMount dais = mount("dais", "figure_dais", 14, 2, "armoury", List.of(IRON), MuseumShows.FIGURE, "Rest", "Proud");
        mounts.add(dais);
        ways.put(MuseumShows.FIGURE, new Way(MuseumShows.FIGURE, "armoury", IRON[0], dais.cells().get(0), dais.seats().get(0), "figure_dais"));
        // creature: the first Vivarium critter whose caged role this server has, in a Vivarium Tank.
        MuseumWing vivarium = catalog.wing("vivarium");
        require(vivarium != null, "stub", "no vivarium wing");
        MuseumMount tank = null;
        for (MuseumWing.Exhibit exhibit : vivarium.exhibits()) {
            MuseumMount candidate = mount("tank", "tank", 17, 2, "vivarium", List.of(exhibit.itemId()), MuseumShows.CREATURE, null, null);
            if (tank == null && ShowCreature.roleFor(candidate.seats().get(0)) != null) {
                tank = candidate;
            }
        }
        require(tank != null, "stub", "no vivarium critter has a caged role on this server");
        mounts.add(tank);
        ways.put(MuseumShows.CREATURE, new Way(MuseumShows.CREATURE, "vivarium", tank.seats().get(0).itemId(), tank.cells().get(0), tank.seats().get(0), "tank"));
        // specimen: the Snapjaw on the Catch Board (used on its far right cell).
        require("angler".equals(wingOf("Fish_Snapjaw_Item")) && "angler".equals(wingOf("Fish_Minnow_Item")), "stub", "the angler wing lacks the Snapjaw or the Minnow");
        MuseumMount board = mount("board", "catch_board", 20, 2, "angler", List.of("Fish_Snapjaw_Item"), null, null, null);
        mounts.add(board);
        ways.put(MuseumShows.SPECIMEN, new Way(MuseumShows.SPECIMEN, "angler", "Fish_Snapjaw_Item", board.cells().get(board.cells().size() - 1), board.seats().get(0), "catch_board"));
        // habitat: the Minnow through a Keeper's Hatch into a tank of 4 x 2 x 2 that fills when it gets its first resident.
        int[] hatch = cell(25, 1, 5);
        int[] a = cell(27, 1, 4);
        int[] b = cell(30, 2, 5);
        int[] box = {a[0], a[1], a[2], b[0], b[1], b[2]};
        double hx = box[0] + 2.0;
        double hz = box[2] + 1.0;
        MuseumSeat minnow = new MuseumSeat(ROOM, null, "brook", 0, "angler", "Fish_Minnow_Item", List.of(), "brook", MuseumShows.HABITAT, hx, box[1], hz, 0f, 0);
        MuseumHabitat brook = new MuseumHabitat(ROOM, "brook", "angler", "brook", MuseumHabitat.SWIM, 8, List.of(box), 1,
            new MuseumHabitat.Use(hatch[0], hatch[1], hatch[2], "keepers_hatch", "south"), null, Map.of("Fish_Minnow_Item", new double[] {hx, box[1], hz}), List.of(minnow));
        ways.put(MuseumShows.HABITAT, new Way(MuseumShows.HABITAT, "angler", "Fish_Minnow_Item", hatch, minnow, "keepers_hatch"));
        int[] lo = cell(-2, -1, -2);
        int[] hi = cell(36, 8, 10);
        int[] roomBox = {lo[0], lo[1], lo[2], hi[0], hi[1], hi[2]};
        MuseumPlanGenerator.Room room = new MuseumPlanGenerator.Room(ROOM, "*", "aetherhaven_museum.wing.relics.name", null, 1, "town", "stub", 1, true, 0,
            ORIGIN[0], ORIGIN[1], ORIGIN[2], roomBox, cell(1, 1, 6), List.of());
        MuseumPlanGenerator.Plan plan = new MuseumPlanGenerator.Plan(List.of(room), mounts, List.of(brook), List.of(), List.of(), List.of(), "stub-of-m2-glue");
        return new Stub(plan, List.of(roomBox), ways, box, hideKind.statesByItem().get(hide));
    }

    private static String blockAt(World world, int x, int y, int z) {
        BlockType type = ChunkSectionBlockUtil.blockType(world, x, y, z);
        return type == null ? "(not in memory)" : type.getId();
    }

    /** Interior thread. A floor, the eight fixture blocks and a stone basin with a glass front for the tank. */
    private static int lay(World world, Stub stub) {
        MuseumGalleryRetention.markEdited(world);
        String floor = null;
        for (String candidate : List.of("Rock_Marble_Brick", "Rock_Stone", "Soil_Dirt")) {
            if (floor == null && BlockType.getAssetMap().getIndex(candidate) >= 0) {
                floor = candidate;
            }
        }
        require(floor != null, "stub", "no floor block of this game was found");
        int written = 0;
        for (int x = -1; x <= 33; x++) {
            for (int z = -1; z <= 8; z++) {
                int[] c = cell(x, 0, z);
                written += ChunkSectionBlockUtil.setBlockByKey(world, c[0], c[1], c[2], floor, 0) ? 1 : 0;
            }
        }
        for (MuseumMount mount : stub.plan().mounts()) {
            MuseumFixtureKind kind = MuseumFixtureKinds.of(mount.kind());
            require(BlockType.getAssetMap().getIndex(kind.block()) >= 0, "stub", "the block " + kind.block() + " is not in this game");
            MuseumFixtures.place(world, kind.block(), 0, mount.x(), mount.y(), mount.z(), kind.blocks());
            require(kind.block().equals(blockAt(world, mount.x(), mount.y(), mount.z())), "stub",
                "mount " + mount.key() + " holds " + blockAt(world, mount.x(), mount.y(), mount.z()) + " after it was laid, wanted " + kind.block());
            written++;
        }
        MuseumFixtureKind hatchKind = MuseumFixtureKinds.of("keepers_hatch");
        int[] hatch = stub.ways().get(MuseumShows.HABITAT).useCell();
        MuseumFixtures.place(world, hatchKind.block(), 0, hatch[0], hatch[1], hatch[2], hatchKind.blocks());
        require(hatchKind.block().equals(blockAt(world, hatch[0], hatch[1], hatch[2])), "stub", "the hatch cell holds " + blockAt(world, hatch[0], hatch[1], hatch[2]));
        int[] box = stub.habitatBox();
        for (int x = box[0] - 1; x <= box[3] + 1; x++) {
            for (int z = box[2] - 1; z <= box[5] + 1; z++) {
                boolean edge = x < box[0] || x > box[3] || z < box[2] || z > box[5];
                for (int y = box[1]; y <= box[4]; y++) {
                    if (edge) {
                        written += ChunkSectionBlockUtil.setBlockByKey(world, x, y, z, floor, 0) ? 1 : 0;
                    }
                }
            }
        }
        return written;
    }

    private static List<int[]> cells(Stub stub) {
        List<int[]> cells = new ArrayList<>();
        for (int[] box : stub.boxes()) {
            cells.addAll(MuseumDisplayService.sectionCells(box[0], box[1], box[2], box[3], box[4], box[5]));
        }
        return cells;
    }

    private static CompletableFuture<MuseumShow.Context> context(World home, World interior, UUID townId, Stub stub, MuseumSeat placed) {
        return CompletableFuture.supplyAsync(() -> {
            TownRecord town = AetherhavenWorldRegistries.getOrCreateTownManager(home, AetherhavenPlugin.get()).getTown(townId);
            require(town != null, "town", "the fixture town is gone");
            return new MuseumShow.Context(townId, interior, stub.plan(), town.getMuseum().snapshot(), stub.boxes(), placed);
        }, home);
    }

    private static MuseumDisplayService.Display displayOn(World interior, MuseumSeat seat) {
        for (MuseumDisplayService.Display display : MuseumDisplayService.displays(interior)) {
            if (Math.abs(display.x() - seat.x()) + Math.abs(display.y() - seat.y()) + Math.abs(display.z() - seat.z()) < 0.05) {
                return display;
            }
        }
        return null;
    }

    /** Interior thread. What stands in the world for one way right now, in words; null when its exhibit is not there. */
    private static String standing(MuseumShow.Context context, Stub stub, Way way) {
        World world = context.interior();
        MuseumSeat seat = way.seat();
        switch (way.word()) {
            case MuseumShows.ITEM: {
                MuseumDisplayService.Display display = displayOn(world, seat);
                return display != null && !display.model() && way.itemId().equals(display.itemId()) ? "an item display of " + display.itemId() : null;
            }
            case MuseumShows.POSED: {
                MuseumDisplayService.Display display = displayOn(world, seat);
                return display != null && display.model() && way.itemId().equals(display.itemId())
                    ? "its own model at yaw " + display.yawDegrees() : null;
            }
            case MuseumShows.BLOCK: {
                int[] cell = com.hexvane.aetherhaven.museum.show.ShowBlock.cellOf(stub.plan(), seat);
                String block = blockAt(world, cell[0], cell[1], cell[2]);
                String wantedBlock = MuseumDisplayService.blockOf(way.wing(), way.itemId(), way.itemId());
                String frame = blockAt(world, way.useCell()[0], way.useCell()[1], way.useCell()[2]);
                if (wantedBlock != null && MuseumPoses.entry(way.kind(), way.itemId()) != null) {
                    // m2-tests5: a pose entry shows the block seat as an item display (of the block's item) over an empty cell.
                    String carried = com.hypixel.hytale.server.core.asset.type.item.config.Item.getAssetMap().getAsset(wantedBlock) != null ? wantedBlock : way.itemId();
                    MuseumDisplayService.Display display = displayOn(world, seat);
                    boolean empty = "Empty".equals(block) || BlockType.EMPTY.getId().equals(block);
                    return empty && display != null && !display.model() && carried.equals(display.itemId())
                        ? "an item display of " + carried + " (its pose entry for " + way.kind() + "), the cell above the frame empty, the frame now " + frame : null;
                }
                return wantedBlock != null && wantedBlock.equals(block) && displayOn(world, seat) == null ? "the real block " + block + " in the cell above the frame, the frame now "
                    + frame : null;
            }
            case MuseumShows.STAGE: {
                String block = blockAt(world, way.useCell()[0], way.useCell()[1], way.useCell()[2]);
                return stub.hideBlock() != null && stub.hideBlock().equals(block) ? "the frame swapped to " + block : null;
            }
            case MuseumShows.FIGURE: {
                for (ShowFigure.Found figure : ShowFigure.findAll(world)) {
                    String text = ShowFigure.describe(figure);
                    if (text.contains(way.itemId())) {
                        return "a figure wearing it (" + text + ")";
                    }
                }
                return null;
            }
            case MuseumShows.CREATURE: {
                int count = MuseumShows.count(context).getOrDefault(MuseumShows.CREATURE, 0);
                return count == 1 ? "one live creature in its tank (role " + ShowCreature.roleFor(seat) + ")" : null;
            }
            case MuseumShows.HABITAT: {
                int count = MuseumShows.count(context).getOrDefault(MuseumShows.HABITAT, 0);
                int[] box = stub.habitatBox();
                boolean water = ShowHabitat.hasWater(world, box[0], box[1], box[2]);
                return count == 1 && water ? "one swimmer in its habitat, the tank filled with water" : null;
            }
            case MuseumShows.SPECIMEN: {
                int count = MuseumShows.count(context).getOrDefault(MuseumShows.SPECIMEN, 0);
                return count == 1 ? "one still model " + com.hexvane.aetherhaven.museum.show.ShowSpecimen.allStills(world) : null;
            }
            default:
                return null;
        }
    }

    private static CompletableFuture<MuseumDonations.Result> useWith(World interior, MuseumDonations.PackDonor donor, SimpleItemContainer pack, Way way) {
        pack.addItemStack(new ItemStack(way.itemId(), 1));
        donor.hold(way.itemId());
        int[] c = way.useCell();
        return CompletableFuture.supplyAsync(() -> MuseumDonations.useDisplay(interior, donor, c[0], c[1], c[2]), interior).thenCompose(future -> future);
    }

    private static CompletableFuture<Void> pause(long millis) {
        return CompletableFuture.runAsync(() -> {}, CompletableFuture.delayedExecutor(millis, TimeUnit.MILLISECONDS));
    }

    /** Reads one way's exhibit from the world, waiting up to four seconds for an entity that is still being added. */
    private static CompletableFuture<String> read(World home, World interior, UUID townId, Stub stub, Way way, boolean wanted, long deadline) {
        return MuseumDisplayService.wake(interior, cells(stub))
            .thenCompose(ignored -> context(home, interior, townId, stub, null))
            .thenCompose(context -> CompletableFuture.supplyAsync(() -> standing(context, stub, way), interior))
            .thenCompose(found -> {
                if ((found != null) == wanted || System.currentTimeMillis() >= deadline) {
                    return CompletableFuture.completedFuture(found);
                }
                return pause(250).thenCompose(ignored -> read(home, interior, townId, stub, way, wanted, deadline));
            });
    }

    @Override
    protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
        Consumer<String> report = MuseumFixtureCheck.reporter(ctx);
        if (ctx.isPlayer()) {
            report.accept(PREFIX + "run it from the server console; it makes its own fixture town.");
            return CompletableFuture.completedFuture(null);
        }
        List<String> facts = new ArrayList<>();
        MuseumPlanGenerator.Plan before = MuseumPlanGenerator.current();
        return run(facts).orTimeout(170, TimeUnit.SECONDS).handle((done, error) -> {
            MuseumPlanGenerator.publish(before);
            report.accept(error == null
                ? PREFIX + "PASS. " + String.join(" ", facts)
                : PREFIX + "FAIL at " + MuseumFixtureCheck.root(error).getMessage() + (facts.isEmpty() ? "" : " (before that: " + String.join(" ", facts) + ")"));
            return null;
        });
    }

    private static CompletableFuture<Void> run(List<String> facts) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        World home = Universe.get().getDefaultWorld();
        if (plugin == null || home == null) {
            return CompletableFuture.failedFuture(new IllegalStateException("setup: no plugin or no default world"));
        }
        UUID townId = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        SimpleItemContainer pack = new SimpleItemContainer((short) 54);
        MuseumDonations.PackDonor member = new MuseumDonations.PackDonor(owner, "EightWays", pack);
        World[] box = new World[1];
        Stub[] stubBox = new Stub[1];
        CompletableFuture<Void> chain = CompletableFuture.supplyAsync(() -> {
            require(MuseumService.available(), "setup", "the Museum pack is not loaded");
            TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
            TownRecord town = new TownRecord(townId, owner, home.getName(), 7168, 128, 7168, 1, 1, System.currentTimeMillis());
            town.setDisplayName("Museum Eight Ways Fixture");
            tm.putTown(town);
            return town;
        }, home)
            .thenCompose(town -> MuseumInteriorService.open(home, townId, new Transform(0.5, 130.0, 0.5)))
            .thenCompose(interior -> {
                box[0] = interior;
                MuseumInteriorService.requireNoShowError(townId);
                stubBox[0] = stub();
                return MuseumDisplayService.wake(interior, cells(stubBox[0]));
            })
            .thenCompose(ignored -> CompletableFuture.supplyAsync(() -> {
                int written = lay(box[0], stubBox[0]);
                MuseumPlanGenerator.publish(stubBox[0].plan());
                // The placing effect's ids, as the kinds' files name them: each must be an asset this server loaded.
                List<String> sounds = new ArrayList<>();
                for (Way way : stubBox[0].ways().values()) {
                    MuseumFixtureKind kind = MuseumFixtureKinds.of(way.kind());
                    String sound = kind == null ? null : kind.sound();
                    require(sound != null, "sound", "kind " + way.kind() + " names no placing sound");
                    int index = SoundEvent.getAssetMap().getIndex(sound);
                    require(index != Integer.MIN_VALUE && index != SoundEvent.EMPTY_ID, "sound", "the placing sound " + sound + " of kind " + way.kind() + " is not loaded");
                    sounds.add(way.word() + "=" + sound.substring(sound.lastIndexOf("Place_") + 6));
                }
                require(ParticleSystem.getAssetMap().getAsset(MuseumDisplayService.PLACE_SPARKLE) != null, "sparkle", MuseumDisplayService.PLACE_SPARKLE + " is not loaded");
                facts.add("Stub room " + ROOM + " laid at " + ORIGIN[0] + " " + ORIGIN[1] + " " + ORIGIN[2] + " in " + box[0].getName() + " (" + written
                    + " block writes): the real fixture blocks of eight kinds, seat points from their Fixtures files. Placing sounds loaded " + sounds
                    + ", sparkle " + MuseumDisplayService.PLACE_SPARKLE + " loaded.");
                return null;
            }, box[0]));
        // ---- each way: from the hand through the handler, read back from the world
        for (String word : MuseumShows.WORDS) {
            chain = chain.thenCompose(ignored -> {
                Way way = stubBox[0].ways().get(word);
                return useWith(box[0], member, pack, way).thenCompose(result -> {
                    require(result.kind() == MuseumDonations.Kind.DONATED, word + " placing", "a Use with " + way.itemId() + " in the hand got " + result.kind() + " " + result.detail());
                    require(member.count(way.itemId()) == 0, word + " placing", way.itemId() + " is still in the pack");
                    return read(home, box[0], townId, stubBox[0], way, true, System.currentTimeMillis() + 4000);
                }).thenAccept(found -> {
                    require(found != null, word + " shown", way.itemId() + " was recorded but is not in the world as " + word);
                    facts.add(word + ": " + way.itemId() + " used on " + way.kind() + " -> " + found + ".");
                });
            });
        }
        // ---- the record, the set piece engine, the count, a full reconcile that changes nothing
        chain = chain.thenCompose(ignored -> CompletableFuture.supplyAsync(() -> {
            TownRecord town = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin).getTown(townId);
            TownMuseum museum = town.getMuseum();
            int stacks = 0;
            for (Way way : stubBox[0].ways().values()) {
                TownMuseum.Donation donation = museum.donation(way.wing(), way.itemId());
                require(donation != null && "EightWays".equals(donation.donor()), "record", way.wing() + ":" + way.itemId() + " is not in the town record with its donor");
                stacks += donation.stack() != null ? 1 : 0;
            }
            int shown = MuseumPolicy.donatedTotal(museum, MuseumCatalog.current().wings());
            require(shown == 8 && stacks == 8, "record", "the record counts " + shown + " exhibits and " + stacks + " saved stacks, wanted 8 and 8");
            require(museum.hasStage(MuseumFixtures.FOSSIL_ID), "set pieces", "settle never stored the fossil's stage");
            facts.add("Record: 8 exhibits with donor, day and the very stack; the Count reads 8 of " + MuseumCatalog.current().totalExhibits()
                + "; the set piece engine settled with every placing (fossil stage " + museum.stage(MuseumFixtures.FOSSIL_ID) + ", count step " + museum.stage("core_count") + ").");
            return null;
        }, home))
            .thenCompose(ignored -> MuseumDisplayService.wake(box[0], cells(stubBox[0])))
            .thenCompose(ignored -> context(home, box[0], townId, stubBox[0], null))
            .thenCompose(context -> CompletableFuture.supplyAsync(() -> {
                MuseumShow.Result again = MuseumShows.reconcile(context);
                require(again.nothingToDo(), "full reconcile", "the full reconcile with its sweep did " + again + " on a museum that was already right");
                Map<String, Integer> counts = MuseumShows.count(context);
                // m2-tests5: a block seat with a pose entry counts under item (the stub's block exhibit, when every ore is posed).
                Way blockWay = stubBox[0].ways().get(MuseumShows.BLOCK);
                boolean blockAsItem = MuseumPoses.entry(blockWay.kind(), blockWay.itemId()) != null;
                for (String word : MuseumShows.WORDS) {
                    int wanted = MuseumShows.BLOCK.equals(word) && blockAsItem ? 0 : MuseumShows.ITEM.equals(word) && blockAsItem ? 2 : 1;
                    require(counts.getOrDefault(word, 0) >= wanted, "count", "way " + word + " counts " + counts.get(word) + ", wanted at least " + wanted + ": " + counts);
                }
                facts.add("Full reconcile and sweep: " + again + " (nothing to do); counted by way " + counts + ".");
                return null;
            }, box[0]));
        // ---- take-back, then placed again by hand
        for (String word : MuseumShows.WORDS) {
            chain = chain.thenCompose(ignored -> {
                Way way = stubBox[0].ways().get(word);
                return CompletableFuture.runAsync(() -> {
                    TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
                    TownRecord town = tm.getTown(townId);
                    require(town.getMuseum().wing(way.wing()).donated().remove(way.itemId()) != null, word + " take-back", "the record had no " + way.itemId());
                    tm.updateTown(town);
                }, home)
                    .thenCompose(none -> MuseumDisplayService.wake(box[0], cells(stubBox[0])))
                    .thenCompose(none -> context(home, box[0], townId, stubBox[0], way.seat()))
                    .thenCompose(context -> CompletableFuture.supplyAsync(() -> MuseumShows.reconcile(context), box[0]))
                    .thenCompose(result -> read(home, box[0], townId, stubBox[0], way, false, System.currentTimeMillis() + 4000))
                    .thenCompose(left -> {
                        require(left == null, word + " take-back", "after the take-back the world still shows " + left);
                        return useWith(box[0], member, pack, way);
                    })
                    .thenCompose(result -> {
                        require(result.kind() == MuseumDonations.Kind.DONATED, word + " placed again", result.kind() + " " + result.detail());
                        return read(home, box[0], townId, stubBox[0], way, true, System.currentTimeMillis() + 4000);
                    })
                    .thenAccept(found -> require(found != null, word + " placed again", way.itemId() + " is not back in the world"));
            });
        }
        return chain.thenCompose(ignored -> CompletableFuture.supplyAsync(() -> {
            MuseumInteriorService.requireNoShowError(townId);
            try {
                Files.createDirectories(marker().getParent());
                Files.writeString(marker(), townId.toString());
            } catch (IOException e) {
                throw new IllegalStateException("marker: " + e);
            }
            facts.add("Take-back (the record's line removed, then the reconcile with that seat) emptied each of the eight in the world, and each was placed again by hand."
                + " Town " + townId + " saved for the restart check.");
            return null;
        }, home));
    }

    /** After a restart: what came back by itself, then what the reconcile did, then the same eight again. */
    static final class After extends AbstractAsyncCommand {
        After() {
            super("museumeightafter", "Walk-in Museum: the eight ways after a restart, counted before and after the reconcile");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
            Consumer<String> report = MuseumFixtureCheck.reporter(ctx);
            List<String> facts = new ArrayList<>();
            MuseumPlanGenerator.Plan before = MuseumPlanGenerator.current();
            return run(facts).orTimeout(120, TimeUnit.SECONDS).handle((done, error) -> {
                MuseumPlanGenerator.publish(before);
                report.accept(error == null
                    ? AFTER_PREFIX + "PASS. " + String.join(" ", facts)
                    : AFTER_PREFIX + "FAIL at " + MuseumFixtureCheck.root(error).getMessage() + (facts.isEmpty() ? "" : " (before that: " + String.join(" ", facts) + ")"));
                return null;
            });
        }

        private static CompletableFuture<Void> run(List<String> facts) {
            World home = Universe.get().getDefaultWorld();
            UUID townId;
            try {
                townId = UUID.fromString(Files.readString(marker()).trim());
            } catch (IOException | RuntimeException e) {
                return CompletableFuture.failedFuture(new IllegalStateException("setup: no fixture marker from museumeight (" + e + ")"));
            }
            if (home == null) {
                return CompletableFuture.failedFuture(new IllegalStateException("setup: no default world"));
            }
            World[] box = new World[1];
            Stub[] stubBox = new Stub[1];
            return CompletableFuture.supplyAsync(() -> MuseumInteriorService.open(home, townId, new Transform(0.5, 130.0, 0.5)), home)
                .thenCompose(future -> future)
                .thenCompose(interior -> {
                    box[0] = interior;
                    MuseumInteriorService.requireNoShowError(townId);
                    MuseumInteriorService.OpenReport open = MuseumInteriorService.lastOpen(townId);
                    // After a restart the server itself loads a kept interior (IN_MEMORY); after a sleep it comes from its
                    // folder (FROM_DISK). Either way nothing may be built again. What this open spawns is the real
                    // galleries' own displays for this town's record: the stub room is outside the plan the open reads.
                    // m2-glue2: on the real rooms the open stands the galleries' own bare figures up again (one on every
                    // dais and form); that is the only thing it may take away.
                    int figures = MuseumInteriorService.figureMounts(MuseumInteriorLayout.current().plan());
                    require(open != null && open.source() != MuseumInteriorService.Source.NEW && !open.rebuilt() && open.removed() <= figures, "open",
                        "the kept interior was built again or lost displays at its open: " + open + " (" + figures + " figures may be stood up again)");
                    facts.add("Opened through the Door's own open: " + open + " (kept as built; what it spawned are the real galleries' displays for this record).");
                    stubBox[0] = stub();
                    MuseumPlanGenerator.publish(stubBox[0].plan());
                    return MuseumDisplayService.wake(interior, cells(stubBox[0]));
                })
                // The saved entities of the stub room come back with its sections; give them the time the open gives its own.
                .thenCompose(ignored -> pause(3000))
                .thenCompose(ignored -> context(home, box[0], townId, stubBox[0], null))
                .thenCompose(context -> CompletableFuture.supplyAsync(() -> {
                    List<String> back = new ArrayList<>();
                    List<String> missing = new ArrayList<>();
                    for (String word : MuseumShows.WORDS) {
                        (standing(context, stubBox[0], stubBox[0].ways().get(word)) != null ? back : missing).add(word);
                    }
                    facts.add("Before any reconcile of the room: back by themselves " + back + ", not yet right " + missing + ".");
                    MuseumShow.Result first = MuseumShows.reconcile(context);
                    facts.add("The reconcile then did " + first + ".");
                    return null;
                }, box[0]))
                .thenCompose(ignored -> pause(750))
                .thenCompose(ignored -> context(home, box[0], townId, stubBox[0], null))
                .thenCompose(context -> CompletableFuture.supplyAsync(() -> {
                    List<String> lines = new ArrayList<>();
                    for (String word : MuseumShows.WORDS) {
                        Way way = stubBox[0].ways().get(word);
                        String found = standing(context, stubBox[0], way);
                        require(found != null, word + " after the restart", way.itemId() + " is in the record but not in the world as " + word);
                        lines.add(word + " " + found);
                    }
                    MuseumShow.Result second = MuseumShows.reconcile(context);
                    // A figure is taken down and stood up again by design on every reconcile after a wake only; a second one changes nothing.
                    require(second.nothingToDo(), "second reconcile", "a second reconcile did " + second);
                    Map<String, Integer> counts = MuseumShows.count(context);
                    facts.add("All eight are in the world again: " + String.join("; ", lines) + ". A second reconcile did nothing; counted by way " + counts + ".");
                    return null;
                }, box[0]))
                .thenCompose(ignored -> CompletableFuture.runAsync(() -> MuseumInteriorService.requireNoShowError(townId), home));
        }
    }
}
