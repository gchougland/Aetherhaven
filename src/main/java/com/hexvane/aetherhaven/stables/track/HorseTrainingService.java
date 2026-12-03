package com.hexvane.aetherhaven.stables.track;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.economy.GoldCoinPayment;
import com.hexvane.aetherhaven.prefab.PrefabResolveUtil;
import com.hexvane.aetherhaven.stables.StablesPolicy;
import com.hexvane.aetherhaven.stables.mount.MountStat;
import com.hexvane.aetherhaven.stables.mount.MountType;
import com.hexvane.aetherhaven.stables.mount.MountTypeCatalog;
import com.hexvane.aetherhaven.stables.mount.OwnedMountRecord;
import com.hexvane.aetherhaven.stables.mount.OwnedMountRegistry;
import com.hexvane.aetherhaven.stables.mount.OwnedMountService;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hypixel.hytale.builtin.instances.InstancesPlugin;
import com.hypixel.hytale.builtin.mounts.MountPlugin;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.container.CombinedItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.prefab.PrefabRotation;
import com.hypixel.hytale.server.core.prefab.selection.buffer.impl.IPrefabBuffer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.spawn.GlobalSpawnProvider;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.universe.world.storage.GetChunkFlags;
import com.hypixel.hytale.server.core.util.PrefabUtil;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/**
 * Training lessons at the Stables. Wren takes the gold, a fresh track world is made from the
 * {@value #INSTANCE} instance, the lesson's track is pasted into it, and the player is sent there; the
 * {@link HorseTrackSystem} runs the ride; at the end the player is sent home and the horse called to them. The track
 * world removes itself once nobody is in it (its instance config: {@code WorldEmpty}, {@code DeleteOnRemove}).
 */
public final class HorseTrainingService {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    /** The instance asset every lesson world is made from: a void world, noon, no fall damage. */
    public static final String INSTANCE = "Aetherhaven_Horse_Track";
    /** Where the track prefab is pasted in its world; track positions are offsets from here. */
    public static final Vector3i ORIGIN = new Vector3i(0, 64, 0);
    private static final String LANG = "aetherhaven_stables.train.";
    /** Names of the track worlds made this run, to tell "still on the track" from "home". */
    static final java.util.Set<String> TRACK_WORLDS = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private HorseTrainingService() {}

    /**
     * Books the next lesson in {@code stat} for the player talking to Wren ({@code npcRef}) and sends them to its
     * track. Call on the world thread, outside a tick.
     */
    public static void book(
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef,
        @Nonnull MountStat stat
    ) {
        if (!playerRef.isValid()) {
            return;
        }
        PlayerRef recipient = store.getComponent(playerRef, PlayerRef.getComponentType());
        UUIDComponent id = store.getComponent(playerRef, UUIDComponent.getComponentType());
        TransformComponent transform = store.getComponent(playerRef, TransformComponent.getComponentType());
        if (recipient == null || id == null || transform == null) {
            return;
        }
        UUID player = id.getUuid();
        TownVillagerBinding binding =
            npcRef == null || !npcRef.isValid() ? null : store.getComponent(npcRef, TownVillagerBinding.getComponentType());
        World home = store.getExternalData().getWorld();
        TownManager towns = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
        TownRecord town = binding == null || binding.getTownId() == null ? null : towns.getTown(binding.getTownId());
        if (town == null || !town.hasMemberOrOwner(player)) {
            recipient.sendMessage(Message.translation(LANG + "failed"));
            return;
        }
        MountType type = MountTypeCatalog.get(StablesPolicy.MOUNT_TYPE);
        OwnedMountRecord record = type == null ? null : OwnedMountRegistry.get(player, type.id());
        if (type == null || record == null) {
            recipient.sendMessage(Message.translation(LANG + "noHorse"));
            return;
        }
        if (TrainingSession.of(player) != null) {
            recipient.sendMessage(Message.translation(LANG + "busy"));
            return;
        }
        if (record.isResting(com.hexvane.aetherhaven.time.GameTimeEpochs.gameEpochMinute(
                store.getResource(com.hypixel.hytale.server.core.modules.time.WorldTimeResource.getResourceType()).getGameDateTime()))) {
            recipient.sendMessage(Message.translation(LANG + "resting"));
            return;
        }
        MountType.StatTrack lessons = type.stat(stat);
        int current = record.level(stat);
        if (lessons == null || current >= lessons.maxLevel()) {
            recipient.sendMessage(Message.translation(LANG + "maxed"));
            return;
        }
        int level = current + 1;
        HorseTrack track = HorseTrackCatalog.get(stat, level);
        IPrefabBuffer prefab = track == null ? null : PrefabResolveUtil.resolvePrefabBuffer(track.prefab());
        if (track == null || prefab == null) {
            recipient.sendMessage(Message.translation(LANG + "failed"));
            LOG.atWarning().log("Horse training: no track or prefab for %s level %s", stat.id(), level);
            return;
        }
        // Paid once per lesson: a lesson failed or cut short is free the next time.
        if (!record.hasCredit(stat, level)) {
            long price = lessons.trainingGold(current);
            CombinedItemContainer inventory = InventoryComponent.getCombined(store, playerRef, InventoryComponent.EVERYTHING);
            boolean treasury = town.playerCanSpendTreasuryGold(player);
            if (inventory == null || GoldCoinPayment.trySpendReturningBreakdown(town, inventory, price, treasury) == null) {
                recipient.sendMessage(Message.translation(LANG + "noGold").param("gold", Long.toString(price)));
                return;
            }
            towns.updateTown(town);
            record.setCredit(stat, level);
            OwnedMountRegistry.save();
        }
        start(playerRef, store, recipient, player, transform, stat, level, track, prefab);
    }

    /**
     * Sends the player to a fresh copy of {@code track} (no payment, no checks: {@link #book} and the test command
     * call this). Call on the world thread, outside a tick.
     */
    public static boolean start(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nonnull PlayerRef recipient,
        @Nonnull UUID player,
        @Nonnull TransformComponent transform,
        @Nonnull MountStat stat,
        int level,
        @Nonnull HorseTrack track,
        @Nonnull IPrefabBuffer prefab
    ) {
        World home = store.getExternalData().getWorld();
        TrainingSession session = new TrainingSession(player, stat, level, track, home.getName());
        if (!TrainingSession.begin(session)) {
            recipient.sendMessage(Message.translation(LANG + "busy"));
            return false;
        }
        // Off any horse before the world changes: a rider is not carried between worlds.
        Player playerComponent = store.getComponent(playerRef, Player.getComponentType());
        if (playerComponent != null && playerComponent.getMountEntityId() != 0) {
            MountPlugin.checkDismountNpc(store, playerRef, playerComponent);
        }
        double[] s = track.start();
        Transform arrival = new Transform(
            new Vector3d(ORIGIN.x + s[0], ORIGIN.y + s[1], ORIGIN.z + s[2]),
            new Rotation3f(0f, (float) Math.toRadians(s[3]), 0f));
        Transform back = new Transform(new Vector3d(transform.getPosition()), new Rotation3f(transform.getRotation()));
        CompletableFuture<World> ready;
        try {
            ready = InstancesPlugin.get()
                .spawnInstance(instanceFor(stat), null, home, back, config -> {
                    config.setDeleteOnRemove(true);
                    config.setSpawnProvider(new GlobalSpawnProvider(arrival));
                })
                .thenCompose(world -> {
                    session.world = world.getName();
                    TRACK_WORLDS.add(world.getName());
                    return paste(world, prefab, track).thenApply(ignored -> world);
                });
        } catch (RuntimeException e) {
            TrainingSession.end(player);
            recipient.sendMessage(Message.translation(LANG + "failed"));
            LOG.atWarning().withCause(e).log("Horse training: the track world could not be made");
            return false;
        }
        ready.whenComplete((world, error) -> {
            if (error != null) {
                TrainingSession.end(player);
                LOG.atWarning().withCause(error).log("Horse training: the track for %s was not ready", player);
            }
        });
        recipient.sendMessage(Message.translation(LANG + "leaving").param("track", Message.translation(track.nameKey())));
        InstancesPlugin.teleportPlayerToLoadingInstance(playerRef, store, ready, null);
        LOG.atInfo().log("Horse training: %s rides %s level %s", player, stat.id(), level);
        return true;
    }

    /** Which track world a lesson in this stat uses: each kind of lesson has its own sky and time of day. */
    @Nonnull
    static String instanceFor(@Nonnull MountStat stat) {
        String named = INSTANCE + "_" + Character.toUpperCase(stat.id().charAt(0)) + stat.id().substring(1);
        return InstancesPlugin.doesInstanceAssetExist(named) ? named : INSTANCE;
    }

    /**
     * Loads the chunks the track covers, pastes it, then pastes its trees (the game's own tree prefabs: a prefab
     * paste does not run child spawners, so the track names them and they are placed here), on the track world's
     * thread. A tree whose prefab cannot be found is skipped.
     */
    @Nonnull
    static CompletableFuture<Void> paste(@Nonnull World world, @Nonnull IPrefabBuffer prefab, @Nonnull HorseTrack track) {
        PrefabRotation rotation = PrefabRotation.fromRotation(Rotation.None);
        return PrefabUtil.loadPasteRegionAsync(prefab, world, ORIGIN, rotation, GetChunkFlags.SET_TICKING)
            .thenAcceptAsync(region -> {
                long began = System.nanoTime();
                PrefabUtil.paste(prefab, world, new Vector3i(ORIGIN), Rotation.None, new Random(0L),
                    PrefabUtil.Flags.FORCE | PrefabUtil.Flags.NO_ENTITIES, SetBlockSettings.NONE, region,
                    PrefabUtil.NOOP_BLOCK_ENTITY_CONSUMER, PrefabUtil.NOOP_ENTITY_CONSUMER, world.getEntityStore().getStore());
                LOG.atInfo().log("Horse training: track pasted into %s in %s ms", world.getName(), (System.nanoTime() - began) / 1_000_000L);
            }, world)
            .thenCompose(ignored -> pasteTrees(world, track));
    }

    @Nonnull
    private static CompletableFuture<Void> pasteTrees(@Nonnull World world, @Nonnull HorseTrack track) {
        java.util.List<CompletableFuture<Void>> all = new java.util.ArrayList<>();
        int[] placed = {0};
        for (HorseTrack.Tree tree : track.trees()) {
            IPrefabBuffer buffer = PrefabResolveUtil.resolvePrefabBuffer(tree.prefab());
            if (buffer == null) {
                LOG.atWarning().log("Horse training: tree prefab %s not found, skipped", tree.prefab());
                continue;
            }
            Rotation turn = Rotation.NORMAL[tree.turn()];
            int[] at = tree.at();
            Vector3i where = new Vector3i(ORIGIN.x + at[0], ORIGIN.y + at[1], ORIGIN.z + at[2]);
            all.add(PrefabUtil.loadPasteRegionAsync(buffer, world, where, PrefabRotation.fromRotation(turn), GetChunkFlags.SET_TICKING)
                .thenAcceptAsync(region -> {
                    // Not forced: a branch never replaces the cliff or the lane.
                    PrefabUtil.paste(buffer, world, where, turn, new Random(at[0] * 31L + at[2]), PrefabUtil.Flags.NO_ENTITIES,
                        SetBlockSettings.NONE, region, PrefabUtil.NOOP_BLOCK_ENTITY_CONSUMER, PrefabUtil.NOOP_ENTITY_CONSUMER,
                        world.getEntityStore().getStore());
                    placed[0]++;
                }, world));
        }
        return CompletableFuture.allOf(all.toArray(CompletableFuture[]::new))
            .thenRun(() -> LOG.atInfo().log("Horse training: %s of %s trees planted in %s", placed[0], track.trees().size(), world.getName()));
    }

    /**
     * Ends a lesson: a pass raises the stat and clears the credit; a fail keeps the credit. The player is told why;
     * {@link HorseTrackSystem} sends them home a few seconds later.
     */
    static void finish(@Nonnull TrainingSession session, boolean passed, @Nonnull String reasonKey) {
        if (session.state == TrainingSession.State.ENDING) {
            return;
        }
        session.state = TrainingSession.State.ENDING;
        session.passed = passed;
        session.endKey = reasonKey;
        session.endAtMs = System.currentTimeMillis() + (passed ? 4000L : 3000L);
        MountType type = MountTypeCatalog.get(StablesPolicy.MOUNT_TYPE);
        OwnedMountRecord record = type == null ? null : OwnedMountRegistry.get(session.player, type.id());
        if (passed && record != null) {
            record.setLevel(session.stat, Math.max(record.level(session.stat), session.level));
            record.clearCredit();
            OwnedMountRegistry.save();
        }
        PlayerRef player = Universe.get().getPlayer(session.player);
        if (player != null) {
            Message line = Message.translation(LANG + reasonKey)
                .param("stat", Message.translation(LANG + "stat." + session.stat.id()))
                .param("level", Integer.toString(session.level));
            player.sendMessage(line);
        }
    }

    /** For the test command: ends the player's lesson as passed or failed, as if they had ridden it. */
    public static boolean testFinish(@Nonnull UUID player, boolean passed) {
        TrainingSession session = TrainingSession.of(player);
        if (session == null || session.state == TrainingSession.State.ARRIVING) {
            return false;
        }
        finish(session, passed, passed ? "passed" : "timeout");
        return true;
    }

    /** The player asks to leave their lesson (crouch and whistle). Returns false when they are not in one. */
    public static boolean leave(@Nonnull UUID player) {
        TrainingSession session = TrainingSession.of(player);
        if (session == null || session.state == TrainingSession.State.ARRIVING) {
            return false;
        }
        finish(session, false, "left");
        return true;
    }

    /**
     * Sends the player home (outside a tick) and, once they are there, calls their horse to them. The lesson ends here.
     */
    static void sendHome(@Nonnull TrainingSession session, @Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store) {
        TrainingSession.end(session.player);
        if (!playerRef.isValid()) {
            return;
        }
        Player playerComponent = store.getComponent(playerRef, Player.getComponentType());
        if (playerComponent != null && playerComponent.getMountEntityId() != 0) {
            MountPlugin.checkDismountNpc(store, playerRef, playerComponent);
        }
        HorseTrackHud.remove(playerRef, store);
        CompletableFuture<Void> left;
        try {
            left = InstancesPlugin.exitInstance(playerRef, store);
        } catch (RuntimeException e) {
            LOG.atWarning().withCause(e).log("Horse training: %s could not be sent home", session.player);
            return;
        }
        left.whenComplete((ignored, error) -> callHorseHome(session.player, 0));
    }

    /** After the trip home: finds the player in whatever world they landed in and calls their horse to them. */
    private static void callHorseHome(@Nonnull UUID player, int attempt) {
        if (attempt > 20) {
            return;
        }
        CompletableFuture.delayedExecutor(500L, TimeUnit.MILLISECONDS).execute(() -> {
            PlayerRef online = Universe.get().getPlayer(player);
            Ref<EntityStore> ref = online == null ? null : online.getReference();
            if (ref == null || !ref.isValid()) {
                if (online != null) {
                    callHorseHome(player, attempt + 1);
                }
                return;
            }
            Store<EntityStore> store = ref.getStore();
            World world = store.getExternalData().getWorld();
            if (TRACK_WORLDS.contains(world.getName())) {
                callHorseHome(player, attempt + 1); // still on the way out
                return;
            }
            world.execute(() -> {
                MountType type = MountTypeCatalog.get(StablesPolicy.MOUNT_TYPE);
                if (type != null && ref.isValid()) {
                    OwnedMountService.call(ref, store, type);
                }
            });
        });
    }
}
