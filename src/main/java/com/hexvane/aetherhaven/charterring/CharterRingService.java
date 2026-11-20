package com.hexvane.aetherhaven.charterring;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.autonomy.VillagerBlockUtil;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownPlayerResolution;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.protocol.packets.interface_.NotificationStyle;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.NotificationUtil;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * Runs a trip with the Charter Ring: refuse or start warming, then after the wind-up carry the player to a clear spot
 * beside their town's charter. Everything that reads or changes the world runs on the world thread; the wind-up delay
 * only schedules the next step back onto it.
 *
 * <p>Cooldowns and the last time each player was hurt are kept in memory by player id and wall-clock time, so they
 * survive a relog but not a server restart.
 */
public final class CharterRingService {
    public static final String LANG = "aetherhaven_charterring.";
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    /** How far above or below the charter a landing spot may be and still count as beside it. */
    private static final int MAX_STAND_RISE = 3;

    private static final Map<UUID, Long> READY_AT_MS = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> LAST_DAMAGE_MS = new ConcurrentHashMap<>();
    private static final Map<UUID, WindUp> WIND_UPS = new ConcurrentHashMap<>();
    private static final AtomicLong TOKENS = new AtomicLong();

    private record WindUp(long token, long startedMs, double x, double y, double z, @Nonnull UUID townId) {}

    private CharterRingService() {}

    /** Called by the damage system for every hurt player. */
    static void recordDamage(@Nonnull UUID playerUuid, long nowMs) {
        LAST_DAMAGE_MS.put(playerUuid, nowMs);
    }

    /** Wall-clock time the player's ring is ready again, or null. For the in-server check and tests. */
    @Nullable
    static Long readyAt(@Nonnull UUID playerUuid) {
        return READY_AT_MS.get(playerUuid);
    }

    /** Starts a trip if the rules allow it. Must run on the world thread. */
    static void tryBegin(@Nonnull World world, @Nonnull UUID playerUuid) {
        Store<EntityStore> store = world.getEntityStore().getStore();
        Ref<EntityStore> ref = store.getExternalData().getRefFromUUID(playerUuid);
        if (ref == null || !ref.isValid()) {
            return;
        }
        PlayerRef playerRef = store.getComponent(ref, PlayerRef.getComponentType());
        TransformComponent transform = store.getComponent(ref, TransformComponent.getComponentType());
        if (playerRef == null || transform == null) {
            return;
        }
        CharterRingTuning tuning = CharterRingTuning.get();
        TownRecord town = activeTown(world, store, ref, playerUuid);
        TownRecord elsewhere = town == null ? AetherhavenWorldRegistries.findTownForPlayerAcrossWorlds(playerUuid, null) : null;
        long now = System.currentTimeMillis();
        long lockoutMs = Math.max(0, tuning.damageLockoutSeconds()) * 1000L + 60_000L;
        LAST_DAMAGE_MS.values().removeIf(t -> now - t > lockoutMs);
        READY_AT_MS.values().removeIf(t -> t <= now);
        WindUp pending = WIND_UPS.get(playerUuid);
        if (pending != null && CharterRingPolicy.windUpStale(now, pending.startedMs(), tuning)) {
            WIND_UPS.remove(playerUuid, pending);
        }
        CharterRingPolicy.Decision decision = CharterRingPolicy.decide(
            now,
            READY_AT_MS.get(playerUuid),
            LAST_DAMAGE_MS.get(playerUuid),
            isDead(store, ref),
            hasPageOpen(store, ref),
            WIND_UPS.containsKey(playerUuid),
            town != null,
            elsewhere != null,
            tuning
        );
        if (!decision.allowed()) {
            playerRef.sendMessage(refusal(decision, elsewhere));
            return;
        }
        Vector3d start = transform.getPosition();
        long token = TOKENS.incrementAndGet();
        WIND_UPS.put(playerUuid, new WindUp(token, now, start.x, start.y, start.z, town.getTownId()));
        playerRef.sendMessage(Message.translation(LANG + "msg.windUp"));
        effects(store, start, tuning.departureParticle(), tuning.departureSound(), 0.6F);
        HytaleServer.SCHEDULED_EXECUTOR.schedule(
            () -> world.execute(() -> complete(world, playerUuid, token)),
            Math.max(0, tuning.windUpSeconds()) * 1000L,
            TimeUnit.MILLISECONDS
        );
    }

    private static void complete(@Nonnull World world, @Nonnull UUID playerUuid, long token) {
        WindUp windUp = WIND_UPS.get(playerUuid);
        if (windUp == null || windUp.token() != token) {
            return;
        }
        WIND_UPS.remove(playerUuid);
        try {
            finish(world, playerUuid, windUp);
        } catch (RuntimeException ex) {
            LOG.atWarning().withCause(ex).log("Charter Ring trip failed for %s", playerUuid);
        }
    }

    private static void finish(@Nonnull World world, @Nonnull UUID playerUuid, @Nonnull WindUp windUp) {
        Store<EntityStore> store = world.getEntityStore().getStore();
        Ref<EntityStore> ref = store.getExternalData().getRefFromUUID(playerUuid);
        if (ref == null || !ref.isValid()) {
            return;
        }
        PlayerRef playerRef = store.getComponent(ref, PlayerRef.getComponentType());
        TransformComponent transform = store.getComponent(ref, TransformComponent.getComponentType());
        if (playerRef == null || transform == null) {
            return;
        }
        CharterRingTuning tuning = CharterRingTuning.get();
        Vector3d now = transform.getPosition();
        if (CharterRingPolicy.windUpBroken(
            windUp.x(), windUp.y(), windUp.z(), now.x, now.y, now.z,
            windUp.startedMs(), LAST_DAMAGE_MS.get(playerUuid), tuning)) {
            boolean hurt = LAST_DAMAGE_MS.getOrDefault(playerUuid, Long.MIN_VALUE) >= windUp.startedMs();
            playerRef.sendMessage(Message.translation(LANG + (hurt ? "msg.cancelDamaged" : "msg.cancelMoved")));
            READY_AT_MS.put(playerUuid, CharterRingPolicy.readyAfterCancel(System.currentTimeMillis(), READY_AT_MS.get(playerUuid)));
            return;
        }
        if (isDead(store, ref) || hasPageOpen(store, ref) || !holdsRing(store, ref, tuning)) {
            playerRef.sendMessage(Message.translation(LANG + "msg.cancelGone"));
            return;
        }
        TownRecord town = activeTown(world, store, ref, playerUuid);
        if (town == null || !town.getTownId().equals(windUp.townId())) {
            playerRef.sendMessage(Message.translation(LANG + "msg.cancelGone"));
            return;
        }
        Vector3d from = new Vector3d(now);
        Vector3d checked = clearLanding(world, town, tuning);
        Vector3d to = checked != null ? checked : fallbackLanding(town);
        // The charter's chunk is usually not in memory on a long trip, so nothing could be checked: look again on arrival.
        TownRecord recheckTown = checked == null ? town : null;
        store.putComponent(ref, Teleport.getComponentType(),
            Teleport.createForPlayer(world, to, new Rotation3f(transform.getRotation())));
        READY_AT_MS.put(playerUuid, CharterRingPolicy.readyAt(System.currentTimeMillis(), tuning));
        effects(store, from, tuning.departureParticle(), tuning.departureSound(), 1.0F);
        String townName = town.getDisplayName();
        long delayMs = Math.round(tuning.arrivalEffectDelaySeconds() * 1000.0);
        HytaleServer.SCHEDULED_EXECUTOR.schedule(
            () -> world.execute(() -> arrive(world, playerUuid, to, recheckTown, townName)),
            delayMs,
            TimeUnit.MILLISECONDS
        );
    }

    private static void arrive(
        @Nonnull World world,
        @Nonnull UUID playerUuid,
        @Nonnull Vector3d landedAt,
        @Nullable TownRecord recheckTown,
        @Nonnull String townName
    ) {
        Store<EntityStore> store = world.getEntityStore().getStore();
        CharterRingTuning tuning = CharterRingTuning.get();
        Ref<EntityStore> ref = store.getExternalData().getRefFromUUID(playerUuid);
        boolean live = ref != null && ref.isValid();
        Vector3d at = landedAt;
        if (live && recheckTown != null && !isDead(store, ref)) {
            Vector3d better = nudgeOffFallback(world, store, ref, landedAt, recheckTown, tuning);
            if (better != null) {
                at = better;
            }
        }
        effects(store, at, tuning.arrivalParticle(), tuning.arrivalSound(), 1.0F);
        PlayerRef playerRef = live ? store.getComponent(ref, PlayerRef.getComponentType()) : null;
        if (playerRef != null) {
            NotificationUtil.sendNotification(
                playerRef.getPacketHandler(),
                Message.translation(LANG + "toast.arrived").param("town", townName),
                NotificationStyle.Success
            );
        }
    }

    /** A checked clear spot beside the charter, or null when no column nearby could be read or none is clear. */
    @Nullable
    static Vector3d clearLanding(@Nonnull World world, @Nonnull TownRecord town, @Nonnull CharterRingTuning tuning) {
        int cx = town.getCharterX();
        int cy = town.getCharterY();
        int cz = town.getCharterZ();
        for (CharterRingPolicy.Offset offset : CharterRingPolicy.standCandidates(tuning.standSearchRadius())) {
            int bx = cx + offset.dx();
            int bz = cz + offset.dz();
            int standY = VillagerBlockUtil.findStandYNearPoiBlockY(world, bx, bz, cy, cy);
            if (CharterRingPolicy.standNearCharter(standY, cy, MAX_STAND_RISE)) {
                double feetY = VillagerBlockUtil.resolveFeetYForStandCell(world, bx, standY, bz);
                return new Vector3d(bx + 0.5, feetY, bz + 0.5);
            }
        }
        return null;
    }

    /** The fixed, unchecked spot beside the charter used when nothing nearby could be read. */
    @Nonnull
    private static Vector3d fallbackLanding(@Nonnull TownRecord town) {
        double[] fallback = CharterRingPolicy.fallbackStand(town.getCharterX(), town.getCharterY(), town.getCharterZ());
        return new Vector3d(fallback[0], fallback[1], fallback[2]);
    }

    /**
     * After a trip landed on the unchecked fallback, moves the player to a checked clear spot when the fallback column
     * is not clear and one can now be read. Returns the new spot, or null when the player was left where they are.
     */
    @Nullable
    private static Vector3d nudgeOffFallback(
        @Nonnull World world,
        @Nonnull Store<EntityStore> store,
        @Nonnull Ref<EntityStore> ref,
        @Nonnull Vector3d landedAt,
        @Nonnull TownRecord town,
        @Nonnull CharterRingTuning tuning
    ) {
        TransformComponent transform = store.getComponent(ref, TransformComponent.getComponentType());
        if (transform == null) {
            return null;
        }
        int cy = town.getCharterY();
        int fx = (int) Math.floor(landedAt.x);
        int fz = (int) Math.floor(landedAt.z);
        int fallbackStandY = VillagerBlockUtil.findStandYNearPoiBlockY(world, fx, fz, cy, cy);
        if (!CharterRingPolicy.recheckFallbackLanding(transform.getPosition().distanceSquared(landedAt), fallbackStandY, cy)) {
            return null;
        }
        Vector3d better = clearLanding(world, town, tuning);
        if (better == null) {
            return null;
        }
        store.putComponent(ref, Teleport.getComponentType(),
            Teleport.createForPlayer(world, better, new Rotation3f(transform.getRotation())));
        return better;
    }

    @Nullable
    private static TownRecord activeTown(
        @Nonnull World world,
        @Nonnull Store<EntityStore> store,
        @Nonnull Ref<EntityStore> ref,
        @Nonnull UUID playerUuid
    ) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return null;
        }
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = TownPlayerResolution.resolveActiveTown(world, store, ref, tm);
        if (town == null || !town.hasMemberOrOwner(playerUuid) || !world.getName().equals(town.getWorldName())) {
            return null;
        }
        return town;
    }

    @Nonnull
    private static Message refusal(@Nonnull CharterRingPolicy.Decision decision, @Nullable TownRecord elsewhere) {
        return switch (decision.verdict()) {
            case DEAD -> Message.translation(LANG + "msg.dead");
            case PAGE_OPEN -> Message.translation(LANG + "msg.pageOpen");
            case BUSY -> Message.translation(LANG + "msg.busy");
            case NO_TOWN -> Message.translation(LANG + "msg.noTown");
            case WRONG_WORLD -> Message.translation(LANG + "msg.wrongWorld")
                .param("town", elsewhere != null ? elsewhere.getDisplayName() : "");
            case COOLDOWN -> {
                long[] ms = CharterRingPolicy.minutesAndSeconds(decision.secondsLeft());
                yield Message.translation(LANG + "msg.cooldown")
                    .param("minutes", Long.toString(ms[0]))
                    .param("seconds", String.format("%02d", ms[1]));
            }
            case DAMAGED -> Message.translation(LANG + "msg.damaged").param("seconds", Long.toString(decision.secondsLeft()));
            case OK -> Message.translation(LANG + "msg.windUp");
        };
    }

    private static boolean isDead(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        return store.getComponent(ref, DeathComponent.getComponentType()) != null;
    }

    private static boolean hasPageOpen(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        Player player = store.getComponent(ref, Player.getComponentType());
        return player != null && player.getPageManager().getCustomPage() != null;
    }

    private static boolean holdsRing(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull CharterRingTuning tuning) {
        ItemStack hand = InventoryComponent.getItemInHand(store, ref);
        return hand != null && !hand.isEmpty() && tuning.itemId().equals(hand.getItemId());
    }

    private static void effects(
        @Nonnull Store<EntityStore> store,
        @Nonnull Vector3d at,
        @Nonnull String particle,
        @Nonnull String sound,
        float volume
    ) {
        try {
            ParticleUtil.spawnParticleEffect(particle, new Vector3d(at.x, at.y + 1.0, at.z), store);
            int index = SoundEvent.getAssetMap().getIndex(sound);
            if (index >= 0) {
                SoundUtil.playSoundEvent3d(index, SoundCategory.SFX, at.x, at.y + 1.0, at.z, volume, 1.0F, store);
            }
        } catch (RuntimeException ex) {
            LOG.atFine().withCause(ex).log("Charter Ring effect %s / %s not played", particle, sound);
        }
    }
}
