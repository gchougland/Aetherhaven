package com.hexvane.aetherhaven.command;

import com.hexvane.aetherhaven.floatinggift.FloatingGiftComponent;
import com.hexvane.aetherhaven.floatinggift.FloatingGiftSpawnService;
import com.hexvane.aetherhaven.floatinggift.FloatingGiftState;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.InteractionManager;
import com.hypixel.hytale.server.core.entity.entities.ProjectileComponent;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.server.core.modules.physics.util.PhysicsMath;
import com.hypixel.hytale.server.core.modules.time.TimeResource;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import org.joml.Vector4d;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageSystems;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.modules.interaction.InteractionSimulationHandler;
import com.hypixel.hytale.server.core.modules.projectile.ProjectileModule;
import com.hypixel.hytale.server.core.modules.projectile.config.ProjectileConfig;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.WorldConfig;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.universe.world.storage.GetChunkFlags;
import com.hypixel.hytale.server.core.universe.world.storage.provider.EmptyChunkStorageProvider;
import com.hypixel.hytale.server.core.universe.world.worldgen.provider.VoidWorldGenProvider;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.joml.Vector3d;

/**
 * {@code /aetherhaven test giftpop}: floating gifts hit by a real rubble and a real arrow in an isolated void world.
 * <p>
 * "Predicted" shots are spawned the way a player's throw or bow shot is (the client's prediction id, no server hit
 * chain), so only the gift's own projectile check can pop them. "Server chain" shots run vanilla's ProjectileHit chain
 * on the server. A direct projectile Damage checks the damage path, and a second Damage while falling checks that a gift
 * pays out once. A control gift with no shot must stay up.
 */
final class AetherhavenGiftPopTestCommand extends AbstractAsyncCommand {
    private static final AtomicBoolean RUNNING = new AtomicBoolean();
    private static final double GIFT_Y = 140.0;
    private static final int FLOOR_Y = 134;
    private static final double GIFT_Z = 16.5;
    private static final double SHOT_Z = 6.5;
    private static final String RUBBLE = "Projectile_Config_Rubble";
    private static final String ARROW = "Projectile_Config_Arrow_Shortbow";

    private enum Mode {
        /** Spawned with a prediction id like a player's shot; no server hit chain. */
        PREDICTED,
        /** Server-simulated shot whose ProjectileHit chain runs on the server. */
        SERVER_CHAIN,
        /** As SERVER_CHAIN with the gift's overlap check switched off: only the hit chain can pop it. */
        CHAIN_ONLY,
        /**
         * A player's shot as the server sees it: the client reports the hit while the server copy is still short of
         * the gift, so the ProjectileHit chain (damage, then remove the projectile) runs at once. Overlap off.
         */
        EARLY_CLIENT_HIT,
        /**
         * A player's thrown rubble: held rubble uses LaunchProjectile, which spawns a server-only, intangible legacy
         * projectile (as {@code LaunchProjectileInteraction} does).
         */
        THROWN_ITEM,
        DIRECT_DAMAGE,
        CONTROL
    }

    private record Fixture(String label, double x, String config, Mode mode) {
        boolean predicted() {
            return mode == Mode.PREDICTED || mode == Mode.EARLY_CLIENT_HIT;
        }

        boolean overlapOff() {
            return mode == Mode.CHAIN_ONLY || mode == Mode.EARLY_CLIENT_HIT;
        }

        boolean expectPop() {
            return mode != Mode.CONTROL;
        }
    }

    private static final class Live {
        final Fixture fixture;
        Ref<EntityStore> gift;
        String chestBlockId;
        String cause;
        Ref<EntityStore> shot;
        long poppedAtMs = -1;

        Live(Fixture fixture) {
            this.fixture = fixture;
        }
    }

    AetherhavenGiftPopTestCommand() {
        super("giftpop", "Check that rubble and arrows pop floating gifts, once, in an isolated world");
        setPermissionGroups("hytale:WorldEditor");
    }

    @Override
    protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
        if (!RUNNING.compareAndSet(false, true)) {
            return CompletableFuture.failedFuture(new IllegalStateException("A gift pop check is already running"));
        }
        String name = "aetherhaven_gift_pop_" + UUID.randomUUID().toString().replace("-", "");
        var universe = Universe.get();
        var path = universe.validateWorldPath(name);
        if (Files.exists(path)) {
            RUNNING.set(false);
            return CompletableFuture.failedFuture(new IllegalStateException("Fixture exists"));
        }
        var config = new WorldConfig();
        com.hypixel.hytale.builtin.instances.config.InstanceWorldConfig.ensureAndGet(config);
        config.setWorldGenProvider(new VoidWorldGenProvider());
        config.setChunkStorageProvider(EmptyChunkStorageProvider.INSTANCE);
        config.setSavingPlayers(false);
        config.setCanSaveChunks(false);
        config.setSaveNewChunks(false);
        config.setSpawningNPC(false);
        config.setGameTimePaused(true);
        config.setBlockTicking(false);
        config.setDeleteOnRemove(true);
        config.setDeleteOnUniverseStart(true);
        List<Live> lives = new ArrayList<>();
        for (Fixture f : List.of(
            new Fixture("rubble, predicted shot, no hit report", 4.5, RUBBLE, Mode.PREDICTED),
            new Fixture("arrow, predicted shot, no hit report", 10.5, ARROW, Mode.PREDICTED),
            new Fixture("rubble, server hit chain", 16.5, RUBBLE, Mode.SERVER_CHAIN),
            new Fixture("arrow, server hit chain", 22.5, ARROW, Mode.SERVER_CHAIN),
            new Fixture("direct projectile damage, hit twice", 28.5, null, Mode.DIRECT_DAMAGE),
            new Fixture("rubble, hit chain only", 36.5, RUBBLE, Mode.CHAIN_ONLY),
            new Fixture("arrow, hit chain only", 42.5, ARROW, Mode.CHAIN_ONLY),
            new Fixture("rubble, early client hit report", 48.5, RUBBLE, Mode.EARLY_CLIENT_HIT),
            new Fixture("arrow, early client hit report", 54.5, ARROW, Mode.EARLY_CLIENT_HIT),
            new Fixture("thrown rubble item (player Secondary)", 72.5, "Rubble_Stone", Mode.THROWN_ITEM),
            new Fixture("thrown mossy rubble item", 66.5, "Rubble_Stone_Mossy", Mode.THROWN_ITEM),
            new Fixture("thrown arrow item", 78.5, "Arrow_HalfCharge", Mode.THROWN_ITEM),
            new Fixture("control, no shot", 60.5, null, Mode.CONTROL)
        )) {
            lives.add(new Live(f));
        }
        return universe.makeWorld(name, path, config).thenCompose(world ->
            world.getChunkStore().getChunkSectionReferenceAsync(0, 4, 0, GetChunkFlags.SET_TICKING)
                .thenCompose(ignored -> world.getChunkStore().getChunkSectionReferenceAsync(1, 4, 0, GetChunkFlags.SET_TICKING))
                .thenCompose(ignored -> world.getChunkStore().getChunkSectionReferenceAsync(2, 4, 0, GetChunkFlags.SET_TICKING))
                .thenRunAsync(() -> setUp(world, lives), world)
                .thenCompose(ignored -> poll(world, lives, 0))
                .thenRunAsync(() -> verify(world, lives, ctx), world)
                .orTimeout(40, TimeUnit.SECONDS)
                .whenCompleteAsync((ignored, error) -> {
                    universe.removeWorld(name);
                    report(ctx, error == null
                        ? "Gift pop check: PASSED. Thrown rubble and arrows pop floating gifts, each gift drops one chest, and an unhit gift stays up."
                        : "Gift pop check: FAILED: " + error);
                })
        ).whenComplete((ignored, error) -> RUNNING.set(false));
    }

    private static void setUp(World world, List<Live> lives) {
        Store<EntityStore> store = world.getEntityStore().getStore();
        require(FloatingGiftSpawnService.isModelAssetRegistered(), "Floating gift models are not loaded");
        var creatorHolder = EntityStore.REGISTRY.newHolder();
        creatorHolder.addComponent(UUIDComponent.getComponentType(), new UUIDComponent(UUID.randomUUID()));
        creatorHolder.addComponent(
            TransformComponent.getComponentType(),
            new TransformComponent(new Vector3d(16.5, GIFT_Y, 1.5), Rotation3f.ZERO)
        );
        Ref<EntityStore> creator = store.addEntity(creatorHolder, AddReason.SPAWN);
        require(creator != null && creator.isValid(), "Could not add the shooter");
        for (Live live : lives) {
            Fixture f = live.fixture;
            for (int dz = -2; dz <= 2; dz++) {
                for (int dx = -2; dx <= 2; dx++) {
                    ChunkSectionBlockUtil.setBlockByKey(world, (int) Math.floor(f.x) + dx, FLOOR_Y, (int) Math.floor(GIFT_Z) + dz, "Rock_Stone", SetBlockSettings.NONE);
                }
            }
            Vector3d at = new Vector3d(f.x, GIFT_Y, GIFT_Z);
            Ref<EntityStore> gift = FloatingGiftSpawnService.spawnAroundTarget(store, at, at);
            require(gift != null && gift.isValid(), "Could not spawn a gift for " + f.label);
            FloatingGiftComponent component = store.getComponent(gift, FloatingGiftComponent.getComponentType());
            TransformComponent transform = store.getComponent(gift, TransformComponent.getComponentType());
            require(component != null && transform != null, "Gift has no state for " + f.label);
            // Hold still at a known spot so the shot cannot miss by drift.
            component.setSpeedBlocksPerSec(0.0);
            component.setAnchorY(GIFT_Y);
            if (f.overlapOff()) {
                // A negative pad turns the box inside out, so the overlap check can never match.
                component.setProjectileHitRadius(-100.0);
            }
            transform.setPosition(new Vector3d(at));
            live.gift = gift;
            live.chestBlockId = component.getGiftType().chestBlockId();
        }
        // Projectiles need a CommandBuffer: borrow one from a store pass over the shooter.
        AtomicBoolean spawned = new AtomicBoolean();
        store.forEachChunk(UUIDComponent.getComponentType(), (chunk, commandBuffer) -> {
            if (!spawned.compareAndSet(false, true)) {
                return;
            }
            for (Live live : lives) {
                Fixture f = live.fixture;
                if (f.config == null || f.mode == Mode.THROWN_ITEM) {
                    continue;
                }
                ProjectileConfig config = ProjectileConfig.getAssetMap().getAsset(f.config);
                require(config != null, "Missing projectile config " + f.config);
                Vector3d from = new Vector3d(f.x, GIFT_Y + 0.75, SHOT_Z);
                Vector3d direction = new Vector3d(0.0, 0.0, 1.0);
                Ref<EntityStore> shot = ProjectileModule.get().spawnProjectile(
                    f.predicted() ? UUID.randomUUID() : null, null, creator, commandBuffer, config, from, direction, 0L
                );
                live.shot = shot;
                if (!f.predicted()) {
                    // A server-only shot runs its hit chain on its own manager, as vanilla ability projectiles do.
                    commandBuffer.run(s -> {
                        if (shot.isValid()) {
                            s.putComponent(shot, InteractionModule.get().getInteractionManagerComponent(), new InteractionManager(null, new InteractionSimulationHandler()));
                        }
                    });
                }
            }
        });
        require(spawned.get(), "No store pass ran to launch the shots");
        UUID creatorUuid = store.getComponent(creator, UUIDComponent.getComponentType()).getUuid();
        for (Live live : lives) {
            if (live.fixture.mode == Mode.THROWN_ITEM) {
                throwItem(store, creatorUuid, live.fixture);
            }
            if (live.fixture.mode == Mode.EARLY_CLIENT_HIT) {
                runReportedHitChain(store, creator, live.shot, live.gift);
            }
            if (live.fixture.mode == Mode.DIRECT_DAMAGE) {
                hitWithProjectileDamage(store, creator, live.gift);
            }
        }
    }

    /**
     * What the server does with a client's ProjectileHit report for its predicted shot: run the config's hit chain as
     * the projectile, on behalf of the shooter, with the gift as target (as {@code StandardPhysicsProvider}'s impact
     * consumer and {@code InteractionManager}'s proxy path both do).
     */
    private static void runReportedHitChain(
        Store<EntityStore> store,
        Ref<EntityStore> shooter,
        Ref<EntityStore> shot,
        Ref<EntityStore> gift
    ) {
        require(shot.isValid() && gift.isValid(), "Shot or gift missing before the reported hit");
        InteractionManager manager = new InteractionManager(null, new InteractionSimulationHandler());
        store.putComponent(shot, InteractionModule.get().getInteractionManagerComponent(), manager);
        store.forEachChunk(UUIDComponent.getComponentType(), new java.util.function.BiPredicate<>() {
            boolean done;

            @Override
            public boolean test(com.hypixel.hytale.component.ArchetypeChunk<EntityStore> chunk, com.hypixel.hytale.component.CommandBuffer<EntityStore> commandBuffer) {
                if (done) {
                    return false;
                }
                done = true;
                InteractionContext context = InteractionContext.forProxyEntity(manager, shooter, shot, commandBuffer);
                TransformComponent giftTransform = store.getComponent(gift, TransformComponent.getComponentType());
                Vector3d at = giftTransform.getPosition();
                context.getMetaStore().putMetaObject(Interaction.TARGET_ENTITY, gift);
                context.getMetaStore().putMetaObject(Interaction.HIT_LOCATION, new Vector4d(at.x, at.y + 0.75, at.z, 1));
                String rootId = context.getRootInteractionId(InteractionType.ProjectileHit);
                require(rootId != null, "Projectile has no ProjectileHit chain");
                RootInteraction root = RootInteraction.getAssetMap().getAsset(rootId);
                require(root != null, "Unknown ProjectileHit root " + rootId);
                var chain = manager.initChain(InteractionType.ProjectileHit, context, root, true);
                manager.queueExecuteChain(chain);
                return true;
            }
        });
    }

    /** The body of {@code LaunchProjectileInteraction.firstRun}, aimed straight at the gift from a few blocks away. */
    private static void throwItem(Store<EntityStore> store, UUID creatorUuid, Fixture f) {
        float yaw = PhysicsMath.headingFromDirection(0.0, 1.0);
        Vector3d from = new Vector3d(f.x, GIFT_Y + 0.75, GIFT_Z - 5.0);
        var holder = ProjectileComponent.assembleDefaultProjectile(
            store.getResource(TimeResource.getResourceType()), f.config, from, new Rotation3f(0f, yaw, 0f)
        );
        ProjectileComponent projectile = holder.getComponent(ProjectileComponent.getComponentType());
        require(projectile != null, "No projectile component for " + f.config);
        holder.ensureComponent(Intangible.getComponentType());
        if (projectile.getProjectile() == null) {
            projectile.initialize();
            require(projectile.getProjectile() != null, "Missing projectile asset " + f.config);
        }
        projectile.shoot(holder, creatorUuid, from.x, from.y, from.z, yaw, 0f);
        store.addEntity(holder, AddReason.SPAWN);
    }

    private static void hitWithProjectileDamage(Store<EntityStore> store, Ref<EntityStore> shooter, Ref<EntityStore> gift) {
        Damage damage = new Damage(new Damage.ProjectileSource(shooter, shooter), DamageCause.getAssetMap().getIndex("Physical"), 1f);
        DamageSystems.executeDamage(gift, store, damage);
    }

    private static CompletableFuture<Void> poll(World world, List<Live> lives, int round) {
        return CompletableFuture.runAsync(() -> {}, CompletableFuture.delayedExecutor(100, TimeUnit.MILLISECONDS))
            .thenComposeAsync(ignored -> {
                Store<EntityStore> store = world.getEntityStore().getStore();
                boolean pending = false;
                for (Live live : lives) {
                    if (live.poppedAtMs >= 0) {
                        if (live.gift.isValid()) {
                            pending = true;
                        }
                        continue;
                    }
                    if (!live.gift.isValid()) {
                        continue;
                    }
                    FloatingGiftComponent c = store.getComponent(live.gift, FloatingGiftComponent.getComponentType());
                    if (c != null && c.getState() != FloatingGiftState.FLOATING) {
                        live.poppedAtMs = round * 100L;
                        live.cause = c.getPopCause();
                        if (live.fixture.mode == Mode.DIRECT_DAMAGE) {
                            // A second hit while it falls must not start a second pop or chest.
                            hitWithProjectileDamage(store, live.gift, live.gift);
                        }
                        pending = true;
                    } else if (live.fixture.expectPop()) {
                        pending = true;
                    }
                }
                if (!pending || round >= 60) {
                    return CompletableFuture.completedFuture(null);
                }
                return poll(world, lives, round + 1);
            }, world);
    }

    private static void verify(World world, List<Live> lives, CommandContext ctx) {
        Store<EntityStore> store = world.getEntityStore().getStore();
        List<String> failures = new ArrayList<>();
        for (Live live : lives) {
            Fixture f = live.fixture;
            int chests = 0;
            for (int y = FLOOR_Y + 1; y < 160; y++) {
                for (int dz = -2; dz <= 2; dz++) {
                    BlockType type = ChunkSectionBlockUtil.blockType(world, (int) Math.floor(f.x), y, (int) Math.floor(GIFT_Z) + dz);
                    if (type != null && live.chestBlockId.equals(type.getId())) {
                        chests++;
                    }
                }
            }
            boolean popped = live.poppedAtMs >= 0;
            String line = String.format(
                "%s: %s%s, chests %d",
                f.label,
                popped ? "popped after " + live.poppedAtMs + " ms by " + live.cause : "not popped",
                live.gift.isValid() ? ", gift still present" : "",
                chests
            );
            report(ctx, line);
            if (popped != f.expectPop()) {
                failures.add(f.label + (f.expectPop() ? " did not pop" : " popped with no shot"));
            } else if (f.expectPop() && chests != 1) {
                failures.add(f.label + " left " + chests + " chests");
            }
            if (live.gift.isValid()) {
                store.removeEntity(live.gift, RemoveReason.REMOVE);
            }
        }
        require(failures.isEmpty(), String.join("; ", failures));
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalStateException(message);
        }
    }

    private static void report(CommandContext ctx, String message) {
        ctx.sendMessage(Message.raw(message));
        com.hypixel.hytale.logger.HytaleLogger.forEnclosingClass().atInfo().log(message);
    }
}
