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
    public record Module(@Nonnull String id, @Nonnull String prefab, int x, int y, int z, @Nullable String wingId) {}

    /** One exhibit's place. {@code x, y, z} is the cell of the display block itself. */
    public record Slot(@Nonnull String wingId, @Nonnull String itemId, int x, int y, int z, @Nonnull String kind, @Nonnull String facing) {
        /** Where the exhibit stands: the block's floor centre plus the height of that kind of furniture. */
        public double pointX() {
            return x + 0.5;
        }

        public double pointY() {
            return y + heightOf(kind);
        }

        public double pointZ() {
            return z + 0.5;
        }

        /** Yaw of the exhibit in radians, so it faces the way the furniture does. */
        public float yawRadians() {
            return switch (facing) {
                case "west" -> (float) (Math.PI / 2);
                case "north" -> (float) Math.PI;
                case "east" -> (float) (Math.PI * 1.5);
                default -> 0f;
            };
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
        return switch (kind) {
            case "plinth" -> 0.875;
            case "case" -> 1.0;
            case "wall" -> 0.60;
            case "tank" -> 0.28;
            default -> 1.0;
        };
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
        MuseumInteriorLayout layout = current;
        if (layout != null) {
            return layout;
        }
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
        try (Reader interior = open(loader, PATH + "/interior.json")) {
            if (interior == null) {
                layout = standIn(relics);
                LOG.atInfo().log("Museum interior: no interior.json in the pack, using the stand-in layout with %s slots", layout.slots().size());
            } else {
                layout = parse(interior, wingIds, wingId -> open(loader, PATH + "/slots_" + wingId + ".json"));
                LOG.atInfo().log("Museum interior: layout version %s, %s modules, %s slots", layout.layoutVersion(), layout.modules().size(), layout.slots().size());
            }
        } catch (Exception e) {
            LOG.atWarning().withCause(e).log("Museum interior: the layout files could not be read, using the stand-in");
            layout = standIn(relics);
        }
        current = layout;
        return layout;
    }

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
        for (String wingId : wingIds) {
            try (Reader reader = slotsFor.apply(wingId)) {
                if (reader == null) {
                    continue;
                }
                JsonObject file = JsonParser.parseReader(reader).getAsJsonObject();
                String id = text(file, "wingId", wingId);
                if (!file.has("slots")) {
                    continue;
                }
                for (JsonElement element : file.getAsJsonArray("slots")) {
                    JsonObject slot = element.getAsJsonObject();
                    String itemId = text(slot, "itemId", "");
                    if (itemId.isBlank() || !slot.has("cell") || !seen.add(id + ":" + itemId)) {
                        continue;
                    }
                    int[] at = add(origin, cell(slot.get("cell"), new int[] {0, 0, 0}));
                    slots.add(new Slot(id, itemId, at[0], at[1], at[2], text(slot, "kind", "plinth"), text(slot, "facing", "south")));
                }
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

    @Nonnull
    private static String text(@Nonnull JsonObject object, @Nonnull String name, @Nonnull String fallback) {
        return object.has(name) && object.get(name).isJsonPrimitive() ? object.get(name).getAsString() : fallback;
    }
}
