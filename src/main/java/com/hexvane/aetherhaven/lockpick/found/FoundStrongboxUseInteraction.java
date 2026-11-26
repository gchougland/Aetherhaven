package com.hexvane.aetherhaven.lockpick.found;

import com.hexvane.aetherhaven.lockpick.LockpickPage;
import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hexvane.aetherhaven.plugin.SubpluginInteractionGuard;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.packets.interface_.NotificationStyle;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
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

/** Using a found strongbox: the lock page opens on the box where it stands, for one picker at a time. */
public final class FoundStrongboxUseInteraction extends SimpleBlockInteraction {
    public static final String ID = "AetherhavenFoundStrongboxPick";

    @Nonnull
    public static final BuilderCodec<FoundStrongboxUseInteraction> CODEC =
        BuilderCodec.builder(FoundStrongboxUseInteraction.class, FoundStrongboxUseInteraction::new, SimpleBlockInteraction.CODEC)
            .documentation("Found strongbox: pick its lock where it stands.")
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
        if (SubpluginInteractionGuard.failIfDisabled(context, AetherhavenPluginIds.LOCKPICKING)) {
            return;
        }
        Ref<EntityStore> playerRef = context.getEntity();
        if (type != InteractionType.Use || playerRef == null) {
            context.getState().state = InteractionState.Failed;
            return;
        }
        int x = targetBlock.x;
        int y = targetBlock.y;
        int z = targetBlock.z;
        // The page is opened after the interaction, on the world thread, where blocks and the store may change.
        world.execute(() -> {
            if (playerRef.isValid()) {
                openAt(world, playerRef, x, y, z);
            }
        });
    }

    /** Opens the lock page of the box at this cell for this player, or tells them why not. */
    public static void openAt(@Nonnull World world, @Nonnull Ref<EntityStore> ref, int x, int y, int z) {
        Store<EntityStore> store = ref.getStore();
        PlayerRef identity = store.getComponent(ref, PlayerRef.getComponentType());
        Player player = store.getComponent(ref, Player.getComponentType());
        FoundStrongbox box = FoundStrongboxService.boxAt(world, x, y, z);
        if (identity == null || player == null || box == null || box.tier == null) {
            return;
        }
        FoundStrongboxRules.Refusal refusal = FoundStrongboxService.beginPicking(world, box, identity.getUuid());
        if (refusal != FoundStrongboxRules.Refusal.NONE) {
            String key = switch (refusal) {
                case OPENED -> "pick.opened";
                case NOT_MEMBER -> "pick.notMember";
                case RESERVED -> "pick.reserved";
                default -> "pick.busy";
            };
            NotificationUtil.sendNotification(identity.getPacketHandler(), Message.translation(FoundStrongboxService.LANG + key),
                NotificationStyle.Warning);
            return;
        }
        player.getPageManager().openCustomPage(ref, store, new LockpickPage(identity, box.tier, new Vector3i(x, y, z)));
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
