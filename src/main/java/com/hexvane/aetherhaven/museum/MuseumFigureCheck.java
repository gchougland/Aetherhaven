package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import com.hexvane.aetherhaven.museum.show.MuseumShow;
import com.hexvane.aetherhaven.museum.show.ShowFigure;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * {@code /ah test museumfigure}: armour figures on stub daises 24 cells above a fixture town's museum arrival, driven
 * through {@link MuseumShows#reconcile} (the call a placing makes) one piece at a time, every result read back from the
 * REAL entities in the world: one figure per dais, its armour ids slot by slot, its pose model, its yaw; a stray swept;
 * a figure on the Player mesh under our own id and a figure wearing an item id the server does not know (a removed
 * pack) left saved for the restart. {@code /ah test museumfigureafter}, after a restart: what came back from disk, the
 * respawn on wake, idempotence, the unknown piece left off (proofs P6, P8, P10).
 * OWNER: m2-figures.
 */
public final class MuseumFigureCheck extends AbstractAsyncCommand {
    /** Every line this command prints starts with this, then PASS or FAIL. */
    public static final String LINE = "Museum figure check: ";
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    static final String WING = "armoury";
    static final String ROOM = "figure_stub";
    static final String[] IRON = {"Armor_Iron_Head", "Armor_Iron_Chest", "Armor_Iron_Hands", "Armor_Iron_Legs"};
    static final String[] WOOL = {"Armor_Cloth_Wool_Head", "Armor_Cloth_Wool_Chest", "Armor_Cloth_Wool_Hands", "Armor_Cloth_Wool_Legs"};
    /** An item id no pack provides: what a saved figure carries after its pack was removed. */
    static final String GONE = "Aetherhaven_Museum_Removed_Pack_Helm";
    static final String DAIS = "Aetherhaven_Museum_Figure_Dais";
    static final String FORM = "Aetherhaven_Museum_Tailor_Form";

    public MuseumFigureCheck() {
        super("museumfigure", "Walk-in Museum: armour figures counted, read back and respawned (proofs P6, P8, P10)");
        setPermissionGroups("hytale:WorldEditor");
    }

    /** Called once from MuseumBootstrap.register. */
    static void register() {
        AetherhavenTestCommand.addFeatureCheck(new MuseumFigureCheck());
        AetherhavenTestCommand.addFeatureCheck(new After());
        AetherhavenTestCommand.addFeatureCheck(new Look());
        AetherhavenTestCommand.addFeatureCheck(new Clear());
    }

    /** Interior thread: removes every non-player entity in the stub box and empties the stub floor and fixture blocks. */
    static String clear(World world) {
        var store = world.getEntityStore().getStore();
        int[] box = boxes().get(0);
        List<com.hypixel.hytale.component.Ref<com.hypixel.hytale.server.core.universe.world.storage.EntityStore>> gone = new ArrayList<>();
        store.forEachChunk(com.hypixel.hytale.server.core.modules.entity.component.TransformComponent.getComponentType(),
            (com.hypixel.hytale.component.ArchetypeChunk<com.hypixel.hytale.server.core.universe.world.storage.EntityStore> chunk,
             com.hypixel.hytale.component.CommandBuffer<com.hypixel.hytale.server.core.universe.world.storage.EntityStore> buffer) -> {
                for (int i = 0; i < chunk.size(); i++) {
                    if (chunk.getComponent(i, com.hypixel.hytale.server.core.entity.entities.Player.getComponentType()) != null) {
                        continue;
                    }
                    var at = chunk.getComponent(i, com.hypixel.hytale.server.core.modules.entity.component.TransformComponent.getComponentType()).getPosition();
                    if (at.x >= box[0] && at.x < box[3] + 1 && at.y >= box[1] && at.y < box[4] + 1 && at.z >= box[2] && at.z < box[5] + 1) {
                        gone.add(chunk.getReferenceTo(i));
                    }
                }
            });
        for (var ref : gone) {
            if (ref.isValid()) {
                store.removeEntity(ref, com.hypixel.hytale.component.RemoveReason.REMOVE);
            }
        }
        int[] b = base();
        int blocks = 0;
        for (int x = b[0] - 2; x <= b[0] + 16; x++) {
            for (int z = b[2] - 2; z <= b[2] + 6; z++) {
                blocks += ChunkSectionBlockUtil.setBlockEmpty(world, x, b[1] - 1, z, 0) ? 1 : 0;
            }
        }
        for (Stub stub : STUBS) {
            int[] c = cell(stub);
            blocks += ChunkSectionBlockUtil.setBlockEmpty(world, c[0], c[1], c[2], 0) ? 1 : 0;
        }
        return "cleared " + gone.size() + " entities and " + blocks + " blocks of the stub; figures left in the box " + ShowFigure.find(world, boxes()).size();
    }

    /** {@code /ah test figureclear}: takes the look-at stub away again (player: this interior; console: the fixture town). */
    static final class Clear extends AbstractAsyncCommand {
        Clear() {
            super("figureclear", "Walk-in Museum: remove the figure check's stub row, figures and tilted weapons");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
            World world = null;
            if (ctx.isPlayer()) {
                var player = ctx.senderAsPlayerRef();
                world = player == null || !player.isValid() ? null : player.getStore().getExternalData().getWorld();
            } else {
                try {
                    world = Universe.get().getWorld(MuseumInteriorService.worldName(UUID.fromString(Files.readString(marker()).trim())));
                } catch (IOException | RuntimeException e) {
                    world = null;
                }
            }
            if (world == null || !MuseumInteriorService.isInterior(world)) {
                say(ctx, LINE + "CLEAR FAIL no museum interior to clear (stand in it, or run museumfigure first)");
                return CompletableFuture.completedFuture(null);
            }
            World w = world;
            return MuseumDisplayService.wake(w, wakeCells())
                .thenCompose(ignored -> CompletableFuture.supplyAsync(() -> clear(w), w))
                .orTimeout(60, TimeUnit.SECONDS)
                .handle((line, error) -> {
                    say(ctx, LINE + (error == null ? "CLEAR " + line : "CLEAR FAIL " + root(error)));
                    return null;
                });
        }
    }

    /**
     * {@code /ah test figure}, the person's look-at command (proof P3), run by a player standing in a museum interior:
     * the whole stub row 24 cells above the arrival (every pose, 0 to 4 pieces, the Atelier form, turned figures) and
     * a row of weapons drawn from their own model files with pitch and roll that are not zero. Fly up and look: do
     * the figures wear the armour and hold their poses, and does the sword hang point down, the axe lie across, the
     * shield lie flat? If pitch and roll are drawn, hung and crossed weapons are a data change (DESIGN 3.1).
     */
    static final class Look extends AbstractAsyncCommand {
        Look() {
            super("figure", "Walk-in Museum: lay out figures and tilted weapons above the arrival to look at (proof P3)");
            setPermissionGroups("hytale:WorldEditor");
        }

        record Weapon(String itemId, float pitch, float yaw, float roll, float scale) {}

        static final Weapon[] WEAPONS = {
            new Weapon("Weapon_Sword_Iron", (float) (Math.PI / 2), 0f, 0f, 1.0f),
            new Weapon("Weapon_Battleaxe_Iron", 0f, 0f, (float) (Math.PI / 2), 1.0f),
            new Weapon("Weapon_Shortbow_Iron", 0f, 0f, (float) (Math.PI / 4), 1.0f),
            new Weapon("Weapon_Shield_Iron", (float) (-Math.PI / 2), 0f, 0f, 0.8f),
        };

        private static <T> T none(T sample) {
            return null;
        }

        /** The item's own model file as a Model (the figure spike's recipe); null when the item has none. */
        @Nullable
        static com.hypixel.hytale.server.core.asset.type.model.config.Model itemModel(@Nonnull com.hypixel.hytale.server.core.asset.type.item.config.Item item, float scale) {
            if (item.getModel() == null || item.getTexture() == null) {
                return null;
            }
            com.hypixel.hytale.server.core.asset.type.model.config.Model t = com.hypixel.hytale.server.core.asset.type.model.config.Model.createUnitScaleModel(
                com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset.getAssetMap().getAsset("Player"));
            return new com.hypixel.hytale.server.core.asset.type.model.config.Model(
                "Aetherhaven_Exhibit_" + item.getId(), scale, none(t.getRandomAttachmentIds()), none(t.getAttachments()),
                com.hypixel.hytale.math.shape.Box.horizontallyCentered(0.5, 0.5, 0.5), item.getModel(), item.getTexture(), none(t.getGradientSet()), none(t.getGradientId()),
                0f, 0f, 0f, 0f, java.util.Map.of(), none(t.getCamera()), none(t.getLight()), none(t.getParticles()), none(t.getTrails()), none(t.getBlockCollisionEffects()),
                none(t.getPhysicsValues()), none(t.getDetailBoxes()), none(t.getPhobia()), none(t.getPhobiaModelAssetId()));
        }

        /** A model-only tilted weapon (look-at only: it is not saved and is never part of a museum). */
        static boolean spawnTilted(World world, Weapon w, double x, double y, double z) {
            var item = com.hypixel.hytale.server.core.asset.type.item.config.Item.getAssetMap().getAsset(w.itemId());
            var model = item == null ? null : itemModel(item, w.scale());
            if (model == null) {
                return false;
            }
            var store = world.getEntityStore().getStore();
            var rotation = new com.hypixel.hytale.math.vector.Rotation3f(w.pitch(), w.yaw(), w.roll());
            var holder = store.getRegistry().newHolder();
            holder.addComponent(com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId.getComponentType(),
                new com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId(store.getExternalData().takeNextNetworkId()));
            holder.addComponent(com.hypixel.hytale.server.core.modules.entity.component.TransformComponent.getComponentType(),
                new com.hypixel.hytale.server.core.modules.entity.component.TransformComponent(new org.joml.Vector3d(x, y, z), rotation));
            holder.addComponent(com.hypixel.hytale.server.core.modules.entity.component.HeadRotation.getComponentType(),
                new com.hypixel.hytale.server.core.modules.entity.component.HeadRotation(rotation));
            holder.addComponent(com.hypixel.hytale.server.core.modules.entity.component.Intangible.getComponentType(),
                com.hypixel.hytale.server.core.modules.entity.component.Intangible.INSTANCE);
            holder.ensureComponent(com.hypixel.hytale.server.core.entity.UUIDComponent.getComponentType());
            holder.addComponent(com.hypixel.hytale.server.core.modules.entity.component.ModelComponent.getComponentType(),
                new com.hypixel.hytale.server.core.modules.entity.component.ModelComponent(model));
            var ref = store.addEntity(holder, com.hypixel.hytale.component.AddReason.SPAWN);
            return ref != null && ref.isValid();
        }

        @Override
        protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
            var player = ctx.isPlayer() ? ctx.senderAsPlayerRef() : null;
            World interior = player == null || !player.isValid() ? null : player.getStore().getExternalData().getWorld();
            if (interior == null || !MuseumInteriorService.isInterior(interior)) {
                say(ctx, LINE + "FAIL stand inside a museum interior first (/ah museum enter), then run /ah test figure");
                return CompletableFuture.completedFuture(null);
            }
            UUID townId = UUID.nameUUIDFromBytes(interior.getName().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return MuseumDisplayService.wake(interior, wakeCells())
                .thenCompose(ignored -> CompletableFuture.supplyAsync(() -> {
                    String report = run(interior, townId, true);
                    int[] b = base();
                    int tilted = 0;
                    for (int i = 0; i < WEAPONS.length; i++) {
                        tilted += spawnTilted(interior, WEAPONS[i], b[0] + 0.5 + 3 * i, b[1] + 1.5, b[2] + 6.5) ? 1 : 0;
                    }
                    return report + " Tilted weapons " + tilted + " of " + WEAPONS.length + " at z " + (b[2] + 6)
                        + " (sword pitch 90, axe roll 90, bow roll 45, shield pitch -90). Figures at y " + (b[1] + 1) + ", fly up 24 to look."
                        + " When done: /ah test figureclear (the weapons are not saved and come back blank after a reload).";
                }, interior))
                .orTimeout(90, TimeUnit.SECONDS)
                .handle((line, error) -> {
                    say(ctx, LINE + (error == null ? line : "FAIL " + root(error)));
                    return null;
                });
        }
    }

    // ------------------------------------------------------------------------------------------- the stub

    static Path marker() {
        return AetherhavenPlugin.get().getDataDirectory().resolve("museum-figure-check-town.txt");
    }

    static int[] base() {
        int[] arrival = MuseumInteriorLayout.current().arrival();
        return new int[] {arrival[0] - 8, arrival[1] + 24, arrival[2] + 4};
    }

    /** The stub mounts: iron (stepped 0..4), p1, p2, p3 (one, two, three pieces), wool (tailor form, whole), probe, pack. */
    record Stub(String id, String kind, int dx, int dz, float yaw, String[] items, String pose, String poseComplete) {}

    static final Stub[] STUBS = {
        new Stub("iron", "figure_dais", 0, 0, 0f, IRON, "Rest", "Proud"),
        new Stub("p1", "figure_dais", 3, 0, 0f, IRON, "Rest", "Proud"),
        new Stub("p2", "figure_dais", 6, 0, 90f, IRON, "Rest", "Proud"),
        new Stub("p3", "figure_dais", 9, 0, 180f, IRON, "Rest", "Proud"),
        new Stub("wool", "tailor_form", 12, 0, 0f, WOOL, null, null),
        new Stub("probe", "figure_dais", 0, 4, 0f, IRON, "Probe", "Probe"),
        new Stub("pack", "figure_dais", 3, 4, 0f, new String[] {GONE, "Armor_Iron_Chest"}, "Rest", "Proud"),
    };

    static int[] cell(Stub stub) {
        int[] b = base();
        return new int[] {b[0] + stub.dx(), b[1], b[2] + stub.dz()};
    }

    /** The seat height above the fixture cell, as m2-art-figure's Fixtures json says (dais 0.5, tailor form 0.375). */
    static double seatHeight(Stub stub) {
        return "tailor_form".equals(stub.kind()) ? 0.375 : 0.5;
    }

    static MuseumMount mount(Stub stub) {
        int[] c = cell(stub);
        List<MuseumSeat> seats = new ArrayList<>();
        for (int i = 0; i < stub.items().length; i++) {
            seats.add(new MuseumSeat(ROOM, stub.id(), null, i, WING, stub.items()[i], List.of(), stub.id(), MuseumShows.FIGURE,
                c[0] + 0.5, c[1] + seatHeight(stub), c[2] + 0.5, stub.yaw(), 0));
        }
        return new MuseumMount(ROOM, stub.id(), WING, c[0], c[1], c[2], stub.kind(), "south", List.<int[]>of(c), List.of(), 0, stub.pose(), stub.poseComplete(), seats);
    }

    static MuseumPlanGenerator.Plan plan() {
        List<MuseumMount> mounts = new ArrayList<>();
        for (Stub stub : STUBS) {
            mounts.add(mount(stub));
        }
        return new MuseumPlanGenerator.Plan(List.of(), mounts, List.of(), List.of(), List.of(), List.of(), "figure-check");
    }

    static List<int[]> boxes() {
        int[] b = base();
        return List.<int[]>of(new int[] {b[0] - 3, b[1] - 1, b[2] - 3, b[0] + 18, b[1] + 4, b[2] + 7});
    }

    static List<int[]> wakeCells() {
        int[] box = boxes().get(0);
        return MuseumDisplayService.sectionCells(box[0], box[1], box[2], box[3], box[4], box[5]);
    }

    static void give(TownMuseum record, String itemId) {
        record.wing(WING).donated().put(itemId, new TownMuseum.Donation("Figure check", null, 1L));
    }

    /** The record of the finished stub: iron whole, p1..p3 with 1, 2, 3 pieces, wool whole, probe whole, pack whole. */
    static TownMuseum finalRecord() {
        TownMuseum record = new TownMuseum();
        for (String id : IRON) {
            give(record, id);
        }
        for (String id : WOOL) {
            give(record, id);
        }
        give(record, GONE);
        return record;
    }

    /** Separate wing records per mount would need separate wings; p1..p3 share the iron ids, so they get their own wings. */
    static MuseumPlanGenerator.Plan planWithOwnWings(int ironPieces) {
        List<MuseumMount> mounts = new ArrayList<>();
        for (Stub stub : STUBS) {
            MuseumMount m = mount(stub);
            String wing = switch (stub.id()) {
                case "iron" -> "fig_iron_" + ironPieces;
                case "p1" -> "fig_p1";
                case "p2" -> "fig_p2";
                case "p3" -> "fig_p3";
                default -> WING;
            };
            List<MuseumSeat> seats = new ArrayList<>();
            for (MuseumSeat s : m.seats()) {
                seats.add(new MuseumSeat(s.roomId(), s.mountId(), null, s.seat(), wing, s.itemId(), List.of(), s.setId(), s.show(), s.x(), s.y(), s.z(), s.yawDegrees(), 0));
            }
            mounts.add(new MuseumMount(m.roomId(), m.id(), wing, m.x(), m.y(), m.z(), m.kind(), m.facing(), m.cells(), m.use(), 0, m.pose(), m.poseComplete(), seats));
        }
        return new MuseumPlanGenerator.Plan(List.of(), mounts, List.of(), List.of(), List.of(), List.of(), "figure-check");
    }

    static TownMuseum recordWith(int ironPieces) {
        TownMuseum record = finalRecord();
        for (int i = 0; i < ironPieces; i++) {
            record.wing("fig_iron_" + ironPieces).donated().put(IRON[i], new TownMuseum.Donation("Figure check", null, 1L));
        }
        for (int n = 1; n <= 3; n++) {
            for (int i = 0; i < n; i++) {
                record.wing("fig_p" + n).donated().put(IRON[i], new TownMuseum.Donation("Figure check", null, 1L));
            }
        }
        return record;
    }

    static String expectedArmor(String[] items, int pieces) {
        String[] slots = {"", "", "", ""};
        for (int i = 0; i < pieces && i < items.length; i++) {
            int slot = ShowFigure.slotOf(items[i]);
            if (slot >= 0) {
                slots[slot] = items[i];
            }
        }
        return String.join("|", slots);
    }

    @Nullable
    static ShowFigure.Found only(List<ShowFigure.Found> all, Stub stub, StringBuilder problems) {
        int[] c = cell(stub);
        ShowFigure.Found one = null;
        int n = 0;
        for (ShowFigure.Found f : all) {
            if (Math.abs(f.x() - (c[0] + 0.5)) <= 0.5 && Math.abs(f.z() - (c[2] + 0.5)) <= 0.5 && Math.abs(f.y() - (c[1] + 1.0)) <= 1.0) {
                one = f;
                n++;
            }
        }
        if (n != 1) {
            problems.append(stub.id()).append(" has ").append(n).append(" figures; ");
            return null;
        }
        return one;
    }

    static void expect(List<ShowFigure.Found> all, Stub stub, String model, String armor, StringBuilder problems, StringBuilder facts) {
        ShowFigure.Found f = only(all, stub, problems);
        if (f == null) {
            return;
        }
        facts.append(stub.id()).append("=").append(ShowFigure.describe(f)).append("; ");
        if (!f.modelId().equals(model)) {
            problems.append(stub.id()).append(" model ").append(f.modelId()).append(" not ").append(model).append("; ");
        }
        if (!f.armor().equals(armor)) {
            problems.append(stub.id()).append(" armour [").append(f.armor()).append("] not [").append(armor).append("]; ");
        }
        if (Math.abs(f.yaw() - (float) Math.toRadians(stub.yaw())) > 0.02f) {
            problems.append(stub.id()).append(" yaw ").append(f.yaw()).append("; ");
        }
    }

    /** The raw stack in one armour slot of the figure standing on a cell, null-safe, without the empty test. */
    static String rawSlot(World world, int[] cell, int slot) {
        for (ShowFigure.Found f : ShowFigure.findAll(world)) {
            if (Math.abs(f.x() - (cell[0] + 0.5)) <= 0.5 && Math.abs(f.z() - (cell[2] + 0.5)) <= 0.5 && f.ref().isValid()) {
                com.hypixel.hytale.server.core.inventory.InventoryComponent.Armor worn =
                    world.getEntityStore().getStore().getComponent(f.ref(), com.hypixel.hytale.server.core.inventory.InventoryComponent.Armor.getComponentType());
                if (worn == null) {
                    return "no armour component";
                }
                com.hypixel.hytale.server.core.inventory.ItemStack stack = worn.getInventory().getItemStack((short) slot);
                return stack == null ? "null" : "'" + stack.getItemId() + "' x" + stack.getQuantity();
            }
        }
        return "no figure";
    }

    static String p(String pose) {
        return ShowFigure.MODEL_PREFIX + pose;
    }

    static void say(CommandContext ctx, String said) {
        String text = MuseumInteriorService.checkLine(said);
        ctx.sendMessage(Message.raw(text));
        LOGGER.atInfo().log(text);
    }

    static Throwable root(Throwable error) {
        Throwable cause = error;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause;
    }

    /** Interior thread: floor, stub fixture blocks, the stepped iron figure, then the final state. Returns the report. */
    /**
     * The reconcile a placing or a wake makes. In the console fixture town: the full dispatcher. In a player's own
     * interior ({@code figureOnly}): only the figure show's reconcile and sweep, so a synthetic record never reaches
     * the other ways (water, stages, set pieces, item sweeps) of a real museum.
     */
    static MuseumShow.Result dispatch(MuseumShow.Context ctx, boolean figureOnly) {
        if (!figureOnly) {
            return MuseumShows.reconcile(ctx);
        }
        MuseumShow figure = MuseumShows.of(MuseumShows.FIGURE);
        MuseumShow.Result r = figure.reconcile(ctx);
        return ctx.placed() != null ? r : r.plus(new MuseumShow.Result(0, figure.sweep(ctx), 0));
    }

    static String run(World world, UUID townId) {
        return run(world, townId, false);
    }

    static String run(World world, UUID townId, boolean figureOnly) {
        StringBuilder facts = new StringBuilder();
        StringBuilder problems = new StringBuilder();
        int[] b = base();
        for (int x = b[0] - 2; x <= b[0] + 16; x++) {
            for (int z = b[2] - 2; z <= b[2] + 6; z++) {
                ChunkSectionBlockUtil.setBlockByKey(world, x, b[1] - 1, z, "Rock_Stone", 0);
            }
        }
        for (Stub stub : STUBS) {
            int[] c = cell(stub);
            ChunkSectionBlockUtil.setBlockByKey(world, c[0], c[1], c[2], "tailor_form".equals(stub.kind()) ? FORM : DAIS, 0);
        }
        // The stepped figure: 0, 1, 2, 3, 4 pieces, each a placing (MuseumShows.reconcile with that seat as placed).
        Stub iron = STUBS[0];
        for (int k = 0; k <= 4; k++) {
            MuseumPlanGenerator.Plan plan = planWithOwnWings(k);
            TownMuseum record = recordWith(k);
            MuseumSeat placed = k == 0 ? null : plan.mounts().get(0).seats().get(k - 1);
            MuseumShow.Result first = dispatch(new MuseumShow.Context(townId, world, plan, record, boxes(), placed), figureOnly);
            MuseumShow.Result again = MuseumShows.of(MuseumShows.FIGURE).reconcile(new MuseumShow.Context(townId, world, plan, record, boxes(), null));
            List<ShowFigure.Found> all = ShowFigure.find(world, boxes());
            StringBuilder step = new StringBuilder();
            expect(all, iron, p(k == 4 ? "Proud" : "Rest"), expectedArmor(IRON, k), problems, step);
            facts.append("iron ").append(k).append(" pieces: reconcile +").append(first.spawned()).append(" -").append(first.removed())
                .append(", again +").append(again.spawned()).append(" -").append(again.removed()).append(" =").append(again.kept()).append(", ").append(step);
            if (!again.nothingToDo()) {
                problems.append("second reconcile at ").append(k).append(" pieces did something; ");
            }
        }
        // A stray: a museum figure on no mount, swept by the full reconcile.
        ShowFigure.spawnRaw(world, p("Rest"), b[0] + 15.5, b[1] + 1.0, b[2] + 0.5, 0f, new String[] {"", "", "", ""});
        MuseumPlanGenerator.Plan plan = planWithOwnWings(4);
        TownMuseum record = recordWith(4);
        MuseumShow.Context ctx = new MuseumShow.Context(townId, world, plan, record, boxes(), null);
        MuseumShow.Result full = dispatch(ctx, figureOnly);
        // The removed-pack piece: rewrite the pack figure as it was while its pack was installed (unknown id worn).
        String packNote;
        Stub pack = STUBS[6];
        int[] pc = cell(pack);
        for (ShowFigure.Found f : ShowFigure.find(world, boxes())) {
            if (Math.abs(f.x() - (pc[0] + 0.5)) <= 0.5 && Math.abs(f.z() - (pc[2] + 0.5)) <= 0.5) {
                world.getEntityStore().getStore().removeEntity(f.ref(), com.hypixel.hytale.component.RemoveReason.REMOVE);
            }
        }
        try {
            packNote = "pack figure written with the unknown id: "
                + ShowFigure.spawnRaw(world, p("Proud"), pc[0] + 0.5, pc[1] + seatHeight(pack), pc[2] + 0.5, 0f, new String[] {GONE, "Armor_Iron_Chest", "", ""});
        } catch (RuntimeException e) {
            packNote = "pack figure with an unknown id could not be built: " + e;
            problems.append("unknown id refused by ItemStack: ").append(e).append("; ");
        }
        List<ShowFigure.Found> all = ShowFigure.find(world, boxes());
        StringBuilder end = new StringBuilder();
        expect(all, STUBS[1], p("Rest"), expectedArmor(IRON, 1), problems, end);
        expect(all, STUBS[2], p("Rest"), expectedArmor(IRON, 2), problems, end);
        expect(all, STUBS[3], p("Rest"), expectedArmor(IRON, 3), problems, end);
        expect(all, STUBS[4], p("Bow"), expectedArmor(WOOL, 4), problems, end);
        expect(all, STUBS[5], p("Probe"), expectedArmor(IRON, 4), problems, end);
        // Fact, not a pass condition: what the engine keeps in a slot written with an id it does not know.
        // With the throwaway pack installed (P10 run) the helm is real armour and is worn; without it the slot is empty.
        boolean packInstalled = ShowFigure.slotOf(GONE) == 0;
        expect(all, pack, p("Proud"), (packInstalled ? GONE : "") + "|Armor_Iron_Chest||", problems, end);
        packNote += ", pack helm installed " + packInstalled;
        packNote += ", its head slot holds " + rawSlot(world, pc, 0);
        int stray = 0;
        for (ShowFigure.Found f : all) {
            stray += Math.abs(f.x() - (b[0] + 15.5)) < 0.5 && Math.abs(f.z() - (b[2] + 0.5)) < 0.5 ? 1 : 0;
        }
        if (stray != 0) {
            problems.append("stray figure not swept; ");
        }
        int pieces = MuseumShows.of(MuseumShows.FIGURE).count(ctx);
        facts.append("full reconcile +").append(full.spawned()).append(" -").append(full.removed()).append(" (stray swept: ").append(stray == 0).append("); ")
            .append(packNote).append("; figures in the world ").append(all.size()).append(", pieces counted ").append(pieces).append("; ").append(end);
        return (problems.length() == 0 ? "PASS " : "FAIL " + problems + " | ") + facts;
    }

    @Override
    protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
        World home = Universe.get().getDefaultWorld();
        if (home == null) {
            say(ctx, LINE + "FAIL no default world");
            return CompletableFuture.completedFuture(null);
        }
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        UUID townId = UUID.randomUUID();
        World[] box = new World[1];
        return CompletableFuture.supplyAsync(() -> {
            TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
            TownRecord town = new TownRecord(townId, UUID.randomUUID(), home.getName(), 6400, 128, 6400, 1, 1, System.currentTimeMillis());
            town.setDisplayName("Museum Figure Fixture");
            tm.putTown(town);
            return town;
        }, home)
            .thenCompose(town -> MuseumInteriorService.open(home, townId, new Transform(0.5, 130.0, 0.5)))
            .thenCompose(interior -> {
                box[0] = interior;
                try {
                    Files.writeString(marker(), townId.toString());
                } catch (IOException e) {
                    throw new IllegalStateException("marker: " + e);
                }
                return MuseumDisplayService.wake(interior, wakeCells());
            })
            .thenCompose(ignored -> CompletableFuture.supplyAsync(() -> run(box[0], townId), box[0]))
            .orTimeout(90, TimeUnit.SECONDS)
            .handle((line, error) -> {
                say(ctx, LINE + (error == null ? line : "FAIL " + root(error)));
                return null;
            });
    }

    /** After a restart: what came back, then the reconcile of a wake, then idempotence, read from the entities. */
    static final class After extends AbstractAsyncCommand {
        After() {
            super("museumfigureafter", "Walk-in Museum: armour figures after a restart (proofs P6, P10)");
            setPermissionGroups("hytale:WorldEditor");
        }

        static String afterRun(World world, UUID townId) {
            return afterRun(world, townId, false);
        }

        static String afterRun(World world, UUID townId, boolean figureOnly) {
            StringBuilder facts = new StringBuilder();
            StringBuilder problems = new StringBuilder();
            List<ShowFigure.Found> back = ShowFigure.find(world, boxes());
            int loaded = 0;
            for (ShowFigure.Found f : back) {
                loaded += f.moving() ? 0 : 1;
                facts.append("back: ").append(ShowFigure.describe(f)).append("; ");
            }
            // A fact, not a pass condition: the pass is the state after the wake reconcile.
            facts.append(back.size()).append(" of ").append(STUBS.length).append(" figures came back from disk; pack head slot on load ")
                .append(rawSlot(world, cell(STUBS[6]), 0)).append("; ");
            MuseumPlanGenerator.Plan plan = planWithOwnWings(4);
            TownMuseum record = recordWith(4);
            MuseumShow.Context ctx = new MuseumShow.Context(townId, world, plan, record, boxes(), null);
            MuseumShow.Result wake = dispatch(ctx, figureOnly);
            MuseumShow.Result again = MuseumShows.of(MuseumShows.FIGURE).reconcile(ctx);
            List<ShowFigure.Found> now = ShowFigure.find(world, boxes());
            StringBuilder end = new StringBuilder();
            expect(now, STUBS[0], p("Proud"), expectedArmor(IRON, 4), problems, end);
            expect(now, STUBS[1], p("Rest"), expectedArmor(IRON, 1), problems, end);
            expect(now, STUBS[2], p("Rest"), expectedArmor(IRON, 2), problems, end);
            expect(now, STUBS[3], p("Rest"), expectedArmor(IRON, 3), problems, end);
            expect(now, STUBS[4], p("Bow"), expectedArmor(WOOL, 4), problems, end);
            expect(now, STUBS[5], p("Probe"), expectedArmor(IRON, 4), problems, end);
            expect(now, STUBS[6], p("Proud"), "|Armor_Iron_Chest||", problems, end);
            if (!again.nothingToDo()) {
                problems.append("second reconcile after the wake did something; ");
            }
            facts.append("loaded without movement state ").append(loaded).append("; wake reconcile +").append(wake.spawned()).append(" -").append(wake.removed())
                .append(", again +").append(again.spawned()).append(" -").append(again.removed()).append(" =").append(again.kept())
                .append("; pieces counted ").append(MuseumShows.of(MuseumShows.FIGURE).count(ctx)).append("; now: ").append(end);
            return (problems.length() == 0 ? "AFTER PASS " : "AFTER FAIL " + problems + " | ") + facts;
        }

        @Override
        protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
            if (ctx.isPlayer()) {
                // A player in an interior after /ah test figure: the same read, figure show only, in that interior.
                var player = ctx.senderAsPlayerRef();
                World here = player == null || !player.isValid() ? null : player.getStore().getExternalData().getWorld();
                if (here == null || !MuseumInteriorService.isInterior(here)) {
                    say(ctx, LINE + "AFTER FAIL stand inside the museum interior where /ah test figure ran");
                    return CompletableFuture.completedFuture(null);
                }
                UUID id = UUID.nameUUIDFromBytes(here.getName().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                return MuseumDisplayService.wake(here, wakeCells())
                    .thenCompose(ignored -> CompletableFuture.supplyAsync(() -> afterRun(here, id, true), here))
                    .orTimeout(90, TimeUnit.SECONDS)
                    .handle((line, error) -> {
                        say(ctx, LINE + (error == null ? line : "AFTER FAIL " + root(error)));
                        return null;
                    });
            }
            UUID townId;
            try {
                townId = UUID.fromString(Files.readString(marker()).trim());
            } catch (IOException | RuntimeException e) {
                say(ctx, LINE + "AFTER FAIL no marker (run museumfigure first): " + e);
                return CompletableFuture.completedFuture(null);
            }
            String name = MuseumInteriorService.worldName(townId);
            World already = Universe.get().getWorld(name);
            CompletableFuture<World> world = already != null ? CompletableFuture.completedFuture(already) : Universe.get().loadWorld(name);
            World[] box = new World[1];
            return world.thenCompose(interior -> {
                box[0] = interior;
                return MuseumDisplayService.wake(interior, wakeCells());
            })
                .thenCompose(ignored -> CompletableFuture.supplyAsync(() -> afterRun(box[0], townId), CompletableFuture.delayedExecutor(3, TimeUnit.SECONDS, box[0])))
                .orTimeout(90, TimeUnit.SECONDS)
                .handle((line, error) -> {
                    say(ctx, LINE + (error == null ? line : "AFTER FAIL " + root(error)));
                    return null;
                });
        }
    }
}
