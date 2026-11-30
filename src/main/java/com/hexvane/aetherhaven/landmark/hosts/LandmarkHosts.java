package com.hexvane.aetherhaven.landmark.hosts;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.hexvane.aetherhaven.archaeology.DigSpotPolicy;
import com.hexvane.aetherhaven.archaeology.DigSpotService;
import com.hexvane.aetherhaven.landmark.LandmarkBox;
import com.hexvane.aetherhaven.landmark.LandmarkRecord;
import com.hexvane.aetherhaven.landmark.LandmarkRegistry;
import com.hexvane.aetherhaven.landmark.LandmarkType;
import com.hexvane.aetherhaven.landmark.Landmarks;
import com.hexvane.aetherhaven.landmark.LandmarksFeature;
import com.hexvane.aetherhaven.landmark.recognise.LandmarkSockets;
import com.hexvane.aetherhaven.lockpick.found.FoundStrongbox;
import com.hexvane.aetherhaven.lockpick.found.FoundStrongboxRules;
import com.hexvane.aetherhaven.lockpick.found.FoundStrongboxService;
import com.hexvane.aetherhaven.lockpick.found.FoundStrongboxSources;
import com.hexvane.aetherhaven.lockpick.found.StrongboxSources;
import com.hexvane.aetherhaven.lockpick.found.StrongboxSourcesCatalog;
import com.hexvane.aetherhaven.plugin.AetherhavenFeatures;
import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * What a landmark hosts besides its creatures (design 16): a found strongbox hidden in a corner, and a dig mound.
 *
 * <p>A type asks for them in its {@code hosts} block:
 * {@code "strongbox": {"source": "landmarkRuin", "key": "zone1"}} (the chance and tiers are that source's, in the
 * lockpicking sources data) and {@code "digMound": {"chance": 0.5}}.
 *
 * <p>Each is <b>rolled once per landmark</b>, the first time anyone in the world enters it, and the outcome is saved on
 * the record ({@code hosts}), apart from whether it is in the world yet: a box or mound that could not be put down
 * (its feature off, no free cell) is tried again at the next entry, never rolled again. A roll that could not be made
 * at all (lockpicking or archaeology off) is left open for a later entry.
 *
 * <p>The mound belongs to the landmark: it can only be dug once the landmark is claimed, when its land is a town's
 * ({@link LandmarkDigMounds}).
 */
public final class LandmarkHosts {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    public static final String STRONGBOX = "strongbox";
    public static final String DIG_MOUND = "digMound";
    /** The strongbox look for ruins: the weathered washed-up box. */
    static final String LOOK = FoundStrongboxRules.LOOK_WASHED;

    private LandmarkHosts() {}

    /** A player entered a landmark for the first time. World thread. */
    static void entered(@Nonnull World world, @Nonnull UUID landmarkId) {
        if (!LandmarksFeature.enabled()) {
            return;
        }
        LandmarkRecord r = LandmarkRegistry.get(world, landmarkId);
        LandmarkType type = r == null ? null : Landmarks.typeOf(r);
        JsonObject wants = type == null ? null : type.hosts();
        if (r == null || wants == null || r.insideTown()) {
            return;
        }
        JsonObject saved = r.hosts();
        Random random = ThreadLocalRandom.current();
        boolean changed = false;
        JsonObject box = obj(wants, STRONGBOX);
        if (box != null) {
            changed |= strongbox(world, r, type, box, saved, random);
        }
        JsonObject mound = obj(wants, DIG_MOUND);
        if (mound != null) {
            changed |= digMound(world, r, type, mound, saved, random);
        }
        if (changed) {
            LandmarkRegistry.edit(world, r.id(), e -> e.hosts(saved));
        }
    }

    // ------------------------------------------------------------------------------------------------------------

    private static boolean strongbox(
        @Nonnull World world, @Nonnull LandmarkRecord r, @Nonnull LandmarkType type, @Nonnull JsonObject want,
        @Nonnull JsonObject saved, @Nonnull Random random
    ) {
        JsonObject s = obj(saved, STRONGBOX);
        boolean changed = false;
        if (s == null) {
            String sourceId = text(want, "source", "landmarkRuin");
            StrongboxSources.Source source = FoundStrongboxService.enabled() ? StrongboxSourcesCatalog.get().source(sourceId) : null;
            if (source == null) {
                return false; // lockpicking is off (or the source is gone): roll at a later entry
            }
            s = new JsonObject();
            String tier = FoundStrongboxRules.roll(source, text(want, "key", "*"), random, FoundStrongboxService::placeable);
            if (tier != null) {
                s.addProperty("tier", tier);
            }
            s.addProperty("look", text(want, "look", LOOK));
            saved.add(STRONGBOX, s);
            changed = true;
            LOG.atInfo().log("Landmark %s: strongbox rolled %s", r, tier == null ? "nothing" : tier);
        }
        if (!s.has("tier") || s.has("cell")) {
            return changed;
        }
        int[] spot = HostSpots.strongboxSpot(world, r, type);
        if (spot == null) {
            return changed;
        }
        FoundStrongbox placed = FoundStrongboxService.place(world, spot[0], spot[1], spot[2], s.get("tier").getAsString(),
            s.get("look").getAsString(), sourceId(want), List.of(), 0L, random);
        if (placed != null) {
            s.add("cell", cell(spot));
            LOG.atInfo().log("Landmark %s: %s strongbox put at %d,%d,%d", r, s.get("tier").getAsString(), spot[0], spot[1], spot[2]);
            changed = true;
        }
        return changed;
    }

    @Nonnull
    private static String sourceId(@Nonnull JsonObject want) {
        return text(want, "source", "landmarkRuin");
    }

    private static boolean digMound(
        @Nonnull World world, @Nonnull LandmarkRecord r, @Nonnull LandmarkType type, @Nonnull JsonObject want,
        @Nonnull JsonObject saved, @Nonnull Random random
    ) {
        if (!AetherhavenFeatures.isLoaded(AetherhavenPluginIds.ARCHAEOLOGY)) {
            return false;
        }
        JsonObject m = obj(saved, DIG_MOUND);
        boolean changed = false;
        if (m == null) {
            double chance = want.has("chance") ? want.get("chance").getAsDouble() : 0.5;
            m = new JsonObject();
            m.addProperty("won", random.nextDouble() < chance);
            saved.add(DIG_MOUND, m);
            changed = true;
            LOG.atInfo().log("Landmark %s: dig mound rolled %s", r, m.get("won").getAsBoolean());
        }
        if (!m.get("won").getAsBoolean() || m.has("cell")) {
            return changed;
        }
        int[] spot = HostSpots.moundSpot(world, r, type, random);
        if (spot == null || !ChunkSectionBlockUtil.setBlockByKey(world, spot[0], spot[1], spot[2], DigSpotService.DIG_SPOT_BLOCK, 0)) {
            return changed;
        }
        m.add("cell", cell(spot));
        m.addProperty("dug", false);
        LOG.atInfo().log("Landmark %s: dig mound put at %d,%d,%d", r, spot[0], spot[1], spot[2]);
        return true;
    }

    // ------------------------------------------------------------------------------------------------------------

    /** Where hosts may go, read from the world. */
    static final class HostSpots {
        private HostSpots() {}

        /** A free cell in a corner of the entry box: the four inner corners first, nearest the floor. */
        @Nullable
        static int[] strongboxSpot(@Nonnull World world, @Nonnull LandmarkRecord r, @Nonnull LandmarkType type) {
            LandmarkBox e = type.entry().placed(r.originX(), r.originY(), r.originZ(), r.rotation());
            int y = r.originY() + 1;
            LandmarkSockets.Placed socket = LandmarkSockets.of(r);
            int[][] corners = {
                {e.minX() + 1, e.minZ() + 1}, {e.maxX() - 1, e.maxZ() - 1}, {e.minX() + 1, e.maxZ() - 1}, {e.maxX() - 1, e.minZ() + 1},
                {e.minX() + 2, e.minZ() + 2}, {e.maxX() - 2, e.maxZ() - 2}, {e.minX() + 2, e.maxZ() - 2}, {e.maxX() - 2, e.minZ() + 2}
            };
            for (int[] c : corners) {
                int[] spot = FoundStrongboxSources.findSpot(world, c[0], y, c[1]);
                if (spot != null && (socket == null || Math.abs(spot[0] - socket.x()) + Math.abs(spot[2] - socket.z()) > 1)) {
                    return spot;
                }
            }
            return null;
        }

        /**
         * A cell on natural earth just outside the walls, within the footprint (so a claim's ring holds it): the
         * mound must sit on {@code Soil_} ground with air above, as town mounds do.
         */
        @Nullable
        static int[] moundSpot(@Nonnull World world, @Nonnull LandmarkRecord r, @Nonnull LandmarkType type, @Nonnull Random random) {
            LandmarkBox f = r.bounds();
            LandmarkBox e = type.entry().placed(r.originX(), r.originY(), r.originZ(), r.rotation());
            List<int[]> columns = new ArrayList<>();
            for (int x = f.minX() - 3; x <= f.maxX() + 3; x++) {
                for (int z = f.minZ() - 3; z <= f.maxZ() + 3; z++) {
                    boolean inEntry = x >= e.minX() - 1 && x <= e.maxX() + 1 && z >= e.minZ() - 1 && z <= e.maxZ() + 1;
                    if (!inEntry) {
                        columns.add(new int[] {x, z});
                    }
                }
            }
            java.util.Collections.shuffle(columns, random);
            int tries = 0;
            for (int[] c : columns) {
                if (++tries > 96) {
                    break;
                }
                int x = c[0];
                int z = c[1];
                if (!ChunkSectionBlockUtil.isChunkInMemory(world, x, z)) {
                    continue;
                }
                int surface = ChunkSectionBlockUtil.surfaceHeightIfInMemory(world, x, z);
                if (surface == ChunkSectionBlockUtil.NO_SURFACE || surface >= 317 || Math.abs(surface - r.originY()) > 6) {
                    continue;
                }
                BlockType ground = ChunkSectionBlockUtil.blockType(world, x, surface, z);
                if (ground == null || !DigSpotPolicy.diggableGround(ground.getId())
                    || ChunkSectionBlockUtil.blockId(world, x, surface + 1, z) != BlockType.EMPTY_ID
                    || ChunkSectionBlockUtil.blockId(world, x, surface + 2, z) != BlockType.EMPTY_ID) {
                    continue;
                }
                return new int[] {x, surface + 1, z};
            }
            return null;
        }
    }

    // ------------------------------------------------------------------------------------------------------------

    /** The saved mound of a landmark, or null. */
    @Nullable
    static int[] moundCell(@Nonnull LandmarkRecord r) {
        JsonObject m = obj(r.hosts(), DIG_MOUND);
        JsonElement c = m == null ? null : m.get("cell");
        if (c == null || !c.isJsonArray() || c.getAsJsonArray().size() != 3) {
            return null;
        }
        JsonArray a = c.getAsJsonArray();
        return new int[] {a.get(0).getAsInt(), a.get(1).getAsInt(), a.get(2).getAsInt()};
    }

    static boolean moundDug(@Nonnull LandmarkRecord r) {
        JsonObject m = obj(r.hosts(), DIG_MOUND);
        return m != null && m.has("dug") && m.get("dug").getAsBoolean();
    }

    @Nonnull
    static JsonArray cell(@Nonnull int[] p) {
        JsonArray a = new JsonArray();
        a.add(p[0]);
        a.add(p[1]);
        a.add(p[2]);
        return a;
    }

    @Nullable
    static JsonObject obj(@Nullable JsonObject o, @Nonnull String key) {
        JsonElement e = o == null ? null : o.get(key);
        return e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
    }

    @Nonnull
    private static String text(@Nonnull JsonObject o, @Nonnull String key, @Nonnull String fallback) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() && !e.getAsString().isBlank() ? e.getAsString().trim() : fallback;
    }
}
