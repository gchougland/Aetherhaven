package com.hexvane.aetherhaven.lockpick;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.plugin.CuriosityEvents;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Where a player's lockpicking experience is kept: in their town, or on the player when they have no town. */
public final class LockpickService {
    private LockpickService() {}

    public static boolean itemExists(@Nullable String itemId) {
        return itemId != null && !itemId.isBlank() && Item.getAssetMap().getAsset(itemId) != null;
    }

    @Nullable
    private static TownManager towns(@Nonnull Store<EntityStore> store) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        return plugin == null ? null : AetherhavenWorldRegistries.getOrCreateTownManager(store.getExternalData().getWorld(), plugin);
    }

    private static int personal(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, boolean opened) {
        ComponentType<EntityStore, LockpickPlayerSkill> type = LockpickPlayerSkill.typeOrNull();
        LockpickPlayerSkill own = type == null ? null : store.getComponent(ref, type);
        return own == null ? 0 : opened ? own.opened() : own.experience();
    }

    /** The larger of what the town and the player remember, so joining or leaving a town never loses a level. */
    public static int experience(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull UUID player) {
        TownManager towns = towns(store);
        TownRecord town = towns == null ? null : towns.findTownForPlayerInWorld(player);
        TownLockpicking memory = town == null ? null : town.peekLockpicking();
        return Math.max(personal(ref, store, false), memory == null ? 0 : memory.experienceOf(player));
    }

    /**
     * Records an opened strongbox, saves it and tells the other features. Call on the world thread.
     *
     * @return the player's new experience total
     */
    public static int recordOpened(
        @Nonnull Ref<EntityStore> ref,
        @Nonnull Store<EntityStore> store,
        @Nonnull UUID player,
        @Nonnull StrongboxTier tier,
        boolean clean
    ) {
        int total = experience(ref, store, player) + tier.experience() + (clean ? tier.cleanExperience() : 0);
        TownManager towns = towns(store);
        TownRecord town = towns == null ? null : towns.findTownForPlayerInWorld(player);
        if (town != null) {
            TownLockpicking memory = town.getLockpicking();
            memory.setExperience(player, total);
            memory.countOpened(player);
            towns.updateTown(town);
        }
        // Always keep the player's own copy too: the town's copy does not follow a player who leaves it.
        ComponentType<EntityStore, LockpickPlayerSkill> type = LockpickPlayerSkill.typeOrNull();
        if (type != null) {
            LockpickPlayerSkill next = new LockpickPlayerSkill(total, personal(ref, store, true) + 1);
            World world = store.getExternalData().getWorld();
            // Adding a component changes the store, so it waits for the next safe moment of the world.
            world.execute(() -> {
                if (ref.isValid()) {
                    store.putComponent(ref, type, next);
                }
            });
        }
        CuriosityEvents.post(
            CuriosityEvents.STRONGBOX_OPENED,
            town == null ? null : town.getTownId(),
            player,
            Map.of("tier", tier.id(), "clean", Boolean.toString(clean))
        );
        return total;
    }
}
