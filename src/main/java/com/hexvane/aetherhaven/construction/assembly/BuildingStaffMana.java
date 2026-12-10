package com.hexvane.aetherhaven.construction.assembly;

import com.hexvane.aetherhaven.AetherhavenConstants;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatValue;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.modules.entitystats.modifier.Modifier;
import com.hypixel.hytale.server.core.modules.entitystats.modifier.StaticModifier;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Player {@code Mana} stat costs and tiered bonus regen while a building staff is held.
 *
 * <p>The staff's mana pool is a stat modifier under its own key, not an item {@code Weapon} block: the client treats
 * an item with a Weapon block as a weapon and hides the key prompt list for it.
 */
public final class BuildingStaffMana {
    private BuildingStaffMana() {}

    public static final String MODIFIER_KEY = "Aetherhaven_BuildingStaffMana";

    /** Max mana a staff grants while held; 0 for anything that is not a building staff. */
    public static float manaFor(@Nullable String itemId) {
        if (!BuildingStaffTiers.isBuildingStaff(itemId)) {
            return 0f;
        }
        int tier = BuildingStaffTiers.heldMaxManaBonus(itemId);
        // The hidden Workplace Tool alias inherits the base staff, as its item JSON does.
        return tier > 0 ? tier : BuildingStaffTiers.heldMaxManaBonus(AetherhavenConstants.BUILDING_STAFF_ITEM_ID);
    }

    /**
     * Puts or clears the held staff's max-mana modifier.
     *
     * @return true when the modifier changed
     */
    public static boolean apply(@Nonnull EntityStatMap stats, @Nullable String itemIdInHand) {
        int mana = DefaultEntityStatTypes.getMana();
        if (mana == Integer.MIN_VALUE) {
            return false;
        }
        float amount = manaFor(itemIdInHand);
        Modifier current = stats.getModifier(mana, MODIFIER_KEY);
        if (amount <= 0f) {
            if (current == null) {
                return false;
            }
            stats.removeModifier(mana, MODIFIER_KEY);
            return true;
        }
        if (current instanceof StaticModifier s && s.getAmount() == amount) {
            return false;
        }
        stats.putModifier(mana, MODIFIER_KEY,
            new StaticModifier(Modifier.ModifierTarget.MAX, StaticModifier.CalculationType.ADDITIVE, amount));
        return true;
    }

    public static boolean bypassesManaCost(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store
    ) {
        Player player = store.getComponent(playerRef, Player.getComponentType());
        return player != null && player.getGameMode() == GameMode.Creative;
    }

    public static boolean canAffordBlock(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store
    ) {
        if (bypassesManaCost(playerRef, store)) {
            return true;
        }
        EntityStatMap map = store.getComponent(playerRef, EntityStatMap.getComponentType());
        if (map == null) {
            return false;
        }
        int manaIndex = DefaultEntityStatTypes.getMana();
        if (manaIndex == Integer.MIN_VALUE) {
            return false;
        }
        EntityStatValue mana = map.get(manaIndex);
        return mana != null && mana.get() >= BuildingStaffTiers.MANA_COST_PER_BLOCK;
    }

    /**
     * Deducts {@link BuildingStaffTiers#MANA_COST_PER_BLOCK} after a block was placed. No-op in Creative.
     *
     * @return false when mana could not be consumed
     */
    public static boolean consumeForBlock(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull CommandBuffer<EntityStore> commandBuffer
    ) {
        Store<EntityStore> store = commandBuffer.getStore();
        if (bypassesManaCost(playerRef, store)) {
            return true;
        }
        EntityStatMap map = commandBuffer.getComponent(playerRef, EntityStatMap.getComponentType());
        if (map == null) {
            return false;
        }
        int manaIndex = DefaultEntityStatTypes.getMana();
        if (manaIndex == Integer.MIN_VALUE) {
            return false;
        }
        EntityStatValue mana = map.get(manaIndex);
        if (mana == null || mana.get() < BuildingStaffTiers.MANA_COST_PER_BLOCK) {
            return false;
        }
        map.subtractStatValue(EntityStatMap.Predictable.SELF, manaIndex, BuildingStaffTiers.MANA_COST_PER_BLOCK);
        commandBuffer.putComponent(playerRef, EntityStatMap.getComponentType(), map);
        return true;
    }

    /** Bonus mana per second while this staff tier is held and secondary has been idle recently. */
    public static void applyHeldRegenBonus(
        @Nonnull EntityStatMap map,
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nonnull String staffItemId,
        float dtSeconds
    ) {
        if (dtSeconds <= 0f) {
            return;
        }
        if (bypassesManaCost(playerRef, store)) {
            return;
        }
        if (!isIdleForBonusRegen(playerRef, store)) {
            return;
        }
        float bonusPerSecond = BuildingStaffTiers.heldManaRegenPerSecond(staffItemId);
        if (bonusPerSecond <= 0f) {
            return;
        }
        int manaIndex = DefaultEntityStatTypes.getMana();
        if (manaIndex == Integer.MIN_VALUE) {
            return;
        }
        EntityStatValue mana = map.get(manaIndex);
        if (mana == null || mana.get() >= mana.getMax()) {
            return;
        }
        map.addStatValue(manaIndex, bonusPerSecond * dtSeconds);
    }

    private static boolean isIdleForBonusRegen(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store
    ) {
        BuildingStaffAssemblyChannelComponent channel =
            store.getComponent(playerRef, BuildingStaffAssemblyChannelComponent.getComponentType());
        if (channel == null) {
            return true;
        }
        return channel.isIdleForManaRegen(System.nanoTime(), BuildingStaffTiers.IDLE_MANA_REGEN_DELAY_NS);
    }
}
