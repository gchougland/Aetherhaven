package com.hexvane.aetherhaven.shopdisplay;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.shopspot.ShopSpotBlockUtil;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.system.WorldEventSystem;
import com.hypixel.hytale.server.core.event.events.ecs.EnvironmentBreakBlockEvent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;

/**
 * A shop display or Shop Spot broken by no player: in 0.7.7 an explosion reaches {@code BlockHarvestUtils} without an
 * entity and the game fires {@link EnvironmentBreakBlockEvent} (which cannot be cancelled) just before it removes the
 * block. The stock on it goes back to its seller once the block is gone.
 */
public final class ShopDisplayEnvironmentBreakSystem extends WorldEventSystem<EntityStore, EnvironmentBreakBlockEvent> {
    private final AetherhavenPlugin plugin;

    public ShopDisplayEnvironmentBreakSystem(@Nonnull AetherhavenPlugin plugin) {
        super(EnvironmentBreakBlockEvent.class);
        this.plugin = plugin;
    }

    @Override
    public void handle(@Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer,
                       @Nonnull EnvironmentBreakBlockEvent event) {
        if (!ShopSpotBlockUtil.isShopSpotBlock(event.getBlockType())) {
            return;
        }
        World world = store.getExternalData().getWorld();
        ShopDisplays.retireIfGone(world, plugin, ShopDisplays.origin(world, event.getTargetBlock()));
    }
}
