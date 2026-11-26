package com.hexvane.aetherhaven.landmark.recognise;

import com.hexvane.aetherhaven.landmark.LandmarkRecord;
import com.hexvane.aetherhaven.landmark.LandmarksFeature;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.packets.interface_.NotificationStyle;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.NotificationUtil;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * Using a landmark socket. The claim belongs to whoever set {@link LandmarkSockets#setUseHandler}; until a handler
 * deals with the use, the player is only told what the socket is for. Runs right after the interaction, on the world
 * thread. With the Landmarks feature off the socket does nothing.
 */
public final class LandmarkSocketUseInteraction extends SimpleBlockInteraction {
    private static final String LANG = "aetherhaven_landmarks.";

    @Nonnull
    public static final BuilderCodec<LandmarkSocketUseInteraction> CODEC =
        BuilderCodec.builder(LandmarkSocketUseInteraction.class, LandmarkSocketUseInteraction::new, SimpleBlockInteraction.CODEC)
            .documentation("Landmark socket: raise a Town Standard here once the ruin is cleared.")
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
        Ref<EntityStore> player = context.getEntity();
        if (type != InteractionType.Use || player == null || !LandmarksFeature.enabled()) {
            context.getState().state = InteractionState.Failed;
            return;
        }
        int x = targetBlock.x;
        int y = targetBlock.y;
        int z = targetBlock.z;
        world.execute(() -> use(world, player, x, y, z));
    }

    static void use(@Nonnull World world, @Nonnull Ref<EntityStore> player, int x, int y, int z) {
        if (!player.isValid() || !LandmarksFeature.enabled()) {
            return;
        }
        LandmarkRecord record = LandmarkSockets.landmarkAt(world, x, y, z);
        LandmarkSockets.Placed socket = record == null ? null : LandmarkSockets.of(record);
        if (record != null && socket != null) {
            LandmarkSockets.UseHandler handler = LandmarkSockets.useHandler();
            if (handler != null && handler.onUse(world, player, record, socket)) {
                return;
            }
        }
        PlayerRef identity = player.getStore().getComponent(player, PlayerRef.getComponentType());
        if (identity != null) {
            NotificationUtil.sendNotification(identity.getPacketHandler(),
                Message.translation(LANG + (record == null ? "socket.noLandmark" : "socket.notYet")), NotificationStyle.Default);
        }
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
