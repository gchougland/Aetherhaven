package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import com.hexvane.aetherhaven.museum.show.MuseumShow;
import com.hexvane.aetherhaven.museum.show.ShowHabitat;
import com.hexvane.aetherhaven.museum.show.ShowSpecimen;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.npc.NPCPlugin;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

/**
 * {@code /ah test museumhabitat}: every fish and critter exactly once inside its volume, water, leash points, the cap
 * (proofs P2, P5, P13 of m2-habitats). OWNER: m2-habitats.
 *
 * <p>The real rooms do not exist yet, so the check builds its own STUB volumes by block writes 24 cells above the
 * arrival of a fresh fixture town's interior (the two Aquarium rooms' eight habitats with the Reef as a union of three
 * boxes over a glass path, the Glasshouse's seven), makes a plan and a record by hand with all 27 fish and 13 critters
 * given, and drives {@link MuseumShows#reconcile}: once with {@code placed} null (a build or a wake) and once with
 * {@code placed} set (what a placing calls). It counts REAL entities and fluid cells in the world.
 * {@code museumhabitatafter} finds the same town after a restart (a marker file) and counts again before any reconcile.
 * {@code museumhabitatcap} adds ten creature seats (50 asked) and reads what the cap of 48 did.
 */
public final class MuseumHabitatCheck extends AbstractAsyncCommand {
    /** Every line this command prints starts with this, then PASS or FAIL. */
    public static final String LINE = "Museum habitat check: ";
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static final String ROOM = "m2habitats_stub";
    private static final String CAP_WING = "m2habitats_cap";
    /** The test pack's wing (P7); not part of the mod. */
    static final String PACK_WING = "m2stub";

    private final int mode;

    public MuseumHabitatCheck() {
        this("museumhabitat", "Walk-in Museum: every resident exactly once inside its habitat (proofs P2, P5, P13)", 0);
    }

    private MuseumHabitatCheck(String name, String description, int mode) {
        super(name, description);
        this.mode = mode;
        setPermissionGroups("hytale:WorldEditor");
    }

    /** Called once from MuseumBootstrap.register. */
    static void register() {
        AetherhavenTestCommand.addFeatureCheck(new MuseumHabitatCheck());
        AetherhavenTestCommand.addFeatureCheck(new MuseumHabitatCheck("museumhabitatafter",
            "Walk-in Museum: count the habitat fixture again after a restart, before any reconcile", 1));
        AetherhavenTestCommand.addFeatureCheck(new MuseumHabitatCheck("museumhabitatcap",
            "Walk-in Museum: fifty living exhibits asked for, the cap shows the rest as still models", 2));
    }

    // ------------------------------------------------------------------------------------------------ the stub

    /** A habitat of the stub in relative cells; turned into world coordinates by {@link #fixture}. */
    private record Spec(String wing, String id, String tag, String mode, int fillAt, int[][] boxes, String... items) {}

    private static final String V = "vivarium";
    private static final String A = "angler";

    private static List<Spec> specs() {
        List<Spec> specs = new ArrayList<>();
        // Aquarium I, Rivers and Lakes (row z 0).
        specs.add(new Spec(A, "brook", "brook", "swim", 0, new int[][] {{0, 0, 0, 3, 1, 1}}, "Fish_Minnow_Item", "Fish_Bluegill_Item", "Fish_Catfish_Item"));
        specs.add(new Spec(A, "river_pool", "river", "swim", 0, new int[][] {{6, 0, 0, 13, 1, 2}},
            "Fish_Trout_Rainbow_Item", "Fish_Salmon_Item", "Fish_Pike_Item", "Fish_Frostgill_Item"));
        specs.add(new Spec(A, "jungle", "jungle", "swim", 0, new int[][] {{16, 0, 0, 18, 1, 1}}, "Fish_Piranha_Item", "Fish_Piranha_Black_Item"));
        specs.add(new Spec(A, "tide_pool", "tidepool", "swim", 0, new int[][] {{21, 0, 0, 23, 1, 1}}, "Fish_Crab_Item", "Fish_Lobster_Item"));
        // Aquarium II, Reef and Deep (row z 8): the Reef Arch, two tanks joined by a trough over a glass path (P2).
        specs.add(new Spec(A, "reef", "reef", "swim", 0, new int[][] {{0, 0, 8, 3, 3, 9}, {0, 0, 15, 3, 3, 16}, {0, 4, 8, 3, 5, 16}},
            "Fish_Clownfish_Item", "Fish_Tang_Blue_Item", "Fish_Tang_Chevron_Item", "Fish_Tang_Lemon_Peel_Item", "Fish_Tang_Sailfin_Item",
            "Fish_Pufferfish_Item"));
        specs.add(new Spec(A, "jelly_a", "jelly", "swim", 0, new int[][] {{7, 0, 8, 8, 4, 9}}, "Fish_Jellyfish_Blue_Item", "Fish_Jellyfish_Cyan_Item",
            "Fish_Jellyfish_Green_Item"));
        specs.add(new Spec(A, "jelly_b", "jelly", "swim", 0, new int[][] {{11, 0, 8, 12, 4, 9}}, "Fish_Jellyfish_Red_Item", "Fish_Jellyfish_Yellow_Item",
            "Fish_Jellyfish_Man_Of_War_Item"));
        specs.add(new Spec(A, "abyss", "deep", "swim", 0, new int[][] {{15, 0, 8, 17, 2, 13}}, "Fish_Eel_Moray_Item", "Fish_Trilobite_Item",
            "Fish_Trilobite_Black_Item"));
        specs.add(new Spec(A, "vent", "vent", "swim", 0, new int[][] {{20, 0, 8, 21, 1, 9}}, "Fish_Shellfish_Lava_Item"));
        // The Glasshouse (row z 22): pens walled 2 high, the lawn and the oak's foot on leashes with no wall.
        specs.add(new Spec(V, "pond", "pond", "walk", 1, new int[][] {{0, 0, 22, 3, 1, 25}}, "Aetherhaven_Critter_Frog_Blue",
            "Aetherhaven_Critter_Frog_Green", "Aetherhaven_Critter_Frog_Orange"));
        specs.add(new Spec(V, "burrow", "burrow", "walk", 0, new int[][] {{6, 0, 22, 10, 1, 25}}, "Aetherhaven_Critter_Meerkat",
            "Aetherhaven_Critter_Mouse", "Aetherhaven_Critter_Rabbit"));
        specs.add(new Spec(V, "rockery", "rockery", "walk", 0, new int[][] {{13, 0, 22, 15, 1, 24}}, "Aetherhaven_Critter_Gecko"));
        specs.add(new Spec(V, "frost", "frost", "walk", 0, new int[][] {{18, 0, 22, 19, 1, 23}}, "Aetherhaven_Critter_Snail_Frost"));
        specs.add(new Spec(V, "tub", "tub", "walk", 0, new int[][] {{22, 0, 22, 23, 1, 23}}, "Aetherhaven_Critter_Crab"));
        specs.add(new Spec(V, "lawn", "lawn", "leash", 0, new int[][] {{0, 0, 30, 5, 1, 34}}, "Aetherhaven_Critter_Sparrow",
            "Aetherhaven_Critter_Finch_Green", "Aetherhaven_Critter_Bluebird"));
        specs.add(new Spec(V, "oak", "oak", "leash", 0, new int[][] {{10, 0, 30, 13, 1, 33}}, "Aetherhaven_Critter_Squirrel"));
        return specs;
    }

    /** The plan, the record and the origin of one fixture. */
    record Fixture(MuseumPlanGenerator.Plan plan, TownMuseum record, int[] origin, List<int[]> boxes, List<MuseumSeat> specimens) {}

    static int[] origin(@Nonnull World interior) {
        int[] a = MuseumInteriorLayout.current().arrival();
        return new int[] {a[0] - 12, a[1] + 24, a[2] + 4};
    }

    static Fixture fixture(int[] o, boolean capSeats) {
        List<MuseumHabitat> habitats = new ArrayList<>();
        TownMuseum record = new TownMuseum();
        for (Spec spec : specs()) {
            List<int[]> boxes = new ArrayList<>();
            for (int[] b : spec.boxes()) {
                boxes.add(new int[] {o[0] + b[0], o[1] + b[1], o[2] + b[2], o[0] + b[3], o[1] + b[4], o[2] + b[5]});
            }
            List<MuseumSeat> residents = new ArrayList<>();
            Map<String, double[]> homes = new LinkedHashMap<>();
            int n = spec.items().length;
            for (int i = 0; i < n; i++) {
                String item = spec.items()[i];
                // A habitat of several boxes (the Reef) gets its residents' homes spread over its boxes.
                int[] first = boxes.get(i % boxes.size());
                double w = first[3] - first[0] + 1;
                double x;
                double z;
                if ("leash".equals(spec.mode())) {
                    // Homes 1.5 apart and at least 1.5 inside every edge.
                    x = first[0] + (n == 1 ? w / 2 : 1.5 + i * 1.5);
                    z = (first[2] + first[5] + 1) / 2.0;
                } else {
                    x = first[0] + (i + 0.5) * w / n;
                    z = (first[2] + first[5] + 1) / 2.0;
                }
                double[] home = {x, first[1], z};
                homes.put(item, home);
                residents.add(new MuseumSeat(ROOM, null, spec.id(), i, spec.wing(), item, List.of(), spec.id(), MuseumShows.HABITAT, x, first[1], z, 0f, 0));
                record.wing(spec.wing()).donated().put(item, new TownMuseum.Donation("check", null, 1L));
            }
            habitats.add(new MuseumHabitat(ROOM, spec.id(), spec.wing(), spec.tag(), spec.mode(), 8, boxes, spec.fillAt(), null, null, homes, residents));
        }
        // P7: when the test pack (tools-local/museum2/stubs/M2HabitatsPack.zip) is installed, its wing names its own role,
        // a Variant of the core swim template, and that fish gets its own tank.
        MuseumWing packWing = MuseumCatalog.current().wing(PACK_WING);
        if (packWing != null && !packWing.exhibits().isEmpty()) {
            String item = packWing.exhibits().get(0).itemId();
            int[] b = {o[0] + 26, o[1], o[2], o[0] + 28, o[1] + 1, o[2] + 1};
            MuseumSeat seat = new MuseumSeat(ROOM, null, "pack_tank", 0, PACK_WING, item, List.of(), null, MuseumShows.HABITAT, b[0] + 1.5, b[1], b[2] + 1.0, 0f, 0);
            habitats.add(new MuseumHabitat(ROOM, "pack_tank", PACK_WING, "brook", MuseumHabitat.SWIM, 4, List.of(b), 0, null, null, Map.of(), List.of(seat)));
            record.wing(PACK_WING).donated().put(item, new TownMuseum.Donation("check", null, 1L));
        }
        List<MuseumMount> mounts = new ArrayList<>();
        List<MuseumSeat> specimens = new ArrayList<>();
        String[][] still = {{"Fish_Whale_Humpback_Item", "0.3"}, {"Fish_Shark_Hammerhead_Item", "0.5"}, {"Fish_Snapjaw_Item", "1.0"}};
        for (int i = 0; i < still.length; i++) {
            double x = o[0] + 28 + i * 8;
            double y = o[1] + 3;
            double z = o[2] + 10;
            MuseumSeat seat = new MuseumSeat(ROOM, "still_" + i, null, 0, A, still[i][0], List.of(), null, MuseumShows.SPECIMEN, x, y, z, 90f,
                Double.parseDouble(still[i][1]));
            specimens.add(seat);
            mounts.add(new MuseumMount(ROOM, "still_" + i, A, (int) x, (int) y, (int) z, "hoist_winch", "south", List.of(), List.of(), 0, null, null, List.of(seat)));
            record.wing(A).donated().put(still[i][0], new TownMuseum.Donation("check", null, 1L));
        }
        if (capSeats) {
            String[] critters = {"Frog_Blue", "Frog_Green", "Frog_Orange", "Gecko", "Meerkat", "Mouse", "Squirrel", "Sparrow", "Rabbit", "Snail_Frost"};
            for (int i = 0; i < critters.length; i++) {
                String item = "Aetherhaven_Critter_" + critters[i];
                double x = o[0] + 0.5 + i * 2;
                double y = o[1];
                double z = o[2] + 40.5;
                MuseumSeat seat = new MuseumSeat(ROOM, "tank_" + i, null, 0, CAP_WING, item, List.of(), null, MuseumShows.CREATURE, x, y, z, 0f, 0);
                mounts.add(new MuseumMount(ROOM, "tank_" + i, CAP_WING, (int) Math.floor(x), (int) y, (int) Math.floor(z), "tank", "south", List.of(), List.of(), 0,
                    null, null, List.of(seat)));
                record.wing(CAP_WING).donated().put(item, new TownMuseum.Donation("check", null, 1L));
            }
        }
        int[] box = {o[0] - 4, o[1] - 3, o[2] - 4, o[0] + 52, o[1] + 9, o[2] + 46};
        MuseumPlanGenerator.Room room = new MuseumPlanGenerator.Room(ROOM, A, "aetherhaven_museum_habitats.check.room", null, 1, "life",
            "none", 1, true, 0, o[0], o[1], o[2], box, null, List.of());
        MuseumPlanGenerator.Plan plan = new MuseumPlanGenerator.Plan(List.of(room), mounts, habitats, List.of(), List.of(), List.of(), "stub");
        return new Fixture(plan, record, o, List.of(box), specimens);
    }

    /** Builds glass round the swim habitats with sand under them, stone walls 2 high round the walk pens, grass under land. */
    static int build(@Nonnull World world, @Nonnull Fixture fixture) {
        int failed = 0;
        for (MuseumHabitat habitat : fixture.plan().habitats()) {
            boolean swim = MuseumHabitat.SWIM.equals(habitat.mode());
            boolean walk = MuseumHabitat.WALK.equals(habitat.mode());
            Set<String> done = new HashSet<>();
            for (int[] b : habitat.boxes()) {
                for (int x = b[0] - 1; x <= b[3] + 1; x++) {
                    for (int y = b[1] - 1; y <= b[4] + 1; y++) {
                        for (int z = b[2] - 1; z <= b[5] + 1; z++) {
                            if (habitat.contains(x, y, z) || !done.add(x + "," + y + "," + z)) {
                                continue;
                            }
                            boolean below = habitat.contains(x, y + 1, z);
                            boolean beside = habitat.contains(x + 1, y, z) || habitat.contains(x - 1, y, z) || habitat.contains(x, y, z + 1)
                                || habitat.contains(x, y, z - 1);
                            boolean above = habitat.contains(x, y - 1, z);
                            String block = null;
                            if (swim) {
                                // Sand only under the habitat's lowest layer; a raised box (the Reef's trough) stands on glass.
                                int floorY = Integer.MAX_VALUE;
                                for (int[] any : habitat.boxes()) {
                                    floorY = Math.min(floorY, any[1]);
                                }
                                block = below && y == floorY - 1 ? "Soil_Sand" : (below || beside || above) ? "Glass_Test_White" : null;
                            } else if (below && y == b[1] - 1) {
                                block = "Soil_Grass";
                            } else if (walk && beside && y >= b[1] && y < b[1] + MuseumHabitat.WALK_WALL_HEIGHT) {
                                block = "Rock_Stone";
                            }
                            if (block != null) {
                                failed += ChunkSectionBlockUtil.setBlockByKey(world, x, y, z, block, 0) ? 0 : 1;
                            }
                        }
                    }
                }
            }
        }
        for (MuseumMount mount : fixture.plan().mounts()) {
            failed += ChunkSectionBlockUtil.setBlockByKey(world, mount.x(), mount.y() - 1, mount.z(), "Rock_Stone", 0) ? 0 : 1;
        }
        return failed;
    }

    static List<int[]> wakeCells(@Nonnull Fixture fixture) {
        int[] b = fixture.boxes().get(0);
        List<int[]> cells = new ArrayList<>();
        for (int x = b[0]; x <= b[3]; x += 16) {
            for (int z = b[2]; z <= b[5]; z += 16) {
                cells.add(new int[] {x, b[1], z});
                cells.add(new int[] {x, b[4], z});
            }
            cells.add(new int[] {x, b[1], b[5]});
        }
        cells.add(new int[] {b[3], b[1], b[5]});
        return cells;
    }

    // ------------------------------------------------------------------------------------------------ counting

    /** P13 and P2 counted from the world: every resident exactly once inside, every water cell, every leash point. */
    static String count(@Nonnull World world, @Nonnull Fixture fixture, @Nonnull MuseumShow.Context context, @Nonnull String when, boolean[] pass) {
        Set<String> over = ShowHabitat.overCap(fixture.plan(), fixture.record(), ShowHabitat.cap());
        List<String> all = ShowHabitat.allHabitatCreatures(world);
        int asked = 0;
        int exact = 0;
        int fish = 0;
        int critters = 0;
        int pack = 0;
        StringBuilder bad = new StringBuilder();
        for (MuseumHabitat habitat : fixture.plan().habitats()) {
            for (MuseumSeat seat : habitat.residents()) {
                if (over.contains(seat.key())) {
                    continue;
                }
                asked++;
                String role = ShowHabitat.roleFor(seat, habitat);
                int inside = 0;
                for (String line : all) {
                    String[] parts = line.split("@");
                    String[] p = parts[1].split(",");
                    if (parts[0].equals(role) && habitat.contains((int) Math.floor(Double.parseDouble(p[0])), (int) Math.floor(Double.parseDouble(p[1])),
                        (int) Math.floor(Double.parseDouble(p[2])))) {
                        inside++;
                    }
                }
                if (inside == 1) {
                    exact++;
                    if (PACK_WING.equals(seat.wingId())) {
                        pack++;
                    } else if (seat.itemId().startsWith("Fish_")) {
                        fish++;
                    } else {
                        critters++;
                    }
                } else {
                    bad.append(' ').append(habitat.id()).append('/').append(role).append(" x").append(inside).append(';');
                }
            }
        }
        int held = 0;
        int wanted = 0;
        for (MuseumHabitat habitat : fixture.plan().habitats()) {
            int[] w = ShowHabitat.waterCount(context, habitat);
            held += w[0];
            wanted += w[1];
        }
        MuseumHabitat reef = fixture.plan().habitat(ROOM, "reef");
        int[] reefWater = ShowHabitat.waterCount(context, reef);
        int trough = 0;
        int troughWanted = 0;
        int[] t = reef.boxes().get(2);
        for (int x = t[0]; x <= t[3]; x++) {
            for (int y = t[1]; y <= t[4]; y++) {
                for (int z = t[2]; z <= t[5]; z++) {
                    troughWanted++;
                    trough += ShowHabitat.hasWater(world, x, y, z) ? 1 : 0;
                }
            }
        }
        int glassUnderTrough = 0;
        int pathAir = 0;
        for (int x = t[0]; x <= t[3]; x++) {
            for (int z = t[2] + 3; z <= t[5] - 3; z++) {
                glassUnderTrough += blockKey(world, x, t[1] - 1, z).contains("Glass") ? 1 : 0;
                pathAir += ChunkSectionBlockUtil.blockId(world, x, t[1] - 2, z) == 0 && !ShowHabitat.hasWater(world, x, t[1] - 2, z) ? 1 : 0;
            }
        }
        int reefIn = 0;
        Set<String> reefBoxesUsed = new HashSet<>();
        for (MuseumSeat seat : reef.residents()) {
            double[] at = ShowHabitat.residentsAt(context).get(seat.key());
            if (at != null) {
                reefIn++;
                for (int i = 0; i < reef.boxes().size(); i++) {
                    int[] b = reef.boxes().get(i);
                    int cx = (int) Math.floor(at[0]);
                    int cy = (int) Math.floor(at[1]);
                    int cz = (int) Math.floor(at[2]);
                    if (cx >= b[0] && cx <= b[3] && cy >= b[1] && cy <= b[4] && cz >= b[2] && cz <= b[5]) {
                        reefBoxesUsed.add("box" + i);
                    }
                }
            }
        }
        int leashOk = 0;
        int leashAsked = 0;
        StringBuilder leashLine = new StringBuilder();
        for (MuseumHabitat habitat : fixture.plan().habitats()) {
            if (!MuseumHabitat.LEASH.equals(habitat.mode())) {
                continue;
            }
            for (MuseumSeat seat : habitat.residents()) {
                if (over.contains(seat.key())) {
                    continue;
                }
                leashAsked++;
                Vector3d point = ShowHabitat.leashPointOf(context, seat);
                double[] at = ShowHabitat.residentsAt(context).get(seat.key());
                boolean ok = point != null && Math.abs(point.x - seat.x()) < 0.01 && Math.abs(point.z - seat.z()) < 0.01;
                leashOk += ok ? 1 : 0;
                leashLine.append(String.format(Locale.ROOT, " %s leash %s stands %s;", seat.itemId().replace("Aetherhaven_Critter_", ""),
                    point == null ? "none" : String.format(Locale.ROOT, "%.2f,%.2f", point.x - fixture.origin()[0], point.z - fixture.origin()[2]),
                    at == null ? "-" : String.format(Locale.ROOT, "%.2f,%.2f", at[0] - fixture.origin()[0], at[2] - fixture.origin()[2])));
            }
        }
        boolean ok = exact == asked && held == wanted && trough == troughWanted && glassUnderTrough > 0 && pathAir > 0 && leashOk == leashAsked;
        pass[0] &= ok;
        return LINE + (ok ? "PASS " : "FAIL ") + when + ": " + all.size() + " habitat creatures in memory; exactly one inside its habitat " + exact
            + " of " + asked + " (fish " + fish + ", critters " + critters + ", P7 pack fish on M2Stub_Museum_Swim_Bluegill " + pack
            + (fixture.plan().habitat(ROOM, "pack_tank") == null ? " (pack not installed)" : "") + ")" + (bad.length() == 0 ? "" : "; wrong:" + bad) + ". Water " + held + "/"
            + wanted + " cells. P2 reef: water " + reefWater[0] + "/" + reefWater[1] + ", trough " + trough + "/" + troughWanted + " over glass "
            + glassUnderTrough + " cells (" + blockKey(world, t[0], t[1] - 1, t[2] + 4) + "), dry path " + pathAir + " cells, residents " + reefIn + " of 6 in " + reefBoxesUsed + ". Leash points set "
            + leashOk + " of " + leashAsked + ":" + leashLine;
    }

    /** How many habitat creatures of this role stand inside the habitat, read from the world. */
    static int roleInside(@Nonnull World world, @Nonnull MuseumHabitat habitat, String role) {
        int n = 0;
        for (String line : ShowHabitat.allHabitatCreatures(world)) {
            String[] parts = line.split("@");
            String[] p = parts[1].split(",");
            if (parts[0].equals(role) && habitat.contains((int) Math.floor(Double.parseDouble(p[0])), (int) Math.floor(Double.parseDouble(p[1])),
                (int) Math.floor(Double.parseDouble(p[2])))) {
                n++;
            }
        }
        return n;
    }

    /** How many still props of this model stand within 0.6 of the point (x, z) and 0.6 up or down. */
    static int stillsAt(@Nonnull World world, @Nonnull String model, double x, double y, double z) {
        int n = 0;
        for (String line : ShowSpecimen.allStills(world)) {
            String[] parts = line.split("@");
            String[] p = parts[1].split(",");
            if (parts[0].equals(model) && Math.abs(Double.parseDouble(p[0]) - x) < 0.6 && Math.abs(Double.parseDouble(p[1]) - y) < 0.6
                && Math.abs(Double.parseDouble(p[2]) - z) < 0.6) {
                n++;
            }
        }
        return n;
    }

    /**
     * p3-rotate (Gibson: the reef fish "just kind of sit on one big clump"). Every swim habitat with two or more residents
     * in memory: the pairwise distances between its residents (min and mean), whether each stands inside its habitat's
     * boxes (exact cells; 0.5 above the top is the surface), and the count against {@code before}. PASS when no count
     * changed, nobody is outside and the Reef's residents are spread (min 0.3, mean 1.0 blocks or more).
     */
    static String spread(@Nonnull Fixture fixture, @Nonnull MuseumShow.Context context, @Nonnull String when, int before, boolean[] pass) {
        Map<String, double[]> at = ShowHabitat.residentsAt(context);
        StringBuilder out = new StringBuilder();
        boolean ok = at.size() == before;
        int outside = 0;
        for (MuseumHabitat habitat : fixture.plan().habitats()) {
            if (!MuseumHabitat.SWIM.equals(habitat.mode())) {
                continue;
            }
            List<double[]> points = new ArrayList<>();
            List<double[]> homes = new ArrayList<>();
            for (MuseumSeat seat : habitat.residents()) {
                double[] p = seat.key() == null ? null : at.get(seat.key());
                if (p == null) {
                    continue;
                }
                points.add(p);
                Vector3d home = ShowHabitat.home(habitat, seat);
                homes.add(new double[] {home.x, home.y, home.z});
                boolean in = false;
                for (int[] b : habitat.boxes()) {
                    int cx = (int) Math.floor(p[0]);
                    int cz = (int) Math.floor(p[2]);
                    in |= cx >= b[0] && cx <= b[3] && cz >= b[2] && cz <= b[5] && p[1] >= b[1] - 0.5 && p[1] < b[4] + 1.5;
                }
                outside += in ? 0 : 1;
            }
            if (points.size() < 2) {
                continue;
            }
            double[] now = pairs(points);
            double[] home = pairs(homes);
            out.append(String.format(Locale.ROOT, " %s n=%d min %.2f mean %.2f (homes min %.2f mean %.2f);", habitat.id(), points.size(), now[0], now[1], home[0], home[1]));
            if ("reef".equals(habitat.id())) {
                ok &= now[0] >= 0.3 && now[1] >= 1.0;
            }
        }
        ok &= outside == 0;
        pass[0] &= ok;
        return LINE + (ok ? "PASS " : "FAIL ") + "spread " + when + ": residents " + at.size() + " (at spawn " + before + "), outside their water " + outside + ";" + out;
    }

    private static double[] pairs(List<double[]> points) {
        double min = Double.MAX_VALUE;
        double sum = 0;
        int n = 0;
        for (int i = 0; i < points.size(); i++) {
            for (int j = i + 1; j < points.size(); j++) {
                double[] a = points.get(i);
                double[] b = points.get(j);
                double d = Math.sqrt((a[0] - b[0]) * (a[0] - b[0]) + (a[1] - b[1]) * (a[1] - b[1]) + (a[2] - b[2]) * (a[2] - b[2]));
                min = Math.min(min, d);
                sum += d;
                n++;
            }
        }
        return new double[] {n == 0 ? 0 : min, n == 0 ? 0 : sum / n};
    }

    static String blockKey(@Nonnull World world, int x, int y, int z) {
        var type = ChunkSectionBlockUtil.blockType(world, x, y, z);
        return type == null ? "air" : type.getId();
    }

    static String specimens(@Nonnull World world, @Nonnull Fixture fixture, @Nonnull MuseumShow.Context context, boolean[] pass) {
        List<String> stills = ShowSpecimen.allStills(world);
        int found = 0;
        StringBuilder out = new StringBuilder();
        for (ShowSpecimen.Wanted want : ShowSpecimen.wanted(context)) {
            int n = 0;
            for (String line : stills) {
                String[] parts = line.split("@");
                String[] p = parts[1].split(",");
                if (parts[0].equals(want.model()) && Math.abs(Double.parseDouble(p[0]) - want.x()) < 0.6 && Math.abs(Double.parseDouble(p[2]) - want.z()) < 0.6) {
                    n++;
                }
            }
            found += n == 1 ? 1 : 0;
            out.append(' ').append(want.model()).append(" x").append(n).append(';');
        }
        int bear = 0;
        double[] b = bearPoint(fixture);
        for (String line : stills) {
            String[] parts = line.split("@");
            String[] p = parts[1].split(",");
            if ("Bear_Grizzly".equals(parts[0]) && Math.abs(Double.parseDouble(p[0]) - b[0]) < 0.6 && Math.abs(Double.parseDouble(p[2]) - b[2]) < 0.6) {
                bear++;
            }
        }
        int wanted = ShowSpecimen.wanted(context).size();
        boolean ok = found == wanted && wanted > 0 && bear == 1;
        pass[0] &= ok;
        return LINE + (ok ? "PASS " : "FAIL ") + "P5 still models exactly one at their point " + found + " of " + wanted + ":" + out + " bear (set piece recipe) x"
            + bear + "; still props in memory " + stills.size() + ".";
    }

    static double[] bearPoint(@Nonnull Fixture fixture) {
        return new double[] {fixture.origin()[0] + 30.5, fixture.origin()[1] + 0.0, fixture.origin()[2] + 22.5};
    }

    /** The refusals on real blocks: every stub habitat accepted, a pen with a wall 1 high and a home 0.5 from the lawn's edge refused. */
    static String refusals(@Nonnull World world, @Nonnull Fixture fixture, boolean[] pass) {
        java.util.function.Predicate<int[]> solid = cell -> ChunkSectionBlockUtil.blockId(world, cell[0], cell[1], cell[2]) != 0;
        int accepted = 0;
        StringBuilder wrong = new StringBuilder();
        for (MuseumHabitat habitat : fixture.plan().habitats()) {
            String reason = ShowHabitat.refusal(habitat, solid);
            if (reason == null) {
                accepted++;
            } else {
                wrong.append(' ').append(reason).append(';');
            }
        }
        int[] o = fixture.origin();
        // A low pen: wall one high.
        int[] low = {o[0] + 30, o[1], o[2] + 30, o[0] + 32, o[1] + 1, o[2] + 32};
        for (int x = low[0] - 1; x <= low[3] + 1; x++) {
            for (int z = low[2] - 1; z <= low[5] + 1; z++) {
                boolean edge = x < low[0] || x > low[3] || z < low[2] || z > low[5];
                ChunkSectionBlockUtil.setBlockByKey(world, x, low[1] - 1, z, "Soil_Grass", 0);
                if (edge) {
                    ChunkSectionBlockUtil.setBlockByKey(world, x, low[1], z, "Rock_Stone", 0);
                }
            }
        }
        MuseumHabitat lowPen = new MuseumHabitat(ROOM, "low_pen", V, "burrow", MuseumHabitat.WALK, 4, List.of(low), 0, null, null, Map.of(), List.of());
        MuseumHabitat lawn = fixture.plan().habitat(ROOM, "lawn");
        int[] lb = lawn.boxes().get(0);
        MuseumHabitat tightLawn = new MuseumHabitat(ROOM, "tight_lawn", V, "lawn", MuseumHabitat.LEASH, 4, lawn.boxes(), 0, null, null,
            Map.of("Aetherhaven_Critter_Sparrow", new double[] {lb[0] + 0.5, lb[1], (lb[2] + lb[5] + 1) / 2.0}), List.of());
        String lowReason = ShowHabitat.refusal(lowPen, solid);
        String tightReason = ShowHabitat.refusal(tightLawn, solid);
        boolean ok = accepted == fixture.plan().habitats().size() && lowReason != null && tightReason != null;
        pass[0] &= ok;
        return LINE + (ok ? "PASS " : "FAIL ") + "refusals on the real blocks: stub habitats accepted " + accepted + " of " + fixture.plan().habitats().size()
            + (wrong.length() == 0 ? "" : " (" + wrong + ")") + "; wall 1 high refused: " + lowReason + "; home 0.5 from the edge refused: " + tightReason + ".";
    }

    static String roles() {
        int loaded = 0;
        int asked = 0;
        StringBuilder missing = new StringBuilder();
        for (Spec spec : specs()) {
            for (String item : spec.items()) {
                asked++;
                MuseumHabitat h = new MuseumHabitat(ROOM, spec.id(), spec.wing(), spec.tag(), spec.mode(), 8, List.of(), 0, null, null, Map.of(), List.of());
                String role = ShowHabitat.roleFor(new MuseumSeat(ROOM, null, spec.id(), 0, spec.wing(), item, List.of(), null, "habitat", 0, 0, 0, 0f, 0), h);
                if (ShowHabitat.loaded(role)) {
                    loaded++;
                } else {
                    missing.append(' ').append(item).append("->").append(role);
                }
            }
        }
        String bear = ModelAsset.getAssetMap().getAsset("Bear_Grizzly") != null ? "Bear_Grizzly ok" : "Bear_Grizzly MISSING";
        return "roles loaded " + loaded + " of " + asked + (missing.length() == 0 ? "" : " missing " + missing) + ", models Whale_Humpback "
            + (ModelAsset.getAssetMap().getAsset("Whale_Humpback") != null) + ", Shark_Hammerhead " + (ModelAsset.getAssetMap().getAsset("Shark_Hammerhead") != null)
            + ", Snapjaw " + (ModelAsset.getAssetMap().getAsset("Snapjaw") != null) + ", " + bear + ", template Swim "
            + (NPCPlugin.get().getIndex("Aetherhaven_Museum_Swim_Pike") >= 0);
    }

    // ------------------------------------------------------------------------------------------------ the command

    static Path marker() {
        return AetherhavenPlugin.get().getDataDirectory().resolve("museum-habitat-fixture.txt");
    }

    static void say(CommandContext ctx, String said) {
        String text = MuseumInteriorService.checkLine(said);
        ctx.sendMessage(Message.raw(text));
        LOG.atInfo().log(text);
    }

    static Throwable root(Throwable error) {
        Throwable cause = error;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause;
    }

    static MuseumShow.Context context(UUID townId, World interior, Fixture fixture, MuseumSeat placed) {
        return new MuseumShow.Context(townId, interior, fixture.plan(), fixture.record(), fixture.boxes(), placed);
    }

    @Override
    protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
        return switch (mode) {
            case 1 -> after(ctx);
            case 2 -> cap(ctx);
            default -> first(ctx);
        };
    }

    private CompletableFuture<Void> first(CommandContext ctx) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        World home = Universe.get().getDefaultWorld();
        if (plugin == null || home == null) {
            say(ctx, LINE + "FAIL no plugin or default world");
            return CompletableFuture.completedFuture(null);
        }
        // As a player standing in a museum interior: that interior (the bot run: the creatures are watched by a player).
        World playerWorld = null;
        var player = ctx.isPlayer() ? ctx.senderAsPlayerRef() : null;
        if (player != null && player.isValid()) {
            World w = player.getStore().getExternalData().getWorld();
            playerWorld = w != null && MuseumInteriorService.isInterior(w) ? w : null;
        }
        UUID playerTown = playerWorld == null ? null : MuseumInteriorService.townIdOf(playerWorld);
        UUID townId = playerTown != null ? playerTown : UUID.randomUUID();
        World inside = playerTown != null ? playerWorld : null;
        World[] box = new World[1];
        Fixture[] fx = new Fixture[1];
        boolean[] pass = {true};
        int[] residentsAtSpawn = {0};
        CompletableFuture<World> opened = inside != null ? CompletableFuture.completedFuture(inside) : CompletableFuture.supplyAsync(() -> {
            TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
            TownRecord town = new TownRecord(townId, UUID.randomUUID(), home.getName(), 6400, 128, 6400, 1, 1, System.currentTimeMillis());
            town.setDisplayName("Habitat Fixture");
            tm.putTown(town);
            return town;
        }, home).thenCompose(town -> MuseumInteriorService.open(home, townId, new Transform(0.5, 130.0, 0.5)));
        return opened
            .thenCompose(interior -> {
                box[0] = interior;
                fx[0] = fixture(origin(interior), false);
                try {
                    Files.writeString(marker(), townId.toString());
                } catch (IOException e) {
                    throw new IllegalStateException("marker: " + e);
                }
                return MuseumDisplayService.wake(interior, wakeCells(fx[0]));
            })
            .thenCompose(ignored -> CompletableFuture.supplyAsync(() -> {
                World world = box[0];
                Fixture fixture = fx[0];
                StringBuilder out = new StringBuilder(LINE + "INFO " + roles() + "; stub block writes failed " + build(world, fixture) + ". ");
                // The placing path first: the Pike is not yet in the record, the build reconcile leaves its seat empty, then
                // the record gets it and MuseumShows.reconcile runs with placed = its seat, as a placing does.
                TownMuseum.Donation pike = fixture.record().wing(A).donated().remove("Fish_Pike_Item");
                MuseumShow.Result build = MuseumShows.reconcile(context(townId, world, fixture, null));
                MuseumShow.Result again = MuseumShows.reconcile(context(townId, world, fixture, null));
                fixture.record().wing(A).donated().put("Fish_Pike_Item", pike);
                MuseumSeat pikeSeat = fixture.plan().seatFor(A, "Fish_Pike_Item");
                MuseumShow.Result placing = MuseumShows.reconcile(context(townId, world, fixture, pikeSeat));
                ShowSpecimen.spawnStill(world, "Bear_Grizzly", bearPoint(fixture)[0], bearPoint(fixture)[1], bearPoint(fixture)[2], 180f, 0.6f);
                ChunkSectionBlockUtil.setBlockByKey(world, (int) Math.floor(bearPoint(fixture)[0]), fixture.origin()[1] - 1, (int) Math.floor(bearPoint(fixture)[2]),
                    "Rock_Stone", 0);
                boolean idem = again.spawned() == 0 && again.removed() == 0;
                boolean placed = placing.spawned() == 1;
                // Review: a take-back is the same placed call with the record emptied; its creature must go at once
                // (no sweep follows a placing), then placing it again brings exactly one back.
                MuseumHabitat river = fixture.plan().habitat(ROOM, "river_pool");
                String pikeRole = ShowHabitat.roleFor(pikeSeat, river);
                fixture.record().wing(A).donated().remove("Fish_Pike_Item");
                MuseumShow.Result takeBack = MuseumShows.reconcile(context(townId, world, fixture, pikeSeat));
                int pikeAfterTakeBack = roleInside(world, river, pikeRole);
                fixture.record().wing(A).donated().put("Fish_Pike_Item", pike);
                MuseumShow.Result placeAgain = MuseumShows.reconcile(context(townId, world, fixture, pikeSeat));
                int pikeAfterPlaceAgain = roleInside(world, river, pikeRole);
                boolean takeBackOk = takeBack.removed() == 1 && pikeAfterTakeBack == 0 && placeAgain.spawned() == 1 && pikeAfterPlaceAgain == 1;
                pass[0] &= idem && placed && takeBackOk;
                out.append("Build reconcile spawned ").append(build.spawned()).append(" removed ").append(build.removed()).append(" kept ").append(build.kept())
                    .append("; same tick again spawned ").append(again.spawned()).append(" removed ").append(again.removed()).append(idem ? " (idempotent)" : " (NOT idempotent)")
                    .append("; placing the Pike (placed set) spawned ").append(placing.spawned())
                    .append("; ").append(takeBackOk ? "PASS" : "FAIL").append(" take-back of the Pike (placed set) removed ").append(takeBack.removed())
                    .append(", Pike in its habitat ").append(pikeAfterTakeBack).append(", placed again spawned ").append(placeAgain.spawned())
                    .append(", Pike in its habitat ").append(pikeAfterPlaceAgain).append(". ");
                say(ctx, out.toString());
                MuseumShow.Context c = context(townId, world, fixture, null);
                say(ctx, count(world, fixture, c, "at spawn", pass));
                say(ctx, specimens(world, fixture, c, pass));
                say(ctx, refusals(world, fixture, pass));
                residentsAtSpawn[0] = ShowHabitat.residentsAt(c).size();
                say(ctx, spread(fixture, c, "at spawn", residentsAtSpawn[0], pass));
                return null;
            }, box[0]))
            // p3-rotate: 30 s with the habitat sections kept awake (woken every 5 s), then where the swimmers are.
            .thenCompose(ignored -> awake(box[0], fx[0], 6))
            .thenCompose(ignored -> CompletableFuture.supplyAsync(() -> spread(fx[0], context(townId, box[0], fx[0], null), "after 30 s awake",
                residentsAtSpawn[0], pass), box[0]))
            .thenApply(line -> {
                say(ctx, line);
                return null;
            })
            // 70 s later; the sections are woken first (with no player inside they unload and reload from disk, which
            // also proves the save), then counted with no reconcile in between.
            .thenCompose(ignored -> CompletableFuture.runAsync(() -> {}, CompletableFuture.delayedExecutor(70, TimeUnit.SECONDS)))
            .thenCompose(ignored -> MuseumDisplayService.wake(box[0], wakeCells(fx[0])))
            .thenCompose(ignored -> CompletableFuture.supplyAsync(() -> count(box[0], fx[0], context(townId, box[0], fx[0], null),
                "after 70 s, woken, no reconcile", pass), CompletableFuture.delayedExecutor(2, TimeUnit.SECONDS, box[0])))
            .thenApply(line -> {
                say(ctx, line);
                return null;
            })
            .orTimeout(200, TimeUnit.SECONDS)
            .handle((ignored, error) -> {
                say(ctx, LINE + (error == null && pass[0] ? "PASS END" : "FAIL END " + (error == null ? "see the lines above" : root(error))));
                return null;
            });
    }

    /** p3-rotate: wakes the habitat sections, waits 5 s, {@code times} times over. */
    private static CompletableFuture<Void> awake(World world, Fixture fixture, int times) {
        CompletableFuture<Void> chain = CompletableFuture.completedFuture(null);
        for (int i = 0; i < times; i++) {
            chain = chain.thenCompose(ignored -> MuseumDisplayService.wake(world, wakeCells(fixture)))
                .thenCompose(ignored -> CompletableFuture.runAsync(() -> {}, CompletableFuture.delayedExecutor(5, TimeUnit.SECONDS)));
        }
        return chain;
    }

    private CompletableFuture<World> markedInterior(CommandContext ctx, UUID[] townOut) {
        UUID townId;
        try {
            townId = UUID.fromString(Files.readString(marker()).trim());
        } catch (IOException | RuntimeException e) {
            return CompletableFuture.failedFuture(new IllegalStateException("no fixture marker: run museumhabitat first"));
        }
        townOut[0] = townId;
        String name = MuseumInteriorService.worldName(townId);
        World already = Universe.get().getWorld(name);
        return already != null ? CompletableFuture.completedFuture(already) : Universe.get().loadWorld(name);
    }

    private CompletableFuture<Void> after(CommandContext ctx) {
        UUID[] town = new UUID[1];
        World[] box = new World[1];
        Fixture[] fx = new Fixture[1];
        boolean[] pass = {true};
        return markedInterior(ctx, town)
            .thenCompose(interior -> {
                box[0] = interior;
                fx[0] = fixture(origin(interior), false);
                return MuseumDisplayService.wake(interior, wakeCells(fx[0]));
            })
            .thenCompose(ignored -> CompletableFuture.supplyAsync(() -> {
                MuseumShow.Context c = context(town[0], box[0], fx[0], null);
                say(ctx, count(box[0], fx[0], c, "after a restart, woken, before any reconcile", pass));
                say(ctx, specimens(box[0], fx[0], c, pass));
                // p3-rotate: where the saved swimmers stand before this jar touches them (shown, not judged)
                say(ctx, spread(fx[0], c, "before any reconcile (shown, not judged)", ShowHabitat.residentsAt(c).size(), new boolean[] {true})
                    .replace(LINE + "FAIL ", LINE + "INFO ").replace(LINE + "PASS ", LINE + "INFO "));
                MuseumShow.Result r = MuseumShows.reconcile(c);
                // p3-rotate: the still models once more after this jar's reconcile (a still an older jar saved at the
                // unfolded point must be gone: exactly one of each)
                say(ctx, specimens(box[0], fx[0], context(town[0], box[0], fx[0], null), pass).replace("P5 still models", "P5 after the reconcile, still models"));
                boolean quiet = r.spawned() == 0;
                pass[0] &= quiet;
                return LINE + (quiet ? "PASS " : "FAIL ") + "reconcile after the restart spawned " + r.spawned() + " removed " + r.removed() + " kept " + r.kept()
                    + "; leash points set " + MuseumShows.habitat().leash(c) + ".";
            }, CompletableFuture.delayedExecutor(3, TimeUnit.SECONDS, box[0])))
            .thenApply(line -> {
                say(ctx, line);
                return null;
            })
            // p3-rotate: the residents an older jar saved (all at one point of their habitat) are spread after the
            // reconcile and the leash points of this boot, 25 s with the sections awake (an interior with nobody inside is put to sleep soon after).
            .thenCompose(ignored -> CompletableFuture.supplyAsync(() -> ShowHabitat.residentsAt(context(town[0], box[0], fx[0], null)).size(), box[0]))
            .thenCompose(before -> awake(box[0], fx[0], 5).thenCompose(ignored -> CompletableFuture.supplyAsync(() -> {
                MuseumShow.Context c = context(town[0], box[0], fx[0], null);
                return spread(fx[0], c, "after the restart and 25 s awake", before, pass);
            }, box[0])))
            .thenApply(line -> {
                say(ctx, line);
                return null;
            })
            .orTimeout(150, TimeUnit.SECONDS)
            .handle((ignored, error) -> {
                say(ctx, LINE + (error == null && pass[0] ? "PASS END" : "FAIL END " + (error == null ? "see the lines above" : root(error))));
                return null;
            });
    }

    private CompletableFuture<Void> cap(CommandContext ctx) {
        UUID[] town = new UUID[1];
        World[] box = new World[1];
        Fixture[] fx = new Fixture[1];
        boolean[] pass = {true};
        return markedInterior(ctx, town)
            .thenCompose(interior -> {
                box[0] = interior;
                fx[0] = fixture(origin(interior), true);
                return MuseumDisplayService.wake(interior, wakeCells(fx[0]));
            })
            .thenCompose(ignored -> CompletableFuture.supplyAsync(() -> {
                World world = box[0];
                Fixture fixture = fx[0];
                build(world, fixture);
                MuseumShow.Context c = context(town[0], world, fixture, null);
                MuseumShow.Result r = MuseumShows.reconcile(c);
                Set<String> over = ShowHabitat.overCap(fixture.plan(), fixture.record(), ShowHabitat.cap());
                Map<String, Integer> counts = MuseumShows.count(c);
                int live = counts.get(MuseumShows.HABITAT) + counts.get(MuseumShows.CREATURE);
                int stills = counts.get(MuseumShows.SPECIMEN);
                int asked = 0;
                for (MuseumSeat seat : fixture.plan().seats()) {
                    asked += c.shown(seat) && (MuseumShows.HABITAT.equals(seat.show()) || MuseumShows.CREATURE.equals(seat.show())) ? 1 : 0;
                }
                int cap = ShowHabitat.cap();
                boolean ok = asked >= 50 && live == Math.min(cap, asked) && over.size() == Math.max(0, asked - cap) && stills == 3 + over.size();
                pass[0] &= ok;
                String capLine = LINE + (ok ? "PASS " : "FAIL ") + "cap " + cap + " with " + asked + " living exhibits asked: live in the world " + live + " (habitat "
                    + counts.get(MuseumShows.HABITAT) + ", caged " + counts.get(MuseumShows.CREATURE) + "), over the cap " + over + ", still models " + stills
                    + " (3 hoist/board + the over-cap ones); reconcile spawned " + r.spawned() + " removed " + r.removed() + ".";
                // Review: a seat past the cap taken back loses its still at once; placed again (placed set, what a
                // placing calls) it stands as a still at once, not at the next wake.
                String overLine = LINE + "FAIL no seat over the cap";
                if (!over.isEmpty()) {
                    String key = over.iterator().next();
                    ShowSpecimen.Wanted want = null;
                    for (ShowSpecimen.Wanted w : ShowSpecimen.wanted(c)) {
                        want = key.equals(w.seatKey()) ? w : want;
                    }
                    MuseumSeat seat = null;
                    for (MuseumHabitat habitat : fixture.plan().habitats()) {
                        for (MuseumSeat resident : habitat.residents()) {
                            seat = key.equals(resident.key()) ? resident : seat;
                        }
                    }
                    if (want != null && seat != null) {
                        int before = stillsAt(world, want.model(), want.x(), want.y(), want.z());
                        TownMuseum.Donation given = fixture.record().wing(seat.wingId()).donated().remove(seat.itemId());
                        MuseumShow.Result gone = MuseumShows.reconcile(context(town[0], world, fixture, seat));
                        int afterTakeBack = stillsAt(world, want.model(), want.x(), want.y(), want.z());
                        fixture.record().wing(seat.wingId()).donated().put(seat.itemId(), given);
                        MuseumShow.Result back = MuseumShows.reconcile(context(town[0], world, fixture, seat));
                        int afterPlacing = stillsAt(world, want.model(), want.x(), want.y(), want.z());
                        int liveAfter = MuseumShows.count(c).get(MuseumShows.HABITAT) + MuseumShows.count(c).get(MuseumShows.CREATURE);
                        boolean overOk = before == 1 && afterTakeBack == 0 && afterPlacing == 1 && liveAfter == live;
                        pass[0] &= overOk;
                        overLine = LINE + (overOk ? "PASS " : "FAIL ") + "past the cap, placed set: " + key + " still " + want.model() + " before " + before
                            + ", take-back removed " + gone.removed() + " leaving " + afterTakeBack + ", placed again spawned " + back.spawned() + " leaving " + afterPlacing
                            + "; live still " + liveAfter + ".";
                    }
                }
                say(ctx, capLine);
                return overLine;
            }, box[0]))
            .thenApply(line -> {
                say(ctx, line);
                return null;
            })
            .orTimeout(60, TimeUnit.SECONDS)
            .handle((ignored, error) -> {
                say(ctx, LINE + (error == null && pass[0] ? "PASS END" : "FAIL END " + (error == null ? "see the lines above" : root(error))));
                return null;
            });
    }
}
