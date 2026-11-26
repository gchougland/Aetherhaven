package com.hexvane.aetherhaven.museum;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * m2-fix-guard (hunt2 worlds 2, decision D9): no creature lives in a town's galleries that is not the museum's own.
 * An animal let out of a Capture Crate in the hall, a pen or a room cannot be hurt there (every non-player in an
 * interior is protected) and was never swept, because every sweep listed only museum roles. At every full reconcile
 * this removes, and logs, every NPC in the interior whose role is not a museum role, wherever it stands.
 *
 * <p>The museum's own creatures are told apart by their role id: core roles start with {@code Aetherhaven_Museum_},
 * a pack's are {@code <Pack>_Museum_<Mode>_<Model>} (the authoring contract), so both contain {@code _Museum_}.
 * Patrons, figures, specimens, still models and item displays are not NPCs at all (props and model entities), so they
 * are never listed here. Players are never NPCs.
 */
public final class MuseumForeignCreatures {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    /** The mark every museum creature's role carries, core or pack. */
    public static final String MUSEUM_ROLE_MARK = "_Museum_";

    private MuseumForeignCreatures() {}

    /** Whether this role is one of the museum's own creatures (core or a pack's). */
    public static boolean isMuseumRole(@Nullable String role) {
        return role != null && role.contains(MUSEUM_ROLE_MARK);
    }

    /** One creature that is not the museum's own. */
    public record Foreign(@Nonnull Ref<EntityStore> ref, @Nonnull String role, double x, double y, double z) {}

    /** World thread of the interior. Every NPC in memory whose role is not a museum role. Reads only. */
    @Nonnull
    public static List<Foreign> list(@Nonnull World interior) {
        Store<EntityStore> store = interior.getEntityStore().getStore();
        List<Foreign> found = new ArrayList<>();
        store.forEachChunk(Query.and(NPCComponent.getComponentType(), TransformComponent.getComponentType()),
            (ArchetypeChunk<EntityStore> chunk, CommandBuffer<EntityStore> buffer) -> {
                for (int index = 0; index < chunk.size(); index++) {
                    NPCComponent npc = chunk.getComponent(index, NPCComponent.getComponentType());
                    TransformComponent transform = chunk.getComponent(index, TransformComponent.getComponentType());
                    String role = npc == null ? null : npc.getRoleName();
                    if (npc == null || transform == null || isMuseumRole(role)) {
                        continue;
                    }
                    Vector3d at = transform.getPosition();
                    found.add(new Foreign(chunk.getReferenceTo(index), role == null ? "(no role)" : role, at.x, at.y, at.z));
                }
            });
        return found;
    }

    /**
     * World thread of the interior, from a full reconcile (never from a ticking or event system). Removes every
     * creature that is not the museum's own and says so in the log. Returns how many went. Does nothing outside a
     * museum interior.
     */
    public static int sweep(@Nonnull World interior) {
        if (!MuseumInteriorService.isInterior(interior)) {
            return 0;
        }
        Store<EntityStore> store = interior.getEntityStore().getStore();
        int removed = 0;
        for (Foreign foreign : list(interior)) {
            if (!foreign.ref().isValid()) {
                continue;
            }
            store.removeEntity(foreign.ref(), RemoveReason.REMOVE);
            removed++;
            LOG.atInfo().log("Museum interior %s: a creature that is not the museum's own (%s) at %.1f,%.1f,%.1f was removed",
                interior.getName(), foreign.role(), foreign.x(), foreign.y(), foreign.z());
        }
        return removed;
    }
}
