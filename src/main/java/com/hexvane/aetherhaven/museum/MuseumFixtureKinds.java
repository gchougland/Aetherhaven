package com.hexvane.aetherhaven.museum;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Every fixture kind this server knows (DESIGN 3 and 4.1). OWNER: m2-mounts.
 *
 * <p>B0 holds the core's kinds as Java constants with their block ids, cells, way of showing and seat counts; this
 * is also the fallback if proof P4 fails. m2-mounts fills {@link #reload} to read
 * {@code Server/Aetherhaven/Museum/Fixtures/<kind>.json} from the jar and every pack over these constants (seat
 * points, poses, sounds and accepts come from those files, written by the art roles). The block id constants and the
 * kind ids do not change without a REQUEST to the coordinator: prefabs and room files name them.
 */
public final class MuseumFixtureKinds {
    public static final String PATH = "Server/Aetherhaven/Museum/Fixtures";
    /** Server setting (default on): off switches every {@code posed} kind to its fallbackShow and fallbackSeats. */
    public static final String SETTING_POSED = MuseumSettings.POSED_FIXTURES;

    // Block ids of the base (empty) state of every fixture, structural block and piece of furniture.
    public static final String FIGURE_DAIS = "Aetherhaven_Museum_Figure_Dais";
    public static final String TAILOR_FORM = "Aetherhaven_Museum_Tailor_Form";
    public static final String SWORD_HANGER = "Aetherhaven_Museum_Sword_Hanger";
    public static final String GREAT_REST = "Aetherhaven_Museum_Great_Rest";
    public static final String DAGGER_BRACKETS = "Aetherhaven_Museum_Dagger_Brackets";
    public static final String HAFT_CRADLE = "Aetherhaven_Museum_Haft_Cradle";
    public static final String BOW_PEGS = "Aetherhaven_Museum_Bow_Pegs";
    public static final String SHIELD_BOSS = "Aetherhaven_Museum_Shield_Boss";
    public static final String POLE_REST = "Aetherhaven_Museum_Pole_Rest";
    public static final String CROSSBOW_CRADLE = "Aetherhaven_Museum_Crossbow_Cradle";
    public static final String PELL = "Aetherhaven_Museum_Pell";
    public static final String ARMS_TROPHY = "Aetherhaven_Museum_Arms_Trophy";
    public static final String BOOK_LECTERN = "Aetherhaven_Museum_Book_Lectern";
    public static final String KEEPERS_HATCH = "Aetherhaven_Museum_Keepers_Hatch";
    public static final String RELEASE_GATE = "Aetherhaven_Museum_Release_Gate";
    public static final String RESIDENT_BOARD = "Aetherhaven_Museum_Resident_Board";
    public static final String CATCH_BOARD = "Aetherhaven_Museum_Catch_Board";
    public static final String HOIST_WINCH = "Aetherhaven_Museum_Hoist_Winch";
    public static final String STRAND_TRAY = "Aetherhaven_Museum_Strand_Tray";
    public static final String TANK_GLASS = "Aetherhaven_Museum_Tank_Glass";
    public static final String PEN_GLASS = "Aetherhaven_Museum_Pen_Glass";
    public static final String TANK_LAMP = "Aetherhaven_Museum_Tank_Lamp";
    public static final String SEAM_FRAME = "Aetherhaven_Museum_Seam_Frame";
    public static final String LAPIDARY_TRAY = "Aetherhaven_Museum_Lapidary_Tray";
    public static final String GEODE_CRADLE = "Aetherhaven_Museum_Geode_Cradle";
    public static final String PLANTER_BED = "Aetherhaven_Museum_Planter_Bed";
    public static final String HARVEST_TRUG = "Aetherhaven_Museum_Harvest_Trug";
    public static final String HIDE_FRAME = "Aetherhaven_Museum_Hide_Frame";
    public static final String SHADOW_BOX = "Aetherhaven_Museum_Shadow_Box";
    public static final String BELL_JAR = "Aetherhaven_Museum_Bell_Jar";
    public static final String FIND_SQUARE = "Aetherhaven_Museum_Find_Square";
    public static final String INGOT_MOULD = "Aetherhaven_Museum_Ingot_Mould";
    public static final String TOOL_BOARD = "Aetherhaven_Museum_Tool_Board";
    public static final String ANVIL = "Aetherhaven_Museum_Anvil";
    public static final String BOLT_RACK = "Aetherhaven_Museum_Bolt_Rack";
    public static final String FEAST_SETTING = "Aetherhaven_Museum_Feast_Setting";
    public static final String LARDER_DRESSER = "Aetherhaven_Museum_Larder_Dresser";
    /** p3-rooms: the Stillroom's potion rack (six bottle rests on two tiers). */
    public static final String APOTHECARY_RACK = "Aetherhaven_Museum_Apothecary_Rack";
    public static final String PRIZE_TABLE = "Aetherhaven_Museum_Prize_Table";
    public static final String KEEPSAKE_MANTEL = "Aetherhaven_Museum_Keepsake_Mantel";
    public static final String FOUNDERS_DESK = "Aetherhaven_Museum_Founders_Desk";
    public static final String FLOOR_ROUNDEL = "Aetherhaven_Museum_Floor_Roundel";
    public static final String SERIES_SHELF = "Aetherhaven_Museum_Series_Shelf";
    public static final String PICTURE_FRAME = "Aetherhaven_Museum_Picture_Frame";
    public static final String PACKING_CRATE = "Aetherhaven_Museum_Packing_Crate";
    public static final String PREP_DESK = "Aetherhaven_Museum_Prep_Desk";
    public static final String COUNT_PLAQUE = "Aetherhaven_Museum_Count_Plaque";
    public static final String DIRECTORY_STAND = "Aetherhaven_Museum_Directory_Stand";
    public static final String WING_SIGN = "Aetherhaven_Museum_Wing_Sign";
    public static final String SET_PLAQUE = "Aetherhaven_Museum_Set_Plaque";
    public static final String BAY_LAMP = "Aetherhaven_Museum_Bay_Lamp";

    private static final Map<String, MuseumFixtureKind> CORE = new LinkedHashMap<>();
    private static volatile Map<String, MuseumFixtureKind> current;

    static {
        // The 41 display fixtures of DESIGN 3.2 to 3.5, and the Stillroom's apothecary rack (p3-rooms).
        add(kind("figure_dais", FIGURE_DAIS, List.of(new int[] {0, 0, 0}), MuseumShows.FIGURE, 4).at(0, 0.5, 0));
        add(kind("tailor_form", TAILOR_FORM, List.of(new int[] {0, 0, 0}), MuseumShows.FIGURE, 4).at(0, 0.375, 0));
        add(kind("sword_hanger", SWORD_HANGER, List.of(new int[] {0, 0, 0}, new int[] {0, 1, 0}), MuseumShows.POSED, 1));
        add(kind("great_rest", GREAT_REST, List.of(new int[] {0, 0, 0}, new int[] {0, 1, 0}, new int[] {0, 2, 0}), MuseumShows.POSED, 1));
        add(kind("dagger_brackets", DAGGER_BRACKETS, List.of(new int[] {0, 0, 0}, new int[] {0, 1, 0}), MuseumShows.POSED, 1));
        add(kind("haft_cradle", HAFT_CRADLE, List.of(new int[] {0, 0, 0}, new int[] {0, 1, 0}), MuseumShows.POSED, 1));
        add(kind("bow_pegs", BOW_PEGS, List.of(new int[] {0, 0, 0}, new int[] {0, 1, 0}), MuseumShows.POSED, 1));
        add(kind("shield_boss", SHIELD_BOSS, List.of(new int[] {0, 0, 0}), MuseumShows.POSED, 1));
        add(kind("pole_rest", POLE_REST, List.of(new int[] {0, 0, 0}, new int[] {0, 1, 0}, new int[] {0, 2, 0}), MuseumShows.POSED, 1));
        add(kind("crossbow_cradle", CROSSBOW_CRADLE, List.of(new int[] {0, 0, 0}), MuseumShows.POSED, 1));
        add(kind("pell", PELL, List.of(new int[] {0, 0, 0}, new int[] {0, 1, 0}), MuseumShows.POSED, 1));
        add(kind("arms_trophy", ARMS_TROPHY, List.of(new int[] {0, 0, 0}, new int[] {1, 0, 0}, new int[] {2, 0, 0}, new int[] {0, 1, 0}, new int[] {1, 1, 0}, new int[] {2, 1, 0},
            new int[] {0, 2, 0}, new int[] {1, 2, 0}, new int[] {2, 2, 0}), MuseumShows.POSED, 3));
        add(kind("book_lectern", BOOK_LECTERN, List.of(new int[] {0, 0, 0}, new int[] {0, 1, 0}), MuseumShows.POSED, 1));
        add(kind("keepers_hatch", KEEPERS_HATCH, List.of(new int[] {0, 0, 0}), MuseumShows.HABITAT, 1).state("empty", KEEPERS_HATCH).state("open", "Aetherhaven_Museum_Keepers_Hatch_Open"));
        add(kind("release_gate", RELEASE_GATE, List.of(new int[] {0, 0, 0}, new int[] {0, 1, 0}), MuseumShows.HABITAT, 1).state("empty", RELEASE_GATE).state("open", "Aetherhaven_Museum_Release_Gate_Open"));
        add(kind("resident_board", RESIDENT_BOARD, List.of(new int[] {0, 0, 0}, new int[] {0, 1, 0}), MuseumShows.STAGE, 1).state("empty", RESIDENT_BOARD).state("1", "Aetherhaven_Museum_Resident_Board_1").state("2", "Aetherhaven_Museum_Resident_Board_2").state("3", "Aetherhaven_Museum_Resident_Board_3").state("4", "Aetherhaven_Museum_Resident_Board_4"));
        add(kind("catch_board", CATCH_BOARD, List.of(new int[] {0, 0, 0}, new int[] {1, 0, 0}, new int[] {2, 0, 0}), MuseumShows.SPECIMEN, 1));
        add(kind("hoist_winch", HOIST_WINCH, List.of(new int[] {0, 0, 0}), MuseumShows.SPECIMEN, 1));
        add(kind("strand_tray", STRAND_TRAY, List.of(new int[] {0, 0, 0}, new int[] {1, 0, 0}), MuseumShows.ITEM, 6));
        add(kind("seam_frame", SEAM_FRAME, List.of(new int[] {0, 0, 0}), MuseumShows.BLOCK, 1).state("empty", SEAM_FRAME).state("full", "Aetherhaven_Museum_Seam_Frame_Lit"));
        add(kind("lapidary_tray", LAPIDARY_TRAY, List.of(new int[] {0, 0, 0}, new int[] {1, 0, 0}), MuseumShows.ITEM, 7));
        add(kind("geode_cradle", GEODE_CRADLE, List.of(new int[] {0, 0, 0}), MuseumShows.BLOCK, 1));
        add(kind("planter_bed", PLANTER_BED, List.of(new int[] {0, 0, 0}), MuseumShows.BLOCK, 1));
        add(kind("harvest_trug", HARVEST_TRUG, List.of(new int[] {0, 0, 0}), MuseumShows.ITEM, 1));
        add(kind("hide_frame", HIDE_FRAME, List.of(new int[] {0, 0, 0}, new int[] {0, 1, 0}), MuseumShows.STAGE, 1));
        add(kind("shadow_box", SHADOW_BOX, List.of(new int[] {0, 0, 0}), MuseumShows.ITEM, 1));
        add(kind("bell_jar", BELL_JAR, List.of(new int[] {0, 0, 0}), MuseumShows.ITEM, 1));
        add(kind("find_square", FIND_SQUARE, List.of(new int[] {0, 0, 0}), MuseumShows.BLOCK, 1).state("empty", FIND_SQUARE).state("full", "Aetherhaven_Museum_Find_Square_Flagged"));
        add(kind("ingot_mould", INGOT_MOULD, List.of(new int[] {0, 0, 0}), MuseumShows.ITEM, 1));
        add(kind("tool_board", TOOL_BOARD, List.of(new int[] {0, 0, 0}, new int[] {1, 0, 0}, new int[] {0, 1, 0}, new int[] {1, 1, 0}), MuseumShows.POSED, 2));
        add(kind("anvil", ANVIL, List.of(new int[] {0, 0, 0}), MuseumShows.POSED, 1));
        add(kind("bolt_rack", BOLT_RACK, List.of(new int[] {0, 0, 0}, new int[] {1, 0, 0}, new int[] {0, 1, 0}, new int[] {1, 1, 0}), MuseumShows.ITEM, 5));
        add(kind("feast_setting", FEAST_SETTING, List.of(new int[] {0, 0, 0}), MuseumShows.ITEM, 1).state("empty", FEAST_SETTING).state("full", "Aetherhaven_Museum_Feast_Setting_Served"));
        add(kind("larder_dresser", LARDER_DRESSER, List.of(new int[] {0, 0, 0}, new int[] {1, 0, 0}, new int[] {0, 1, 0}, new int[] {1, 1, 0}), MuseumShows.ITEM, 4));
        add(kind("apothecary_rack", APOTHECARY_RACK, List.of(new int[] {0, 0, 0}, new int[] {1, 0, 0}, new int[] {0, 1, 0}, new int[] {1, 1, 0}), MuseumShows.ITEM, 6));
        add(kind("prize_table", PRIZE_TABLE, List.of(new int[] {0, 0, 0}, new int[] {1, 0, 0}), MuseumShows.POSED, 2));
        add(kind("harvest_table", "Aetherhaven_Museum_Harvest_Table",
            List.of(new int[] {0, 0, 0}, new int[] {-1, 0, 0}, new int[] {1, 0, 0}), MuseumShows.POSED, 2));
        add(kind("keepsake_mantel", KEEPSAKE_MANTEL, List.of(new int[] {0, 0, 0}, new int[] {1, 0, 0}, new int[] {0, 1, 0},
            new int[] {1, 1, 0}, new int[] {-1, 0, 0}, new int[] {-1, 1, 0}), MuseumShows.ITEM, 7));
        add(kind("founders_desk", FOUNDERS_DESK, List.of(new int[] {0, 0, 0}, new int[] {1, 0, 0}, new int[] {0, 1, 0}, new int[] {1, 1, 0}), MuseumShows.ITEM, 3));
        add(kind("floor_roundel", FLOOR_ROUNDEL, List.of(new int[] {0, 0, 0}), MuseumShows.BLOCK, 1));
        add(kind("series_shelf", SERIES_SHELF, List.of(new int[] {0, 0, 0}, new int[] {1, 0, 0}), MuseumShows.STAGE, 6).state("empty", SERIES_SHELF).state("1", "Aetherhaven_Museum_Series_Shelf_1").state("2", "Aetherhaven_Museum_Series_Shelf_2").state("3", "Aetherhaven_Museum_Series_Shelf_3").state("4", "Aetherhaven_Museum_Series_Shelf_4").state("5", "Aetherhaven_Museum_Series_Shelf_5").state("6", "Aetherhaven_Museum_Series_Shelf_6"));
        add(kind("picture_frame", PICTURE_FRAME, List.of(new int[] {0, 0, 0}, new int[] {1, 0, 0}, new int[] {0, 1, 0}, new int[] {1, 1, 0}), MuseumShows.BLOCK, 1).state("empty", PICTURE_FRAME).state("full", "Aetherhaven_Museum_Picture_Frame_Lit"));
        add(kind("packing_crate", PACKING_CRATE, List.of(new int[] {0, 0, 0}), MuseumShows.ITEM, 1));
        // The first museum's kinds stay as legacy readers so an older pack room still loads; no core room uses them.
        add(kind("plinth", "Aetherhaven_Museum_Plinth", List.of(new int[] {0, 0, 0}), MuseumShows.ITEM, 1));
        add(kind("case", "Aetherhaven_Museum_Display_Case", List.of(new int[] {0, 0, 0}, new int[] {0, 1, 0}), MuseumShows.ITEM, 1));
        add(kind("wall", "Aetherhaven_Museum_Wall_Mount", List.of(new int[] {0, 0, 0}), MuseumShows.ITEM, 1));
        add(kind("tank", "Aetherhaven_Museum_Vivarium_Tank", List.of(new int[] {0, 0, 0}), MuseumShows.CREATURE, 1));
        add(kind("shelf", "Aetherhaven_Museum_Trophy_Shelf", List.of(new int[] {0, 0, 0}, new int[] {1, 0, 0}, new int[] {0, 1, 0}, new int[] {1, 1, 0}), MuseumShows.ITEM, 1));
        current = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(CORE));
    }

    private MuseumFixtureKinds() {}

    /** A mutable kind while the table above is built. */
    private static final class Draft {
        final String kind;
        final String block;
        final List<int[]> cells;
        final String show;
        final int seats;
        final Map<String, String> states = new LinkedHashMap<>();
        double[] point;

        Draft(String kind, String block, List<int[]> cells, String show, int seats) {
            this.kind = kind;
            this.block = block;
            this.cells = cells;
            this.show = show;
            this.seats = seats;
        }

        Draft state(String key, String blockId) {
            states.put(key, blockId);
            return this;
        }

        /** Every seat of the kind at this one point {right, up, front} (the figure's dais top). */
        Draft at(double right, double up, double front) {
            point = new double[] {right, up, front};
            return this;
        }
    }

    private static Draft kind(String kind, String block, List<int[]> cells, String show, int seats) {
        return new Draft(kind, block, cells, show, seats);
    }

    private static void add(Draft draft) {
        MuseumFixtureKind plain = MuseumFixtureKind.of(draft.kind, draft.block, draft.cells, draft.show, draft.seats);
        List<MuseumFixtureKind.Seat> seats = plain.seats();
        if (draft.point != null) {
            seats = new ArrayList<>();
            for (int index = 0; index < Math.max(1, draft.seats); index++) {
                seats.add(new MuseumFixtureKind.Seat(draft.point));
            }
        }
        CORE.put(draft.kind, new MuseumFixtureKind(plain.schema(), plain.kind(), plain.block(), plain.cells(), plain.show(), plain.fallbackShow(),
            seats, plain.fallbackSeats(), plain.pose(), plain.poseByFamily(), draft.states, plain.statesByItem(), plain.fallbackKind(),
            plain.accepts(), plain.sound()));
    }

    /** The kind with this id, or null. */
    @Nullable
    public static MuseumFixtureKind of(@Nullable String kind) {
        return kind == null ? null : current.get(kind);
    }

    /** Every kind, the core's first. */
    @Nonnull
    public static Collection<MuseumFixtureKind> all() {
        return new ArrayList<>(current.values());
    }

    /** The kind whose empty block or any of whose state blocks this is, or null. */
    @Nullable
    public static MuseumFixtureKind byBlock(@Nullable String blockId) {
        if (blockId != null) {
            for (MuseumFixtureKind kind : current.values()) {
                if (kind.blocks().contains(blockId)) {
                    return kind;
                }
            }
        }
        return null;
    }

    /** Whether {@code posed} kinds are shown posed: the server setting {@link #SETTING_POSED}, read through MuseumSettings. */
    public static boolean posedFixtures() {
        return MuseumSettings.posedFixtures();
    }

    /**
     * Called once from MuseumBootstrap.register during plugin setup. m2-mounts: register any system, component or
     * codec the mounts, the donations and the four block and item shows need here. Empty in B0.
     */
    static void register(@Nonnull com.hexvane.aetherhaven.AetherhavenPlugin core, @Nonnull com.hypixel.hytale.server.core.plugin.JavaPlugin host) {
        // The mounts' own in-server check (the slice check itself is added by the Bootstrap).
        com.hexvane.aetherhaven.command.AetherhavenTestCommand.addFeatureCheck(new MuseumSliceCheck.Mounts());
        com.hexvane.aetherhaven.command.AetherhavenTestCommand.addFeatureCheck(new MuseumSliceCheck.MountsAfter());
    }

    private static final com.hypixel.hytale.logger.HytaleLogger LOG = com.hypixel.hytale.logger.HytaleLogger.forEnclosingClass();
    /** Where each kind that came from a file was read, by kind id. Kinds that are only constants are not in it. */
    private static volatile Map<String, String> sources = Map.of();

    /** The file a kind was read from (a jar path or a pack file), or null when it is only the Java constant. */
    @Nullable
    public static String sourceOf(@Nullable String kind) {
        return kind == null ? null : sources.get(kind);
    }

    /**
     * Runs on every asset catalog reload (called from MuseumBootstrap.reloadCatalogs). Reads
     * {@code Server/Aetherhaven/Museum/Fixtures/*.json} of the jar, then of every pack, over the constants (proof P4).
     *
     * <p>Rules: the first file read for a kind id wins (the jar comes first, so a pack can add kinds and can never
     * replace a core file); a file's missing parts are taken from the constant of the same id when there is one; a
     * file with a schema above 1, without a kind or a block, or with a way of showing that is not one of the eight
     * is left out with one log line.
     */
    public static void reload(@Nonnull ClassLoader loader) {
        Map<String, MuseumFixtureKind> next = new LinkedHashMap<>(CORE);
        Map<String, String> from = new LinkedHashMap<>();
        for (String path : com.hexvane.aetherhaven.asset.ClasspathResourceScanner.listJsonFiles(loader, PATH + "/")) {
            try (java.io.InputStream in = loader.getResourceAsStream(path)) {
                if (in != null) {
                    merge(next, from, new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8), path);
                }
            } catch (Exception unreadable) {
                LOG.atWarning().withCause(unreadable).log("Museum: fixture kind %s could not be read; left out", path);
            }
        }
        for (var file : com.hexvane.aetherhaven.asset.AetherhavenPackAssetScanner.listJsonFilesUnderAllPacks(PATH)) {
            String source = file.packName() + ":" + file.absolutePath().getFileName();
            try (java.io.Reader in = java.nio.file.Files.newBufferedReader(file.absolutePath(), java.nio.charset.StandardCharsets.UTF_8)) {
                merge(next, from, in, source);
            } catch (Exception unreadable) {
                LOG.atWarning().withCause(unreadable).log("Museum: fixture kind %s could not be read; left out", source);
            }
        }
        current = java.util.Collections.unmodifiableMap(next);
        sources = Map.copyOf(from);
    }

    private static void merge(Map<String, MuseumFixtureKind> into, Map<String, String> from, java.io.Reader in, String source) {
        MuseumFixtureKind kind = parse(in, source);
        if (kind == null) {
            return;
        }
        // This mod's jar is on the classpath and is also a registered pack: its files are seen twice. First wins.
        if (from.containsKey(kind.kind())) {
            String first = from.get(kind.kind());
            if (!first.endsWith(kind.kind() + ".json") || !source.endsWith(kind.kind() + ".json")) {
                LOG.atInfo().log("Museum: fixture kind %s of %s is already read from %s; left out", kind.kind(), source, first);
            }
            return;
        }
        into.put(kind.kind(), kind);
        from.put(kind.kind(), source);
    }

    /**
     * One {@code Fixtures/<kind>.json}, read by hand so every part may be missing and nothing depends on how a JSON
     * library treats records. Null (with one log line) when the file must be left out.
     */
    @Nullable
    static MuseumFixtureKind parse(@Nonnull java.io.Reader in, @Nonnull String source) {
        com.google.gson.JsonElement root = com.google.gson.JsonParser.parseReader(in);
        if (root == null || !root.isJsonObject()) {
            LOG.atWarning().log("Museum: %s is not a fixture kind; left out", source);
            return null;
        }
        com.google.gson.JsonObject json = root.getAsJsonObject();
        int schema = json.has("schema") && json.get("schema").isJsonPrimitive() ? json.get("schema").getAsInt() : 1;
        if (schema > MuseumPlanGenerator.SCHEMA) {
            LOG.atWarning().log("Museum: %s is schema %s, this Aetherhaven reads up to %s; left out", source, schema, MuseumPlanGenerator.SCHEMA);
            return null;
        }
        String id = text(json, "kind");
        MuseumFixtureKind base = id == null ? null : CORE.get(id);
        String block = text(json, "block");
        String show = text(json, "show");
        if (id == null || (block == null && base == null)) {
            LOG.atWarning().log("Museum: fixture kind %s has no kind or no block; left out", source);
            return null;
        }
        if (show != null && !MuseumShows.known(show)) {
            LOG.atWarning().log("Museum: fixture kind %s shows by '%s', which is not one of %s; left out", source, show, MuseumShows.WORDS);
            return null;
        }
        String fallbackShow = text(json, "fallbackShow");
        if (fallbackShow != null && !MuseumShows.known(fallbackShow)) {
            LOG.atWarning().log("Museum: fixture kind %s falls back to '%s', which is not one of %s; left out", source, fallbackShow, MuseumShows.WORDS);
            return null;
        }
        List<int[]> cells = new ArrayList<>();
        if (json.has("cells") && json.get("cells").isJsonArray()) {
            for (com.google.gson.JsonElement cell : json.getAsJsonArray("cells")) {
                double[] read = numbers(cell);
                if (read != null) {
                    cells.add(new int[] {(int) Math.round(read[0]), (int) Math.round(read[1]), (int) Math.round(read[2])});
                }
            }
        }
        List<MuseumFixtureKind.Seat> seats = seats(json, "seats");
        List<MuseumFixtureKind.Seat> fallbackSeats = seats(json, "fallbackSeats");
        Map<String, MuseumFixtureKind.Pose> poseByFamily = new LinkedHashMap<>();
        if (json.has("poseByFamily") && json.get("poseByFamily").isJsonObject()) {
            for (Map.Entry<String, com.google.gson.JsonElement> entry : json.getAsJsonObject("poseByFamily").entrySet()) {
                MuseumFixtureKind.Pose pose = pose(entry.getValue());
                if (pose != null) {
                    poseByFamily.put(entry.getKey(), pose);
                }
            }
        }
        Map<String, String> states = strings(json, "states");
        Map<String, String> statesByItem = strings(json, "statesByItem");
        List<String> accepts = new ArrayList<>();
        if (json.has("accepts") && json.get("accepts").isJsonArray()) {
            for (com.google.gson.JsonElement pattern : json.getAsJsonArray("accepts")) {
                if (pattern.isJsonPrimitive() && !pattern.getAsString().isBlank()) {
                    accepts.add(pattern.getAsString().trim());
                }
            }
        }
        MuseumFixtureKind.Pose pose = json.has("pose") ? pose(json.get("pose")) : null;
        return new MuseumFixtureKind(
            schema,
            id,
            block != null ? block : base.block(),
            !cells.isEmpty() ? cells : base != null ? base.cells() : null,
            show != null ? show : base != null ? base.show() : null,
            fallbackShow != null ? fallbackShow : base != null ? base.fallbackShow() : null,
            !seats.isEmpty() ? seats : base != null ? base.seats() : null,
            !fallbackSeats.isEmpty() ? fallbackSeats : base != null ? base.fallbackSeats() : null,
            pose != null ? pose : base != null ? base.pose() : null,
            !poseByFamily.isEmpty() ? poseByFamily : base != null ? base.poseByFamily() : null,
            !states.isEmpty() ? states : base != null ? base.states() : null,
            !statesByItem.isEmpty() ? statesByItem : base != null ? base.statesByItem() : null,
            json.has("fallbackKind") ? text(json, "fallbackKind") : base != null ? base.fallbackKind() : null,
            !accepts.isEmpty() ? accepts : base != null ? base.accepts() : null,
            json.has("sound") ? text(json, "sound") : base != null ? base.sound() : null,
            json.has("burst") ? text(json, "burst") : base != null ? base.burst() : null);
    }

    @Nullable
    private static String text(com.google.gson.JsonObject json, String name) {
        com.google.gson.JsonElement value = json.get(name);
        return value == null || !value.isJsonPrimitive() || value.getAsString().isBlank() ? null : value.getAsString().trim();
    }

    @Nullable
    private static double[] numbers(@Nullable com.google.gson.JsonElement value) {
        if (value == null || !value.isJsonArray() || value.getAsJsonArray().size() != 3) {
            return null;
        }
        double[] read = new double[3];
        for (int index = 0; index < 3; index++) {
            com.google.gson.JsonElement number = value.getAsJsonArray().get(index);
            if (!number.isJsonPrimitive() || !number.getAsJsonPrimitive().isNumber()) {
                return null;
            }
            read[index] = number.getAsDouble();
        }
        return read;
    }

    private static List<MuseumFixtureKind.Seat> seats(com.google.gson.JsonObject json, String name) {
        List<MuseumFixtureKind.Seat> seats = new ArrayList<>();
        if (json.has(name) && json.get(name).isJsonArray()) {
            for (com.google.gson.JsonElement seat : json.getAsJsonArray(name)) {
                // { "point": [r, u, f] } as the design writes it, or the bare triple.
                double[] point = seat.isJsonObject() ? numbers(seat.getAsJsonObject().get("point")) : numbers(seat);
                // hkmuseum: a seat may be reserved with "accepts" (item id patterns) and "acceptsTag(s)" (item tags).
                List<String> accepts = seat.isJsonObject() ? words(seat.getAsJsonObject(), "accepts") : List.of();
                List<String> tags = new ArrayList<>();
                if (seat.isJsonObject()) {
                    tags.addAll(words(seat.getAsJsonObject(), "acceptsTag"));
                    tags.addAll(words(seat.getAsJsonObject(), "acceptsTags"));
                }
                seats.add(new MuseumFixtureKind.Seat(point, accepts, tags));
            }
        }
        return seats;
    }

    /** A string or an array of strings, trimmed, blanks dropped; empty when missing. */
    private static List<String> words(com.google.gson.JsonObject json, String name) {
        List<String> read = new ArrayList<>();
        com.google.gson.JsonElement value = json.get(name);
        if (value == null) {
            return read;
        }
        Iterable<com.google.gson.JsonElement> all = value.isJsonArray() ? value.getAsJsonArray() : List.of(value);
        for (com.google.gson.JsonElement one : all) {
            if (one.isJsonPrimitive() && !one.getAsString().isBlank()) {
                read.add(one.getAsString().trim());
            }
        }
        return read;
    }

    @Nullable
    private static MuseumFixtureKind.Pose pose(@Nullable com.google.gson.JsonElement value) {
        if (value == null || !value.isJsonObject()) {
            return null;
        }
        com.google.gson.JsonObject json = value.getAsJsonObject();
        return new MuseumFixtureKind.Pose(number(json, "pitch"), number(json, "yaw"), number(json, "roll"), number(json, "scale"));
    }

    private static double number(com.google.gson.JsonObject json, String name) {
        com.google.gson.JsonElement value = json.get(name);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber() ? value.getAsDouble() : 0;
    }

    private static Map<String, String> strings(com.google.gson.JsonObject json, String name) {
        Map<String, String> read = new LinkedHashMap<>();
        if (json.has(name) && json.get(name).isJsonObject()) {
            for (Map.Entry<String, com.google.gson.JsonElement> entry : json.getAsJsonObject(name).entrySet()) {
                if (entry.getValue().isJsonPrimitive() && !entry.getValue().getAsString().isBlank()) {
                    read.put(entry.getKey(), entry.getValue().getAsString().trim());
                }
            }
        }
        return read;
    }
}
