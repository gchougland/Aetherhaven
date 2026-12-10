package com.hexvane.aetherhaven.stables.mount;

import com.hexvane.aetherhaven.autonomy.VillagerBlockUtil;
import com.hexvane.aetherhaven.npc.NpcSupportUtil;
import com.hypixel.hytale.builtin.mounts.NPCMountComponent;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.CombinedItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * Spawning, calling and handing over owned mounts. Every method here writes to the store, so call them on the world
 * thread and outside a tick system ({@code world.execute}).
 */
public final class OwnedMountService {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();

    private OwnedMountService() {}

    /** What a whistle did, for the checks and the chat line. */
    public enum CallResult { CALLED_HERE, SPAWNED, NO_MOUNT, RESTING, RIDING, NO_SPACE, FAILED }

    /**
     * The whistle: brings the player's mount of this type to them. A mount loaded in this world comes to the player;
     * otherwise a new generation is spawned beside them, and the copy it replaces, wherever it is, removes itself when
     * its chunk next loads (or now, if that world has it loaded).
     */
    @Nonnull
    public static CallResult call(@Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store, @Nonnull MountType type) {
        PlayerRef player = store.getComponent(playerRef, PlayerRef.getComponentType());
        Player playerComponent = store.getComponent(playerRef, Player.getComponentType());
        TransformComponent transform = store.getComponent(playerRef, TransformComponent.getComponentType());
        if (player == null || playerComponent == null || transform == null) {
            return CallResult.FAILED;
        }
        OwnedMountRecord record = OwnedMountRegistry.get(player.getUuid(), type.id());
        if (record == null) {
            player.sendMessage(Message.translation("aetherhaven_stables.whistle.noMount"));
            return CallResult.NO_MOUNT;
        }
        long now = OwnedMountSystems.nowMinute(store);
        if (record.isResting(now)) {
            player.sendMessage(Message.translation("aetherhaven_stables.whistle.resting"));
            return CallResult.RESTING;
        }
        if (playerComponent.getMountEntityId() != 0) {
            player.sendMessage(Message.translation("aetherhaven_stables.whistle.riding"));
            return CallResult.RIDING;
        }
        World world = store.getExternalData().getWorld();
        Vector3d spot = spotBeside(world, transform.getPosition());
        if (spot == null) {
            player.sendMessage(Message.translation("aetherhaven_stables.whistle.noSpace"));
            return CallResult.NO_SPACE;
        }
        Rotation3f facing = new Rotation3f(0f, transform.getRotation().y(), 0f);

        Ref<EntityStore> existing = loadedCurrent(store, record);
        if (existing != null) {
            if (store.getComponent(existing, NPCMountComponent.getComponentType()) != null) {
                // Someone is on it. The rider system puts a stranger off within a tick; try again in a moment.
                player.sendMessage(Message.translation("aetherhaven_stables.whistle.busy"));
                return CallResult.FAILED;
            }
            store.putComponent(existing, Teleport.getComponentType(), new Teleport(world, spot, facing));
            var state = NpcSupportUtil.stateSupport(store, existing);
            if (state != null) {
                int sleep = state.getStateHelper().getStateIndex("Sleep");
                if (sleep >= 0 && state.inState(sleep)) {
                    state.setState(existing, "Idle", null, store);
                }
            }
            player.sendMessage(Message.translation("aetherhaven_stables.whistle.came"));
            return CallResult.CALLED_HERE;
        }
        long previous = record.generation();
        UUID previousEntity = record.entityUuid();
        String previousWorld = record.world();
        record.nextGeneration();
        if (spawn(store, type, record, player.getUuid(), spot, facing) == null) {
            // Nothing new exists, so the old copy is still the real one.
            record.forceGeneration(previous);
            record.setSpawned(previousEntity, previousWorld);
            OwnedMountRegistry.save();
            player.sendMessage(Message.translation("aetherhaven_stables.whistle.failed"));
            return CallResult.FAILED;
        }
        removeLoadedCopy(previousEntity, previousWorld, previous);
        player.sendMessage(Message.translation("aetherhaven_stables.whistle.came"));
        return CallResult.SPAWNED;
    }

    /**
     * Spawns the record's current generation at {@code at}, marks it, gives it its health and saves the record.
     * Returns the new entity, or null when the role would not spawn.
     */
    @Nullable
    public static Ref<EntityStore> spawn(
        @Nonnull Store<EntityStore> store,
        @Nonnull MountType type,
        @Nonnull OwnedMountRecord record,
        @Nonnull UUID owner,
        @Nonnull Vector3d at,
        @Nonnull Rotation3f facing
    ) {
        if (NPCPlugin.get().getIndex(type.role()) < 0) {
            LOG.atWarning().log("Owned mount: role %s is not loaded", type.role());
            return null;
        }
        // A designed mount spawns already wearing its design, so it never shows a random look for a moment.
        Model designed = designedModel(type, record, -1f);
        var spawned = designed == null
            ? NPCPlugin.get().spawnNPC(store, type.role(), null, at, facing)
            : NPCPlugin.get().spawnEntity(store, NPCPlugin.get().getIndex(type.role()), at, facing, designed, null, null);
        Ref<EntityStore> ref = spawned == null ? null : spawned.first();
        if (ref == null || !ref.isValid()) {
            LOG.atWarning().log("Owned mount: %s did not spawn at %s", type.role(), at);
            return null;
        }
        store.putComponent(ref, OwnedMountComponent.getComponentType(), new OwnedMountComponent(owner, type.id(), record.id(), record.generation()));
        OwnedMountSystems.applyHealth(ref, store, type, record);
        UUIDComponent id = store.getComponent(ref, UUIDComponent.getComponentType());
        record.clearRest();
        record.setSpawned(id == null ? null : id.getUuid(), store.getExternalData().getWorld().getName());
        OwnedMountRegistry.save();
        return ref;
    }

    /**
     * The model the record's design asks for, at {@code scale} (or a scale in the asset's own range when it is not
     * positive). Null when the record has no design or no model asset for it is loaded.
     */
    @Nullable
    public static Model designedModel(@Nonnull MountType type, @Nonnull OwnedMountRecord record, float scale) {
        var picks = record.design();
        MountDesignPlan plan = picks == null ? null : MountDesignCatalog.plan(type);
        if (plan == null) {
            return null;
        }
        MountDesignPlan.Resolved design = plan.resolve(picks);
        if (scale <= 0f) {
            ModelAsset asset = ModelAsset.getAssetMap().getAsset(design.assetId());
            scale = asset == null ? 1f : asset.generateRandomScale();
        }
        return MountDesignCatalog.build(design, scale);
    }

    /**
     * Sends a mount back to the Stables: any copy of it out in the world goes away (now if its world has it loaded,
     * otherwise when its chunk next loads), and nothing of it is left to ride until the whistle calls it again.
     */
    public static void sendToStables(@Nonnull OwnedMountRecord record) {
        UUID entity = record.entityUuid();
        String worldName = record.world();
        long generation = record.generation();
        record.nextGeneration();
        record.setSpawned(null, null);
        OwnedMountRegistry.save();
        removeLoadedCopy(entity, worldName, generation);
    }

    /** True when the player is riding this mount right now. */
    public static boolean isRiding(@Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store, @Nonnull OwnedMountRecord record) {
        Player player = store.getComponent(playerRef, Player.getComponentType());
        if (player == null || player.getMountEntityId() == 0) {
            return false;
        }
        Ref<EntityStore> current = loadedCurrent(store, record);
        return current != null && store.getComponent(current, NPCMountComponent.getComponentType()) != null;
    }

    /** True when the player carries this mount type's whistle. */
    public static boolean hasWhistle(@Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store, @Nonnull MountType type) {
        CombinedItemContainer inventory = InventoryComponent.getCombined(store, playerRef, InventoryComponent.EVERYTHING);
        return inventory != null && inventory.countItemStacks(stack -> type.whistleItem().equals(stack.getItemId())) > 0;
    }

    /** Gives the player a whistle. Returns false when it did not fit. */
    public static boolean giveWhistle(@Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store, @Nonnull MountType type) {
        Player player = store.getComponent(playerRef, Player.getComponentType());
        if (player == null) {
            return false;
        }
        var tx = player.giveItem(new ItemStack(type.whistleItem(), 1), playerRef, store);
        return tx != null && tx.succeeded();
    }

    /** The current generation's entity, when it is loaded in this store. */
    @Nullable
    public static Ref<EntityStore> loadedCurrent(@Nonnull Store<EntityStore> store, @Nonnull OwnedMountRecord record) {
        UUID entity = record.entityUuid();
        if (entity == null) {
            return null;
        }
        Ref<EntityStore> ref = store.getExternalData().getRefFromUUID(entity);
        if (ref == null || !ref.isValid()) {
            return null;
        }
        OwnedMountComponent mark = store.getComponent(ref, OwnedMountComponent.getComponentType());
        return mark != null && mark.generation() == record.generation() ? ref : null;
    }

    /**
     * Removes a replaced copy now when its world has it loaded (another world, or a far part of this one that is still
     * loaded), rather than waiting for it to be loaded again. A copy in an unloaded chunk removes itself on load.
     */
    public static void removeLoadedCopy(@Nullable UUID entity, @Nullable String name, long generation) {
        if (name == null || entity == null) {
            return;
        }
        World there = Universe.get().getWorld(name);
        if (there == null) {
            return;
        }
        there.execute(() -> {
            Store<EntityStore> s = there.getEntityStore().getStore();
            Ref<EntityStore> ref = s.getExternalData().getRefFromUUID(entity);
            OwnedMountComponent mark = ref == null || !ref.isValid() ? null : s.getComponent(ref, OwnedMountComponent.getComponentType());
            if (mark != null && mark.generation() == generation) {
                s.removeEntity(ref, RemoveReason.REMOVE);
            }
        });
    }

    /**
     * A clear cell two or three blocks from the player for a horse to stand in: solid ground under it and room for its
     * body and head. Null when there is none (inside a narrow tunnel, say).
     */
    @Nullable
    static Vector3d spotBeside(@Nonnull World world, @Nonnull Vector3d feet) {
        int fx = (int) Math.floor(feet.x);
        int fy = (int) Math.floor(feet.y);
        int fz = (int) Math.floor(feet.z);
        int[][] ring = {{2, 0}, {-2, 0}, {0, 2}, {0, -2}, {2, 2}, {-2, 2}, {2, -2}, {-2, -2}, {3, 0}, {-3, 0}, {0, 3}, {0, -3}, {1, 0}, {0, 1}};
        // From two above the player's feet down to eight below: a step up, a slope, or whistling from a ledge or mid-jump.
        for (int[] d : ring) {
            int x = fx + d[0];
            int z = fz + d[1];
            int y = VillagerBlockUtil.findStandY(world, x, z, fy + 2);
            if (y != Integer.MIN_VALUE && !VillagerBlockUtil.isInsideSolidBlock(world, x + 0.5, y + 2.5, z + 0.5)) {
                return new Vector3d(x + 0.5, y, z + 0.5);
            }
        }
        return null;
    }
}
