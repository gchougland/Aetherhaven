package com.hexvane.aetherhaven.stables.mount;

import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hexvane.aetherhaven.plugin.SubpluginInteractionGuard;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;

/** Blowing a mount whistle: calls the player's mount of the type whose whistle is in their hand. */
public final class MountWhistleInteraction extends SimpleInstantInteraction {
    @Nonnull
    public static final BuilderCodec<MountWhistleInteraction> CODEC = BuilderCodec
        .builder(MountWhistleInteraction.class, MountWhistleInteraction::new, SimpleInstantInteraction.CODEC)
        .documentation("Calls the player's owned mount of the type whose whistle is held.")
        .build();

    @Override
    protected void firstRun(@Nonnull InteractionType type, @Nonnull InteractionContext context, @Nonnull CooldownHandler cooldownHandler) {
        if (SubpluginInteractionGuard.failIfDisabled(context, AetherhavenPluginIds.STABLES)) {
            return;
        }
        CommandBuffer<EntityStore> buffer = context.getCommandBuffer();
        Ref<EntityStore> playerRef = context.getEntity();
        if (buffer == null || playerRef == null) {
            return;
        }
        ItemStack held = InventoryComponent.getItemInHand(buffer, playerRef);
        MountType mount = held == null || held.isEmpty() ? null : MountTypeCatalog.byWhistle(held.getItemId());
        if (mount == null) {
            return;
        }
        // On a training track, crouching while blowing it leaves the lesson (it stays paid for).
        var movement = buffer.getComponent(playerRef, com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent.getComponentType());
        var states = movement == null ? null : movement.getMovementStates();
        var id = buffer.getComponent(playerRef, com.hypixel.hytale.server.core.entity.UUIDComponent.getComponentType());
        if (states != null && (states.crouching || states.forcedCrouching) && id != null
            && com.hexvane.aetherhaven.stables.track.HorseTrainingService.leave(id.getUuid())) {
            return;
        }
        // Spawning and teleporting write to the store, which an interaction tick must not do: run it after the tick.
        var world = buffer.getExternalData().getWorld();
        world.execute(() -> {
            if (playerRef.isValid()) {
                OwnedMountService.call(playerRef, world.getEntityStore().getStore(), mount);
            }
        });
    }

    @Nonnull
    @Override
    public WaitForDataFrom getWaitForDataFrom() {
        return WaitForDataFrom.Server;
    }

    @Override
    public boolean needsRemoteSync() {
        return true;
    }
}
