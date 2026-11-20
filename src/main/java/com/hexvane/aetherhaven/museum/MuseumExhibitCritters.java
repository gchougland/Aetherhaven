package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.critters.CritterCatalog;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.entities.NPCEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * The live creatures of the Vivarium: a donated critter stands in its tank as an NPC of a caged role, which cannot
 * wander, flee or be hurt. The recipe (the role, the scale and the spawn call) was proved on a real server in the
 * critter spike. Nothing is stored: a creature is recognised by its role and the place it stands.
 */
final class MuseumExhibitCritters {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();

    /** Every caged role is this prefix plus the critter's vanilla role id, which is also its model id. */
    static final String ROLE_PREFIX = "Aetherhaven_Museum_Caged_";
    /** A creature is spawned this far above the sand and settles onto it. */
    private static final double LIFT = 0.02;
    /** Free space inside the glass is 0.75 wide and 0.53 tall; a creature's hitbox is fitted into a little less. */
    private static final double FREE_WIDTH = 0.70;
    private static final double FREE_HEIGHT = 0.50;

    private MuseumExhibitCritters() {}

    /**
     * The caged role id for a critter item, or null when the item is no critter or that role (or the model it is
     * drawn with) is not loaded on this server; the caller then shows the item instead.
     */
    @Nullable
    static String cagedRole(@Nonnull String itemId) {
        CritterCatalog.Entry entry = CritterCatalog.get().byItem(itemId);
        if (entry == null) {
            return null;
        }
        String role = ROLE_PREFIX + entry.roleId();
        if (NPCPlugin.get().getIndex(role) < 0 || ModelAsset.getAssetMap().getAsset(entry.roleId()) == null) {
            return null;
        }
        return role;
    }

    /** The critter item id a caged role id stands for (the reverse of {@link #cagedRole}), or null. */
    @Nullable
    static String itemOf(@Nonnull String roleId) {
        if (!roleId.startsWith(ROLE_PREFIX)) {
            return null;
        }
        CritterCatalog.Entry entry = CritterCatalog.get().byRole(roleId.substring(ROLE_PREFIX.length()));
        return entry == null ? null : entry.itemId();
    }

    /** Scale that makes the model's hitbox fit the tank's free space; never larger than the model's own size. */
    private static float tankScale(@Nonnull ModelAsset asset) {
        Box box = Model.createUnitScaleModel(asset).getBoundingBox();
        double width = Math.max(box.width(), box.depth());
        double scale = Math.min(1.0, Math.min(FREE_WIDTH / width, FREE_HEIGHT / box.height()));
        return (float) Math.max(0.2, scale);
    }

    /**
     * World thread. Spawns the caged creature for this critter item standing at {@code at} (the sand top centre of
     * its tank), scaled to fit the glass and turned by {@code yawRadians}. Returns its id, or null when there is no
     * caged role for the item or the spawn failed.
     */
    @Nullable
    static UUID spawn(@Nonnull World world, @Nonnull String itemId, @Nonnull Vector3d at, float yawRadians) {
        String role = cagedRole(itemId);
        if (role == null) {
            return null;
        }
        int roleIndex = NPCPlugin.get().getIndex(role);
        ModelAsset asset = ModelAsset.getAssetMap().getAsset(role.substring(ROLE_PREFIX.length()));
        if (roleIndex < 0 || asset == null) {
            return null;
        }
        Store<EntityStore> store = world.getEntityStore().getStore();
        Model model = Model.createScaledModel(asset, tankScale(asset));
        Vector3d feet = new Vector3d(at.x, at.y + LIFT, at.z);
        Ref<EntityStore> creature;
        try {
            var spawned = NPCPlugin.get().spawnEntity(store, roleIndex, feet, new Rotation3f(0f, yawRadians, 0f), model, (npc, npcRef, npcStore) -> {});
            creature = spawned == null ? null : spawned.first();
        } catch (RuntimeException e) {
            LOG.atWarning().withCause(e).log("Museum: the caged creature %s could not be spawned", role);
            return null;
        }
        if (creature == null || !creature.isValid()) {
            return null;
        }
        UUIDComponent id = store.getComponent(creature, UUIDComponent.getComponentType());
        if (id == null) {
            // Without an id it could be neither listed nor removed, and every reconcile would add a twin.
            store.removeEntity(creature, RemoveReason.REMOVE);
            return null;
        }
        return id.getUuid();
    }

    /**
     * World thread. Every caged creature in memory in this world (an NPC whose role id starts with
     * {@link #ROLE_PREFIX}), with the critter item it stands for and where it is now. A creature whose role maps to
     * no item is listed too, with its role id as the item id, so strays can be removed.
     */
    @Nonnull
    static List<MuseumDisplayPlan.Found> list(@Nonnull World world) {
        Store<EntityStore> store = world.getEntityStore().getStore();
        List<MuseumDisplayPlan.Found> found = new ArrayList<>();
        store.forEachChunk(
            Query.and(NPCEntity.getComponentType(), TransformComponent.getComponentType(), UUIDComponent.getComponentType()),
            (ArchetypeChunk<EntityStore> chunk, CommandBuffer<EntityStore> buffer) -> {
                for (int index = 0; index < chunk.size(); index++) {
                    NPCEntity npc = chunk.getComponent(index, NPCEntity.getComponentType());
                    TransformComponent transform = chunk.getComponent(index, TransformComponent.getComponentType());
                    UUIDComponent id = chunk.getComponent(index, UUIDComponent.getComponentType());
                    if (npc == null || transform == null || id == null || npc.getRoleName() == null || !npc.getRoleName().startsWith(ROLE_PREFIX)) {
                        continue;
                    }
                    String role = npc.getRoleName();
                    String itemId = itemOf(role);
                    Vector3d at = transform.getPosition();
                    found.add(new MuseumDisplayPlan.Found(id.getUuid(), itemId == null ? role : itemId, at.x, at.y, at.z));
                }
            });
        return found;
    }
}
