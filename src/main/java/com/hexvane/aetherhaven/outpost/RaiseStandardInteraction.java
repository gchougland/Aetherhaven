package com.hexvane.aetherhaven.outpost;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * The Town Standard item used on a block: on a cleared landmark socket it claims the place for the town of the
 * player (design 8.1). The claim runs right after the interaction, on the world thread, where it may change blocks.
 */
public final class RaiseStandardInteraction extends SimpleBlockInteraction {
    public static final String TYPE_ID = "AetherhavenRaiseStandard";
    @Nonnull
    public static final BuilderCodec<RaiseStandardInteraction> CODEC =
        BuilderCodec.builder(RaiseStandardInteraction.class, RaiseStandardInteraction::new, SimpleBlockInteraction.CODEC)
            .documentation("Town Standard: claim the cleared landmark whose socket is aimed at.")
            .build();

    @Override
    protected void interactWithBlock(
        @Nonnull World world,
        @Nonnull CommandBuffer<EntityStore> commandBuffer,
        @Nonnull InteractionType type,
        @Nonnull InteractionContext context,
        @Nullable ItemStack itemInHand,
        @Nonnull ChunkGrid chunkGrid,
        @Nonnull Vector3i targetBlock,
        @Nonnull CooldownHandler cooldownHandler
    ) {
        Ref<EntityStore> ref = context.getEntity();
        if (ref == null) {
            context.getState().state = InteractionState.Failed;
            return;
        }
        int x = targetBlock.x;
        int y = targetBlock.y;
        int z = targetBlock.z;
        world.execute(() -> {
            AetherhavenPlugin plugin = AetherhavenPlugin.get();
            if (plugin == null || !ref.isValid()) {
                return;
            }
            Store<EntityStore> store = ref.getStore();
            UUIDComponent uuid = store.getComponent(ref, UUIDComponent.getComponentType());
            PlayerRef player = store.getComponent(ref, PlayerRef.getComponentType());
            if (uuid == null || player == null) {
                return;
            }
            player.sendMessage(OutpostClaimService.raise(world, plugin, store, ref, uuid.getUuid(), x, y, z, true).message());
        });
    }

    @Override
    protected void simulateInteractWithBlock(
        @Nonnull InteractionType interactionType,
        @Nonnull InteractionContext interactionContext,
        @Nullable ItemStack itemStack,
        @Nonnull World world,
        @Nonnull ChunkGrid chunkGrid,
        @Nonnull Vector3i vector3i
    ) {}
}
