package com.hexvane.aetherhaven.lots;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.plugin.AetherhavenFeatures;
import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hexvane.aetherhaven.reputation.VillagerReputationService;
import com.hexvane.aetherhaven.territory.TownTerritoryGuard;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.UUID;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/**
 * Keeps a lot and its sign together. A sign whose lot is held cannot be broken, and only someone who may manage the
 * town's constructions can break a sign that has a lot; doing so removes the lot. Creative players and staff may
 * always clear a sign, which ends the holder's access. This system only ever cancels a break or forgets a lot, so
 * it cannot weaken town protection.
 */
public final class LotSignBreakSystem extends EntityEventSystem<EntityStore, BreakBlockEvent> {
    private final AetherhavenPlugin plugin;

    public LotSignBreakSystem(@Nonnull AetherhavenPlugin plugin) {
        super(BreakBlockEvent.class);
        this.plugin = plugin;
    }

    @Override
    public Query<EntityStore> getQuery() {
        return Query.and(Player.getComponentType(), UUIDComponent.getComponentType());
    }

    @Override
    public void handle(
        int index,
        @Nonnull ArchetypeChunk<EntityStore> archetypeChunk,
        @Nonnull Store<EntityStore> store,
        @Nonnull CommandBuffer<EntityStore> commandBuffer,
        @Nonnull BreakBlockEvent event
    ) {
        if (event.isCancelled() || !AetherhavenFeatures.isLoaded(AetherhavenPluginIds.DEEDED_LOTS)) {
            return;
        }
        if (!LotsConstants.LOT_SIGN_ITEM_ID.equals(event.getBlockType().getId())) {
            return;
        }
        Ref<EntityStore> ref = archetypeChunk.getReferenceTo(index);
        UUIDComponent identity = store.getComponent(ref, UUIDComponent.getComponentType());
        if (identity == null) {
            return;
        }
        UUID playerUuid = identity.getUuid();
        World world = store.getExternalData().getWorld();
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        Vector3i pos = LotsService.signBase(world, event.getTargetBlock().x, event.getTargetBlock().y, event.getTargetBlock().z);
        TownRecord town = tm.findTownContainingBlock(world.getName(), pos.x, pos.z);
        TownLots lots = town == null ? null : town.peekLots();
        Lot lot = lots == null ? null : lots.get(TownLots.idFor(pos.x, pos.y, pos.z));
        if (town == null || lot == null) {
            return;
        }
        PlayerRef playerRef = store.getComponent(ref, PlayerRef.getComponentType());
        Player player = store.getComponent(ref, Player.getComponentType());
        // Creative players and server staff may always clear a sign; the holder then loses the lot, never gains.
        boolean staff = player != null && TownTerritoryGuard.shouldBypassPlayer(player, playerUuid, pos, store, ref);
        if (!staff && lot.hasHolder()) {
            event.setCancelled(true);
            if (playerRef != null) {
                playerRef.sendMessage(Message.translation(LotsConstants.KEY_SIGN_HELD));
            }
            return;
        }
        boolean manager = LotAccessPolicy.mayManage(town, playerUuid);
        if (!staff && !manager) {
            event.setCancelled(true);
            if (playerRef != null) {
                playerRef.sendMessage(Message.translation(LotsConstants.KEY_SIGN_NOT_YOURS));
            }
            return;
        }
        if (!staff
            && TownTerritoryGuard.isBreakProtectionActive(plugin.getConfig().get(), town)
            && !TownTerritoryGuard.playerMayBreak(town, playerUuid, event.getBlockType())) {
            // The town's own protection refuses this break; leave the lot as it is. With that protection switched
            // off the sign really goes, so its lot must go with it.
            return;
        }
        if (lot.hasHolder()) {
            LotsService.log(
                town, VillagerReputationService.currentGameEpochDay(store), LotsConstants.LOG_EVICTED,
                lot.getHolderName(), null);
        }
        lots.remove(lot.getId());
        tm.updateTown(town);
    }
}