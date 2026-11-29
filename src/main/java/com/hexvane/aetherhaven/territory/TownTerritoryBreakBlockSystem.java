package com.hexvane.aetherhaven.territory;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.UUID;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

public final class TownTerritoryBreakBlockSystem extends EntityEventSystem<EntityStore, BreakBlockEvent> {
    private final AetherhavenPlugin plugin;

    public TownTerritoryBreakBlockSystem(@Nonnull AetherhavenPlugin plugin) {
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
        if (event.isCancelled()) {
            return;
        }
        Ref<EntityStore> ref = archetypeChunk.getReferenceTo(index);
        Player player = store.getComponent(ref, Player.getComponentType());
        UUID playerUuid = TownTerritoryGuard.resolvePlayerUuid(ref, store);
        if (player == null || playerUuid == null) {
            return;
        }
        World world = store.getExternalData().getWorld();
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        Vector3i pos = event.getTargetBlock();
        TownRecord town = TownTerritoryGuard.findClaimTown(tm, world.getName(), pos);
        if (town == null) {
            return;
        }
        // An outpost standard and its boundary posts are never broken by hand, not even by the owner or an admin:
        // the standard is lowered through its own use, which takes the posts with it.
        if (town.peekOutposts() != null
            && com.hexvane.aetherhaven.outpost.OutpostClaimService.isFixtureCell(town, pos.x, pos.y, pos.z)) {
            event.setCancelled(true);
            return;
        }
        if (event.getBlockType() != null && com.hexvane.aetherhaven.tenancy.TenancyConstants.isSign(event.getBlockType().getId())
            && !com.hexvane.aetherhaven.tenancy.PlacedRentSign.allowBreak(plugin, world, tm, town, playerUuid, pos)) {
            event.setCancelled(true);
            return;
        }
        if (TownTerritoryGuard.shouldBypassPlayer(player, playerUuid, pos, store, ref)) {
            return;
        }
        if (event.getBlockType() != null && com.hexvane.aetherhaven.shopdisplay.ShopDisplays.guardAllows(plugin, world, town,
            playerUuid, pos, event.getBlockType().getId(), true)) {
            return;
        }
        if (com.hexvane.aetherhaven.production.MiningNodeBlocks.managed(world,town,pos) || com.hexvane.aetherhaven.tenancy.TenancyHooks.refuseEdit(plugin, town, pos)) {
            event.setCancelled(true);
            return;
        }
        if (!TownTerritoryGuard.isBreakProtectionActive(plugin.getConfig().get(), town)) {
            return;
        }
        if (!TownTerritoryGuard.allowsWithLots(
            TownTerritoryGuard.playerMayBreak(town, playerUuid, event.getBlockType()), town, playerUuid, pos)) {
            event.setCancelled(true);
        }
    }
}
