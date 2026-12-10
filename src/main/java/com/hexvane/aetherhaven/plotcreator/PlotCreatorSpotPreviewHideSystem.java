package com.hexvane.aetherhaven.plotcreator;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.tracker.EntityVisibilityFilter;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.UUID;
import javax.annotation.Nonnull;

/** Hides plot-creator spot preview NPCs from everyone except the session owner. */
public final class PlotCreatorSpotPreviewHideSystem extends EntityVisibilityFilter {
    @Nonnull
    @Override
    public Query<EntityStore> getQuery() {
        return PlotCreatorSpotPreview.getComponentType();
    }

    /** Every player viewer is checked. */
    @Override
    public boolean appliesTo(@Nonnull ArchetypeChunk<EntityStore> viewer, int index, @Nonnull CommandBuffer<EntityStore> commandBuffer) {
        return viewer.getComponent(index, Player.getComponentType()) != null;
    }

    @Override
    public boolean isHidden(
        @Nonnull ArchetypeChunk<EntityStore> viewer,
        int index,
        @Nonnull Ref<EntityStore> previewRef,
        @Nonnull CommandBuffer<EntityStore> commandBuffer
    ) {
        PlotCreatorSpotPreview preview = commandBuffer.getComponent(previewRef, PlotCreatorSpotPreview.getComponentType());
        if (preview == null || preview.getOwnerPlayerUuid() == null) {
            return false;
        }
        UUIDComponent viewerUuid = viewer.getComponent(index, UUIDComponent.getComponentType());
        UUID viewerId = viewerUuid != null ? viewerUuid.getUuid() : null;
        return viewerId == null || !preview.getOwnerPlayerUuid().equals(viewerId);
    }
}
