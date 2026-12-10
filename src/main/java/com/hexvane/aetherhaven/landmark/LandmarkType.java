package com.hexvane.aetherhaven.landmark;

import com.google.gson.JsonObject;
import com.hexvane.aetherhaven.world.PersistentWorldSupport;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.List;
import java.util.Set;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * What kind of place a landmark is (design 4.1). Loaded from {@code Server/Aetherhaven/Landmarks/*.json} by
 * {@link LandmarkTypeCatalog}; a pack may add types or replace one by id.
 *
 * <p>Boxes and positions are in the prefab's local frame (cell minus prefab anchor) and turn with the prefab
 * ({@link LandmarkRotation}). {@code roster} and {@code hosts} are kept as written for the later stages that read
 * them; this stage does not interpret them.
 *
 * @param sockets the socket blocks a ruin of this type carries. More than one is allowed because a ruin's own child
 *     prefab can pave over one (spike S7); every socket of one ruin derives the same origin. May be empty while no
 *     registration route uses sockets.
 * @param entry the box a player must be inside to count as having entered; the footprint when not given
 * @param respawn the respawn policy id, or null to follow the server setting
 * @param outpost what the landmark becomes when claimed, or null when it cannot be claimed
 * @param source where the definition came from, for log lines
 */
public record LandmarkType(
    @Nonnull String id,
    @Nonnull String nameKey,
    @Nullable String descriptionKey,
    @Nonnull Set<String> tags,
    @Nullable String knownIcon,
    @Nullable String clearedIcon,
    @Nonnull List<String> prefabs,
    @Nonnull List<Socket> sockets,
    @Nonnull LandmarkBox footprint,
    @Nonnull LandmarkBox entry,
    @Nullable JsonObject roster,
    @Nonnull List<Guardian> guardians,
    boolean clearable,
    @Nullable String respawn,
    @Nullable JsonObject hosts,
    boolean claimable,
    @Nullable OutpostPlan outpost,
    boolean placeOnDemand,
    @Nonnull String source
) {
    public LandmarkType {
        tags = Set.copyOf(tags);
        prefabs = List.copyOf(prefabs);
        sockets = List.copyOf(sockets);
        guardians = List.copyOf(guardians);
    }

    public LandmarkType(String id, String nameKey, String descriptionKey, Set<String> tags, String knownIcon,
        String clearedIcon, List<String> prefabs, List<Socket> sockets, LandmarkBox footprint, LandmarkBox entry,
        JsonObject roster, boolean clearable, String respawn, JsonObject hosts, boolean claimable, OutpostPlan outpost,
        boolean placeOnDemand, String source) {
        this(id, nameKey, descriptionKey, tags, knownIcon, clearedIcon, prefabs, sockets, footprint, entry, roster,
            List.of(), clearable, respawn, hosts, claimable, outpost, placeOnDemand, source);
    }

    /** One socket block: its prefab-local cell and the yaw it was authored with. */
    public record Socket(int localX, int localY, int localZ, int yawQuarterTurns) {
        public Socket {
            yawQuarterTurns = LandmarkRotation.normalize(yawQuarterTurns);
        }
    }

    /** Precise anchor-relative entity coordinates, including separate markers at the same spot. */
    public record Guardian(String marker, double x, double y, double z) {}

    public boolean hasTag(@Nonnull String tag) {
        return tags.contains(tag);
    }

    public boolean availableIn(@Nonnull World world) {
        if (hasTag("default_world") && world != Universe.get().getDefaultWorld()) return false;
        return !hasTag("overworld") || !PersistentWorldSupport.isTemporaryInstance(world);
    }

    /** The namespace of the id ({@code aetherhaven} in {@code aetherhaven:quartzite_outpost_001}). */
    @Nonnull
    public String namespace() {
        int colon = id.indexOf(':');
        return colon < 0 ? "" : id.substring(0, colon);
    }
}
