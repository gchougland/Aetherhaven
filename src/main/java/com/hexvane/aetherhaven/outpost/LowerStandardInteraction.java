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
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * Using a raised Town Standard (design 10.0). A member of the town that holds the outpost first deposits whatever
 * the repair still wants from their bag, then gets the standard's page: materials, crew and lowering the standard.
 * Lowering is asked twice on that page ({@link OutpostStandardPage#CONFIRM_MS}); it used to be a second use here.
 * The type id is unchanged, so the block's own asset needs no edit.
 */
public final class LowerStandardInteraction extends SimpleBlockInteraction {
    public static final String TYPE_ID = "AetherhavenLowerStandard";
    @Nonnull
    public static final BuilderCodec<LowerStandardInteraction> CODEC =
        BuilderCodec.builder(LowerStandardInteraction.class, LowerStandardInteraction::new, SimpleBlockInteraction.CODEC)
            .documentation("Raised Town Standard: the owner lowers it and gives the outpost up.")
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
            Message answer = use(world, plugin, store, ref, uuid.getUuid(), x, y, z, System.currentTimeMillis());
            if (answer != null) {
                player.sendMessage(answer);
            }
        });
    }

    /**
     * One use of the standard at this cell by this player. World thread.
     *
     * @return a line to tell the player, or null when the page opened and says everything itself
     */
    @Nullable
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
        if (!found.town().hasMemberOrOwner(playerUuid)) {
            return OutpostClaimService.text("standard.not_member").param("town", found.town().getDisplayName());
        }
        OutpostRepairService.ensurePlot(world, plugin, found.town(), found.outpost());
        Message notice = null;
        if (OutpostRepairService.jobOf(found.town(), found.outpost()) != null
            && OutpostRepairService.bagHasWanted(world, store, ref, found.town(), found.outpost())) {
            // Using the standard with wanted items in the bag deposits them, as at a plot sign.
            int taken = OutpostRepairService.deposit(world, plugin, store, ref, found.town(), found.outpost());
            if (taken > 0) {
                notice = OutpostClaimService.text("page.notice.deposited").param("count", Integer.toString(taken));
            }
        }
        OutpostStandardPage.open(ref, store, found.town().getTownId(), found.outpost().id(), notice);
        return null;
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
