package com.hexvane.aetherhaven.festival.hallowseve;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.entity.tracker.EntityVisibilityFilter;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.UUID;
import javax.annotation.Nonnull;

/** Hides maze orbs from everyone except the player currently racing. */
public final class HallowsEveOrbVisibilitySystem extends EntityVisibilityFilter {
    @Nonnull
    @Override
    public Query<EntityStore> getQuery() {
        return HallowsEveOrbComponent.getComponentType();
    }

    /** Every player viewer is checked. */
    @Override
    public boolean appliesTo(@Nonnull ArchetypeChunk<EntityStore> viewer, int index, @Nonnull CommandBuffer<EntityStore> commandBuffer) {
        return viewer.getComponent(index, PlayerRef.getComponentType()) != null;
    }

    @Override
    public boolean isHidden(
        @Nonnull ArchetypeChunk<EntityStore> viewer,
        int index,
        @Nonnull Ref<EntityStore> orbRef,
        @Nonnull CommandBuffer<EntityStore> commandBuffer
    ) {
        UUIDComponent uc = viewer.getComponent(index, UUIDComponent.getComponentType());
        HallowsEveOrbComponent orb = commandBuffer.getComponent(orbRef, HallowsEveOrbComponent.getComponentType());
        if (uc == null || orb == null) {
            return false;
        }
        UUID playerUuid = uc.getUuid();
        UUID townId = orb.getTownId();
        HallowsEveSession session = townId != null ? HallowsEveSessionIndex.get(townId) : null;
        boolean racerCanSee =
            session != null
                && session.getPhase() == HallowsEveSession.Phase.RACING
                && session.isRacer(playerUuid);
        return !racerCanSee;
    }
}
