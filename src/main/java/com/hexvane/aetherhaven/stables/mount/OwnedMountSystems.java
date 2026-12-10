package com.hexvane.aetherhaven.stables.mount;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.time.GameTimeEpochs;
import com.hypixel.hytale.builtin.mounts.MountPlugin;
import com.hypixel.hytale.builtin.mounts.NPCMountComponent;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.MovementSettings;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.movement.MovementManager;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathSystems;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.modules.entitystats.modifier.Modifier;
import com.hypixel.hytale.server.core.modules.entitystats.modifier.StaticModifier;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** The systems that keep owned mounts honest: one copy each, the owner's upgrades, the owner as the only rider, rest after death. */
public final class OwnedMountSystems {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    /** The name of the health modifier, so it can be replaced when the level changes. */
    static final String HEALTH_KEY = "aetherhaven:owned_mount_health";
    private static final float EPSILON = 0.001f;
    /** Per-player wall angle override for the step-height experiment; never saved. */
    public static final java.util.Map<UUID, Float> WALL_ANGLE_TEST = new java.util.concurrent.ConcurrentHashMap<>();

    private OwnedMountSystems() {}

    /** Returned by {@link #nowMinute} for a world with no clock. Game minutes can be negative, so -1 cannot mean that. */
    static final long NO_CLOCK = Long.MIN_VALUE;

    /** The current game minute of the world this store belongs to, or {@link #NO_CLOCK}. */
    static long nowMinute(@Nonnull Store<EntityStore> store) {
        WorldTimeResource time = store.getResource(WorldTimeResource.getResourceType());
        return time == null ? NO_CLOCK : GameTimeEpochs.gameEpochMinute(time.getGameDateTime());
    }

    /** Sets the mount's extra max health for its Health level. Safe to call again; it replaces the old modifier. */
    static void applyHealth(@Nonnull Ref<EntityStore> mount, @Nonnull Store<EntityStore> store, @Nonnull MountType type, @Nonnull OwnedMountRecord record) {
        EntityStatMap stats = store.getComponent(mount, EntityStatMap.getComponentType());
        if (stats == null) {
            return;
        }
        int health = DefaultEntityStatTypes.getHealth();
        double bonus = OwnedMountRules.healthBonus(type.stat(MountStat.HEALTH), record.level(MountStat.HEALTH));
        if (bonus <= 0.0) {
            stats.removeModifier(health, HEALTH_KEY);
            return;
        }
        StaticModifier modifier = new StaticModifier(Modifier.ModifierTarget.MAX, StaticModifier.CalculationType.ADDITIVE, (float) bonus);
        if (!modifier.equals(stats.getModifier(health, HEALTH_KEY))) {
            stats.putModifier(health, HEALTH_KEY, modifier);
        }
    }

    /**
     * When an owned mount enters a world (spawned, loaded with its chunk, or rebuilt by a mount or dismount): an old
     * copy or one found while resting is removed at once; the current one gets its health.
     */
    public static final class OnLoad extends RefSystem<EntityStore> {
        @Nonnull
        @Override
        public Query<EntityStore> getQuery() {
            return OwnedMountComponent.getComponentType();
        }

        @Override
        public void onEntityAdded(@Nonnull Ref<EntityStore> ref, @Nonnull AddReason reason, @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commands) {
            OwnedMountComponent mark = store.getComponent(ref, OwnedMountComponent.getComponentType());
            UUID owner = mark == null ? null : mark.owner();
            MountType type = mark == null ? null : MountTypeCatalog.get(mark.type());
            if (mark == null || owner == null || type == null) {
                return; // A mount type a pack removed: leave the horse alone rather than delete it.
            }
            OwnedMountRecord record = mark.record();
            OwnedMountRules.Verdict verdict = OwnedMountRules.verdict(record, mark.generation(), nowMinute(store));
            if (verdict != OwnedMountRules.Verdict.KEEP) {
                LOG.atInfo().log("Owned mount: removing %s copy of %s's %s (generation %s)", verdict, owner, type.id(), mark.generation());
                commands.removeEntity(ref, RemoveReason.REMOVE);
                return;
            }
            applyHealth(ref, store, type, record);
            UUIDComponent id = store.getComponent(ref, UUIDComponent.getComponentType());
            String world = store.getExternalData().getWorld().getName();
            if (id != null && (!id.getUuid().equals(record.entityUuid()) || !world.equals(record.world()))) {
                record.setSpawned(id.getUuid(), world);
                OwnedMountRegistry.save();
            }
        }

        @Override
        public void onEntityRemove(@Nonnull Ref<EntityStore> ref, @Nonnull RemoveReason reason, @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commands) {}
    }

    /**
     * While an owned mount is ridden: anyone but its owner is put straight off, and the owner rides with the trained
     * speed and jump. Mounting sets the rider's movement from the mount's profile; this scales that profile and puts
     * it back whenever something else resets it mid-ride.
     */
    public static final class Rider extends EntityTickingSystem<EntityStore> {
        @Nonnull
        @Override
        public Query<EntityStore> getQuery() {
            return Query.and(OwnedMountComponent.getComponentType(), NPCMountComponent.getComponentType());
        }

        @Override
        public void tick(float dt, int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> buffer) {
            OwnedMountComponent mark = chunk.getComponent(index, OwnedMountComponent.getComponentType());
            NPCMountComponent mounted = chunk.getComponent(index, NPCMountComponent.getComponentType());
            if (mark == null || mounted == null) {
                return;
            }
            PlayerRef riderPlayer = mounted.getOwnerPlayerRef();
            Ref<EntityStore> rider = riderPlayer == null ? null : riderPlayer.getReference();
            if (rider == null || !rider.isValid()) {
                return;
            }
            UUID owner = mark.owner();
            if (owner != null && !owner.equals(riderPlayer.getUuid())) {
                buffer.run(s -> {
                    Player player = s.getComponent(rider, Player.getComponentType());
                    if (player != null && player.getMountEntityId() != 0) {
                        MountPlugin.checkDismountNpc(s, rider, player);
                        riderPlayer.sendMessage(Message.translation("aetherhaven_stables.mount.notYours"));
                    }
                });
                return;
            }
            MountType type = MountTypeCatalog.get(mark.type());
            OwnedMountRecord record = owner == null || type == null ? null : mark.record();
            MovementManager movement = store.getComponent(rider, MovementManager.getComponentType());
            if (record == null || movement == null) {
                return;
            }
            MovementSettings base = movement.getDefaultSettings();
            MovementSettings current = movement.getSettings();
            if (base == null || current == null) {
                return;
            }
            float speed = (float) (base.baseSpeed * OwnedMountRules.multiplier(type.stat(MountStat.SPEED), record.level(MountStat.SPEED)));
            float jump = OwnedMountRules.jumpForce(base.jumpForce, type.stat(MountStat.JUMP), record.level(MountStat.JUMP));
            // Test only (/ah horse wallangle:N): a wider wall angle, to try whether it lets a horse step up higher.
            Float wall = WALL_ANGLE_TEST.get(riderPlayer.getUuid());
            float wallAngle = wall == null ? base.maxWallAngleDegrees : wall;
            if (Math.abs(current.baseSpeed - speed) > EPSILON || Math.abs(current.jumpForce - jump) > EPSILON
                || Math.abs(current.maxWallAngleDegrees - wallAngle) > EPSILON) {
                current.baseSpeed = speed;
                current.jumpForce = jump;
                current.maxWallAngleDegrees = wallAngle;
                movement.update(riderPlayer.getPacketHandler());
            }
        }
    }

    /**
     * Keeps every copy of a designed mount in its owner's design. The engine saves only a model asset and its random
     * picks, and a reload, a mount, a dismount or another system can rebuild the model from that; whenever the model
     * changes, this checks it once and puts the design back if it differs.
     */
    public static final class Design extends EntityTickingSystem<EntityStore> {
        @Nonnull
        @Override
        public Query<EntityStore> getQuery() {
            return Query.and(OwnedMountComponent.getComponentType(), ModelComponent.getComponentType());
        }

        @Override
        public void tick(float dt, int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> buffer) {
            OwnedMountComponent mark = chunk.getComponent(index, OwnedMountComponent.getComponentType());
            ModelComponent modelComponent = chunk.getComponent(index, ModelComponent.getComponentType());
            Model model = modelComponent == null ? null : modelComponent.getModel();
            if (mark == null || model == null) {
                return;
            }
            UUID owner = mark.owner();
            MountType type = MountTypeCatalog.get(mark.type());
            OwnedMountRecord record = owner == null || type == null ? null : mark.record();
            Object picks = record == null ? null : record.design();
            if (mark.checkedModel == model && mark.checkedDesign == picks) {
                return;
            }
            mark.checkedDesign = picks;
            MountDesignPlan plan = picks == null ? null : MountDesignCatalog.plan(type);
            if (plan == null) {
                mark.checkedModel = model;
                return;
            }
            MountDesignPlan.Resolved design = plan.resolve(record.design());
            if (MountDesignCatalog.matches(model, design)) {
                mark.checkedModel = model;
                return;
            }
            Model wanted = MountDesignCatalog.build(design, model.getScale());
            if (wanted == null) {
                mark.checkedModel = model;
                return;
            }
            mark.checkedModel = wanted;
            buffer.putComponent(chunk.getReferenceTo(index), ModelComponent.getComponentType(), new ModelComponent(wanted));
        }
    }

    /** An owned mount that dies rests at the Stables until the next morning; the whistle cannot call it until then. */
    public static final class OnDeath extends DeathSystems.OnDeathSystem {
        @Nonnull
        @Override
        public Query<EntityStore> getQuery() {
            return OwnedMountComponent.getComponentType();
        }

        @Override
        public void onComponentAdded(@Nonnull Ref<EntityStore> ref, @Nonnull DeathComponent component, @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commands) {
            OwnedMountComponent mark = store.getComponent(ref, OwnedMountComponent.getComponentType());
            UUID owner = mark == null ? null : mark.owner();
            OwnedMountRecord record = owner == null ? null : mark.record();
            if (record == null || record.generation() != mark.generation()) {
                return; // A stale copy dying changes nothing.
            }
            long now = nowMinute(store);
            if (now == NO_CLOCK) {
                return;
            }
            AetherhavenPlugin plugin = AetherhavenPlugin.get();
            int morning = plugin == null ? 6 : plugin.getConfig().get().getGameMorningStartHour();
            record.setRestUntilMinute(OwnedMountRules.nextMorningMinute(now, morning));
            record.setSpawned(null, null);
            OwnedMountRegistry.save();
            notifyOwner(owner, Message.translation("aetherhaven_stables.mount.died"));
        }
    }

    static void notifyOwner(@Nonnull UUID owner, @Nonnull Message message) {
        PlayerRef player = Universe.get().getPlayer(owner);
        if (player != null) {
            player.sendMessage(message);
        }
    }

    /** The rider's UUID, for the checks. */
    @Nullable
    static UUID uuidOf(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        UUIDComponent id = store.getComponent(ref, UUIDComponent.getComponentType());
        return id == null ? null : id.getUuid();
    }
}
