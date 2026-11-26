package com.hexvane.aetherhaven.outpost;

import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.entity.Entity;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * One floating line of an outpost's repair list (design 10.1). It is shown only to members of the town that holds
 * the outpost; everybody else never receives it. Never saved: the list is made again while a member is near.
 */
public final class OutpostListLabelEntity extends Entity {
    @Nonnull
    public static final BuilderCodec<OutpostListLabelEntity> CODEC =
        BuilderCodec.builder(OutpostListLabelEntity.class, OutpostListLabelEntity::new, Entity.CODEC)
            .append(new KeyedCodec<>("TownId", Codec.UUID_BINARY), (e, u) -> e.townId = u, e -> e.townId)
            .add()
            .build();

    @Nullable
    private UUID townId;

    public OutpostListLabelEntity() {}

    public void setTownId(@Nonnull UUID townId) {
        this.townId = townId;
    }

    @Override
    public boolean isHiddenFromLivingEntity(
        @Nonnull Ref<EntityStore> labelRef,
        @Nonnull Ref<EntityStore> viewerRef,
        @Nonnull ComponentAccessor<EntityStore> accessor
    ) {
        if (townId == null) {
            return true;
        }
        UUIDComponent viewer = accessor.getComponent(viewerRef, UUIDComponent.getComponentType());
        World world = accessor.getExternalData().getWorld();
        TownManager tm = world == null ? null : AetherhavenWorldRegistries.getTownManagerIfLoaded(world);
        TownRecord town = tm == null ? null : tm.getTown(townId);
        return viewer == null || town == null || !town.hasMemberOrOwner(viewer.getUuid());
    }
}
