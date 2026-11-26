package com.hexvane.aetherhaven.archaeology.excavation.world;

import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hexvane.aetherhaven.plugin.SubpluginInteractionGuard;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * Using any block of an excavation pit: a stroke with the tool in hand, a probe, prying the find loose, or lifting it.
 * The work runs right after the interaction on the world thread, where blocks may change.
 */
public final class ExcavationStrokeInteraction extends SimpleBlockInteraction {
    @Nonnull
    public static final BuilderCodec<ExcavationStrokeInteraction> CODEC =
        BuilderCodec.builder(ExcavationStrokeInteraction.class, ExcavationStrokeInteraction::new, SimpleBlockInteraction.CODEC)
            .documentation("Excavation pit: dig, probe or lift with the tool in hand.")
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
        if (SubpluginInteractionGuard.failIfDisabled(context, AetherhavenPluginIds.ARCHAEOLOGY)) {
            return;
        }
        Ref<EntityStore> playerRef = context.getEntity();
        int x = targetBlock.x;
        int y = targetBlock.y;
        int z = targetBlock.z;
        if (type != InteractionType.Use || playerRef == null) {
            context.getState().state = InteractionState.Failed;
            return;
        }
        ItemStack held = itemInHand;
        world.execute(() -> {
            if (playerRef.isValid()) {
                ExcavationService.use(world, playerRef, x, y, z, held);
            }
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
