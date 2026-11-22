package com.hexvane.aetherhaven.museum;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hexvane.aetherhaven.asset.AetherhavenPackAssetScanner;
import com.hexvane.aetherhaven.asset.ClasspathResourceScanner;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Every wing the Museum shows, in display order. Wings come from this mod and from any other pack, and an exhibit
 * whose item does not exist on this server is left out, so a wing written for a feature that is not installed can
 * never break the Museum.
 */
public final class MuseumCatalog {
    public static final String PATH = "Server/Aetherhaven/Museum/Wings";
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static final Object LOCK = new Object();

    /** What the files say, before any item is looked up. Items may not be loaded yet when the files are read. */
    private static volatile List<MuseumWing> raw = List.of();
    @Nullable
    private static volatile MuseumCatalog resolved;

    private final List<MuseumWing> wings;
    private final List<String> skipped;

    public MuseumCatalog(@Nonnull Collection<MuseumWing> entries, @Nonnull Predicate<String> itemExists) {
        Map<String, MuseumWing> byId = new LinkedHashMap<>();
        for (MuseumWing wing : entries) {
            if (wing != null && !wing.id().isEmpty()) {
                byId.putIfAbsent(wing.id(), wing);
            }
        }
        List<MuseumWing> kept = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        for (MuseumWing wing : byId.values()) {
            List<MuseumWing.Exhibit> real = new ArrayList<>();
            for (MuseumWing.Exhibit exhibit : wing.exhibits()) {
                if (itemExists.test(exhibit.itemId())) {
                    real.add(exhibit);
                } else {
                    missing.add(wing.id() + ":" + exhibit.itemId());
                }
            }
            if (!real.isEmpty()) {
                kept.add(real.size() == wing.exhibits().size() ? wing : wing.resized(real));
            }
        }
        kept.sort(Comparator.comparingInt(MuseumWing::order).thenComparing(MuseumWing::id));
        wings = List.copyOf(kept);
        skipped = List.copyOf(missing);
    }

    @Nonnull
    public static MuseumCatalog empty() {
        return new MuseumCatalog(List.of(), id -> true);
    }

    @Nonnull
    public List<MuseumWing> wings() {
        return wings;
    }

    /** Exhibits left out because their item does not exist, as {@code wingId:itemId}. */
    @Nonnull
    public List<String> skipped() {
        return skipped;
    }

    @Nullable
    public MuseumWing wing(@Nullable String id) {
        if (id == null) {
            return null;
        }
        for (MuseumWing wing : wings) {
            if (wing.id().equals(id)) {
                return wing;
            }
        }
        return null;
    }

    public int totalExhibits() {
        int total = 0;
        for (MuseumWing wing : wings) {
            total += wing.exhibits().size();
        }
        return total;
    }

    /** Reads the wing files again. The items are looked up later, the first time the catalog is asked for. */
    public static void reload(@Nonnull ClassLoader loader) {
        List<String> lines = new ArrayList<>();
        List<MuseumWing> read = readAll(loader, lines);
        for (String line : lines) {
            LOG.atInfo().log("%s", line);
        }
        synchronized (LOCK) {
            raw = read;
            refusals = List.copyOf(lines);
            resolved = null;
        }
    }

    private static volatile List<String> refusals = List.of();
    private static volatile Set<String> coreWingIds = Set.of();

    /**
     * The ids of the wings this mod's own wing files define, as last assembled (m2-fix-packs). The plan seats their
     * homeless exhibits in the Receiving Room before any pack wing's, so a pack never moves a core seat there.
     */
    @Nonnull
    public static Set<String> coreWingIds() {
        return coreWingIds;
    }

    /** One line per wing, file or exhibit the last reload left out, as logged. For the checks and the pack author. */
    @Nonnull
    public static List<String> refusals() {
        return refusals;
    }

    /** The wings this server can really show. Call from the world thread, once the game's items are loaded. */
    @Nonnull
    public static MuseumCatalog current() {
        MuseumCatalog catalog = resolved;
        if (catalog != null) {
            return catalog;
        }
        synchronized (LOCK) {
            if (resolved != null) {
                return resolved;
            }
            MuseumCatalog built = new MuseumCatalog(raw, MuseumCatalog::itemExists);
            if (built.wings().isEmpty() && !raw.isEmpty()) {
                // The item list is not there yet. Answer for now and look again next time.
                return built;
            }
            for (String missing : built.skipped()) {
                LOG.atInfo().log("Museum exhibit left out, its item does not exist here: %s", missing);
            }
            resolved = built;
            return built;
        }
    }

    /** The wings as written, with nothing left out. For checks that compare the files with the game. */
    @Nonnull
    public static List<MuseumWing> written() {
        return raw;
    }

    private static boolean itemExists(@Nonnull String itemId) {
        try {
            return Item.getAssetMap().getAsset(itemId) != null;
        } catch (RuntimeException e) {
            return false;
        }
    }

    @Nonnull
    static List<MuseumWing> readAll(@Nonnull ClassLoader loader) {
        return readAll(loader, new ArrayList<>());
    }

    /** A text source: a file of this mod's jar or of another pack. */
    interface Source {
        Reader open() throws java.io.IOException;
    }

    /** One file to read: its name, the pack it came from (null for this mod's own) and how to open it. */
    record FileRef(@Nonnull String name, @Nullable String pack, @Nonnull Source source) {
        @Nonnull
        String label() {
            return pack == null ? name : name + " of pack " + pack;
        }
    }

    /**
     * Reads every wing and every Exhibits file: this mod's own first, then other packs'. {@code lines} gets one line
     * for everything left out (DESIGN 4.2 step 1). This mod's jar is on the classpath and is also a registered pack,
     * so a pack file with the name of a file already read from the jar is the same file and is skipped silently.
     */
    @Nonnull
    static List<MuseumWing> readAll(@Nonnull ClassLoader loader, @Nonnull List<String> lines) {
        List<FileRef> wingFiles = new ArrayList<>();
        List<FileRef> exhibitFiles = new ArrayList<>();
        Set<String> coreWingNames = new HashSet<>();
        Set<String> coreExhibitNames = new HashSet<>();
        for (String path : ClasspathResourceScanner.listJsonFiles(loader, PATH + "/")) {
            String name = path.substring(path.lastIndexOf('/') + 1);
            coreWingNames.add(name);
            wingFiles.add(new FileRef(name, null, () -> reader(loader, path)));
        }
        List<String> core = new ArrayList<>(ClasspathResourceScanner.listJsonFiles(loader, MuseumPlanGenerator.EXHIBITS_PATH + "/"));
        core.sort(Comparator.naturalOrder());
        for (String path : core) {
            String name = path.substring(path.lastIndexOf('/') + 1);
            coreExhibitNames.add(name);
            exhibitFiles.add(new FileRef(name, null, () -> reader(loader, path)));
        }
        List<FileRef> packWings = new ArrayList<>();
        List<FileRef> packExhibits = new ArrayList<>();
        try {
            for (var file : AetherhavenPackAssetScanner.listJsonFilesUnderAllPacks(PATH)) {
                String name = file.absolutePath().getFileName().toString();
                if (!coreWingNames.contains(name)) {
                    packWings.add(new FileRef(name, file.packName(), () -> Files.newBufferedReader(file.absolutePath(), StandardCharsets.UTF_8)));
                } else if (!MuseumPlanGenerator.sameBytes(loader, PATH + "/" + name, file.absolutePath())) {
                    // m2-fix-packs (hunt2_saves 9): the mod's own pack is the same bytes; any other is told.
                    lines.add(MuseumPlanGenerator.sameNameLine(PATH + "/" + name, file.packName()));
                }
            }
            for (var file : AetherhavenPackAssetScanner.listJsonFilesUnderAllPacks(MuseumPlanGenerator.EXHIBITS_PATH)) {
                String name = file.absolutePath().getFileName().toString();
                if (!coreExhibitNames.contains(name)) {
                    packExhibits.add(new FileRef(name, file.packName(), () -> Files.newBufferedReader(file.absolutePath(), StandardCharsets.UTF_8)));
                } else if (!MuseumPlanGenerator.sameBytes(loader, MuseumPlanGenerator.EXHIBITS_PATH + "/" + name, file.absolutePath())) {
                    lines.add(MuseumPlanGenerator.sameNameLine(MuseumPlanGenerator.EXHIBITS_PATH + "/" + name, file.packName()));
                }
            }
        } catch (RuntimeException | LinkageError e) {
            LOG.atFine().log("Museum catalogue: the packs could not be listed (%s)", e.toString());
        }
        return assemble(wingFiles, exhibitFiles, packWings, packExhibits, lines);
    }

    @Nonnull
    private static Reader reader(@Nonnull ClassLoader loader, @Nonnull String path) throws java.io.IOException {
        InputStream in = loader.getResourceAsStream(path);
        if (in == null) {
            throw new java.io.FileNotFoundException(path);
        }
        return new InputStreamReader(in, StandardCharsets.UTF_8);
    }

    /**
     * The catalogue as written, from wing files and Exhibits files in the order given (the core's first). Left out,
     * each with one line: a file of a newer schema; a second wing with an id already read; a pending exhibit; an
     * exhibit whose item id is already an exhibit or an alias in ANY wing (the first claim wins); an Exhibits file
     * for a wing that is not here; a wing with no exhibit left (a shell wing whose pieces are all still pending).
     */
    @Nonnull
    static List<MuseumWing> assemble(@Nonnull List<FileRef> wingFiles, @Nonnull List<FileRef> exhibitFiles, @Nonnull List<String> lines) {
        List<FileRef> coreWings = new ArrayList<>(), packWings = new ArrayList<>(), coreExhibits = new ArrayList<>(), packExhibits = new ArrayList<>();
        for (FileRef file : wingFiles) {
            (file.pack() == null ? coreWings : packWings).add(file);
        }
        for (FileRef file : exhibitFiles) {
            (file.pack() == null ? coreExhibits : packExhibits).add(file);
        }
        return assemble(coreWings, coreExhibits, packWings, packExhibits, lines);
    }

    /**
     * m2-fix-packs (hunt2_saves 5): the claim order is this mod's wing files, this mod's Exhibits files, then the
     * packs' wing files, then the packs' Exhibits files; pack files by pack name, then file name. So a pack can never
     * take an exhibit from a core wing, and which of two packs wins does not change between boots.
     */
    @Nonnull
    static List<MuseumWing> assemble(
        @Nonnull List<FileRef> coreWings, @Nonnull List<FileRef> coreExhibits, @Nonnull List<FileRef> packWings, @Nonnull List<FileRef> packExhibits,
        @Nonnull List<String> lines
    ) {
        Comparator<FileRef> byPack = Comparator.comparing((FileRef file) -> file.pack() == null ? "" : file.pack()).thenComparing(FileRef::name);
        List<FileRef> sortedPackWings = new ArrayList<>(packWings);
        sortedPackWings.sort(byPack);
        List<FileRef> sortedPackExhibits = new ArrayList<>(packExhibits);
        sortedPackExhibits.sort(byPack);
        List<FileRef> sortedCoreExhibits = new ArrayList<>(coreExhibits);
        sortedCoreExhibits.sort(Comparator.comparing(FileRef::name));
        Map<String, MuseumWing> wings = new LinkedHashMap<>();
        // item id -> the wing that shows it, or takes it as an alias
        Map<String, String> claimed = new LinkedHashMap<>();
        Gson gson = new Gson();
        readWings(coreWings, wings, claimed, gson, lines);
        coreWingIds = Set.copyOf(wings.keySet());
        readExhibits(sortedCoreExhibits, wings, claimed, gson, lines);
        readWings(sortedPackWings, wings, claimed, gson, lines);
        readExhibits(sortedPackExhibits, wings, claimed, gson, lines);
        List<MuseumWing> entries = new ArrayList<>();
        for (MuseumWing wing : wings.values()) {
            if (wing.shell()) {
                lines.add("Museum: wing " + wing.id() + " has no exhibit that can be shown yet and is left out (its room is not built)");
            } else {
                entries.add(wing);
            }
        }
        return List.copyOf(entries);
    }

    private static void readWings(
        @Nonnull List<FileRef> wingFiles, @Nonnull Map<String, MuseumWing> wings, @Nonnull Map<String, String> claimed, @Nonnull Gson gson, @Nonnull List<String> lines
    ) {
        for (FileRef file : wingFiles) {
            try (Reader reader = file.source().open()) {
                JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
                if (newerSchema(root, file, lines)) {
                    continue;
                }
                if (switchedOff(root)) {
                    // p3-rooms: a whole wing held back by one flag in its own file. It is not shown, not counted and
                    // claims nothing; a town's record keeps what was given to it (the Ledger lists it in storage).
                    String id = root.has("id") && root.get("id").isJsonPrimitive() ? root.get("id").getAsString().trim() : "(no id)";
                    lines.add("Museum: wing " + id + " of " + file.label() + " is switched off (\"disabled\": true in its file) and is left out with its room");
                    continue;
                }
                int pending = pendingIn(root);
                MuseumWing wing = gson.fromJson(root, MuseumWing.class);
                if (wing == null || wing.id().isEmpty()) {
                    lines.add("Museum: wing file " + file.label() + " has no id and is left out");
                    continue;
                }
                if (wings.containsKey(wing.id())) {
                    lines.add("Museum: wing " + wing.id() + " of " + file.label() + " is left out, a wing with that id was already read");
                    continue;
                }
                if (pending > 0) {
                    lines.add("Museum: " + pending + " pending exhibits of wing " + wing.id() + " in " + file.label() + " are not loaded (no checked source yet)");
                }
                wings.put(wing.id(), wing.withExhibits(claim(wing.id(), wing.exhibits(), claimed, file, lines)));
            } catch (Exception ex) {
                lines.add("Museum: wing file " + file.label() + " could not be read and is left out (" + ex + ")");
            }
        }
    }

    private static void readExhibits(
        @Nonnull List<FileRef> exhibitFiles, @Nonnull Map<String, MuseumWing> wings, @Nonnull Map<String, String> claimed, @Nonnull Gson gson, @Nonnull List<String> lines
    ) {
        for (FileRef file : exhibitFiles) {
            try (Reader reader = file.source().open()) {
                JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
                if (newerSchema(root, file, lines)) {
                    continue;
                }
                // The contract writes "wing", the first files wrote "wingId": both are read.
                String wingId = root.has("wing") && root.get("wing").isJsonPrimitive() ? root.get("wing").getAsString().trim()
                    : root.has("wingId") && root.get("wingId").isJsonPrimitive() ? root.get("wingId").getAsString().trim() : "";
                MuseumWing wing = wings.get(wingId);
                if (wing == null) {
                    lines.add("Museum: Exhibits file " + file.label() + " is left out, its wing " + (wingId.isEmpty() ? "(none named)" : wingId) + " is not here");
                    continue;
                }
                int pending = pendingIn(root);
                Addition addition = gson.fromJson(root, Addition.class);
                List<MuseumWing.Exhibit> more = new ArrayList<>();
                if (addition != null && addition.exhibits != null) {
                    for (MuseumWing.Exhibit exhibit : addition.exhibits) {
                        if (exhibit != null && !exhibit.itemId().isEmpty() && !exhibit.pending()) {
                            more.add(exhibit);
                        }
                    }
                }
                if (pending > 0) {
                    lines.add("Museum: " + pending + " pending exhibits of wing " + wingId + " in " + file.label() + " are not loaded (no checked source yet)");
                }
                more = claim(wingId, more, claimed, file, lines);
                if (!more.isEmpty()) {
                    List<MuseumWing.Exhibit> all = new ArrayList<>(wing.exhibits());
                    all.addAll(more);
                    wings.put(wingId, wing.resized(all));
                    lines.add("Museum: wing " + wingId + " gets " + more.size() + " exhibits from " + file.label());
                }
            } catch (Exception ex) {
                lines.add("Museum: Exhibits file " + file.label() + " could not be read and is left out (" + ex + ")");
            }
        }
    }

    private static boolean newerSchema(@Nonnull JsonObject root, @Nonnull FileRef file, @Nonnull List<String> lines) {
        int schema = 1;
        try {
            schema = root.has("schema") && root.get("schema").isJsonPrimitive() ? root.get("schema").getAsInt() : 1;
        } catch (RuntimeException notANumber) {
            schema = 1;
        }
        if (schema > MuseumPlanGenerator.SCHEMA) {
            lines.add("Museum: " + file.label() + " is schema " + schema + ", this Aetherhaven reads up to " + MuseumPlanGenerator.SCHEMA + "; left out");
            return true;
        }
        return false;
    }

    /** A wing file that says {@code "disabled": true}: the wing is held back whole until the flag is removed. */
    static boolean switchedOff(@Nonnull JsonObject root) {
        JsonElement flag = root.get("disabled");
        try {
            return flag != null && flag.isJsonPrimitive() && flag.getAsBoolean();
        } catch (RuntimeException notABoolean) {
            return false;
        }
    }

    private static int pendingIn(@Nonnull JsonObject root) {
        int pending = 0;
        if (root.has("exhibits") && root.get("exhibits").isJsonArray()) {
            for (JsonElement element : root.getAsJsonArray("exhibits")) {
                if (element.isJsonObject() && element.getAsJsonObject().has("pending")
                    && element.getAsJsonObject().get("pending").isJsonPrimitive() && element.getAsJsonObject().get("pending").getAsBoolean()) {
                    pending++;
                }
            }
        }
        return pending;
    }

    /** The exhibits of {@code offered} nobody claimed before; each one that is already shown or taken elsewhere is logged. */
    @Nonnull
    private static List<MuseumWing.Exhibit> claim(
        @Nonnull String wingId, @Nonnull List<MuseumWing.Exhibit> offered, @Nonnull Map<String, String> claimed, @Nonnull FileRef file, @Nonnull List<String> lines
    ) {
        List<MuseumWing.Exhibit> kept = new ArrayList<>();
        for (MuseumWing.Exhibit exhibit : offered) {
            String owner = claimed.get(exhibit.itemId());
            if (owner != null) {
                lines.add("Museum: exhibit " + wingId + ":" + exhibit.itemId() + " of " + file.label() + " is left out, wing " + owner + " already shows or takes that item");
                continue;
            }
            claimed.put(exhibit.itemId(), wingId);
            List<String> aliases = new ArrayList<>();
            boolean lost = false;
            for (String alias : exhibit.alsoAccepts()) {
                String aliasOwner = claimed.get(alias);
                if (aliasOwner != null && !alias.equals(exhibit.itemId())) {
                    lines.add("Museum: exhibit " + wingId + ":" + exhibit.itemId() + " of " + file.label() + " does not take " + alias + ", wing " + aliasOwner
                        + " already shows or takes that item");
                    lost = true;
                } else {
                    claimed.put(alias, wingId);
                    aliases.add(alias);
                }
            }
            kept.add(!lost ? exhibit : new MuseumWing.Exhibit(exhibit.itemId(), exhibit.hintLangKey(), exhibit.set(), exhibit.fixture(), exhibit.habitat(),
                exhibit.creature(), aliases, exhibit.noteLangKey(), exhibit.specimenModel(), exhibit.scale(), exhibit.showBlock(), false, exhibit.wantedWeight(), exhibit.seatOffset(), exhibit.yawOffset()));
        }
        return kept;
    }

    private static final class Addition {
        List<MuseumWing.Exhibit> exhibits;
    }

    @Nullable
    public static MuseumWing parse(@Nonnull Reader reader) {
        return new Gson().fromJson(reader, MuseumWing.class);
    }
}
