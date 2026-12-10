package com.hexvane.aetherhaven.visitor;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.autonomy.VillagerBlockUtil;
import com.hexvane.aetherhaven.construction.assembly.SiteRefuge;
import com.hexvane.aetherhaven.festival.FestivalService;
import com.hexvane.aetherhaven.hud.AetherhavenCalendar;
import com.hexvane.aetherhaven.plugin.GameTimeTickListener;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.townsfolk.PendingEntityRemovalService;
import com.hexvane.aetherhaven.villager.NpcSpawnOriginUtil;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.entity.component.Invulnerable;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * Brings a visiting merchant to each town on the days its roll comes up, beside the town charter, and sends it away
 * when its hours end. One visitor per town per day. The roll depends only on the town, the day and the merchant, so a
 * restart never rerolls a day.
 */
public final class VisitingMerchantService {
    /** How far from the charter players hear that someone has arrived. */
    private static final double ANNOUNCE_RADIUS = 96.0;

    private VisitingMerchantService() {}

    @Nonnull
    public static GameTimeTickListener createGameTimeListener(@Nonnull AetherhavenPlugin core) {
        return new GameTimeTickListener() {
            @Override
            public void onSmoothGameMinuteAdvanced(
                @Nonnull Store<EntityStore> store,
                @Nonnull World world,
                @Nonnull WorldTimeResource wtr,
                long prevEpochMinute,
                long newEpochMinute
            ) {
                applyForWorld(world, store, core, wtr);
            }

            @Override
            public void onGameTimeDiscontinuity(
                @Nonnull Store<EntityStore> store,
                @Nonnull World world,
                @Nonnull WorldTimeResource wtr,
                @Nonnull Instant from,
                @Nonnull Instant to,
                @Nonnull LocalDateTime toDateTime,
                boolean backward
            ) {
                applyForWorld(world, store, core, wtr);
            }
        };
    }

    static void applyForWorld(
        @Nonnull World world,
        @Nonnull Store<EntityStore> store,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull WorldTimeResource wtr
    ) {
        if (!HytaleServer.get().isBooted()) {
            return;
        }
        LocalDateTime gameTime = wtr.getGameDateTime();
        long epochMinute = FestivalService.toEpochMinute(gameTime);
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        for (TownRecord town : tm.allTowns()) {
            applyForTown(world, store, tm, town, gameTime, epochMinute);
        }
    }

    private static void applyForTown(
        @Nonnull World world,
        @Nonnull Store<EntityStore> store,
        @Nonnull TownManager tm,
        @Nonnull TownRecord town,
        @Nonnull LocalDateTime gameTime,
        long epochMinute
    ) {
        String activeId = town.getVisitingMerchantId();
        if (activeId != null) {
            if (VisitingMerchantCatalog.get(activeId) == null || epochMinute >= town.getVisitingMerchantEndEpochMinute()) {
                sendAway(world, town);
                tm.updateTown(town);
            }
            return;
        }
        LocalDate date = gameTime.toLocalDate();
        long day = date.toEpochDay();
        if (town.getVisitingMerchantLastDay() == day) {
            return;
        }
        AetherhavenCalendar.Season season = AetherhavenCalendar.from(gameTime).season();
        VisitingMerchantDefinition pick = pickForDay(town.getTownId(), day, season, VisitingMerchantCatalog.all());
        if (pick == null || gameTime.getHour() < pick.startHour() || gameTime.getHour() >= pick.endHour()) {
            return;
        }
        arrive(world, store, tm, town, pick, gameTime);
    }

    /**
     * Brings {@code pick} to the town now, beside the charter, staying until its end hour today and for at least
     * two hours. False when the charter's chunk is not loaded or there is nowhere to stand.
     */
    public static boolean arrive(
        @Nonnull World world,
        @Nonnull Store<EntityStore> store,
        @Nonnull TownManager tm,
        @Nonnull TownRecord town,
        @Nonnull VisitingMerchantDefinition pick,
        @Nonnull LocalDateTime now
    ) {
        LocalDate date = now.toLocalDate();
        long day = date.toEpochDay();
        int cx = town.getCharterX(), cy = town.getCharterY(), cz = town.getCharterZ();
        if (ChunkSectionBlockUtil.worldChunkIfInMemory(world, ChunkUtil.indexChunkFromBlock(cx, cz)) == null) {
            return false; // nobody is near the town; try again once it is loaded
        }
        int[] spot = SiteRefuge.nearest(cx + 3, cy, cz, 8, 3, 6, (x, y, z) -> VillagerBlockUtil.isNpcStandColumn(world, x, y, z));
        if (spot == null) {
            return false;
        }
        NPCPlugin npcPlugin = NPCPlugin.get();
        if (npcPlugin == null) {
            return false;
        }
        Vector3d pos = new Vector3d(
            spot[0] + 0.5, VillagerBlockUtil.resolveFeetYForStandCell(world, spot[0], spot[1], spot[2]), spot[2] + 0.5);
        // Face the charter: forward is (-sin yaw, -cos yaw).
        float yaw = (float) Math.atan2(-(cx + 0.5 - pos.x), -(cz + 0.5 - pos.z));
        var pair = npcPlugin.spawnNPC(store, pick.npcRoleId(), null, pos, new Rotation3f(0f, yaw, 0f));
        if (pair == null) {
            return false;
        }
        Ref<EntityStore> ref = pair.first();
        store.putComponent(ref, Invulnerable.getComponentType(), Invulnerable.INSTANCE);
        NpcSpawnOriginUtil.attach(store, ref, "VISITING_MERCHANT", "merchant=" + pick.id(), world, pos);
        UUIDComponent uc = store.getComponent(ref, UUIDComponent.getComponentType());
        if (uc == null) {
            return false;
        }
        LocalDateTime leaves = pick.endHour() >= 24 ? date.plusDays(1).atStartOfDay() : date.atTime(pick.endHour(), 0);
        if (leaves.isBefore(now.plusHours(2))) {
            leaves = now.plusHours(2); // called in late by a command: stay long enough to be found
        }
        town.setVisitingMerchant(pick.id(), uc.getUuid().toString(), FestivalService.toEpochMinute(leaves), day);
        tm.updateTown(town);
        if (pick.arrivalLangKey() != null) {
            announce(store, town, Message.translation(pick.arrivalLangKey()), new Vector3d(cx + 0.5, cy, cz + 0.5));
        }
        return true;
    }

    /** Sends the town's visitor away now, if it has one. */
    public static void sendAwayNow(@Nonnull World world, @Nonnull TownManager tm, @Nonnull TownRecord town) {
        if (town.getVisitingMerchantId() != null) {
            sendAway(world, town);
            tm.updateTown(town);
        }
    }

    /**
     * Today's visitor for a town, or null: merchants who come this season, in id order, each with its own chance. The
     * first whose roll comes up arrives; the rest stay away so a town never has two at once.
     */
    @Nullable
    static VisitingMerchantDefinition pickForDay(
        @Nonnull UUID townId,
        long epochDay,
        @Nonnull AetherhavenCalendar.Season season,
        @Nonnull List<VisitingMerchantDefinition> merchants
    ) {
        return merchants.stream()
            .filter(m -> m.seasons().contains(season) && m.chancePercent() > 0)
            .sorted(Comparator.comparing(VisitingMerchantDefinition::id))
            .filter(m -> roll(townId, epochDay, m.id()) < m.chancePercent())
            .findFirst()
            .orElse(null);
    }

    /** 0..99, fixed for a town, day and merchant. */
    static int roll(@Nonnull UUID townId, long epochDay, @Nonnull String merchantId) {
        long h = townId.getMostSignificantBits() * 0x9E3779B97F4A7C15L
            ^ townId.getLeastSignificantBits()
            ^ epochDay * 0xC2B2AE3D27D4EB4FL
            ^ merchantId.hashCode() * 0x165667B19E3779F9L;
        h ^= h >>> 33;
        h *= 0xFF51AFD7ED558CCDL;
        h ^= h >>> 33;
        return (int) Math.floorMod(h, 100L);
    }

    private static void sendAway(@Nonnull World world, @Nonnull TownRecord town) {
        String raw = town.getVisitingMerchantEntityUuid();
        if (raw != null) {
            try {
                PendingEntityRemovalService.schedule(world, UUID.fromString(raw.trim()), "visiting_merchant");
            } catch (IllegalArgumentException ignored) {
                // Unreadable id: nothing to remove.
            }
        }
        town.clearVisitingMerchant();
    }

    private static void announce(
        @Nonnull Store<EntityStore> store,
        @Nonnull TownRecord town,
        @Nonnull Message chat,
        @Nonnull Vector3d charter
    ) {
        Query<EntityStore> query = Query.and(
            PlayerRef.getComponentType(), UUIDComponent.getComponentType(), TransformComponent.getComponentType());
        store.forEachChunk(query, (chunk, commandBuffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                UUIDComponent uc = chunk.getComponent(i, UUIDComponent.getComponentType());
                PlayerRef pr = chunk.getComponent(i, PlayerRef.getComponentType());
                TransformComponent tc = chunk.getComponent(i, TransformComponent.getComponentType());
                if (uc == null || pr == null) {
                    continue;
                }
                boolean near = tc != null && tc.getPosition().distanceSquared(charter) <= ANNOUNCE_RADIUS * ANNOUNCE_RADIUS;
                if (town.hasMemberOrOwner(uc.getUuid()) || near) {
                    pr.sendMessage(chat);
                }
            }
        });
    }
}
