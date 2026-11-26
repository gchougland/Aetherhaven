package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import com.hexvane.aetherhaven.museum.show.ShowBlock;
import com.hexvane.aetherhaven.museum.show.ShowFigure;
import com.hexvane.aetherhaven.museum.show.ShowSpecimen;
import com.hypixel.hytale.assetstore.AssetPack;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.AssetModule;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.entity.component.PersistentModel;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PreventPickup;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * The Museum Exhibit Editor's server side (m2-poses; the editor's DESIGN 4.4, 4.8, 5.3, 5.4):
 *
 * <ul>
 *   <li>{@code /ah test museumseats}: one SEAT LINE per seated exhibit of the current plan, in exactly the editor's
 *       format (keys, order, rounding, ordinal order by id), logged as {@code Museum seat line: <json>}, and the SEAT
 *       DUMP {@code museum_seats.jsonl} in the server's folder (a header line, then the lines) that the editor loads.
 *       The way is the way this server really uses.</li>
 *   <li>{@code /ah test museumposes}: on the slice check's town (run {@code museumslice} first, once), every shown
 *       item, posed and specimen exhibit's entity carries the numbers of the editor's formulas, worked out here from
 *       the kind files, the room's mount and the Poses entries alone (not through the shows' code); and a second
 *       reconcile does nothing.</li>
 *   <li>{@code /ah test museumposesreload}: with a FOLDER pack {@code AetherhavenTest:PoseLive} installed, writes its
 *       Poses file twice and empties it, each time through the same reload {@code /ah reload} runs, and proves the
 *       standing exhibits are re-posed by the reconcile, with no restart.</li>
 * </ul>
 */
public final class MuseumPosesCheck {
    static final String SEATS_LINE = "Museum seat lines: ";
    static final String POSES_LINE = "Museum poses check: ";
    static final String RELOAD_LINE = "Museum poses reload check: ";
    static final String LIVE_PACK = "AetherhavenTest:PoseLive";
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    private MuseumPosesCheck() {}

    /** Called once from MuseumBootstrap.register. */
    static void register() {
        AetherhavenTestCommand.addFeatureCheck(new Seats());
        AetherhavenTestCommand.addFeatureCheck(new Poses());
        AetherhavenTestCommand.addFeatureCheck(new Reload());
    }

    private static void say(CommandContext ctx, String text) {
        ctx.sendMessage(Message.raw(text));
        LOGGER.atInfo().log("%s", text);
    }

    private static Throwable root(Throwable t) {
        while (t.getCause() != null && t.getCause() != t) {
            t = t.getCause();
        }
        return t;
    }

    // ================================================================================================== seat lines

    /** One seat line: its id (the sort key) and its text. */
    record SeatLine(@Nonnull String id, @Nonnull String way, boolean level2, @Nonnull String text) {}

    static String fixed(double value, int decimals) {
        String s = String.format(Locale.ROOT, "%." + decimals + "f", value);
        if (s.startsWith("-") && s.substring(1).replace("0", "").replace(".", "").isEmpty()) {
            s = s.substring(1);
        }
        return s;
    }

    static String yawText(double degrees) {
        String y = fixed(((degrees % 360.0) + 360.0) % 360.0, 3);
        return "360.000".equals(y) ? "0.000" : y;
    }

    private static String quote(String s) {
        return "\"" + (s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"")) + "\"";
    }

    /** The way this server really shows a seat's own exhibit (DisplayService.wayOf without a record: no alias). */
    @Nonnull
    static String trueWay(@Nonnull MuseumSeat seat, @Nullable String kind) {
        String way = blockOrOwnWay(seat);
        // m2-game2: a block seat with a Level 2 entry stands as an item display (MuseumDisplayService.wayOf).
        return MuseumShows.BLOCK.equals(way) && MuseumPoses.entry(kind, seat.itemId()) != null ? MuseumShows.ITEM : way;
    }

    /** m2-game2: whether a seat that would stand as a block is shown as an item display because of its Level 2 entry. */
    static boolean fromBlock(@Nonnull MuseumSeat seat, @Nullable String kind) {
        return seat.itemId() != null && MuseumPoses.entry(kind, seat.itemId()) != null && MuseumShows.BLOCK.equals(blockOrOwnWay(seat));
    }

    @Nonnull
    private static String blockOrOwnWay(@Nonnull MuseumSeat seat) {
        String show = seat.show();
        if (seat.itemId() == null || !(MuseumShows.POSED.equals(show) || MuseumShows.BLOCK.equals(show))) {
            return show;
        }
        if (MuseumShows.POSED.equals(show)) {
            Item item = Item.getAssetMap().getAsset(seat.itemId());
            if (item != null && item.getModel() != null && item.getTexture() != null) {
                return MuseumShows.POSED;
            }
        }
        return MuseumDisplayService.blockOf(seat.wingId(), seat.itemId(), seat.itemId()) != null ? MuseumShows.BLOCK : MuseumShows.ITEM;
    }

    /** Every seated exhibit of a plan as a seat line, sorted by id (ordinal). */
    @Nonnull
    static List<SeatLine> seatLines(@Nonnull MuseumPlanGenerator.Plan plan) {
        TreeMap<String, SeatLine> sorted = new TreeMap<>();
        for (MuseumMount mount : plan.mounts()) {
            MuseumSeat first = mount.seats().isEmpty() ? null : mount.seats().get(0);
            for (MuseumSeat seat : mount.seats()) {
                if (seat.itemId() == null) {
                    continue;
                }
                String id = seat.roomId() + "/" + mount.id() + "#" + seat.seat();
                sorted.put(id, line(plan, id, mount.kind(), mount, first, seat));
            }
        }
        for (MuseumHabitat habitat : plan.habitats()) {
            for (MuseumSeat seat : habitat.residents()) {
                if (seat.itemId() == null) {
                    continue;
                }
                String id = seat.roomId() + "/habitat:" + habitat.id() + "#" + seat.seat();
                sorted.put(id, line(plan, id, "habitat:" + habitat.id(), null, null, seat));
            }
        }
        return new ArrayList<>(sorted.values());
    }

    private static SeatLine line(MuseumPlanGenerator.Plan plan, String id, String kind, @Nullable MuseumMount mount, @Nullable MuseumSeat first,
                                 MuseumSeat seat) {
        String way = trueWay(seat, mount == null ? null : mount.kind());
        boolean fromBlock = mount != null && fromBlock(seat, mount.kind());
        MuseumPlanGenerator.Room room = plan.room(seat.roomId());
        int[] origin = room == null ? new int[] {0, 0, 0} : new int[] {room.originX(), room.originY(), room.originZ()};
        int turn = room == null ? 0 : room.rotation();
        String itemId = seat.itemId();
        double[] pos = {seat.x(), seat.y(), seat.z()};
        double[] rot = null;
        Double scale = null;
        boolean level2 = false;
        switch (way) {
            case MuseumShows.ITEM -> {
                // m2-game2: the item way sends the Level 2 entry's pitch and roll (0 without one); a block seat shown
                // as an item prints its data scale (the entry's, else 1) before the block factor.
                float[] tilt = MuseumDisplayService.itemTiltOf(plan, seat);
                rot = new double[] {tilt[0], MuseumDisplayService.yawOf(plan, seat, itemId, false), tilt[1]};
                scale = (double) MuseumDisplayService.itemScaleOf(plan, seat, itemId, fromBlock);
                level2 = MuseumPoses.entry(kind, itemId) != null;
            }
            case MuseumShows.POSED -> {
                MuseumFixtureKind.Pose angles = MuseumDisplayService.anglesOf(plan, seat, itemId);
                rot = new double[] {angles.pitch(), MuseumDisplayService.yawOf(plan, seat, itemId, true), angles.roll()};
                scale = (double) MuseumDisplayService.scaleOf(plan, seat, itemId);
                level2 = MuseumPoses.entry(kind, itemId) != null;
            }
            case MuseumShows.SPECIMEN -> {
                float[] yawScale = ShowSpecimen.yawScaleOf(plan, seat);
                float[] tilt = ShowSpecimen.tiltOf(plan, seat);
                rot = new double[] {tilt[0], yawScale[0], tilt[1]};
                scale = (double) yawScale[1];
                level2 = MuseumPoses.entry(kind, itemId) != null;
            }
            case MuseumShows.FIGURE -> {
                MuseumSeat lead = first != null ? first : seat;
                pos = new double[] {lead.x(), lead.y(), lead.z()};
                rot = new double[] {0, mount == null ? lead.yawDegrees() : ShowFigure.yawDegreesOf(mount, lead), 0};
                scale = 1.0;
                level2 = MuseumPoses.entry(kind, lead.itemId()) != null;
            }
            case MuseumShows.BLOCK -> {
                int[] cell = ShowBlock.cellOf(plan, seat);
                pos = new double[] {cell[0], cell[1], cell[2]};
            }
            case MuseumShows.STAGE -> {
                if (mount != null) {
                    pos = new double[] {mount.x(), mount.y(), mount.z()};
                }
            }
            default -> {
                // habitat, creature: the home or seat point as the plan has it; the yaw as spawned; a size only when
                // the room slot or (m2-scale) a Level 2 entry sets one (a fit scale is the show's own and is not
                // printed). The habitat's entry is keyed by its hatch or gate (ShowHabitat.kindOf), a caged
                // creature's by its mount's kind; only the entry's scale is used.
                rot = new double[] {0, seat.yawDegrees(), 0};
                MuseumHabitat habitat = seat.habitatId() == null ? null : plan.habitat(seat.roomId(), seat.habitatId());
                String entryKind = habitat != null ? com.hexvane.aetherhaven.museum.show.ShowHabitat.kindOf(habitat) : mount == null ? null : mount.kind();
                MuseumPoses.Entry entry = MuseumPoses.entry(entryKind, itemId);
                level2 = entry != null && entry.scale() > 0;
                scale = seat.scale() > 0 ? Double.valueOf(seat.scale()) : level2 ? Double.valueOf(entry.scale()) : null;
            }
        }
        boolean blockish = MuseumShows.BLOCK.equals(way) || MuseumShows.STAGE.equals(way);
        StringBuilder text = new StringBuilder(220);
        text.append("{\"id\":").append(quote(id)).append(",\"way\":").append(quote(way)).append(",\"kind\":").append(quote(kind))
            .append(",\"item\":").append(quote(itemId))
            .append(",\"origin\":[").append(origin[0]).append(',').append(origin[1]).append(',').append(origin[2]).append(']')
            .append(",\"turn\":").append(turn)
            .append(",\"pos\":[").append(fixed(pos[0], 4)).append(',').append(fixed(pos[1], 4)).append(',').append(fixed(pos[2], 4)).append(']')
            .append(",\"rotDeg\":");
        if (blockish || rot == null) {
            text.append("null");
        } else {
            text.append('[').append(fixed(rot[0], 3)).append(',').append(yawText(rot[1])).append(',').append(fixed(rot[2], 3)).append(']');
        }
        text.append(",\"scale\":").append(blockish || scale == null ? "null" : fixed(scale, 4));
        text.append(",\"level2\":").append(level2).append('}');
        return new SeatLine(id, way, level2, text.toString());
    }

    @Nonnull
    static String jarName() {
        try {
            var source = MuseumPosesCheck.class.getProtectionDomain().getCodeSource();
            return source == null ? "" : Path.of(source.getLocation().toURI()).getFileName().toString();
        } catch (Exception e) {
            return "";
        }
    }

    /** Writes the seat dump and returns the lines. */
    @Nonnull
    static List<SeatLine> writeDump(@Nonnull MuseumPlanGenerator.Plan plan, @Nonnull Path file) throws IOException {
        List<SeatLine> lines = seatLines(plan);
        StringBuilder out = new StringBuilder();
        out.append("{\"header\":\"museum_seats\",\"schema\":1,\"plan\":").append(quote(plan.signature())).append(",\"jar\":").append(quote(jarName()))
            .append(",\"level2Read\":true}\n");
        for (SeatLine line : lines) {
            out.append(line.text()).append('\n');
        }
        Files.writeString(file, out.toString(), StandardCharsets.UTF_8);
        return lines;
    }

    static final class Seats extends AbstractAsyncCommand {
        Seats() {
            super("museumseats", "Walk-in Museum: print one seat line per seated exhibit and write museum_seats.jsonl for the exhibit editor");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
            try {
                MuseumPlanGenerator.Plan plan = MuseumPlanGenerator.current();
                if (plan.isEmpty()) {
                    say(ctx, SEATS_LINE + "FAIL at plan: the museum plan is empty on this server");
                    return CompletableFuture.completedFuture(null);
                }
                Path file = Path.of("museum_seats.jsonl").toAbsolutePath();
                List<SeatLine> lines = writeDump(plan, file);
                Map<String, Integer> byWay = new TreeMap<>();
                int level2 = 0;
                for (SeatLine line : lines) {
                    LOGGER.atInfo().log("Museum seat line: %s", line.text());
                    byWay.merge(line.way(), 1, Integer::sum);
                    level2 += line.level2() ? 1 : 0;
                }
                say(ctx, SEATS_LINE + "PASS. " + lines.size() + " seat lines by way " + byWay + ", " + level2 + " with a Level 2 entry ("
                    + MuseumPoses.entries().size() + " entries in force from " + MuseumPoses.files() + ", " + MuseumPoses.refusals().size()
                    + " refused); plan " + plan.signature() + "; dump " + file);
            } catch (Exception e) {
                say(ctx, SEATS_LINE + "FAIL at dump: " + root(e));
            }
            return CompletableFuture.completedFuture(null);
        }
    }

    // ============================================================================ the formulas, worked out alone

    private static final Map<String, int[]> FRONT = Map.of("south", new int[] {0, 1}, "east", new int[] {1, 0}, "north", new int[] {0, -1},
        "west", new int[] {-1, 0});
    private static final Map<String, int[]> RIGHT = Map.of("south", new int[] {1, 0}, "east", new int[] {0, -1}, "north", new int[] {-1, 0},
        "west", new int[] {0, 1});
    private static final Map<String, Double> BASE_YAW = Map.of("north", 0.0, "west", 90.0, "south", 180.0, "east", 270.0);

    /** What the editor's DESIGN 4.4 says one shown exhibit must carry. */
    record Expected(double x, double y, double z, double pitch, double yaw, double roll, double scale, boolean level2) {}

    private static double pick(double... values) {
        for (double v : values) {
            if (v > 0) {
                return v;
            }
        }
        return 1;
    }

    /** DESIGN 4.4 from the files alone: kind seat point, mount, exhibit, Poses entry. Null for ways with no entity here. */
    @Nullable
    static Expected expected(@Nonnull MuseumMount mount, @Nonnull MuseumSeat seat, @Nonnull String way) {
        MuseumFixtureKind kind = MuseumFixtureKinds.of(mount.kind());
        if (kind == null || seat.itemId() == null) {
            return null;
        }
        MuseumWing wing = MuseumCatalog.current().wing(seat.wingId());
        MuseumWing.Exhibit ex = wing == null ? null : wing.exhibit(seat.itemId());
        MuseumPoses.Entry e = MuseumPoses.entry(mount.kind(), seat.itemId());
        List<MuseumFixtureKind.Seat> points = kind.seats();
        double[] p = points.isEmpty() ? new double[] {0, 1, 0} : points.get(Math.min(seat.seat(), points.size() - 1)).point().clone();
        if (ex != null && ex.seatOffset() != null) {
            for (int i = 0; i < 3; i++) {
                p[i] += ex.seatOffset()[i];
            }
        }
        if (e != null) {
            for (int i = 0; i < 3; i++) {
                p[i] += e.offset()[i];
            }
        }
        int[] r = RIGHT.get(mount.facing());
        int[] f = FRONT.get(mount.facing());
        double x = mount.x() + 0.5 + p[0] * r[0] + p[2] * f[0];
        double z = mount.z() + 0.5 + p[0] * r[1] + p[2] * f[1];
        double y = mount.y() + p[1];
        double seatYaw = BASE_YAW.get(mount.facing()) + (ex == null ? 0 : ex.yawOffset());
        String family = MuseumDisplayService.familyOf(seat.itemId());
        MuseumFixtureKind.Pose fam = kind.poseFor(family);
        Item item = Item.getAssetMap().getAsset(seat.itemId());
        double slot = seat.scale();
        double exScale = ex == null ? 0 : ex.scale();
        double eScale = e == null ? 0 : e.scale();
        return switch (way) {
            case MuseumShows.ITEM -> {
                if (fromBlock(seat, mount.kind())) {
                    // m2-game2: a block seat with an entry, sized so that scale 1 is its placed block.
                    double data = eScale > 0 ? eScale : 1;
                    Item shownAs = Item.getAssetMap().getAsset(MuseumDisplayService.displayItemOf(seat, seat.itemId()));
                    double sent = shownAs == null ? data : MuseumDisplayService.blockSize(shownAs, (float) data);
                    yield new Expected(x, y, z, e.pitch(), seatYaw + e.yaw(), e.roll(), sent, true);
                }
                double data = pick(slot, eScale, exScale, fam.scale());
                double sent = item == null ? data : MuseumDisplayService.sizeFor(item, (float) data);
                yield new Expected(x, y, z, e == null ? 0 : e.pitch(), seatYaw + (e == null ? 0 : e.yaw()), e == null ? 0 : e.roll(), sent, e != null);
            }
            case MuseumShows.POSED -> {
                MuseumFixtureKind.Pose a = e != null ? e.pose() : fam;
                double data = pick(slot, eScale, exScale, fam.scale());
                double own = item != null && item.getScale() > 0f ? item.getScale() : 1;
                yield new Expected(x, y, z, a.pitch(), seatYaw + a.yaw(), a.roll(), data * own, e != null);
            }
            case MuseumShows.SPECIMEN -> {
                MuseumFixtureKind.Pose own = kind.pose();
                double yaw = seatYaw + (e != null ? e.yaw() : own == null ? 0 : own.yaw());
                double pitch = e != null ? e.pitch() : own == null ? 0 : own.pitch();
                double roll = e != null ? e.roll() : own == null ? 0 : own.roll();
                double scale = pick(slot, eScale, exScale, own == null ? 0 : own.scale());
                // p3-rotate: the world holds what is sent, the formula's numbers through the specimen fold (SpecimenRest)
                String model = com.hexvane.aetherhaven.museum.show.ShowSpecimen.modelOf(seat);
                com.hexvane.aetherhaven.museum.show.SpecimenRest.Sent sent = com.hexvane.aetherhaven.museum.show.SpecimenRest.convert((float) pitch,
                    (float) (((yaw % 360.0) + 360.0) % 360.0), (float) roll, x, y, z, (float) scale,
                    model == null ? com.hexvane.aetherhaven.museum.show.SpecimenRest.Fold.NONE : com.hexvane.aetherhaven.museum.show.SpecimenRest.of(model));
                yield new Expected(sent.x(), sent.y(), sent.z(), sent.pitch(), sent.yaw(), sent.roll(), scale, e != null);
            }
            default -> null;
        };
    }

    /**
     * DESIGN 4.4, figure, from the files alone: the first seat's point (plus the exhibit's and the entry's offsets of
     * that seat's item), yaw = the facing's plus that entry's yaw; scale 1 (not compared: a figure is never scaled).
     */
    @Nonnull
    static Expected expectedFigure(@Nonnull MuseumMount mount, @Nonnull MuseumSeat first) {
        MuseumFixtureKind kind = MuseumFixtureKinds.of(mount.kind());
        MuseumWing wing = MuseumCatalog.current().wing(first.wingId());
        MuseumWing.Exhibit ex = wing == null || first.itemId() == null ? null : wing.exhibit(first.itemId());
        MuseumPoses.Entry e = MuseumPoses.entry(mount.kind(), first.itemId());
        List<MuseumFixtureKind.Seat> points = kind == null ? List.of() : kind.seats();
        double[] p = points.isEmpty() ? new double[] {0, 1, 0} : points.get(Math.min(first.seat(), points.size() - 1)).point().clone();
        for (int i = 0; i < 3; i++) {
            p[i] += (ex != null && ex.seatOffset() != null ? ex.seatOffset()[i] : 0) + (e != null ? e.offset()[i] : 0);
        }
        int[] r = RIGHT.get(mount.facing());
        int[] f = FRONT.get(mount.facing());
        double yaw = BASE_YAW.get(mount.facing()) + (ex == null ? 0 : ex.yawOffset()) + (e == null ? 0 : e.yaw());
        return new Expected(mount.x() + 0.5 + p[0] * r[0] + p[2] * f[0], mount.y() + p[1], mount.z() + 0.5 + p[0] * r[1] + p[2] * f[1], 0, yaw, 0, 1,
            e != null);
    }

    /** One entity read back: place, angles in degrees, the scale the client is sent. */
    record Seen(double x, double y, double z, double pitch, double yaw, double roll, double scale, String what) {}

    /** Interior thread. The display entity of an item nearest a point (item and posed ways). */
    @Nullable
    static Seen displayNear(@Nonnull World world, @Nonnull String itemId, double x, double y, double z) {
        Store<EntityStore> store = world.getEntityStore().getStore();
        List<Object[]> found = new ArrayList<>();
        store.forEachChunk(Query.and(ItemComponent.getComponentType(), PreventPickup.getComponentType(), TransformComponent.getComponentType(),
                UUIDComponent.getComponentType()),
            (ArchetypeChunk<EntityStore> chunk, CommandBuffer<EntityStore> buffer) -> {
                for (int i = 0; i < chunk.size(); i++) {
                    ItemComponent item = chunk.getComponent(i, ItemComponent.getComponentType());
                    TransformComponent t = chunk.getComponent(i, TransformComponent.getComponentType());
                    UUIDComponent id = chunk.getComponent(i, UUIDComponent.getComponentType());
                    if (item == null || t == null || id == null || item.getItemStack() == null || !itemId.equals(item.getItemStack().getItemId())) {
                        continue;
                    }
                    found.add(new Object[] {id.getUuid(), new Vector3d(t.getPosition()), t.getRotation()});
                }
            });
        Seen best = null;
        double bestDistance = 1.0;
        for (Object[] f : found) {
            Vector3d at = (Vector3d) f[1];
            Rotation3f rotation = (Rotation3f) f[2];
            double d = at.distance(x, y, z);
            if (d < bestDistance) {
                bestDistance = d;
                best = new Seen(at.x, at.y, at.z, Math.toDegrees(rotation.pitch()), Math.toDegrees(rotation.yaw()), Math.toDegrees(rotation.roll()),
                    MuseumDisplayService.scaleOf(world, (UUID) f[0]), itemId);
            }
        }
        return best;
    }

    /** Interior thread. The still prop (not an NPC) nearest a point. */
    @Nullable
    static Seen stillNear(@Nonnull World world, double x, double y, double z) {
        Store<EntityStore> store = world.getEntityStore().getStore();
        Seen[] best = {null};
        double[] bestDistance = {1.0};
        store.forEachChunk(Query.and(PersistentModel.getComponentType(), TransformComponent.getComponentType()),
            (ArchetypeChunk<EntityStore> chunk, CommandBuffer<EntityStore> buffer) -> {
                for (int i = 0; i < chunk.size(); i++) {
                    if (chunk.getComponent(i, NPCComponent.getComponentType()) != null) {
                        continue;
                    }
                    PersistentModel model = chunk.getComponent(i, PersistentModel.getComponentType());
                    TransformComponent t = chunk.getComponent(i, TransformComponent.getComponentType());
                    if (model == null || t == null || model.getModelReference() == null) {
                        continue;
                    }
                    Vector3d at = t.getPosition();
                    double d = at.distance(x, y, z);
                    if (d < bestDistance[0]) {
                        bestDistance[0] = d;
                        Rotation3f rotation = t.getRotation();
                        best[0] = new Seen(at.x, at.y, at.z, Math.toDegrees(rotation.pitch()), Math.toDegrees(rotation.yaw()),
                            Math.toDegrees(rotation.roll()), model.getModelReference().getScale(), model.getModelReference().getModelAssetId());
                    }
                }
            });
        return best[0];
    }

    private static double angleOff(double a, double b) {
        return Math.abs((((a - b) % 360.0) + 540.0) % 360.0 - 180.0);
    }

    /** Null when the entity carries the expected numbers, else what differs. */
    @Nullable
    static String differs(@Nonnull Expected want, @Nullable Seen seen) {
        if (seen == null) {
            return "no entity within a block";
        }
        List<String> off = new ArrayList<>();
        if (Math.abs(seen.x() - want.x()) > 1e-3 || Math.abs(seen.y() - want.y()) > 1e-3 || Math.abs(seen.z() - want.z()) > 1e-3) {
            off.add(String.format(Locale.ROOT, "pos %.4f,%.4f,%.4f want %.4f,%.4f,%.4f", seen.x(), seen.y(), seen.z(), want.x(), want.y(), want.z()));
        }
        if (angleOff(seen.pitch(), want.pitch()) > 0.01 || angleOff(seen.yaw(), want.yaw()) > 0.01 || angleOff(seen.roll(), want.roll()) > 0.01) {
            off.add(String.format(Locale.ROOT, "rot %.3f,%.3f,%.3f want %.3f,%.3f,%.3f", seen.pitch(), ((seen.yaw() % 360) + 360) % 360, seen.roll(),
                want.pitch(), ((want.yaw() % 360) + 360) % 360, want.roll()));
        }
        if (Math.abs(seen.scale() - want.scale()) > 1e-4) {
            off.add(String.format(Locale.ROOT, "scale %.4f want %.4f", seen.scale(), want.scale()));
        }
        return off.isEmpty() ? null : String.join("; ", off);
    }

    static String describe(String id, Seen seen) {
        return String.format(Locale.ROOT, "%s at %.4f,%.4f,%.4f rot %.3f,%.3f,%.3f scale %.4f", id, seen.x(), seen.y(), seen.z(), seen.pitch(),
            ((seen.yaw() % 360) + 360) % 360, seen.roll(), seen.scale());
    }

    /** What one comparison over a town found. */
    record Compared(int checked, int level2, List<String> wrong, List<String> posed) {}

    /** Interior thread. Every shown item, posed and specimen seat against the formulas. */
    @Nonnull
    static Compared compare(@Nonnull World interior, @Nonnull MuseumPlanGenerator.Plan plan, @Nonnull Set<String> shown) {
        int checked = 0;
        int level2 = 0;
        List<String> wrong = new ArrayList<>();
        List<String> posed = new ArrayList<>();
        List<ShowFigure.Found> figures = null;
        for (MuseumMount mount : plan.mounts()) {
            if (ShowFigure.isFigureMount(mount) && !mount.seats().isEmpty()) {
                boolean any = false;
                for (MuseumSeat seat : mount.seats()) {
                    any |= seat.itemId() != null && shown.contains(seat.key());
                }
                if (any) {
                    if (figures == null) {
                        figures = ShowFigure.findAll(interior);
                    }
                    MuseumSeat first = mount.seats().get(0);
                    Expected want = expectedFigure(mount, first);
                    String id = first.roomId() + "/" + mount.id() + "#" + first.seat();
                    Seen seen = null;
                    double best = 1.0;
                    for (ShowFigure.Found f : figures) {
                        double d = Math.sqrt((f.x() - want.x()) * (f.x() - want.x()) + (f.y() - want.y()) * (f.y() - want.y())
                            + (f.z() - want.z()) * (f.z() - want.z()));
                        if (d < best) {
                            best = d;
                            seen = new Seen(f.x(), f.y(), f.z(), 0, Math.toDegrees(f.yaw()), 0, 1, f.modelId());
                        }
                    }
                    checked++;
                    String bad = differs(want, seen);
                    if (bad != null) {
                        wrong.add(id + " (figure): " + bad);
                    }
                    if (want.level2()) {
                        level2++;
                        posed.add("figure " + (seen == null ? id + " (none)" : describe(id, seen)) + (bad == null ? " = formula" : " WRONG"));
                    }
                }
            }
            for (MuseumSeat seat : mount.seats()) {
                if (seat.itemId() == null || !shown.contains(seat.key())) {
                    continue;
                }
                String way = trueWay(seat, mount.kind());
                Expected want = expected(mount, seat, way);
                if (want == null) {
                    continue;
                }
                String id = seat.roomId() + "/" + mount.id() + "#" + seat.seat();
                Seen seen = MuseumShows.SPECIMEN.equals(way) ? stillNear(interior, want.x(), want.y(), want.z())
                    : displayNear(interior, fromBlock(seat, mount.kind()) ? MuseumDisplayService.displayItemOf(seat, seat.itemId()) : seat.itemId(),
                        want.x(), want.y(), want.z());
                checked++;
                String bad = differs(want, seen);
                if (bad != null) {
                    wrong.add(id + " (" + way + "): " + bad);
                }
                if (want.level2()) {
                    level2++;
                    posed.add(way + " " + (seen == null ? id + " (none)" : describe(id, seen)) + (bad == null ? " = formula" : " WRONG"));
                }
            }
        }
        return new Compared(checked, level2, wrong, posed);
    }

    /** The slice check's town, its home world and its interior (loaded if it is not). */
    record Town(UUID townId, World home, World interior) {}

    static CompletableFuture<Town> sliceTown() {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        World home = Universe.get().getDefaultWorld();
        UUID townId;
        try {
            String[] lines = Files.readString(plugin.getDataDirectory().resolve("museum-slice-fixture.txt")).trim().split("\\R");
            townId = UUID.fromString(lines[0].trim());
        } catch (IOException | RuntimeException e) {
            return CompletableFuture.failedFuture(new IllegalStateException("setup: no fixture marker from museumslice (" + e + ")"));
        }
        String name = MuseumInteriorService.worldName(townId);
        World already = Universe.get().getWorld(name);
        CompletableFuture<World> world = already != null ? CompletableFuture.completedFuture(already) : Universe.get().loadWorld(name);
        UUID id = townId;
        return world.thenApply(interior -> new Town(id, home, interior));
    }

    /** Reconcile, compare, reconcile again (which must do nothing). Returns the facts or fails. */
    static CompletableFuture<String> reconcileAndCompare(@Nonnull Town town, @Nonnull String phase) {
        return MuseumInteriorService.reconcile(town.home(), town.interior(), town.townId())
            .thenCompose(first -> CompletableFuture.supplyAsync(() -> MuseumInteriorService.shownKeysNow(town.home(), town.townId()), town.home())
                .thenCompose(shown -> CompletableFuture.supplyAsync(() -> compare(town.interior(), MuseumPlanGenerator.current(), shown), town.interior()))
                .thenCompose(compared -> MuseumInteriorService.reconcile(town.home(), town.interior(), town.townId()).thenApply(again -> {
                    if (!compared.wrong().isEmpty()) {
                        throw new IllegalStateException(phase + ": " + compared.wrong().size() + " of " + compared.checked() + " shown exhibits differ from the formulas "
                            + compared.wrong());
                    }
                    if (again.spawned() != 0 || again.removed() != 0) {
                        throw new IllegalStateException(phase + ": a second reconcile got " + again + " (an exhibit that is never right would respawn for ever)");
                    }
                    return phase + ": reconcile " + first + "; " + compared.checked() + " shown item, posed, specimen and figure exhibits carry the formulas' numbers, "
                        + compared.level2() + " of them by a Level 2 entry " + compared.posed() + "; a second reconcile did nothing";
                })));
    }

    static final class Poses extends AbstractAsyncCommand {
        Poses() {
            super("museumposes", "Walk-in Museum: the slice town's shown exhibits carry the exhibit editor's formula numbers (Poses files applied)");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
            String facts = MuseumPoses.entries().size() + " entries in force from " + MuseumPoses.files() + ", " + MuseumPoses.refusals().size()
                + " refused " + MuseumPoses.refusals();
            return sliceTown().thenCompose(town -> reconcileAndCompare(town, "town " + town.townId()))
                .orTimeout(90, TimeUnit.SECONDS)
                .handle((line, error) -> {
                    say(ctx, error == null ? POSES_LINE + "PASS. " + facts + ". " + line : POSES_LINE + "FAIL at " + root(error).getMessage() + " (" + facts + ")");
                    return null;
                });
        }
    }

    // ================================================================================================ live reload

    /** The root folder of the installed folder pack {@link #LIVE_PACK}, or null. */
    @Nullable
    static Path livePackRoot() {
        AssetModule module = AssetModule.get();
        if (module == null) {
            return null;
        }
        for (AssetPack pack : module.getAssetPacks()) {
            if (LIVE_PACK.equals(pack.getName()) && pack.getRoot() != null && Files.isDirectory(pack.getRoot())
                && "file".equals(pack.getRoot().getFileSystem().provider().getScheme())) {
                return pack.getRoot();
            }
        }
        return null;
    }

    /**
     * The kind and own item id of a shown seat of this way in the plan that no Poses file in force poses (so the live
     * pack's entry for it is the one read: the mod's own {@code core.json} is read first and wins, and it is the
     * owner's), or null.
     */
    @Nullable
    static String[] shownOf(@Nonnull MuseumPlanGenerator.Plan plan, @Nonnull Set<String> shown, @Nonnull String way) {
        for (MuseumMount mount : plan.mounts()) {
            for (MuseumSeat seat : mount.seats()) {
                if (seat.itemId() != null && shown.contains(seat.key()) && way.equals(trueWay(seat, mount.kind()))) {
                    // A figure's entry is keyed on its first seat's item (DESIGN 4.4).
                    String keyItem = MuseumShows.FIGURE.equals(way) ? mount.seats().get(0).itemId() : seat.itemId();
                    if (keyItem != null && MuseumPoses.entry(mount.kind(), keyItem) == null) {
                        return new String[] {mount.kind(), keyItem};
                    }
                }
            }
        }
        return null;
    }

    /**
     * m2-game2: a shown block seat for the reload check, preferring one whose placed block is not its exhibit's own
     * item (an ore shown as {@code Ore_Iron_Stone}), so the display is proved to carry the block's look.
     */
    @Nullable
    static String[] shownBlockOf(@Nonnull MuseumPlanGenerator.Plan plan, @Nonnull Set<String> shown) {
        for (MuseumMount mount : plan.mounts()) {
            for (MuseumSeat seat : mount.seats()) {
                if (seat.itemId() != null && shown.contains(seat.key()) && MuseumShows.BLOCK.equals(trueWay(seat, mount.kind()))
                    && MuseumPoses.entry(mount.kind(), seat.itemId()) == null
                    && !seat.itemId().equals(MuseumDisplayService.displayItemOf(seat, seat.itemId()))) {
                    return new String[] {mount.kind(), seat.itemId()};
                }
            }
        }
        return shownOf(plan, shown, MuseumShows.BLOCK);
    }

    private static String entryJson(String[] target, String offset, double pitch, double yaw, double roll, double scale) {
        return String.format(Locale.ROOT, "    { \"kind\": \"%s\", \"itemId\": \"%s\", \"offset\": %s, \"pitch\": %s, \"yaw\": %s, \"roll\": %s, \"scale\": %s }",
            target[0], target[1], offset, fixed(pitch, 2), fixed(yaw, 2), fixed(roll, 2), fixed(scale, 4));
    }

    static final class Reload extends AbstractAsyncCommand {
        Reload() {
            super("museumposesreload", "Walk-in Museum: a Poses file changed under a folder pack reaches standing exhibits through the reload, with no restart");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
            Path root = livePackRoot();
            if (root == null) {
                say(ctx, RELOAD_LINE + "FAIL at setup: the folder pack " + LIVE_PACK + " is not installed on this server");
                return CompletableFuture.completedFuture(null);
            }
            Path file = root.resolve(MuseumPoses.PATH.replace("/", root.getFileSystem().getSeparator())).resolve("live.json");
            List<String> said = new ArrayList<>();
            return sliceTown().thenCompose(town -> CompletableFuture.supplyAsync(() -> {
                // the live file emptied first (a run before may have left entries), so the targets are picked among
                // seats nothing else poses
                writeLive(file, NO_POSES);
                Set<String> shown = MuseumInteriorService.shownKeysNow(town.home(), town.townId());
                MuseumPlanGenerator.Plan plan = MuseumPlanGenerator.current();
                String[] posed = shownOf(plan, shown, MuseumShows.POSED);
                String[] item = shownOf(plan, shown, MuseumShows.ITEM);
                String[] specimen = shownOf(plan, shown, MuseumShows.SPECIMEN);
                String[] figure = shownOf(plan, shown, MuseumShows.FIGURE);
                String[] block = shownBlockOf(plan, shown);
                if (posed == null || item == null || specimen == null || figure == null || block == null) {
                    throw new IllegalStateException("setup: the slice town shows no posed, item, specimen, figure or block exhibit that no Poses file poses");
                }
                return new String[][] {posed, item, specimen, figure, block};
            }, town.home()).thenCompose(targets -> {
                // m2-game2: the item and specimen entries carry pitch and roll; a block seat gets an entry in A (a
                // DOWNWARD offset, so its point falls below its block's cell) and B, and loses it in C: the real
                // block must go and come back.
                String a = "{\n  \"schema\": 1,\n  \"poses\": [\n" + entryJson(targets[0], "[0.0, 0.0625, 0.0]", 0, 30, 15, 0) + ",\n"
                    + entryJson(targets[1], "[0.0, 0.0, 0.0]", 12, 45, -8, 1.5) + ",\n" + entryJson(targets[2], "[0.0, 0.0, 0.0]", 20, 60, 5, 0) + ",\n"
                    + entryJson(targets[4], "[0.0625, -0.25, 0.125]", 10, 30, -5, 0.5) + "\n  ]\n}\n";
                String b = "{\n  \"schema\": 1,\n  \"poses\": [\n" + entryJson(targets[0], "[0.03125, 0.125, -0.03125]", 10, 120, -20, 1.25) + ",\n"
                    + entryJson(targets[1], "[0.0, 0.05, 0.0]", 0, 90, 0, 0.75) + ",\n"
                    + entryJson(targets[3], "[0.0625, 0.0, -0.0625]", 0, 45, 0, 0) + ",\n"
                    + entryJson(targets[4], "[0.0, 0.0, 0.0]", 0, 0, 0, 0) + "\n  ]\n}\n";
                String none = NO_POSES;
                return phase(town, file, a, "A (four entries)", 4, said)
                    .thenCompose(x -> blockPhase(town, targets[4], true, "A", said))
                    .thenCompose(x -> phase(town, file, b, "B (three changed entries, the specimen's removed, the figure's added)", 4, said))
                    .thenCompose(x -> blockPhase(town, targets[4], true, "B", said))
                    .thenCompose(x -> phase(town, file, none, "C (file emptied)", 0, said))
                    .thenCompose(x -> blockPhase(town, targets[4], false, "C", said));
            })).orTimeout(150, TimeUnit.SECONDS).handle((ignored, error) -> {
                say(ctx, error == null ? RELOAD_LINE + "PASS. " + String.join(" | ", said) : RELOAD_LINE + "FAIL at " + root(error).getMessage() + " after "
                    + String.join(" | ", said));
                return null;
            });
        }

        /**
         * m2-game2: after a phase, the block seat {@code target}: with an entry its real block's cell (worked out
         * without the offset) is empty and a display of the item stands at the moved point; without one the block
         * stands in its cell and no display of the item is within a block of it.
         */
        private static CompletableFuture<Void> blockPhase(Town town, String[] target, boolean entry, String name, List<String> said) {
            return CompletableFuture.supplyAsync(() -> {
                MuseumPlanGenerator.Plan plan = MuseumPlanGenerator.current();
                for (MuseumMount mount : plan.mounts()) {
                    if (!mount.kind().equals(target[0])) {
                        continue;
                    }
                    for (MuseumSeat seat : mount.seats()) {
                        if (!target[1].equals(seat.itemId())) {
                            continue;
                        }
                        int[] cell = ShowBlock.cellOf(plan, seat);
                        var type = com.hexvane.aetherhaven.world.ChunkSectionBlockUtil.blockType(town.interior(), cell[0], cell[1], cell[2]);
                        String held = type == null ? "unloaded" : type.getId();
                        String block = MuseumDisplayService.blockOf(seat.wingId(), seat.itemId(), seat.itemId());
                        String shownAs = MuseumDisplayService.displayItemOf(seat, seat.itemId());
                        Seen display = displayNear(town.interior(), shownAs, seat.x(), seat.y(), seat.z());
                        Seen nearCell = displayNear(town.interior(), shownAs, cell[0] + 0.5, cell[1], cell[2] + 0.5);
                        String fact = String.format(Locale.ROOT, "block seat %s/%s#%d cell %d,%d,%d holds %s, display %s", seat.roomId(), mount.id(),
                            seat.seat(), cell[0], cell[1], cell[2], held, display == null ? "none" : describe(seat.itemId(), display));
                        boolean air = "Empty".equals(held) || com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType.EMPTY.getId().equals(held);
                        if (entry && (!air || display == null)) {
                            throw new IllegalStateException(name + " block: with an entry the cell must be empty and a display stand: " + fact);
                        }
                        if (!entry && (block == null || !block.equals(held) || nearCell != null)) {
                            throw new IllegalStateException(name + " block: without an entry the block must stand and no display: " + fact);
                        }
                        return name + " " + fact;
                    }
                }
                throw new IllegalStateException(name + " block: no seat of " + target[0] + " / " + target[1] + " in the plan");
            }, town.interior()).thenAccept(said::add);
        }

        private static final String NO_POSES = "{\n  \"schema\": 1,\n  \"poses\": []\n}\n";

        /** Writes the live pack's file and runs the same call {@code /ah reload} makes. Home thread. */
        private static void writeLive(Path file, String text) {
            try {
                Files.createDirectories(file.getParent());
                Files.writeString(file, text, StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new IllegalStateException("could not write " + file + ": " + e);
            }
            AetherhavenPlugin.get().reloadConfigsAndAssetCatalogs();
        }

        private static CompletableFuture<Void> phase(Town town, Path file, String text, String name, int entries, List<String> said) {
            return CompletableFuture.runAsync(() -> {
                writeLive(file, text);
                // Counted from the live pack only: the shipped Poses file (the owner's) may hold any number of entries.
                long live = MuseumPoses.entries().stream().filter(e -> e.source().startsWith(LIVE_PACK + ":")).count();
                if (live != entries) {
                    throw new IllegalStateException(name + ": the reload read " + live + " entries from " + LIVE_PACK + " (" + MuseumPoses.entries().size()
                        + " in force in all), the file has " + entries);
                }
            }, town.home()).thenCompose(x -> reconcileAndCompare(town, name)).thenAccept(said::add);
        }
    }
}
