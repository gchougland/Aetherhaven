package com.hexvane.aetherhaven.shopspot;

import com.hexvane.aetherhaven.AetherhavenConstants;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.plotcreator.PlotCreatorSessions;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

public final class ShopSpotBreakBlockSystem extends EntityEventSystem<EntityStore, BreakBlockEvent> {
    private final AetherhavenPlugin plugin;

    public ShopSpotBreakBlockSystem(@Nonnull AetherhavenPlugin plugin) {
        super(BreakBlockEvent.class);
        this.plugin = plugin;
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
        if (!ShopSpotBlockUtil.isShopSpotBlock(event.getBlockType())) {
            return;
        }
        World world = store.getExternalData().getWorld();
        // The top of a two-cell display breaks the display.
        Vector3i pos = com.hexvane.aetherhaven.shopdisplay.ShopDisplays.origin(world, event.getTargetBlock());
        ShopSpotRegistry registry = AetherhavenWorldRegistries.getOrCreateShopSpotRegistry(world, plugin);
        ShopSpotRecord record = registry.getAtBlock(pos.x(), pos.y(), pos.z());
        if (record == null) {
            UUID spotId = ShopSpotBlockUtil.spotIdAt(world, pos);
            if (spotId != null) {
                record = registry.get(spotId);
            }
        }

        Ref<EntityStore> playerRef = archetypeChunk.getReferenceTo(index);
        Player player = archetypeChunk.getComponent(index, Player.getComponentType());
        UUIDComponent uc = archetypeChunk.getComponent(index, UUIDComponent.getComponentType());
        boolean creative = player != null && player.getGameMode() == GameMode.Creative;
        boolean plotCreatorBounds = false;
        if (uc != null) {
            var session = PlotCreatorSessions.get(uc.getUuid());
            plotCreatorBounds = session != null && session.getDraft().isInsideBounds(pos);
        }
        if (creative || plotCreatorBounds) {
            ShopSpotInteractionCleanup.healLegacyQuantityOverlay(playerRef, commandBuffer);
            if (record != null) {
                // Once the block is really gone the stock goes back to its seller (it used to be deleted here).
                ShopSpotDisplayService.removeDisplay(world, store, commandBuffer, plugin, registry, record);
                com.hexvane.aetherhaven.shopdisplay.ShopDisplays.retireIfGone(world, plugin, record.getBlockPosition());
            }
            return;
        }

        if (record != null) {
            // The tenant moves their own displays, the player shop's managers theirs: stock back first, then the
            // block drops as its item. Every other stall stays put in survival, as before.
            if (com.hexvane.aetherhaven.shopdisplay.ShopDisplays.mayBreakInSurvival(plugin, world, record, uc != null ? uc.getUuid() : null)) {
                ShopSpotDisplayService.removeDisplay(world, store, commandBuffer, plugin, registry, record);
                com.hexvane.aetherhaven.shopdisplay.ShopDisplays.retireIfGone(world, plugin, record.getBlockPosition());
                return;
            }
            event.setCancelled(true);
        }
    }

    @Nullable
    @Override
    public Query<EntityStore> getQuery() {
        return Player.getComponentType();
    }
}
