package com.hexvane.aetherhaven.shears;

import com.hexvane.aetherhaven.plugin.AetherhavenFeatures;
import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.entity.ItemUtils;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/**
 * Breaking a leaf block with the Sapling Shears wears them, and sometimes also drops that tree's sapling. The drop is
 * queued through the command buffer like the mod's other block-break bonuses.
 */
public final class SaplingShearsBreakBlockSystem extends EntityEventSystem<EntityStore, BreakBlockEvent> {
    public SaplingShearsBreakBlockSystem() {
        super(BreakBlockEvent.class);
    }

    @Override
    public void handle(
        int index,
        @Nonnull ArchetypeChunk<EntityStore> archetypeChunk,
        @Nonnull Store<EntityStore> store,
        @Nonnull CommandBuffer<EntityStore> commandBuffer,
        @Nonnull BreakBlockEvent event
    ) {
        if (event.isCancelled() || !AetherhavenFeatures.isLoaded(AetherhavenPluginIds.SAPLING_SHEARS)) {
            return;
        }
        SaplingShearsRules rules = SaplingShearsCatalog.get();
        ItemStack held = event.getItemInHand();
        // Broken shears stay in the hotbar at zero durability; they must stop giving saplings.
        if (held == null || held.isEmpty() || !rules.isShears(held.getItemId()) || held.isBroken()) {
            return;
        }
        BlockType bt = event.getBlockType();
        if (bt == null || bt == BlockType.EMPTY || !rules.isMappedLeaf(bt.getId())) {
            return;
        }
        Ref<EntityStore> ref = archetypeChunk.getReferenceTo(index);
        wearShears(ref, rules.wearPerLeaf(), rules.shearsItemId(), commandBuffer);

        String sapling = rules.rollSapling(bt.getId(), ThreadLocalRandom.current());
        if (sapling == null || Item.getAssetMap().getAsset(sapling) == null) {
            return;
        }
        Vector3i pos = event.getTargetBlock();
        Vector3d dropPosition = new Vector3d(pos.x + 0.5, pos.y, pos.z + 0.5);
        // BreakBlockEvent runs while the store is processing; queue the spawn instead of adding entities directly.
        Holder<EntityStore>[] holders =
            ItemComponent.generateItemDrops(commandBuffer, List.of(new ItemStack(sapling, 1)), dropPosition, Rotation3f.ZERO);
        if (holders.length > 0) {
            commandBuffer.addEntities(holders, AddReason.SPAWN);
        }
        snipEffects(rules, new Vector3d(pos.x + 0.5, pos.y + 0.5, pos.z + 0.5), store);
    }

    /** Same call the engine makes for tool wear when it breaks a block, against the active hotbar slot. */
    private static void wearShears(
        @Nonnull Ref<EntityStore> ref,
        int wear,
        @Nonnull String shearsItemId,
        @Nonnull CommandBuffer<EntityStore> commandBuffer
    ) {
        if (wear <= 0 || !ItemUtils.canDecreaseItemStackDurability(ref, commandBuffer)) {
            return;
        }
        InventoryComponent.Hotbar hotbar = commandBuffer.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        if (hotbar == null || hotbar.getActiveSlot() == InventoryComponent.INACTIVE_SLOT_INDEX) {
            return;
        }
        ItemStack active = hotbar.getActiveItem();
        if (active == null || active.isEmpty() || !shearsItemId.equals(active.getItemId())
            || active.isUnbreakable() || active.isBroken()) {
            return;
        }
        ItemUtils.updateItemStackDurability(ref, active, hotbar.getInventory(), hotbar.getActiveSlot(), -wear, commandBuffer);
    }

    /** A snip sound and a puff of leaves where the sapling fell. Dispatched on the world queue like other accents. */
    private static void snipEffects(@Nonnull SaplingShearsRules rules, @Nonnull Vector3d at, @Nonnull Store<EntityStore> store) {
        String soundId = rules.snipSoundEventId();
        String particleId = rules.snipParticleSystemId();
        int soundIndex = soundId == null ? -1 : SoundEvent.getAssetMap().getIndex(soundId);
        boolean sound = soundIndex >= 0;
        if (!sound && particleId == null) {
            return;
        }
        store.getExternalData().getWorld().execute(() -> {
            if (sound) {
                SoundUtil.playSoundEvent3d(soundIndex, SoundCategory.SFX, at.x, at.y, at.z, 0.8F, 1.15F, store);
            }
            if (particleId != null) {
                ParticleUtil.spawnParticleEffect(particleId, at, store);
            }
        });
    }

    @Nullable
    @Override
    public Query<EntityStore> getQuery() {
        return Player.getComponentType();
    }
}
