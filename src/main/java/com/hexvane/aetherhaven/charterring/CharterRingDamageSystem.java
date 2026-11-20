package com.hexvane.aetherhaven.charterring;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.SystemGroup;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Notes when a player is really hurt, so the Charter Ring can refuse to carry them out of a fight. Writes nothing to the store. */
public final class CharterRingDamageSystem extends DamageEventSystem {
    private static final Query<EntityStore> QUERY = Query.and(Player.getComponentType(), UUIDComponent.getComponentType());

    @Nullable
    @Override
    public SystemGroup<EntityStore> getGroup() {
        return DamageModule.get().getInspectDamageGroup();
    }

    @Nonnull
    @Override
    public Query<EntityStore> getQuery() {
        return QUERY;
    }

    @Override
    public void handle(
        int index,
        @Nonnull ArchetypeChunk<EntityStore> archetypeChunk,
        @Nonnull Store<EntityStore> store,
        @Nonnull CommandBuffer<EntityStore> commandBuffer,
        @Nonnull Damage damage
    ) {
        if (damage.isCancelled() || damage.getAmount() <= 0F) {
            return;
        }
        UUIDComponent id = archetypeChunk.getComponent(index, UUIDComponent.getComponentType());
        if (id != null) {
            CharterRingService.recordDamage(id.getUuid(), System.currentTimeMillis());
        }
    }
}
