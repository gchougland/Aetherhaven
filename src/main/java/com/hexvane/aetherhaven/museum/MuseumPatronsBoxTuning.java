package com.hexvane.aetherhaven.museum;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hexvane.aetherhaven.asset.AetherhavenPackAssetScanner;
import com.hexvane.aetherhaven.asset.ClasspathResourceScanner;
import com.hypixel.hytale.logger.HytaleLogger;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The Patrons' Box numbers (m2-box6), read from {@code Server/Aetherhaven/Museum/Patrons/*.json} of the jar and of every
 * pack, and the plain arithmetic of the box. No world, no thread: unit-tested on its own.
 *
 * <p>Override rule: every file is read and sorted by its {@code priority} (then by where it came from); the fields a file
 * names replace the fields read before it, the rest stay. The core file has priority 0, so a pack adjusts the box by
 * shipping a file with a higher priority that names only what it changes. Reading the same file twice (the jar is on the
 * classpath and is also a pack) changes nothing, since a field is only ever replaced, never added to.
 */
public record MuseumPatronsBoxTuning(
    @Nonnull int[] cell,
    double base,
    double perExhibit,
    double perCompletedWing,
    double perCountStep,
    @Nonnull double[] countSteps,
    int capDays,
    int capMinimum,
    @Nonnull List<State> states,
    @Nonnull String collectSound,
    @Nonnull String collectParticle
) {
    public static final String PATH = "Server/Aetherhaven/Museum/Patrons";
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();

    /** One look of the box: the block that stands for it and the share of a full box from which it shows. */
    public record State(@Nonnull String block, double atFraction) {}

    /** The numbers when no file can be read (the same as the core file). */
    public static final MuseumPatronsBoxTuning DEFAULT = new MuseumPatronsBoxTuning(new int[] {16, 1, 21}, 1, 0.05, 1, 1,
        new double[] {0.08, 0.2, 0.35, 0.5, 0.65, 1.0}, 7, 10, List.of(
            new State("Aetherhaven_Museum_Patrons_Box", 0), new State("Aetherhaven_Museum_Patrons_Box_Few", 0),
            new State("Aetherhaven_Museum_Patrons_Box_Half", 0.34), new State("Aetherhaven_Museum_Patrons_Box_Brimming", 0.67)),
        "SFX_Coins_Break", "Aetherhaven_Museum_Place_Sparkle");

    private static volatile MuseumPatronsBoxTuning current = DEFAULT;
    private static volatile List<String> sources = List.of();

    @Nonnull
    public static MuseumPatronsBoxTuning current() {
        return current;
    }

    /** The files the current numbers were read from, in the order they were applied. */
    @Nonnull
    public static List<String> sources() {
        return sources;
    }

    // ------------------------------------------------------------------------------------------------ arithmetic

    /** Coins the patrons leave in one day for a collection of this size. 0 with nothing on show. */
    public int dailyCoins(int shown, int catalogue, int completedWings) {
        if (shown <= 0) {
            return 0;
        }
        int steps = 0;
        for (double step : countSteps) {
            if (catalogue > 0 && shown >= Math.ceil(step * catalogue - 1e-9)) {
                steps++;
            }
        }
        double coins = base + perExhibit * shown + perCompletedWing * Math.max(0, completedWings) + perCountStep * steps;
        return (int) Math.max(0, Math.floor(coins + 1e-9));
    }

    /** What the box holds at most for this daily rate. */
    public int cap(int daily) {
        return Math.max(Math.max(0, capMinimum), Math.max(0, capDays) * Math.max(0, daily));
    }

    /** The box after the days from {@code lastDay} to {@code today}: what it holds now (never above the cap, never down). */
    public static int accrued(int waiting, long lastDay, long today, int daily, int cap) {
        if (today <= lastDay || daily <= 0) {
            return waiting;
        }
        long add = Math.min(today - lastDay, 100_000L) * daily;
        return (int) Math.max(waiting, Math.min((long) cap, waiting + add));
    }

    /** Which state the box shows: the first for an empty box, otherwise the last whose share is reached (at least the second). */
    public int stateIndex(int waiting, int cap) {
        if (waiting <= 0 || states.size() < 2) {
            return 0;
        }
        double share = cap <= 0 ? 1.0 : (double) waiting / cap;
        int index = 1;
        for (int i = 1; i < states.size(); i++) {
            if (share + 1e-9 >= states.get(i).atFraction()) {
                index = i;
            }
        }
        return index;
    }

    /** Whether a block id is one of the box's looks. */
    public boolean isBoxBlock(@Nullable String blockId) {
        if (blockId == null) {
            return false;
        }
        for (State state : states) {
            if (state.block().equals(blockId)) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------------------------------------ reading

    /** Runs on every catalog reload (MuseumBootstrap.reloadCatalogs). */
    public static void reload(@Nonnull ClassLoader loader) {
        List<Read> reads = new ArrayList<>();
        try {
            for (String path : ClasspathResourceScanner.listJsonFiles(loader, PATH + "/")) {
                try (InputStream in = loader.getResourceAsStream(path)) {
                    if (in != null) {
                        add(reads, new InputStreamReader(in, StandardCharsets.UTF_8), "jar:" + path);
                    }
                } catch (Exception unreadable) {
                    LOG.atWarning().withCause(unreadable).log("Museum: patrons' box file %s could not be read; left out", path);
                }
            }
            for (var file : AetherhavenPackAssetScanner.listJsonFilesUnderAllPacks(PATH)) {
                String source = file.packName() + ":" + file.absolutePath().getFileName();
                try (Reader in = Files.newBufferedReader(file.absolutePath(), StandardCharsets.UTF_8)) {
                    add(reads, in, source);
                } catch (Exception unreadable) {
                    LOG.atWarning().withCause(unreadable).log("Museum: patrons' box file %s could not be read; left out", source);
                }
            }
        } catch (RuntimeException scan) {
            LOG.atWarning().withCause(scan).log("Museum: the patrons' box files could not be listed; the defaults are used");
        }
        reads.sort(Comparator.comparingInt(Read::priority).thenComparing(Read::source));
        MuseumPatronsBoxTuning made = DEFAULT;
        List<String> from = new ArrayList<>();
        for (Read read : reads) {
            made = made.with(read.json(), read.source());
            from.add(read.source() + " (priority " + read.priority() + ")");
        }
        current = made;
        sources = List.copyOf(from);
        LOG.atInfo().log("Museum: patrons' box read from %s: %s", from, made.describe());
    }

    private record Read(int priority, String source, JsonObject json) {}

    private static void add(List<Read> reads, Reader in, String source) {
        JsonElement root = JsonParser.parseReader(in);
        if (!root.isJsonObject()) {
            LOG.atWarning().log("Museum: patrons' box file %s is not a JSON object; left out", source);
            return;
        }
        JsonObject json = root.getAsJsonObject();
        if (json.has("schema") && json.get("schema").getAsInt() > 1) {
            LOG.atWarning().log("Museum: patrons' box file %s has schema %s, above 1; left out", source, json.get("schema"));
            return;
        }
        int priority = json.has("priority") ? json.get("priority").getAsInt() : 0;
        reads.add(new Read(priority, source, json));
    }

    /** Package-private for the unit test: these numbers with the fields of one file put over them. */
    @Nonnull
    MuseumPatronsBoxTuning with(@Nonnull JsonObject json, @Nonnull String source) {
        try {
            int[] c = cell;
            if (json.has("cell")) {
                JsonArray a = json.getAsJsonArray("cell");
                c = new int[] {a.get(0).getAsInt(), a.get(1).getAsInt(), a.get(2).getAsInt()};
            }
            double[] steps = countSteps;
            if (json.has("countSteps")) {
                JsonArray a = json.getAsJsonArray("countSteps");
                steps = new double[a.size()];
                for (int i = 0; i < a.size(); i++) {
                    steps[i] = a.get(i).getAsDouble();
                }
            }
            List<State> looks = states;
            if (json.has("states")) {
                List<State> read = new ArrayList<>();
                for (JsonElement e : json.getAsJsonArray("states")) {
                    JsonObject o = e.getAsJsonObject();
                    read.add(new State(o.get("block").getAsString(), o.has("atFraction") ? o.get("atFraction").getAsDouble() : 0));
                }
                if (read.size() >= 2) {
                    looks = List.copyOf(read);
                } else {
                    LOG.atWarning().log("Museum: patrons' box file %s names fewer than two states; its states are left out", source);
                }
            }
            return new MuseumPatronsBoxTuning(c, num(json, "base", base), num(json, "perExhibit", perExhibit),
                num(json, "perCompletedWing", perCompletedWing), num(json, "perCountStep", perCountStep), steps,
                json.has("capDays") ? json.get("capDays").getAsInt() : capDays, json.has("capMinimum") ? json.get("capMinimum").getAsInt() : capMinimum,
                looks, json.has("collectSound") ? json.get("collectSound").getAsString() : collectSound,
                json.has("collectParticle") ? json.get("collectParticle").getAsString() : collectParticle);
        } catch (RuntimeException bad) {
            LOG.atWarning().withCause(bad).log("Museum: patrons' box file %s could not be used; left out", source);
            return this;
        }
    }

    private static double num(JsonObject json, String key, double fallback) {
        return json.has(key) ? json.get(key).getAsDouble() : fallback;
    }

    /** One line of the numbers, for the log and the checks. */
    @Nonnull
    public String describe() {
        return "base " + base + ", " + perExhibit + " a piece, " + perCompletedWing + " a finished wing, " + perCountStep
            + " a Count step " + java.util.Arrays.toString(countSteps) + ", holds " + capDays + " days (at least " + capMinimum + "), box at "
            + java.util.Arrays.toString(cell);
    }
}
