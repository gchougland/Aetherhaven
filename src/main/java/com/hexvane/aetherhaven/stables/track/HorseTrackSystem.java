package com.hexvane.aetherhaven.stables.track;

import com.hexvane.aetherhaven.stables.StablesPolicy;
import com.hexvane.aetherhaven.stables.mount.MountStat;
import com.hexvane.aetherhaven.stables.mount.MountType;
import com.hexvane.aetherhaven.stables.mount.MountTypeCatalog;
import com.hexvane.aetherhaven.stables.mount.OwnedMountRecord;
import com.hexvane.aetherhaven.stables.mount.OwnedMountRegistry;
import com.hexvane.aetherhaven.stables.mount.OwnedMountService;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.builtin.mounts.MountPlugin;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.Locale;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

/**
 * Runs every training ride. For a player in a lesson: when they reach the track their horse is brought out beside
 * them; riding it through the start line starts the clock; each flag in order counts only while they ride; a fall
 * off the course puts rider and horse back at the last flag; the lesson ends when they pass the finish or the clock
 * runs out, and a few seconds later they are sent home. Lessons whose player left, died or logged out are dropped.
 */
public final class HorseTrackSystem extends EntityTickingSystem<EntityStore> {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static final String LANG = "aetherhaven_stables.train.";
    /** A lesson whose track has not been reached in this long is given up (a world that never loaded). */
    private static final long ARRIVAL_TIMEOUT_MS = 120_000L;
    private static final double LINE_HEIGHT = 4.0;
    private long lastSweepMs;
    /** Test only (/ah horse onfoot): players whose flags count without a horse, for a client-less test run. */
    public static final java.util.Set<java.util.UUID> ON_FOOT_TEST = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** For the test command: where the rider is along the route and the next point, in world coordinates. */
    @Nonnull
    public static String describe(@Nonnull TrainingSession session) {
        double[] t = session.state == TrainingSession.State.WAITING ? session.track.startLine()
            : session.next < session.route.size() ? session.route.get(session.next) : session.track.startLine();
        return session.state + ", flag " + session.next + "/" + session.route.size() + ", next at "
            + Math.round(HorseTrainingService.ORIGIN.x + t[0]) + " " + Math.round(HorseTrainingService.ORIGIN.y + t[1]) + " "
            + Math.round(HorseTrainingService.ORIGIN.z + t[2]) + ", clock " + String.format(java.util.Locale.ROOT, "%.1f", session.elapsedSeconds(System.currentTimeMillis()))
            + (session.stat == MountStat.JUMP ? String.format(Locale.ROOT, ", peak ridden height above lane %.2f blocks", session.peakRiddenHeight) : "");
    }

    @Nonnull
    @Override
    public Query<EntityStore> getQuery() {
        return Query.and(Player.getComponentType(), PlayerRef.getComponentType(), TransformComponent.getComponentType());
    }

    @Override
    public void tick(float dt, int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> buffer) {
        long now = System.currentTimeMillis();
        sweep(now);
        PlayerRef playerRef = chunk.getComponent(index, PlayerRef.getComponentType());
        if (playerRef == null) {
            return;
        }
        TrainingSession session = TrainingSession.of(playerRef.getUuid());
        if (session == null) {
            return;
        }
        Ref<EntityStore> ref = chunk.getReferenceTo(index);
        World world = store.getExternalData().getWorld();
        if (session.world == null || !session.world.equals(world.getName())) {
            boolean stillComing = session.state == TrainingSession.State.ARRIVING && now - session.createdMs < ARRIVAL_TIMEOUT_MS;
            if (!stillComing) {
                // They are somewhere else: the trip failed, or they left the track another way.
                TrainingSession.end(session.player);
                boolean music = session.music;
                session.music = false;
                buffer.run(s -> {
                    HorseTrackHud.remove(ref, s);
                    if (music) {
                        HorseTrackMusic.set(ref, s, false);
                    }
                });
                LOG.atInfo().log("Horse training: %s left the lesson", session.player);
            }
            return;
        }
        Player player = chunk.getComponent(index, Player.getComponentType());
        TransformComponent transform = chunk.getComponent(index, TransformComponent.getComponentType());
        if (player == null || transform == null) {
            return;
        }
        boolean dead = store.getComponent(ref, DeathComponent.getComponentType()) != null;
        switch (session.state) {
            case ARRIVING -> {
                session.state = TrainingSession.State.WAITING;
                buffer.run(s -> arrive(session, ref, s));
            }
            case ENDING -> {
                if (!dead && now >= session.endAtMs) {
                    buffer.run(s -> HorseTrainingService.sendHome(session, ref, s));
                }
            }
            case WAITING, RUNNING -> {
                if (dead) {
                    HorseTrainingService.finish(session, false, "fellOff");
                    break;
                }
                ride(session, ref, player, transform, world, buffer, now);
            }
        }
        // Music from reaching the track until the lesson ends.
        boolean wantMusic = session.state == TrainingSession.State.WAITING || session.state == TrainingSession.State.RUNNING;
        if (wantMusic != session.music) {
            session.music = wantMusic;
            buffer.run(s -> HorseTrackMusic.set(ref, s, wantMusic));
        }
        if (now - session.lastHudMs >= 200L) {
            session.lastHudMs = now;
            boolean mounted = player.getMountEntityId() != 0;
            buffer.run(s -> hud(session, ref, s, mounted, now));
        }
    }

    private static void ride(TrainingSession session, Ref<EntityStore> ref, Player player, TransformComponent transform, World world, CommandBuffer<EntityStore> buffer, long now) {
        Vector3d pos = transform.getPosition();
        double lx = pos.x - HorseTrainingService.ORIGIN.x;
        double ly = pos.y - HorseTrainingService.ORIGIN.y;
        double lz = pos.z - HorseTrainingService.ORIGIN.z;
        HorseTrack track = session.track;
        OwnedMountRecord record = OwnedMountRegistry.get(session.player, StablesPolicy.MOUNT_TYPE);
        Ref<EntityStore> horse = record == null ? null : OwnedMountService.loadedCurrent(buffer.getStore(), record);
        TransformComponent horseTransform = horse == null ? null : buffer.getComponent(horse, TransformComponent.getComponentType());
        if (session.stat == MountStat.JUMP && horseTransform != null && player.getMountEntityId() != 0
            && horse.equals(world.getEntityStore().getRefFromNetworkId(player.getMountEntityId()))) {
            session.peakRiddenHeight = Math.max(session.peakRiddenHeight, horseTransform.getPosition().y - HorseTrainingService.ORIGIN.y);
        }
        if (ly < track.fallY() || (horseTransform != null
            && horseTransform.getPosition().y - HorseTrainingService.ORIGIN.y < track.fallY())) {
            double[] safe = session.safe.clone();
            buffer.run(s -> putBack(session, ref, s, world, safe));
            return;
        }
        if (session.state == TrainingSession.State.RUNNING && session.elapsedSeconds(now) > track.timeLimitSeconds()) {
            HorseTrainingService.finish(session, false, "timeout");
            return;
        }
        if (player.getMountEntityId() == 0 && !ON_FOOT_TEST.contains(session.player)) {
            return; // flags count only on horseback
        }
        double[] target = session.state == TrainingSession.State.WAITING ? track.startLine() : session.route.get(session.next);
        double dx = lx - target[0];
        double dz = lz - target[2];
        if (dx * dx + dz * dz > track.radius() * track.radius() || Math.abs(ly - target[1]) > LINE_HEIGHT) {
            return;
        }
        session.safe = new double[] {target[0], target[1], target[2], Math.toDegrees(transform.getRotation().y())};
        if (session.state == TrainingSession.State.WAITING) {
            session.state = TrainingSession.State.RUNNING;
            session.startMs = now;
            return;
        }
        session.next++;
        if (session.next >= session.route.size()) {
            HorseTrainingService.finish(session, true, "passed");
        }
    }

    /** On reaching the track: the horse is brought out beside the rider, a new generation (the one at home goes). */
    private static void arrive(TrainingSession session, Ref<EntityStore> ref, Store<EntityStore> store) {
        MountType type = MountTypeCatalog.get(StablesPolicy.MOUNT_TYPE);
        OwnedMountRecord record = type == null ? null : OwnedMountRegistry.get(session.player, type.id());
        if (type == null || record == null || !ref.isValid()) {
            HorseTrainingService.finish(session, false, "failed");
            return;
        }
        double[] s = session.track.start();
        double yaw = Math.toRadians(s[3]);
        // Beside the rider, to their right: facing (-sin yaw, -cos yaw), so right is (-cos yaw, sin yaw).
        Vector3d at = new Vector3d(
            HorseTrainingService.ORIGIN.x + s[0] - Math.cos(yaw) * 2.0,
            HorseTrainingService.ORIGIN.y + s[1],
            HorseTrainingService.ORIGIN.z + s[2] + Math.sin(yaw) * 2.0);
        long previous = record.generation();
        java.util.UUID previousEntity = record.entityUuid();
        String previousWorld = record.world();
        record.nextGeneration();
        if (OwnedMountService.spawn(store, type, record, session.player, at, new Rotation3f(0f, (float) yaw, 0f)) == null) {
            record.forceGeneration(previous);
            record.setSpawned(previousEntity, previousWorld);
            OwnedMountRegistry.save();
            HorseTrainingService.finish(session, false, "failed");
            return;
        }
        // The horse left at home goes now, even if someone else keeps its chunk loaded.
        OwnedMountService.removeLoadedCopy(previousEntity, previousWorld, previous);
        PlayerRef player = store.getComponent(ref, PlayerRef.getComponentType());
        if (player != null) {
            player.sendMessage(Message.translation(LANG + "arrived").param("track", Message.translation(session.track.nameKey())));
        }
    }

    /** After a fall: off the horse, and both put back at the last flag. */
    private static void putBack(TrainingSession session, Ref<EntityStore> ref, Store<EntityStore> store, World world, double[] safe) {
        if (!ref.isValid()) {
            return;
        }
        double yaw = Math.toRadians(safe[3]);
        Vector3d at = new Vector3d(HorseTrainingService.ORIGIN.x + safe[0], HorseTrainingService.ORIGIN.y + safe[1], HorseTrainingService.ORIGIN.z + safe[2]);
        Vector3d beside = new Vector3d(at.x - Math.cos(yaw) * 2.0, at.y, at.z + Math.sin(yaw) * 2.0);
        if (session.stat == MountStat.JUMP) {
            int y = (int) Math.floor(at.y);
            Landing landing = findLanding((int) Math.floor(at.x), (int) Math.floor(at.z), (x, z) -> {
                BlockType ground = ChunkSectionBlockUtil.blockType(world, x, y - 1, z);
                return ground != null && "Soil_Pathway".equals(ground.getId())
                    && ChunkSectionBlockUtil.blockId(world, x, y, z) == BlockType.EMPTY_ID
                    && ChunkSectionBlockUtil.blockId(world, x, y + 1, z) == BlockType.EMPTY_ID
                    && ChunkSectionBlockUtil.blockId(world, x, y + 2, z) == BlockType.EMPTY_ID;
            });
            if (landing == null) return; // Retry when the checkpoint terrain is available.
            at.set(landing.riderX() + 0.5, y, landing.z() + 0.5);
            beside.set(landing.horseX() + 0.5, y, landing.z() + 0.5);
        }
        Player player = store.getComponent(ref, Player.getComponentType());
        if (player != null && player.getMountEntityId() != 0) {
            MountPlugin.checkDismountNpc(store, ref, player);
        }
        store.putComponent(ref, Teleport.getComponentType(), Teleport.createForPlayer(world, at, new Rotation3f(0f, (float) yaw, 0f)));
        MountType type = MountTypeCatalog.get(StablesPolicy.MOUNT_TYPE);
        OwnedMountRecord record = type == null ? null : OwnedMountRegistry.get(session.player, type.id());
        Ref<EntityStore> horse = record == null ? null : OwnedMountService.loadedCurrent(store, record);
        if (horse != null) {
            store.putComponent(horse, Teleport.getComponentType(), new Teleport(world, beside, new Rotation3f(0f, (float) yaw, 0f)));
        }
        PlayerRef playerRef = store.getComponent(ref, PlayerRef.getComponentType());
        if (playerRef != null) {
            playerRef.sendMessage(Message.translation(LANG + "putBack"));
        }
    }

    record Landing(int riderX, int horseX, int z) {}

    static Landing findLanding(int x, int z, java.util.function.BiPredicate<Integer, Integer> clear) {
        for (int radius = 0; radius <= 8; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                    int hx = x + dx, hz = z + dz;
                    boolean room = true;
                    for (int i = -1; i <= 1 && room; i++) {
                        for (int j = -1; j <= 1 && room; j++) room = clear.test(hx + i, hz + j);
                    }
                    if (!room) continue;
                    for (int side : new int[] {-2, 2}) {
                        if (clear.test(hx + side, hz)) return new Landing(hx + side, hx, hz);
                    }
                }
            }
        }
        return null;
    }

    private static void hud(TrainingSession session, Ref<EntityStore> ref, Store<EntityStore> store, boolean mounted, long now) {
        if (!ref.isValid() || TrainingSession.of(session.player) != session) {
            return;
        }
        Player player = store.getComponent(ref, Player.getComponentType());
        PlayerRef playerRef = store.getComponent(ref, PlayerRef.getComponentType());
        if (player == null || playerRef == null) {
            return;
        }
        HorseTrack track = session.track;
        Message title = Message.translation(LANG + "hud.title")
            .param("track", Message.translation(track.nameKey()))
            .param("stat", Message.translation(LANG + "stat." + session.stat.id()))
            .param("level", Integer.toString(session.level));
        String timer = String.format(Locale.ROOT, "%.1f / %d", session.elapsedSeconds(session.state == TrainingSession.State.ENDING ? session.endAtMs - 3000L : now), track.timeLimitSeconds());
        int total = session.route.size();
        Message progress = session.state == TrainingSession.State.WAITING || session.state == TrainingSession.State.ARRIVING
            ? Message.translation(LANG + "hud.toStart")
            : track.laps() > 1
                ? Message.translation(LANG + "hud.progressLaps").param("done", Integer.toString(session.next)).param("total", Integer.toString(total))
                    .param("lap", Integer.toString(session.lap())).param("laps", Integer.toString(track.laps()))
                : Message.translation(LANG + "hud.progress").param("done", Integer.toString(session.next)).param("total", Integer.toString(total));
        Message status;
        if (session.state == TrainingSession.State.ENDING) {
            status = Message.translation(LANG + (session.passed ? "hud.passed" : "hud.failed"));
        } else if (!mounted) {
            status = Message.translation(LANG + "hud.mount");
        } else {
            status = Message.translation(LANG + "hud.ride");
        }
        // Sent only when something on it changed: the clock moves by tenths, the rest only at a flag or a mount.
        String key = timer + '|' + session.state + '|' + session.next + '|' + mounted;
        if (key.equals(session.lastHudKey)) {
            return;
        }
        session.lastHudKey = key;
        HorseTrackHud.obtain(player, playerRef).show(title, timer, progress, status);
    }

    /** Lessons of players who are no longer on the server are dropped (the track world empties and removes itself). */
    private void sweep(long now) {
        if (now - lastSweepMs < 2000L) {
            return;
        }
        lastSweepMs = now;
        for (TrainingSession session : TrainingSession.all()) {
            if (Universe.get().getPlayer(session.player) == null && now - session.createdMs > 5000L) {
                TrainingSession.end(session.player);
                LOG.atInfo().log("Horse training: %s logged out during a lesson; the lesson is kept paid for", session.player);
            }
        }
    }
}
