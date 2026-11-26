package com.hexvane.aetherhaven.outpost;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * Using a raised Town Standard: the owner of the town lowers it and gives the outpost up (design 8.5). Giving up land
 * is not undone, so the first use only asks; a second use on the same standard within {@link #CONFIRM_MS} does it.
 */
public final class LowerStandardInteraction extends SimpleBlockInteraction {
    public static final String TYPE_ID = "AetherhavenLowerStandard";
    static final long CONFIRM_MS = 15_000L;
    @Nonnull
    public static final BuilderCodec<LowerStandardInteraction> CODEC =
        BuilderCodec.builder(LowerStandardInteraction.class, LowerStandardInteraction::new, SimpleBlockInteraction.CODEC)
            .documentation("Raised Town Standard: the owner lowers it and gives the outpost up.")
            .build();

    private record Asked(int x, int y, int z, long atMs) {}

    private static final Map<UUID, Asked> ASKED = new ConcurrentHashMap<>();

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
        if (ref == null || type != InteractionType.Use) {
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
            player.sendMessage(use(world, plugin, store, ref, uuid.getUuid(), x, y, z, System.currentTimeMillis()));
        });
    }

    /** One use of the standard at this cell by this player. World thread. */
    @Nonnull
    static Message use(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull Store<EntityStore> store,
        @Nonnull Ref<EntityStore> ref, @Nonnull UUID playerUuid, int x, int y, int z, long nowMs
    ) {
        // With the Landmarks feature off the standard is a plain block: a player's use changes nothing. (Lowering
        // would take the posts away and set the socket block down again.) Admin lowering and dissolution still work.
        if (!com.hexvane.aetherhaven.landmark.LandmarksFeature.enabled()) {
            return OutpostClaimService.text("refuse.feature_off");
        }
        OutpostClaimService.Found found = OutpostClaimService.findByStandard(world, plugin, x, y, z);
        if (found == null) {
            return OutpostClaimService.text("lower.not_an_outpost");
        }
        if (!found.town().isOwner(playerUuid)) {
            return OutpostClaimService.text("lower.not_owner").param("town", found.town().getDisplayName());
        }
        Asked asked = ASKED.get(playerUuid);
        if (asked == null || asked.x() != x || asked.y() != y || asked.z() != z || nowMs - asked.atMs() > CONFIRM_MS) {
            ASKED.put(playerUuid, new Asked(x, y, z, nowMs));
            return OutpostClaimService.text("lower.confirm");
        }
        ASKED.remove(playerUuid);
        return OutpostClaimService.lowerByPlayer(world, plugin, store, ref, playerUuid, x, y, z, false).message();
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
