package com.hexvane.aetherhaven.charterring;

import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hexvane.aetherhaven.plugin.SubpluginInteractionGuard;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** The Charter Ring's secondary input. Checks only who is holding what; the trip itself runs on the world thread afterwards. */
public final class CharterRingUseInteraction extends SimpleInstantInteraction {
    public static final String TYPE = "AetherhavenCharterRingUse";

    @Nonnull
    public static final BuilderCodec<CharterRingUseInteraction> CODEC =
        BuilderCodec.builder(CharterRingUseInteraction.class, CharterRingUseInteraction::new, SimpleInstantInteraction.CODEC)
            .documentation("Charter Ring: after a short wind-up, carries the holder to their town's charter.")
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
    protected void firstRun(@Nonnull InteractionType type, @Nonnull InteractionContext context, @Nonnull CooldownHandler cooldownHandler) {
        if (SubpluginInteractionGuard.failIfDisabled(context, AetherhavenPluginIds.CHARTER_RING)) {
            return;
        }
        CommandBuffer<EntityStore> commandBuffer = context.getCommandBuffer();
        @Nullable
        Ref<EntityStore> playerRef = context.getEntity();
        if (commandBuffer == null || playerRef == null || type != InteractionType.Secondary) {
            context.getState().state = InteractionState.Failed;
            return;
        }
        ItemStack hand = InventoryComponent.getItemInHand(commandBuffer, playerRef);
        if (hand == null || hand.isEmpty() || !CharterRingTuning.get().itemId().equals(hand.getItemId())) {
            context.getState().state = InteractionState.Failed;
            return;
        }
        UUIDComponent id = commandBuffer.getComponent(playerRef, UUIDComponent.getComponentType());
        if (id == null) {
            context.getState().state = InteractionState.Failed;
            return;
        }
        UUID playerUuid = id.getUuid();
        World world = commandBuffer.getExternalData().getWorld();
        world.execute(() -> CharterRingService.tryBegin(world, playerUuid));
    }
}
