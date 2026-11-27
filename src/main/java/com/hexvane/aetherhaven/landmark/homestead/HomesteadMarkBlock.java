package com.hexvane.aetherhaven.landmark.homestead;

import com.hexvane.aetherhaven.landmark.LandmarkRegistry;
import com.hexvane.aetherhaven.landmark.LandmarksFeature;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentRegistryProxy;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The hidden marker a found house carries in its prefab (block {@value #BLOCK_ID}, component
 * {@value #COMPONENT_ID} {@code {Type, Registered}}). It is how a cottage that world generation pasted becomes a
 * landmark: the block's own data names the landmark type, its cell and yaw give the prefab's origin and turn (the
 * type lists the marker as its socket 0), and registration is idempotent per origin, so a reload or a second chunk
 * visit never makes a second record.
 *
 * <p>Like every block entity in a world generation paste, the marker only joins the store once its section ticks,
 * which means once a player has been near (spike S7). The registry call waits for a world task: it may not run while
 * the chunk store is processing.
 */
public final class HomesteadMarkBlock implements Component<ChunkStore> {
    public static final String BLOCK_ID = "Aetherhaven_Homestead_Mark";
    public static final String COMPONENT_ID = "AetherhavenHomesteadMark";
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();

    @Nonnull
    public static final BuilderCodec<HomesteadMarkBlock> CODEC = BuilderCodec.builder(HomesteadMarkBlock.class, HomesteadMarkBlock::new)
        .append(new KeyedCodec<>("Type", Codec.STRING), (c, v) -> c.type = v, c -> c.type).add()
        .append(new KeyedCodec<>("Registered", Codec.BOOLEAN), (c, v) -> c.registered = v != null && v, c -> c.registered).add()
        .build();

    @Nullable
    private static volatile ComponentType<ChunkStore, HomesteadMarkBlock> componentType;

    @Nullable
    private String type = "";
    private boolean registered;

    public HomesteadMarkBlock() {}

    static void register(@Nonnull ComponentRegistryProxy<ChunkStore> registry) {
        componentType = registry.registerComponent(HomesteadMarkBlock.class, COMPONENT_ID, CODEC);
        registry.registerSystem(new AddSystem());
    }

    @Nonnull
    static ComponentType<ChunkStore, HomesteadMarkBlock> getComponentType() {
        ComponentType<ChunkStore, HomesteadMarkBlock> t = componentType;
        if (t == null) {
            throw new IllegalStateException("HomesteadMarkBlock is not registered");
        }
        return t;
    }

    @Nullable
    String type() {
        return type;
    }

    @Override
    public Component<ChunkStore> clone() {
        HomesteadMarkBlock c = new HomesteadMarkBlock();
        c.type = type;
        c.registered = registered;
        return c;
    }

    /** Quarter turns of a block rotation index's yaw. */
    static int quarterTurns(int rotationIndex) {
        Rotation yaw = RotationTuple.get(rotationIndex).yaw();
        for (int q = 0; q < Rotation.NORMAL.length; q++) {
            if (Rotation.NORMAL[q] == yaw) {
                return q;
            }
        }
        return 0;
    }

    private static final class AddSystem extends RefSystem<ChunkStore> {
        @Override
        public Query<ChunkStore> getQuery() {
            return Query.and(getComponentType(), BlockModule.BlockStateInfo.getComponentType());
        }

        @Override
        public void onEntityAdded(
            @Nonnull Ref<ChunkStore> ref, @Nonnull AddReason reason, @Nonnull Store<ChunkStore> store,
            @Nonnull CommandBuffer<ChunkStore> commandBuffer
        ) {
            if (!LandmarksFeature.enabled()) {
                return;
            }
            HomesteadMarkBlock mark = commandBuffer.getComponent(ref, getComponentType());
            BlockModule.BlockStateInfo info = commandBuffer.getComponent(ref, BlockModule.BlockStateInfo.getComponentType());
            if (mark == null || info == null || mark.type == null || mark.type.isBlank()) {
                return;
            }
            Ref<ChunkStore> sectionRef = info.getSectionRef();
            if (sectionRef == null || !sectionRef.isValid()) {
                return;
            }
            ChunkSection section = commandBuffer.getComponent(sectionRef, ChunkSection.getComponentType());
            BlockSection blocks = commandBuffer.getComponent(sectionRef, BlockSection.getComponentType());
            if (section == null || blocks == null) {
                return;
            }
            int x = ChunkUtil.worldCoordFromLocalCoord(section.getX(), ChunkUtil.xFromIndex(info.getIndex()));
            int y = ChunkUtil.worldCoordFromLocalCoord(section.getY(), ChunkUtil.yFromIndex(info.getIndex()));
            int z = ChunkUtil.worldCoordFromLocalCoord(section.getZ(), ChunkUtil.zFromIndex(info.getIndex()));
            int quarter = quarterTurns(blocks.getRotationIndex(x, y, z));
            String typeId = mark.type;
            boolean first = !mark.registered;
            if (first) {
                mark.registered = true;
                info.markNeedsSaving();
            }
            World world = store.getExternalData().getWorld();
            world.execute(() -> {
                LandmarkRegistry.Result result = LandmarkRegistry.registerFromSocket(world, typeId, 0, x, y, z, quarter, "homestead");
                if (!result.ok()) {
                    LOG.atWarning().log("Homestead marker at %d,%d,%d (%s) did not register: %s", x, y, z, typeId, result.status());
                } else if (first || result.status() == LandmarkRegistry.Status.CREATED) {
                    LOG.atInfo().log("Homestead marker at %d,%d,%d yaw %d -> %s (%s)", x, y, z, quarter * 90, result.record(),
                        result.status());
                }
            });
        }

        @Override
        public void onEntityRemove(
            @Nonnull Ref<ChunkStore> ref, @Nonnull RemoveReason reason, @Nonnull Store<ChunkStore> store,
            @Nonnull CommandBuffer<ChunkStore> commandBuffer
        ) {}
    }
}
