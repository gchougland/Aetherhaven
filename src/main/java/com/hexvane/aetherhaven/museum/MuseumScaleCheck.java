package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import com.hexvane.aetherhaven.museum.show.MuseumShow;
import com.hexvane.aetherhaven.museum.show.ShowHabitat;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.assetstore.AssetPack;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.AssetModule;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * m2-scale: live creatures at the size of their Level 2 entry (the exhibit editor's "This item" scale).
 *
 * <ul>
 *   <li>{@code /ah test museumscale}: with the FOLDER pack {@code AetherhavenTest:ScalePack} installed, on the habitat
 *       check's stub habitats (each given a Keeper's Hatch or Release Gate, so entries are keyed as in the shipped
 *       rooms) in a fresh town of its own: reads every resident's size with an empty pack file; writes a pair of
 *       residents of one tank (the Crab and Lobster when free) at 0.5 through the reload {@code /ah reload} runs and
 *       proves exactly those two are replaced, once, at 0.5 and the others are untouched; a placing elsewhere with a
 *       changed entry leaves the first standing; the file emptied brings both back to their old size; finally writes
 *       0.5 for the pair, a swimmer and a leashed walker, kept for the restart twin.</li>
 *   <li>{@code /ah test museumscaleafter}: the same town after a restart, read BEFORE any reconcile, then reconciled:
 *       with the pack's 0.5 still in force nothing is spawned or removed; with the pack gone the four go back to their
 *       old size once and a second reconcile does nothing.</li>
 * </ul>
 *
 * The residents it sizes are picked at run time among those no other Poses file poses: the mod's own
 * {@code Poses/core.json} is read before any pack and its first entry wins, and that file is the owner's (the editor
 * writes it), so the check never depends on what he has saved there. It passes with his file and with an empty one.
 */
public final class MuseumScaleCheck extends AbstractAsyncCommand {
    public static final String LINE = "Museum scale check: ";
    static final String PACK = "AetherhavenTest:ScalePack";
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static final String NONE = "{\n  \"schema\": 1,\n  \"poses\": []\n}\n";
    /** Placed elsewhere in step 2 (never one of the picks). */
    static final String PIKE = "Fish_Pike_Item";

    private final boolean after;

    private MuseumScaleCheck(String name, String description, boolean after) {
        super(name, description);
        this.after = after;
        setPermissionGroups("hytale:WorldEditor");
    }

    /** Called once from MuseumBootstrap.register. */
    static void register() {
        AetherhavenTestCommand.addFeatureCheck(new MuseumScaleCheck("museumscale",
            "Walk-in Museum: habitat creatures take the size of their Poses entry, replaced once, no twins", false));
        AetherhavenTestCommand.addFeatureCheck(new MuseumScaleCheck("museumscaleafter",
            "Walk-in Museum: the scale check's town after a restart, read before and after a reconcile", true));
    }

    // ------------------------------------------------------------------------------------------------ the fixture

    /** The habitat check's stub with a Keeper's Hatch (swim) or Release Gate (walk, leash) on every habitat. */
    static MuseumHabitatCheck.Fixture fixture(@Nonnull World interior) {
        MuseumHabitatCheck.Fixture base = MuseumHabitatCheck.fixture(MuseumHabitatCheck.origin(interior), false);
        List<MuseumHabitat> habitats = new ArrayList<>();
        for (MuseumHabitat h : base.plan().habitats()) {
            int[] b = h.boxes().get(0);
            String kind = MuseumHabitat.SWIM.equals(h.mode()) ? "keepers_hatch" : "release_gate";
            habitats.add(new MuseumHabitat(h.roomId(), h.id(), h.wingId(), h.tag(), h.mode(), h.capacity(), h.boxes(), h.fillAt(),
                new MuseumHabitat.Use(b[0], b[4] + 4, b[2], kind, "south"), null, h.homes(), h.residents(), h.nameLangKey()));
        }
        MuseumPlanGenerator.Plan plan = new MuseumPlanGenerator.Plan(base.plan().rooms(), base.plan().mounts(), habitats, List.of(), List.of(), List.of(),
            "stub");
        return new MuseumHabitatCheck.Fixture(plan, base.record(), base.origin(), base.boxes(), base.specimens());
    }

    static Path marker() {
        return AetherhavenPlugin.get().getDataDirectory().resolve("museum-scale-fixture.txt");
    }

    @Nullable
    static Path packFile() {
        AssetModule module = AssetModule.get();
        if (module == null) {
            return null;
        }
        for (AssetPack pack : module.getAssetPacks()) {
            if (PACK.equals(pack.getName()) && pack.getRoot() != null && Files.isDirectory(pack.getRoot())
                && "file".equals(pack.getRoot().getFileSystem().provider().getScheme())) {
                Path root = pack.getRoot();
                return root.resolve(MuseumPoses.PATH.replace("/", root.getFileSystem().getSeparator())).resolve("scale.json");
            }
        }
        return null;
    }

    // ------------------------------------------------------------------------------------------------ the picks

    /**
     * The four residents the check sizes: {@code a} and {@code b} share one tank (the Crab and Lobster of the tide pool
     * when free), {@code swimmer} swims (Swim role, the brook's Minnow when free), {@code walker} is leashed (the lawn's
     * Sparrow when free); each habitat named, with the kind its entry is keyed by.
     */
    record Picks(String a, String b, String pairHabitat, String swimmer, String swimHabitat, String walker, String walkHabitat, Map<String, String> kinds) {
        List<String> items() {
            return List.of(a, b, swimmer, walker);
        }

        String line() {
            return "picks " + a + "," + b + "," + pairHabitat + "," + swimmer + "," + swimHabitat + "," + walker + "," + walkHabitat;
        }

        @Nullable
        static Picks parse(@Nonnull String line, @Nonnull MuseumHabitatCheck.Fixture fixture) {
            if (!line.startsWith("picks ")) {
                return null;
            }
            String[] p = line.substring(6).trim().split(",");
            return p.length == 7 ? of(fixture, p[0], p[1], p[2], p[3], p[4], p[5], p[6]) : null;
        }

        static Picks of(MuseumHabitatCheck.Fixture fixture, String a, String b, String pair, String swimmer, String swim, String walker, String walk) {
            Map<String, String> kinds = new LinkedHashMap<>();
            for (String[] p : List.of(new String[] {a, pair}, new String[] {b, pair}, new String[] {swimmer, swim}, new String[] {walker, walk})) {
                kinds.put(p[0], ShowHabitat.kindOf(habitat(fixture, p[1])));
            }
            return new Picks(a, b, pair, swimmer, swim, walker, walk, kinds);
        }

        Map<String, Double> pair(double a, double b) {
            Map<String, Double> sizes = new LinkedHashMap<>();
            sizes.put(this.a, a);
            sizes.put(this.b, b);
            return sizes;
        }

        Map<String, Double> all(double scale) {
            Map<String, Double> sizes = new LinkedHashMap<>();
            for (String item : items()) {
                sizes.put(item, scale);
            }
            return sizes;
        }
    }

    static MuseumHabitat habitat(MuseumHabitatCheck.Fixture fixture, String id) {
        MuseumHabitat h = fixture.plan().habitat("m2habitats_stub", id);
        if (h == null) {
            throw new IllegalStateException("the stub has no habitat " + id);
        }
        return h;
    }

    /** The residents of a stub habitat that no Poses file in force poses (read with the pack's own file empty). */
    private static List<String> free(MuseumHabitatCheck.Fixture fixture, String id, Set<String> taken) {
        MuseumHabitat h = habitat(fixture, id);
        String kind = ShowHabitat.kindOf(h);
        List<String> out = new ArrayList<>();
        for (MuseumSeat seat : h.residents()) {
            if (seat.itemId() != null && !taken.contains(seat.itemId()) && !PIKE.equals(seat.itemId()) && MuseumPoses.entry(kind, seat.itemId()) == null) {
                out.add(seat.itemId());
            }
        }
        return out;
    }

    /** Picks the four. Home thread, after the pack's file was emptied through the reload. */
    static Picks pick(MuseumHabitatCheck.Fixture fixture) {
        Set<String> taken = new java.util.HashSet<>();
        String[] pair = null;
        for (String id : List.of("tide_pool", "jungle", "river_pool", "reef", "jelly_a", "jelly_b", "abyss")) {
            List<String> f = free(fixture, id, taken);
            if (f.size() >= 2) {
                pair = new String[] {f.get(0), f.get(1), id};
                break;
            }
        }
        if (pair == null) {
            throw new IllegalStateException("setup: every stub tank has fewer than two residents no Poses file poses");
        }
        taken.add(pair[0]);
        taken.add(pair[1]);
        String[] swim = null;
        for (String id : List.of("brook", "river_pool")) {
            List<String> f = free(fixture, id, taken);
            if (!f.isEmpty()) {
                swim = new String[] {f.get(0), id};
                break;
            }
        }
        String[] walk = null;
        for (String id : List.of("lawn", "oak")) {
            List<String> f = free(fixture, id, taken);
            if (!f.isEmpty()) {
                walk = new String[] {f.get(0), id};
                break;
            }
        }
        if (swim == null || walk == null) {
            throw new IllegalStateException("setup: no swimmer of the brook or river pool, or no leashed resident of the lawn or oak, is free of Poses entries");
        }
        return Picks.of(fixture, pair[0], pair[1], pair[2], swim[0], swim[1], walk[0], walk[1]);
    }

    static String poses(@Nonnull Picks picks, @Nonnull Map<String, Double> sizes) {
        List<String> rows = new ArrayList<>();
        sizes.forEach((item, scale) -> {
            if (scale > 0) {
                rows.add(entry(picks.kinds().get(item), item, scale));
            }
        });
        return rows.isEmpty() ? NONE : "{\n  \"schema\": 1,\n  \"poses\": [\n" + String.join(",\n", rows) + "\n  ]\n}\n";
    }

    private static String entry(String kind, String item, double scale) {
        // Offset and angles are written too (the editor always writes all seven): a live creature ignores them.
        return String.format(Locale.ROOT, "    { \"kind\": \"%s\", \"itemId\": \"%s\", \"offset\": [0.25, 0.5, 0], \"pitch\": 10, \"yaw\": 45, "
            + "\"roll\": 0, \"scale\": %s }", kind, item, scale);
    }

    /** Writes the pack's Poses file and runs the reload {@code /ah reload} runs. Home world thread. */
    static void write(@Nonnull Path file, @Nonnull String text) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, text, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("could not write " + file + ": " + e);
        }
        AetherhavenPlugin.get().reloadConfigsAndAssetCatalogs();
    }

    /** After a write: each pick sized above 0 is posed by the pack's file, every other pick by nothing. */
    static void expectFromPack(@Nonnull Picks picks, @Nonnull Map<String, Double> sizes, @Nonnull String name) {
        for (String item : picks.items()) {
            Double s = sizes.get(item);
            MuseumPoses.Entry e = MuseumPoses.entry(picks.kinds().get(item), item);
            if (s != null && s > 0) {
                if (e == null || !e.source().startsWith(PACK + ":") || Math.abs(e.scale() - s) > 1e-9) {
                    throw new IllegalStateException(name + ": " + item + " should be posed at " + s + " by " + PACK + ", in force " + (e == null ? "nothing"
                        : e.scale() + " from " + e.source()));
                }
            } else if (e != null) {
                throw new IllegalStateException(name + ": " + item + " should have no entry, in force " + e.scale() + " from " + e.source());
            }
        }
    }

    // ------------------------------------------------------------------------------------------------ reading

    /** What stands for one resident seat: how many of its role inside its habitat, and their sizes. */
    record Stand(int inside, List<Float> scales, @Nullable ShowHabitat.Seen first) {}

    static boolean insideish(@Nonnull MuseumHabitat h, double x, double y, double z) {
        int cx = (int) Math.floor(x);
        int cz = (int) Math.floor(z);
        return h.contains(cx, (int) Math.floor(y), cz) || h.contains(cx, (int) Math.floor(y + 0.5), cz) || h.contains(cx, (int) Math.floor(y - 0.5), cz);
    }

    /** Interior thread. Every resident seat of the fixture, by item id, as it stands now. */
    static Map<String, Stand> read(@Nonnull World world, @Nonnull MuseumHabitatCheck.Fixture fixture) {
        List<ShowHabitat.Seen> all = ShowHabitat.seen(world);
        Map<String, Stand> out = new LinkedHashMap<>();
        for (MuseumHabitat h : fixture.plan().habitats()) {
            for (MuseumSeat seat : h.residents()) {
                String role = ShowHabitat.roleFor(seat, h);
                List<Float> scales = new ArrayList<>();
                ShowHabitat.Seen first = null;
                for (ShowHabitat.Seen s : all) {
                    if (s.role().equals(role) && insideish(h, s.x(), s.y(), s.z())) {
                        scales.add(s.scale());
                        first = first == null ? s : first;
                    }
                }
                out.put(seat.itemId(), new Stand(scales.size(), scales, first));
            }
        }
        return out;
    }

    /** Null when every seat holds exactly one creature at its wanted size (those in {@code sizes} above 0, the rest as in {@code base}). */
    @Nullable
    static String wrong(@Nonnull Map<String, Stand> now, @Nonnull Map<String, Float> base, @Nonnull Map<String, Double> sizes) {
        List<String> bad = new ArrayList<>();
        for (Map.Entry<String, Stand> e : now.entrySet()) {
            String item = e.getKey();
            Float before = base.get(item);
            Double set = sizes.get(item);
            double want = set != null && set > 0 ? set : before == null ? -1 : before;
            Stand s = e.getValue();
            if (s.inside() != 1 || Math.abs(s.scales().get(0) - want) > 1e-3) {
                bad.add(item + " x" + s.inside() + " " + s.scales() + " want " + fmt(want));
            }
        }
        return bad.isEmpty() ? null : bad.size() + " wrong " + bad;
    }

    static String fmt(double v) {
        return String.format(Locale.ROOT, "%.3f", v);
    }

    /** One creature's size facts: model scale, saved scale, hitbox against the model's own unit hitbox. */
    static String body(@Nonnull String item, @Nullable Stand stand) {
        if (stand == null || stand.first() == null) {
            return item + " none";
        }
        ShowHabitat.Seen s = stand.first();
        ModelAsset asset = ModelAsset.getAssetMap().getAsset(ShowHabitat.modelOfRole(s.role()));
        Box unit = asset == null ? null : Model.createUnitScaleModel(asset).getBoundingBox();
        return String.format(Locale.ROOT, "%s model scale %.3f, saved %.3f, hitbox %.3fx%.3fx%.3f (box scale %.2f; the model's own at 1: %s)", item, s.scale(),
            s.savedScale(), s.boxWidth(), s.boxHeight(), s.boxDepth(), s.boxScale(),
            unit == null ? "none" : String.format(Locale.ROOT, "%.3fx%.3fx%.3f", unit.width(), unit.height(), unit.depth()));
    }

    static String scalesOf(@Nonnull Picks picks, @Nonnull Map<String, Stand> now) {
        List<String> parts = new ArrayList<>();
        for (String item : picks.items()) {
            Stand s = now.get(item);
            parts.add(item + " " + (s == null ? "none" : s.scales()));
        }
        return String.join(", ", parts);
    }

    static void say(CommandContext ctx, String text) {
        String line = MuseumInteriorService.checkLine(text);
        ctx.sendMessage(Message.raw(line));
        LOG.atInfo().log("%s", line);
    }

    static Throwable root(Throwable error) {
        Throwable cause = error;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        return cause;
    }

    static MuseumShow.Context context(UUID townId, World interior, MuseumHabitatCheck.Fixture fixture, @Nullable MuseumSeat placed) {
        return new MuseumShow.Context(townId, interior, fixture.plan(), fixture.record(), fixture.boxes(), placed);
    }

    // ------------------------------------------------------------------------------------------------ the command

    @Override
    protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
        return after ? after(ctx) : first(ctx);
    }

    private CompletableFuture<Void> first(CommandContext ctx) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        World home = Universe.get().getDefaultWorld();
        Path file = packFile();
        if (plugin == null || home == null || file == null) {
            say(ctx, LINE + "FAIL at setup: " + (file == null ? "the folder pack " + PACK + " is not installed" : "no plugin or default world"));
            return CompletableFuture.completedFuture(null);
        }
        UUID townId = UUID.randomUUID();
        World[] box = new World[1];
        MuseumHabitatCheck.Fixture[] fx = new MuseumHabitatCheck.Fixture[1];
        Picks[] pk = new Picks[1];
        Map<String, Float> base = new LinkedHashMap<>();
        List<String> said = new ArrayList<>();
        double[][] aAt = new double[1][];
        return CompletableFuture.supplyAsync(() -> {
                write(file, NONE);
                TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
                TownRecord town = new TownRecord(townId, UUID.randomUUID(), home.getName(), 6600, 128, 6600, 1, 1, System.currentTimeMillis());
                town.setDisplayName("Scale Fixture");
                tm.putTown(town);
                return town;
            }, home)
            .thenCompose(town -> MuseumInteriorService.open(home, townId, new Transform(0.5, 130.0, 0.5)))
            .thenCompose(interior -> {
                box[0] = interior;
                fx[0] = fixture(interior);
                return CompletableFuture.runAsync(() -> pk[0] = pick(fx[0]), home);
            })
            .thenCompose(x -> MuseumDisplayService.wake(box[0], MuseumHabitatCheck.wakeCells(fx[0])))
            // 0. Baseline: the pack's file empty. Every resident at the size in force today (his own entries included).
            .thenCompose(x -> CompletableFuture.supplyAsync(() -> {
                World world = box[0];
                Picks p = pk[0];
                MuseumHabitatCheck.build(world, fx[0]);
                MuseumShow.Result build = MuseumShows.reconcile(context(townId, world, fx[0], null));
                MuseumShow.Result again = MuseumShows.reconcile(context(townId, world, fx[0], null));
                Map<String, Stand> now = read(world, fx[0]);
                int one = 0;
                for (Map.Entry<String, Stand> e : now.entrySet()) {
                    if (e.getValue().inside() == 1) {
                        one++;
                        base.put(e.getKey(), e.getValue().scales().get(0));
                    }
                }
                if (one != now.size() || again.spawned() != 0 || again.removed() != 0) {
                    throw new IllegalStateException("baseline: " + one + " of " + now.size() + " residents exactly once; again " + again);
                }
                for (String item : p.items()) {
                    if (Math.abs(base.get(item) - 0.5) < 1e-3) {
                        throw new IllegalStateException("baseline: " + item + " already stands at 0.5 with no entry; the sizes written would change nothing");
                    }
                }
                said.add("0 baseline (the pack's file empty, " + MuseumPoses.entries().size() + " entries in force from " + MuseumPoses.files() + "): "
                    + p.line() + " (residents no other Poses file poses); build " + build + ", again " + again + "; " + now.size()
                    + " residents exactly once; " + body(p.a(), now.get(p.a())) + "; " + body(p.b(), now.get(p.b())) + "; sizes " + base);
                return null;
            }, box[0]))
            // 1. The pair at 0.5 through the reload: exactly those two replaced, once.
            .thenCompose(x -> phase(home, box[0], fx[0], pk[0], townId, file, pk[0].pair(0.5, 0.5), 2, base, "1 both at 0.5", said))
            .thenCompose(x -> CompletableFuture.supplyAsync(() -> {
                Picks p = pk[0];
                Map<String, Stand> now = read(box[0], fx[0]);
                ShowHabitat.Seen a = now.get(p.a()).first();
                aAt[0] = a == null ? null : new double[] {a.x(), a.y(), a.z()};
                said.add("  at 0.5: " + body(p.a(), now.get(p.a())) + "; " + body(p.b(), now.get(p.b())));
                return null;
            }, box[0]))
            // 1b. Twenty seconds alone: they keep to their tank at half size (woken, no reconcile).
            .thenCompose(x -> CompletableFuture.runAsync(() -> {}, CompletableFuture.delayedExecutor(20, TimeUnit.SECONDS)))
            .thenCompose(x -> MuseumDisplayService.wake(box[0], MuseumHabitatCheck.wakeCells(fx[0])))
            .thenCompose(x -> CompletableFuture.supplyAsync(() -> {
                Picks p = pk[0];
                Map<String, Stand> now = read(box[0], fx[0]);
                String bad = wrong(now, base, p.pair(0.5, 0.5));
                if (bad != null) {
                    throw new IllegalStateException("1b after 20 s alone: " + bad);
                }
                MuseumHabitat pool = habitat(fx[0], p.pairHabitat());
                ShowHabitat.Seen a = now.get(p.a()).first();
                ShowHabitat.Seen b = now.get(p.b()).first();
                int floor = pool.boxes().get(0)[1];
                said.add(String.format(Locale.ROOT, "1b after 20 s alone (woken, no reconcile): every resident still exactly once at its size; %s at %.2f,%.2f,%.2f "
                        + "(moved %.2f, feet %.2f over the tank floor), %s at %.2f,%.2f,%.2f (feet %.2f over the floor), both inside the %s",
                    p.a(), a.x(), a.y(), a.z(), aAt[0] == null ? -1 : Math.hypot(a.x() - aAt[0][0], a.z() - aAt[0][2]), a.y() - floor,
                    p.b(), b.x(), b.y(), b.z(), b.y() - floor, p.pairHabitat()));
                MuseumShow.Result r = MuseumShows.reconcile(context(townId, box[0], fx[0], null));
                if (r.spawned() != 0 || r.removed() != 0) {
                    throw new IllegalStateException("1b: a reconcile after the wait got " + r);
                }
                return null;
            }, box[0]))
            // 2. A placing elsewhere (the Pike) after the first's entry changed: it is NOT removed by it; the next full
            // reconcile replaces it at 0.75.
            .thenCompose(x -> CompletableFuture.runAsync(() -> {
                write(file, poses(pk[0], pk[0].pair(0.75, 0.5)));
                expectFromPack(pk[0], pk[0].pair(0.75, 0.5), "2");
            }, home))
            .thenCompose(x -> CompletableFuture.supplyAsync(() -> {
                World world = box[0];
                Picks p = pk[0];
                MuseumSeat pike = fx[0].plan().seatFor("angler", PIKE);
                MuseumShow.Result placing = MuseumShows.reconcile(context(townId, world, fx[0], pike));
                Stand a = read(world, fx[0]).get(p.a());
                if (a.inside() != 1 || Math.abs(a.scales().get(0) - 0.5f) > 1e-3) {
                    throw new IllegalStateException("2 a placing elsewhere left " + p.a() + " " + a.scales());
                }
                MuseumShow.Result full = MuseumShows.reconcile(context(townId, world, fx[0], null));
                Map<String, Stand> now = read(world, fx[0]);
                String bad = wrong(now, base, p.pair(0.75, 0.5));
                MuseumShow.Result again = MuseumShows.reconcile(context(townId, world, fx[0], null));
                if (bad != null || full.spawned() != 1 || full.removed() != 1 || again.spawned() != 0 || again.removed() != 0) {
                    throw new IllegalStateException("2 " + p.a() + " to 0.75: full " + full + ", again " + again + (bad == null ? "" : ", " + bad));
                }
                said.add("2 " + p.a() + " entry changed to 0.75, then a placing elsewhere (the Pike, placed set) " + placing + ": it still stands once at 0.500; "
                    + "the next full reconcile " + full + " stands it at 0.750; again " + again);
                return null;
            }, box[0]))
            // 3. The file emptied: both back to their old size.
            .thenCompose(x -> phase(home, box[0], fx[0], pk[0], townId, file, Map.of(), 2, base, "3 file emptied", said))
            // 4. 0.5 again with the swimmer and the leashed walker too, kept for the restart twin.
            .thenCompose(x -> phase(home, box[0], fx[0], pk[0], townId, file, pk[0].all(0.5), 4, base,
                "4 " + String.join(", ", pk[0].items()) + " at 0.5 (kept for the restart)", said))
            // 4b. Twenty seconds alone: the half-size swimmer stays in its water, the leashed walker keeps its point.
            .thenCompose(x -> CompletableFuture.runAsync(() -> {}, CompletableFuture.delayedExecutor(20, TimeUnit.SECONDS)))
            .thenCompose(x -> MuseumDisplayService.wake(box[0], MuseumHabitatCheck.wakeCells(fx[0])))
            .thenCompose(x -> CompletableFuture.supplyAsync(() -> {
                World world = box[0];
                Picks p = pk[0];
                Map<String, Stand> now = read(world, fx[0]);
                String bad = wrong(now, base, p.all(0.5));
                MuseumHabitat brook = habitat(fx[0], p.swimHabitat());
                MuseumHabitat lawn = habitat(fx[0], p.walkHabitat());
                ShowHabitat.Seen fish = now.get(p.swimmer()).first();
                ShowHabitat.Seen bird = now.get(p.walker()).first();
                int[] water = brook.boxes().get(0);
                boolean wet = fish != null && fish.y() >= water[1] - 0.5 && fish.y() <= water[4] + 1;
                MuseumSeat walkerSeat = lawn.seatFor(p.walker());
                MuseumShow.Context c = context(townId, world, fx[0], null);
                org.joml.Vector3d leash = ShowHabitat.leashPointOf(c, walkerSeat);
                org.joml.Vector3d homePoint = ShowHabitat.home(lawn, walkerSeat);
                boolean leashed = leash != null && Math.abs(leash.x - homePoint.x) < 0.01 && Math.abs(leash.z - homePoint.z) < 0.01;
                MuseumShow.Result r = MuseumShows.reconcile(c);
                if (bad != null || !wet || !leashed || bird == null || r.spawned() != 0 || r.removed() != 0) {
                    throw new IllegalStateException("4b after 20 s alone: " + (bad == null ? "" : bad + "; ") + p.swimmer() + " in its water " + wet + ", "
                        + p.walker() + " leash " + leash + " home " + homePoint + ", reconcile " + r);
                }
                said.add(String.format(Locale.ROOT, "4b after 20 s alone (woken, no reconcile): every resident still exactly once at its size; %s (Swim role) at 0.5 "
                        + "at %.2f,%.2f,%.2f, in its water (floor %d, top %d); %s; %s (leashed) at 0.5 at %.2f,%.2f,%.2f, %.2f from its home, leash point "
                        + "%.2f,%.2f = its home; a reconcile then %s", p.swimmer(), fish.x(), fish.y(), fish.z(), water[1], water[4] + 1,
                    body(p.swimmer(), now.get(p.swimmer())), p.walker(), bird.x(), bird.y(), bird.z(), Math.hypot(bird.x() - homePoint.x, bird.z() - homePoint.z),
                    leash.x, leash.z, r));
                return null;
            }, box[0]))
            .thenApply(x -> {
                StringBuilder text = new StringBuilder(townId.toString()).append('\n').append(pk[0].line()).append('\n');
                base.forEach((item, scale) -> text.append(item).append('=').append(scale).append('\n'));
                try {
                    Files.writeString(marker(), text.toString());
                } catch (IOException e) {
                    throw new IllegalStateException("marker: " + e);
                }
                return x;
            })
            .orTimeout(200, TimeUnit.SECONDS)
            .handle((ignored, error) -> {
                for (String line : said) {
                    say(ctx, "Museum scale step: " + line);
                }
                String pair = pk[0] == null ? "the pair" : "the " + pk[0].a() + " and " + pk[0].b();
                say(ctx, error == null ? LINE + "PASS. " + said.size() + " steps, town " + townId + "; " + pair + " took their Poses scale through the "
                    + "reload, exactly they were replaced, once, the other residents untouched, and every second reconcile did nothing."
                    : LINE + "FAIL at " + root(error).getMessage());
                return null;
            });
    }

    /** Writes the file through the reload, reconciles: {@code changed} spawned and removed, every seat right, then nothing. */
    private static CompletableFuture<Void> phase(World home, World interior, MuseumHabitatCheck.Fixture fixture, Picks picks, UUID townId, Path file,
                                                 Map<String, Double> sizes, int changed, Map<String, Float> base, String name, List<String> said) {
        return CompletableFuture.runAsync(() -> {
            write(file, poses(picks, sizes));
            expectFromPack(picks, sizes, name);
        }, home).thenCompose(x -> CompletableFuture.supplyAsync(() -> {
            MuseumShow.Result r = MuseumShows.reconcile(context(townId, interior, fixture, null));
            Map<String, Stand> now = read(interior, fixture);
            String bad = wrong(now, base, sizes);
            MuseumShow.Result again = MuseumShows.reconcile(context(townId, interior, fixture, null));
            String facts = name + " (" + MuseumPoses.entries().size() + " entries in force from " + MuseumPoses.files() + ", " + MuseumPoses.refusals().size()
                + " refused): reconcile " + r + ", " + now.size() + " residents each exactly once at its size, " + scalesOf(picks, now) + "; again " + again;
            if (bad != null || r.spawned() != changed || r.removed() != changed || again.spawned() != 0 || again.removed() != 0) {
                throw new IllegalStateException(facts + (bad == null ? "" : "; " + bad));
            }
            said.add(facts);
            return null;
        }, interior));
    }

    private CompletableFuture<Void> after(CommandContext ctx) {
        UUID townId;
        String picksLine;
        Map<String, Float> base = new LinkedHashMap<>();
        try {
            List<String> lines = Files.readAllLines(marker());
            townId = UUID.fromString(lines.get(0).trim());
            picksLine = lines.get(1).trim();
            for (String line : lines.subList(2, lines.size())) {
                int eq = line.indexOf('=');
                if (eq > 0) {
                    base.put(line.substring(0, eq), Float.parseFloat(line.substring(eq + 1)));
                }
            }
        } catch (IOException | RuntimeException e) {
            say(ctx, LINE + "FAIL at setup: no marker, run museumscale first (" + e + ")");
            return CompletableFuture.completedFuture(null);
        }
        String name = MuseumInteriorService.worldName(townId);
        World already = Universe.get().getWorld(name);
        World[] box = new World[1];
        MuseumHabitatCheck.Fixture[] fx = new MuseumHabitatCheck.Fixture[1];
        UUID town = townId;
        return (already != null ? CompletableFuture.completedFuture(already) : Universe.get().loadWorld(name))
            .thenCompose(interior -> {
                box[0] = interior;
                fx[0] = fixture(interior);
                return MuseumDisplayService.wake(interior, MuseumHabitatCheck.wakeCells(fx[0]));
            })
            .thenCompose(x -> CompletableFuture.supplyAsync(() -> {
                World world = box[0];
                // The picks of the first boot, read from its marker (never picked again here).
                Picks p = Picks.parse(picksLine, fx[0]);
                if (p == null) {
                    throw new IllegalStateException("setup: the marker names no picks (" + picksLine + "); run museumscale again on this jar");
                }
                Map<String, Double> sizes = new LinkedHashMap<>();
                int unset = 0;
                for (String item : p.items()) {
                    MuseumPoses.Entry e = MuseumPoses.entry(p.kinds().get(item), item);
                    double s = e == null ? 0 : e.scale();
                    sizes.put(item, s);
                    unset += s > 0 ? 0 : 1;
                }
                int changed = unset;
                Map<String, Stand> before = read(world, fx[0]);
                // Read before any reconcile: what the restart kept (the pack's sizes of the last boot: 0.5).
                String keptBad = wrong(before, base, p.all(0.5));
                MuseumShow.Result r = MuseumShows.reconcile(context(town, world, fx[0], null));
                Map<String, Stand> now = read(world, fx[0]);
                String bad = wrong(now, base, sizes);
                MuseumShow.Result again = MuseumShows.reconcile(context(town, world, fx[0], null));
                StringBuilder out = new StringBuilder();
                out.append("after a restart, ").append(p.line()).append(", Poses entries in force ").append(sizes)
                    .append(" (").append(MuseumPoses.entries().size()).append(" entries from ").append(MuseumPoses.files()).append("). Read before any reconcile: ")
                    .append(keptBad == null ? before.size() + " residents each exactly once, the four picks at the 0.5 saved by the last boot, "
                        + "the rest at their old size" : "NOT as saved: " + keptBad)
                    .append("; ").append(body(p.a(), before.get(p.a()))).append("; ").append(body(p.b(), before.get(p.b())))
                    .append(". Reconcile ").append(r).append(" (want ").append(changed).append(" spawned and removed); then ").append(scalesOf(p, now))
                    .append(bad == null ? ", every resident exactly once at its size" : ", " + bad)
                    .append("; again ").append(again);
                boolean ok = keptBad == null && bad == null && r.spawned() == changed && r.removed() == changed && again.spawned() == 0 && again.removed() == 0;
                return (ok ? "PASS " : "FAIL ") + out;
            }, CompletableFuture.delayedExecutor(3, TimeUnit.SECONDS, box[0])))
            .orTimeout(60, TimeUnit.SECONDS)
            .handle((line, error) -> {
                say(ctx, LINE + (error == null ? line : "FAIL at " + root(error).getMessage()));
                return null;
            });
    }
}
