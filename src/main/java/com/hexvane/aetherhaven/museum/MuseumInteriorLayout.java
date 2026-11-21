package com.hexvane.aetherhaven.museum;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hypixel.hytale.logger.HytaleLogger;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Where everything stands inside a town's Museum: the gallery modules to paste and one slot per exhibit. Read from
 * {@code Server/Aetherhaven/Museum/Interior/interior.json} and {@code slots_<wingId>.json}. Every cell kept here is a
 * world cell of the interior (the file's origin is already added). Pure data: nothing here touches a world.
 *
 * <p>When the files are missing a small stand-in is used (version 0, a bare floor with the relics in two rows), so
 * the Museum works before the real galleries are merged and rebuilds itself once they arrive with a newer version.
 */
public final class MuseumInteriorLayout {
    public static final String PATH = "Server/Aetherhaven/Museum/Interior";
    public static final String DEFAULT_TEMPLATE = "Aetherhaven_Museum";
    /** How far up a column a Use may land and still mean the display standing at the bottom of it. */
    static final int COLUMN_REACH = 2;
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static volatile ClassLoader source;
    private static volatile MuseumInteriorLayout current;

    /** A gallery module: a prefab pasted with its anchor at {@code x, y, z} (world cells of the interior). */
    public record Module(@Nonnull String id, @Nonnull String prefab, int x, int y, int z, @Nullable String wingId, int rotation) {
        /** An unturned module. */
        public Module(@Nonnull String id, @Nonnull String prefab, int x, int y, int z, @Nullable String wingId) {
            this(id, prefab, x, y, z, wingId, 0);
        }

        public Module {
            rotation = Math.floorMod(rotation, 4);
        }

        /** The turn the prefab is pasted with: {@code rotation} quarter turns (the cell rule is MuseumPlanGenerator.turnCell). */
        @Nonnull
        public com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation yaw() {
            return switch (rotation) {
                case 1 -> com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation.Ninety;
                case 2 -> com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation.OneEighty;
                case 3 -> com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation.TwoSeventy;
                default -> com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation.None;
            };
        }
    }

    /** The generation this layout was made from, or null for the fixed files and the stand-in. */
    @Nullable
    private MuseumPlanGenerator.Generated generated;

    /** True when this layout was assembled from room files: it is rebuilt when its signature changes. */
    public boolean generated() {
        return generated != null;
    }

    /** The identity of what a generated layout pastes, or null for a fixed layout. */
    @Nullable
    public String signature() {
        return generated == null ? null : generated.plan().signature();
    }

    /** m2-box6: the spine's origin in the interior world (the cells of spine.json are relative to it), or null for a fixed layout. */
    @Nullable
    public int[] origin() {
        return generated == null ? null : generated.spine().origin().clone();
    }

    /** The plan this layout was made from ({@code Plan.EMPTY} for a fixed layout). */
    @Nonnull
    public MuseumPlanGenerator.Plan plan() {
        return generated == null ? MuseumPlanGenerator.Plan.EMPTY : generated.plan();
    }

    /** A layout from a generated plan: the spine's fixed points, the plan's modules, the old-kit slots. */
    @Nonnull
    static MuseumInteriorLayout ofGenerated(@Nonnull MuseumPlanGenerator.Generated made) {
        MuseumPlanGenerator.Spine spine = made.spine();
        int[] o = spine.origin();
        MuseumInteriorLayout layout = new MuseumInteriorLayout(spine.layoutVersion(), spine.template(), made.modules(), made.legacySlots(),
            add(o, spine.arrival()), spine.arrivalYaw(), spine.exitDoor() == null ? null : add(o, spine.exitDoor()),
            spine.ledger() == null ? null : add(o, spine.ledger()), spine.crate() == null ? null : add(o, spine.crate()),
            spine.fossil() == null ? null : add(o, spine.fossil()), false);
        layout.generated = made;
        return layout;
    }

    /** One exhibit's place. {@code x, y, z} is the cell of the display block itself. */
    public record Slot(
        @Nonnull String wingId, @Nonnull String itemId, int x, int y, int z, @Nonnull String kind, @Nonnull String facing,
        double scale, double turnDegrees, double lift
    ) {
        /** A slot with the defaults of its kind: no own scale, turn or lift. */
        public Slot(@Nonnull String wingId, @Nonnull String itemId, int x, int y, int z, @Nonnull String kind, @Nonnull String facing) {
            this(wingId, itemId, x, y, z, kind, facing, 0, 0, 0);
        }

        /** The way the furniture's front looks, as {dx, dz}: south +Z, north -Z, east +X, west -X. */
        @Nonnull
        int[] front() {
            return switch (facing) {
                case "north" -> new int[] {0, -1};
                case "east" -> new int[] {1, 0};
                case "west" -> new int[] {-1, 0};
                default -> new int[] {0, 1};
            };
        }

        /** The right-hand side of someone looking at the furniture's front, as {dx, dz}: the model's +X turned with it. */
        @Nonnull
        int[] right() {
            return switch (facing) {
                case "north" -> new int[] {-1, 0};
                case "east" -> new int[] {0, -1};
                case "west" -> new int[] {0, 1};
                default -> new int[] {1, 0};
            };
        }

        /**
         * Where the exhibit sits in the furniture's own model space, in blocks from the floor centre of the main
         * cell: {right, up, front}. From the art notes: plinth top, the case's velvet deck, the wall mount's pegs
         * (pushed back between the felt and the peg tips), the tank's sand, the shelf's middle tier.
         */
        @Nonnull
        static double[] localPoint(@Nonnull String kind) {
            return switch (kind) {
                case "plinth" -> new double[] {0, 0.875, 0};
                case "case" -> new double[] {0, 1.0, 0};
                case "wall" -> new double[] {0, 0.65, -0.33};
                case "tank" -> new double[] {0, 0.28, 0};
                case "shelf" -> new double[] {0.5, 0.844, -0.31};
                default -> new double[] {0, 1.0, 0};
            };
        }

        /** Where the exhibit stands: the main cell's floor centre plus the furniture's own exhibit point, turned with it. */
        public double pointX() {
            double[] local = localPoint(kind);
            return x + 0.5 + local[0] * right()[0] + local[2] * front()[0];
        }

        public double pointY() {
            return y + localPoint(kind)[1] + lift;
        }

        public double pointZ() {
            double[] local = localPoint(kind);
            return z + 0.5 + local[0] * right()[1] + local[2] * front()[1];
        }

        /**
         * Yaw of the exhibit in radians, so its front looks the way the furniture's does (out into the room), plus the
         * slot's own turn. The same rule as the goods on a shop counter: the block's yaw plus half a turn, because an
         * entity at yaw 0 looks north.
         */
        public float yawRadians() {
            double base = switch (facing) {
                case "west" -> Math.PI / 2;
                case "south" -> Math.PI;
                case "east" -> Math.PI * 1.5;
                default -> 0;
            };
            return (float) (base + Math.toRadians(turnDegrees));
        }

        /** How large the exhibit is drawn: the slot's own scale, else the default of its kind of furniture. */
        public float displayScale() {
            if (scale > 0) {
                return (float) scale;
            }
            return switch (kind) {
                case "case" -> 0.75f;
                case "wall" -> 0.9f;
                case "tank" -> 0.6f;
                case "shelf" -> 0.7f;
                default -> 1f;
            };
        }

        /** Every cell the furniture fills, the main cell first: a case is two tall, a shelf two wide and two tall. */
        @Nonnull
        public List<int[]> cells() {
            List<int[]> cells = new ArrayList<>();
            cells.add(new int[] {x, y, z});
            if ("case".equals(kind)) {
                cells.add(new int[] {x, y + 1, z});
            } else if ("shelf".equals(kind)) {
                int[] right = right();
                cells.add(new int[] {x + right[0], y, z + right[1]});
                cells.add(new int[] {x, y + 1, z});
                cells.add(new int[] {x + right[0], y + 1, z + right[1]});
            }
            return cells;
        }

        /** Whether this cell is one the furniture fills. */
        public boolean fills(int cx, int cy, int cz) {
            for (int[] cell : cells()) {
                if (cell[0] == cx && cell[1] == cy && cell[2] == cz) {
                    return true;
                }
            }
            return false;
        }

        /** Whether a point lies inside the box of the furniture's own cells (edges included). */
        public boolean holds(double px, double py, double pz) {
            int minX = x, minY = y, minZ = z, maxX = x, maxY = y, maxZ = z;
            for (int[] cell : cells()) {
                minX = Math.min(minX, cell[0]);
                minY = Math.min(minY, cell[1]);
                minZ = Math.min(minZ, cell[2]);
                maxX = Math.max(maxX, cell[0]);
                maxY = Math.max(maxY, cell[1]);
                maxZ = Math.max(maxZ, cell[2]);
            }
            return px >= minX && px <= maxX + 1 && py >= minY && py <= maxY + 1 && pz >= minZ && pz <= maxZ + 1;
        }

        @Nonnull
        public String key() {
            return wingId + ":" + itemId;
        }
    }

    private final int layoutVersion;
    private final String template;
    private final List<Module> modules;
    private final List<Slot> slots;
    private final int[] arrival;
    private final float arrivalYawDegrees;
    @Nullable
    private final int[] exitDoor;
    @Nullable
    private final int[] ledger;
    @Nullable
    private final int[] donationCrate;
    @Nullable
    private final int[] fossilDais;
    private final boolean standIn;

    private MuseumInteriorLayout(
        int layoutVersion, String template, List<Module> modules, List<Slot> slots, int[] arrival, float arrivalYawDegrees,
        @Nullable int[] exitDoor, @Nullable int[] ledger, @Nullable int[] donationCrate, @Nullable int[] fossilDais, boolean standIn
    ) {
        this.layoutVersion = layoutVersion;
        this.template = template;
        this.modules = List.copyOf(modules);
        this.slots = List.copyOf(slots);
        this.arrival = arrival;
        this.arrivalYawDegrees = arrivalYawDegrees;
        this.exitDoor = exitDoor;
        this.ledger = ledger;
        this.donationCrate = donationCrate;
        this.fossilDais = fossilDais;
        this.standIn = standIn;
    }

    /** Exhibit heights above the display block's floor, from the art notes (art_m-art-display.md, art_m-art-life.md). */
    static double heightOf(@Nonnull String kind) {
        return Slot.localPoint(kind)[1];
    }

    public int layoutVersion() {
        return layoutVersion;
    }

    @Nonnull
    public String template() {
        return template;
    }

    @Nonnull
    public List<Module> modules() {
        return modules;
    }

    @Nonnull
    public List<Slot> slots() {
        return slots;
    }

    /** The cell a visitor arrives on, as {x, y, z}. */
    @Nonnull
    public int[] arrival() {
        return arrival.clone();
    }

    public float arrivalYawDegrees() {
        return arrivalYawDegrees;
    }

    @Nullable
    public int[] exitDoor() {
        return exitDoor == null ? null : exitDoor.clone();
    }

    @Nullable
    public int[] ledger() {
        return ledger == null ? null : ledger.clone();
    }

    @Nullable
    public int[] donationCrate() {
        return donationCrate == null ? null : donationCrate.clone();
    }

    @Nullable
    public int[] fossilDais() {
        return fossilDais == null ? null : fossilDais.clone();
    }

    /** True for the built-in layout used while the gallery files are not in the pack. */
    public boolean standIn() {
        return standIn;
    }

    /**
     * The slot a used block belongs to: the display block's own cell first, then a display standing lower in the same
     * column (tall furniture is used on its upper cell). Null when the block is no display.
     */
    @Nullable
    public Slot slotAt(int x, int y, int z) {
        Slot below = null;
        // Any cell the furniture fills means that furniture: the top of a case, any of a shelf's four cells.
        for (Slot slot : slots) {
            if (slot.fills(x, y, z)) {
                return slot;
            }
        }
        for (Slot slot : slots) {
            if (slot.x() != x || slot.z() != z) {
                continue;
            }
            if (slot.y() == y) {
                return slot;
            }
            if (y > slot.y() && y - slot.y() <= COLUMN_REACH && (below == null || slot.y() > below.y())) {
                below = slot;
            }
        }
        return below;
    }

    @Nullable
    public Slot slotFor(@Nonnull String wingId, @Nonnull String itemId) {
        for (Slot slot : slots) {
            if (slot.wingId().equals(wingId) && slot.itemId().equals(itemId)) {
                return slot;
            }
        }
        return null;
    }

    /** Every wing id that has at least one slot, in file order. */
    @Nonnull
    public Set<String> wingIds() {
        Set<String> ids = new LinkedHashSet<>();
        for (Slot slot : slots) {
            ids.add(slot.wingId());
        }
        return ids;
    }

    // ---------------------------------------------------------------------------------------------------- reading

    /** Remembers where to read from. The files are read on first use, when the wings are known too. */
    public static void reload(@Nonnull ClassLoader loader) {
        source = loader;
        current = null;
    }

    /** The layout this server uses: the pack's files when present, else the stand-in. */
    @Nonnull
    public static MuseumInteriorLayout current() {
        // Room files in any pack make the Museum a generated plan (Museum 2). A plan made before the game's items
        // were loaded is not checked and is never kept: the next call makes it again.
        MuseumInteriorLayout layout = current;
        try {
            MuseumPlanGenerator.Generated made = MuseumPlanGenerator.generated();
            if (made != null) {
                if (layout != null && layout.generated == made) {
                    return layout;
                }
                MuseumInteriorLayout fresh = ofGenerated(made);
                if (made.checked()) {
                    current = fresh;
                    lastGood = fresh;
                }
                return fresh;
            }
        } catch (RuntimeException e) {
            LOG.atWarning().withCause(e).log("Museum interior: the plan could not be generated, the fixed layout is used");
        }
        if (layout != null && layout.generated == null) {
            return layout;
        }
        layout = null;
        ClassLoader loader = source == null ? MuseumInteriorLayout.class.getClassLoader() : source;
        List<String> wingIds = new ArrayList<>();
        List<String> relics = new ArrayList<>();
        for (MuseumWing wing : MuseumCatalog.written()) {
            wingIds.add(wing.id());
            if ("relics".equals(wing.id())) {
                for (MuseumWing.Exhibit exhibit : wing.exhibits()) {
                    relics.add(exhibit.itemId());
                }
            }
        }
        // Slot files other packs ship for their own wings, by file name. This jar's own files win.
        java.util.Map<String, java.nio.file.Path> packFiles = new java.util.HashMap<>();
        try {
            for (var file : com.hexvane.aetherhaven.asset.AetherhavenPackAssetScanner.listJsonFilesUnderAllPacks(PATH)) {
                packFiles.putIfAbsent(file.absolutePath().getFileName().toString(), file.absolutePath());
            }
        } catch (RuntimeException e) {
            LOG.atInfo().log("Museum interior: the packs could not be listed for slot files (%s)", e.toString());
        }
        try (Reader interior = open(loader, PATH + "/interior.json")) {
            if (interior == null) {
                layout = standIn(relics);
                LOG.atInfo().log("Museum interior: no interior.json in the pack, using the stand-in layout with %s slots", layout.slots().size());
            } else {
                layout = parse(interior, wingIds, wingId -> {
                    Reader own = open(loader, PATH + "/slots_" + wingId + ".json");
                    java.nio.file.Path other = own == null ? packFiles.get("slots_" + wingId + ".json") : null;
                    try {
                        return own != null || other == null ? own : java.nio.file.Files.newBufferedReader(other, StandardCharsets.UTF_8);
                    } catch (java.io.IOException e) {
                        LOG.atWarning().withCause(e).log("Museum interior: could not open %s", other);
                        return null;
                    }
                });
                LOG.atInfo().log("Museum interior: layout version %s, %s modules, %s slots", layout.layoutVersion(), layout.modules().size(), layout.slots().size());
            }
        } catch (Exception e) {
            // A broken interior.json must never swap a town's real galleries for the stand-in: keep the last layout
            // that was read on this server when there is one.
            MuseumInteriorLayout kept = lastGood;
            if (kept != null) {
                LOG.atWarning().withCause(e).log("Museum interior: interior.json could not be read, keeping layout version %s read earlier", kept.layoutVersion());
                layout = kept;
            } else {
                LOG.atWarning().withCause(e).log("Museum interior: interior.json could not be read and no layout was read before, using the stand-in");
                layout = standIn(relics);
            }
        }
        if (!layout.standIn()) {
            lastGood = layout;
        }
        current = layout;
        return layout;
    }

    private static volatile MuseumInteriorLayout lastGood;

    @Nullable
    private static Reader open(@Nonnull ClassLoader loader, @Nonnull String path) {
        InputStream in = loader.getResourceAsStream(path);
        return in == null ? null : new InputStreamReader(in, StandardCharsets.UTF_8);
    }

    /**
     * Reads interior.json and the slot file of every wing named by a module or by {@code extraWingIds}.
     * {@code slotsFor} gives a reader for a wing's slot file, or null when there is none. Readers are closed here.
     */
    @Nonnull
    public static MuseumInteriorLayout parse(
        @Nonnull Reader interior, @Nonnull Collection<String> extraWingIds, @Nonnull Function<String, Reader> slotsFor
    ) throws java.io.IOException {
        JsonObject root = JsonParser.parseReader(interior).getAsJsonObject();
        int[] origin = cell(root.get("origin"), new int[] {0, 128, 0});
        List<Module> modules = new ArrayList<>();
        Set<String> wingIds = new LinkedHashSet<>();
        if (root.has("modules")) {
            for (JsonElement element : root.getAsJsonArray("modules")) {
                JsonObject module = element.getAsJsonObject();
                int[] at = add(origin, cell(module.get("at"), new int[] {0, 0, 0}));
                String wingId = module.has("wingId") && !module.get("wingId").isJsonNull() ? module.get("wingId").getAsString() : null;
                modules.add(new Module(text(module, "id", "module"), text(module, "prefab", ""), at[0], at[1], at[2], wingId));
                if (wingId != null) {
                    wingIds.add(wingId);
                }
            }
        }
        wingIds.addAll(extraWingIds);
        List<Slot> slots = new ArrayList<>();
        // An exhibit has one place. A second slot for the same exhibit is left out, so nothing is ever shown twice.
        Set<String> seen = new LinkedHashSet<>();
        Set<String> usedCells = new LinkedHashSet<>();
        for (String wingId : wingIds) {
            // One bad file or one bad line costs that file or that line, never the whole Museum.
            try (Reader reader = slotsFor.apply(wingId)) {
                if (reader == null) {
                    continue;
                }
                JsonObject file = JsonParser.parseReader(reader).getAsJsonObject();
                String id = text(file, "wingId", wingId);
                if (!file.has("slots") || !file.get("slots").isJsonArray()) {
                    continue;
                }
                for (JsonElement element : file.getAsJsonArray("slots")) {
                    try {
                        JsonObject slot = element.getAsJsonObject();
                        String itemId = text(slot, "itemId", "");
                        if (itemId.isBlank() || !slot.has("cell") || seen.contains(id + ":" + itemId)) {
                            continue;
                        }
                        int[] at = add(origin, cell(slot.get("cell"), new int[] {0, 0, 0}));
                        Slot read = new Slot(id, itemId, at[0], at[1], at[2], text(slot, "kind", "plinth"), text(slot, "facing", "south"),
                            number(slot, "scale"), number(slot, "turn"), number(slot, "lift"));
                        // Every cell the furniture fills, not only its main cell: a case's top or a shelf's side
                        // shared with another display would send a Use on it to the wrong exhibit.
                        List<String> cellKeys = new ArrayList<>();
                        for (int[] c : read.cells()) {
                            cellKeys.add(c[0] + "," + c[1] + "," + c[2]);
                        }
                        if (cellKeys.stream().anyMatch(usedCells::contains)) {
                            LOG.atWarning().log("Museum interior: slot %s:%s shares a cell with another slot and is left out", id, itemId);
                            continue;
                        }
                        usedCells.addAll(cellKeys);
                        seen.add(id + ":" + itemId);
                        slots.add(read);
                    } catch (RuntimeException badSlot) {
                        LOG.atWarning().log("Museum interior: a slot of wing %s could not be read and is left out (%s)", id, badSlot.toString());
                    }
                }
            } catch (RuntimeException | java.io.IOException badFile) {
                LOG.atWarning().log("Museum interior: the slot file of wing %s could not be read and is left out (%s)", wingId, badFile.toString());
            }
        }
        int[] arrival = add(origin, new int[] {0, 0, 0});
        float yaw = 0f;
        if (root.has("arrival") && root.get("arrival").isJsonObject()) {
            JsonObject at = root.getAsJsonObject("arrival");
            arrival = add(origin, cell(at.get("cell"), new int[] {0, 0, 0}));
            yaw = at.has("yawDegrees") ? at.get("yawDegrees").getAsFloat() : 0f;
        }
        return new MuseumInteriorLayout(
            root.has("layoutVersion") ? root.get("layoutVersion").getAsInt() : 1,
            text(root, "template", DEFAULT_TEMPLATE),
            modules, slots, arrival, yaw,
            optional(root, "exitDoor", origin), optional(root, "ledger", origin),
            optional(root, "donationCrate", origin), optional(root, "fossilDais", origin), false);
    }

    /** The built-in layout: no modules, the relics on two rows of six, arrival where the template's spawn point is. */
    @Nonnull
    public static MuseumInteriorLayout standIn(@Nonnull List<String> relicItemIds) {
        List<Slot> slots = new ArrayList<>();
        // One slot per relic, whatever the caller's list repeats.
        List<String> relics = new ArrayList<>(new LinkedHashSet<>(relicItemIds));
        for (int index = 0; index < relics.size(); index++) {
            slots.add(new Slot("relics", relics.get(index), 3 + 2 * (index % 6), 128, 8 + 2 * (index / 6), "plinth", "south"));
        }
        return new MuseumInteriorLayout(0, DEFAULT_TEMPLATE, List.of(), slots, new int[] {8, 128, 5}, 0f, null, null, null, null, true);
    }

    @Nullable
    private static int[] optional(@Nonnull JsonObject root, @Nonnull String name, @Nonnull int[] origin) {
        return root.has(name) && root.get(name).isJsonArray() ? add(origin, cell(root.get(name), new int[] {0, 0, 0})) : null;
    }

    @Nonnull
    private static int[] cell(@Nullable JsonElement element, @Nonnull int[] fallback) {
        if (element == null || !element.isJsonArray()) {
            return fallback;
        }
        JsonArray array = element.getAsJsonArray();
        if (array.size() < 3) {
            return fallback;
        }
        return new int[] {(int) Math.floor(array.get(0).getAsDouble()), (int) Math.floor(array.get(1).getAsDouble()), (int) Math.floor(array.get(2).getAsDouble())};
    }

    @Nonnull
    private static int[] add(@Nonnull int[] a, @Nonnull int[] b) {
        return new int[] {a[0] + b[0], a[1] + b[1], a[2] + b[2]};
    }

    /** An optional number of a slot (scale, turn in degrees, lift in blocks); 0 when absent or not a number. */
    private static double number(@Nonnull JsonObject object, @Nonnull String name) {
        try {
            return object.has(name) && object.get(name).isJsonPrimitive() ? object.get(name).getAsDouble() : 0;
        } catch (RuntimeException notANumber) {
            return 0;
        }
    }

    @Nonnull
    private static String text(@Nonnull JsonObject object, @Nonnull String name, @Nonnull String fallback) {
        return object.has(name) && object.get(name).isJsonPrimitive() ? object.get(name).getAsString() : fallback;
    }
}
