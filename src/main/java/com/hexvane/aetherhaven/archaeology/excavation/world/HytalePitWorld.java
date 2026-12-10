package com.hexvane.aetherhaven.archaeology.excavation.world;

import com.hexvane.aetherhaven.archaeology.excavation.core.PitWorld;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

/**
 * The pit's view of a Hytale world. Only chunks already in memory are ever read or written; on the world thread only,
 * outside any tick system (the callers run from {@code World.execute}).
 */
public final class HytalePitWorld implements PitWorld {
    @Nonnull
    private final World world;

    public HytalePitWorld(@Nonnull World world) {
        this.world = world;
    }

    @Override
    public boolean loaded(int x, int z) {
        return ChunkSectionBlockUtil.isChunkInMemory(world, x, z);
    }

    @Override
    public boolean loaded(int x, int y, int z) {
        return ChunkSectionBlockUtil.isSectionInMemory(world, x, y, z);
    }

    @Nonnull
    @Override
    public String blockKey(int x, int y, int z) {
        int id = ChunkSectionBlockUtil.blockId(world, x, y, z);
        if (id == BlockType.EMPTY_ID) {
            return EMPTY;
        }
        BlockType type = BlockType.getAssetMap().getAsset(id);
        String key = type == null ? null : type.getId();
        return key == null || key.isBlank() ? EMPTY : key;
    }

    @Override
    public int rotation(int x, int y, int z) {
        return ChunkSectionBlockUtil.rotationIndex(world, x, y, z);
    }

    @Override
    public boolean isFiller(int x, int y, int z) {
        return ChunkSectionBlockUtil.filler(world, x, y, z) != FillerBlockUtil.NO_FILLER;
    }

    @Override
    public boolean hasFluid(int x, int y, int z) {
        Ref<ChunkStore> section = ChunkSectionBlockUtil.sectionRefAt(world, x, y, z);
        if (section == null || !section.isValid()) {
            return false;
        }
        FluidSection fluids = world.getChunkStore().getStore().getComponent(section, FluidSection.getComponentType());
        return fluids != null && fluids.getFluidId(x, y, z) != 0;
    }

    @Override
    public boolean hasBlockEntity(int x, int y, int z) {
        return ChunkSectionBlockUtil.blockEntityRefAt(world, x, y, z) != null;
    }

    @Override
    public boolean set(int x, int y, int z, @Nonnull String key, int rotation) {
        if (!loaded(x, z)) {
            return false;
        }
        if (EMPTY.equals(key)) {
            return ChunkSectionBlockUtil.setBlockEmpty(world, x, y, z, 0);
        }
        return ChunkSectionBlockUtil.setBlockByKey(world, x, y, z, key, rotation, 0);
    }

    @Override
    public void clearFluid(int x, int y, int z) {
        if (!hasFluid(x, y, z)) {
            return;
        }
        Ref<ChunkStore> section = ChunkSectionBlockUtil.sectionRefAt(world, x, y, z);
        if (section == null || !section.isValid()) {
            return;
        }
        Store<ChunkStore> store = world.getChunkStore().getStore();
        FluidSection fluids = store.getComponent(section, FluidSection.getComponentType());
        if (fluids != null) {
            fluids.setFluid(x, y, z, 0, (byte) 0);
        }
    }

    @Override
    public void movePlayersOut(int minX, int minY, int minZ, int maxX, int maxY, int maxZ, int toX, int toY, int toZ) {
        for (PlayerRef playerRef : world.getPlayerRefs()) {
            Ref<EntityStore> ref = playerRef.getReference();
            if (ref == null || !ref.isValid()) {
                continue;
            }
            TransformComponent transform = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
            if (transform == null) {
                continue;
            }
            Vector3d at = transform.getPosition();
            int x = (int) Math.floor(at.x());
            int y = (int) Math.floor(at.y());
            int z = (int) Math.floor(at.z());
            if (x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ) {
                climbOut(ref, toX, toY, toZ);
            }
        }
    }

    /** Puts one player at the given cell (feet), keeping where they look. Outside tick systems only. */
    public void climbOut(@Nonnull Ref<EntityStore> ref, int toX, int toY, int toZ) {
        TransformComponent transform = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        if (transform == null) {
            return;
        }
        ref.getStore().putComponent(ref, Teleport.getComponentType(),
            Teleport.createForPlayer(world, new Vector3d(toX + 0.5, toY, toZ + 0.5), new Rotation3f(transform.getRotation())));
    }

    @Override
    public boolean playerInside(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        for (PlayerRef playerRef : world.getPlayerRefs()) {
            Ref<EntityStore> ref = playerRef.getReference();
            if (ref == null || !ref.isValid()) {
                continue;
            }
            TransformComponent transform = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
            if (transform == null) {
                continue;
            }
            Vector3d at = transform.getPosition();
            int x = (int) Math.floor(at.x());
            int y = (int) Math.floor(at.y());
            int z = (int) Math.floor(at.z());
            if (x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ) {
                return true;
            }
        }
        return false;
    }
}
