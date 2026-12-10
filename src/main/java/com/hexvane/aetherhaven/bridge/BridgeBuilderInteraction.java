package com.hexvane.aetherhaven.bridge;

import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hexvane.aetherhaven.plugin.SubpluginInteractionGuard;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.BlockPosition;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionSyncData;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * Every input of the Bridge Builder. Which input was pressed decides what happens: the first input marks an end, the
 * second cancels, the use input builds, and the extra actions cycle style and width.
 *
 * <p>The interaction only reads what the player pressed on. The work itself is handed to the world thread, so no
 * block or inventory changes while interactions are being ticked.
 */
public final class BridgeBuilderInteraction extends SimpleInstantInteraction {
    public static final String ITEM_ID = "Aetherhaven_Bridge_Builder";
    /** Matches the item's use distance: the far bank has to be within reach of a press. */
    private static final double REACH = 110.0;

    @Nonnull
    public static final BuilderCodec<BridgeBuilderInteraction> CODEC = BuilderCodec
        .builder(BridgeBuilderInteraction.class, BridgeBuilderInteraction::new, SimpleInstantInteraction.CODEC)
        .documentation("Bridge Builder: mark an end, cancel, build, or change style or width.")
        .build();

    @Nonnull
    @Override
    public WaitForDataFrom getWaitForDataFrom() {
        return WaitForDataFrom.Client;
    }

    @Override
    public boolean needsRemoteSync() {
        return true;
    }

    @Override
    protected void firstRun(
        @Nonnull InteractionType type,
        @Nonnull InteractionContext context,
        @Nonnull CooldownHandler cooldownHandler
    ) {
        if (SubpluginInteractionGuard.failIfDisabled(context, AetherhavenPluginIds.BRIDGE_BUILDER)) {
            return;
        }
        CommandBuffer<EntityStore> commandBuffer = context.getCommandBuffer();
        Ref<EntityStore> ref = context.getEntity();
        if (commandBuffer == null || ref == null) {
            context.getState().state = InteractionState.Failed;
            return;
        }
        ItemStack held = InventoryComponent.getItemInHand(commandBuffer, ref);
        PlayerRef player = commandBuffer.getComponent(ref, PlayerRef.getComponentType());
        if (player == null || held == null || held.isEmpty() || !ITEM_ID.equals(held.getItemId())) {
            context.getState().state = InteractionState.Failed;
            return;
        }
        World world = commandBuffer.getStore().getExternalData().getWorld();
        switch (type) {
            case Primary -> {
                Vector3i target = target(ref, commandBuffer, context);
                world.execute(() -> BridgeBuildService.markEnd(world, ref, player, target));
            }
            case Secondary -> world.execute(() -> BridgeBuildService.cancel(player));
            case Use -> world.execute(() -> BridgeBuildService.confirm(world, ref, player));
            case Ability4 -> world.execute(() -> BridgeBuildService.nextWidth(world, player));
            case Ability1 -> world.execute(() -> BridgeBuildService.nextStyle(world, player));
            default -> {
                context.getState().state = InteractionState.Failed;
                return;
            }
        }
        context.getState().state = InteractionState.Finished;
    }

    /** The block the player pressed on: what the client sent, else what the server sees along the look. */
    @Nullable
    private static Vector3i target(
        @Nonnull Ref<EntityStore> ref,
        @Nonnull CommandBuffer<EntityStore> commandBuffer,
        @Nonnull InteractionContext context
    ) {
        InteractionSyncData sync = context.getClientState();
        BlockPosition pressed = sync != null && sync.blockPosition != null ? sync.blockPosition : context.getTargetBlock();
        if (pressed != null) {
            return new Vector3i(pressed.x, pressed.y, pressed.z);
        }
        return TargetUtil.getTargetBlock(ref, REACH, commandBuffer.getStore());
    }
}
