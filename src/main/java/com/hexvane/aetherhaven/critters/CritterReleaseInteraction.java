package com.hexvane.aetherhaven.critters;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hexvane.aetherhaven.plugin.SubpluginInteractionGuard;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Using a critter item on the ground sets the creature free there, so players can stock a garden. */
public final class CritterReleaseInteraction extends SimpleBlockInteraction {
    @Nonnull
    public static final BuilderCodec<CritterReleaseInteraction> CODEC = BuilderCodec
        .builder(CritterReleaseInteraction.class, CritterReleaseInteraction::new, SimpleBlockInteraction.CODEC)
        .documentation("Critter item: sets the caught creature free on top of the targeted block.")
        .build();

    @Override
    protected void interactWithBlock(
        @Nonnull World world,
        @Nonnull CommandBuffer<EntityStore> buffer,
        @Nonnull InteractionType type,
        @Nonnull InteractionContext context,
        @Nullable ItemStack itemInHand,
        @Nonnull ChunkGrid chunkGrid,
        @Nonnull Vector3i targetBlock,
        @Nonnull CooldownHandler cooldown
    ) {
        if (SubpluginInteractionGuard.failIfDisabled(context, AetherhavenPluginIds.CRITTERS)) {
            return;
        }
        Ref<EntityStore> player = context.getEntity();
        if (player == null || !player.isValid() || type != InteractionType.Secondary || itemInHand == null || itemInHand.isEmpty()) {
            context.getState().state = InteractionState.Failed;
            return;
        }
        CritterCatalog.Entry entry = CritterCatchPolicy.releasable(CritterCatalog.get(), itemInHand.getItemId());
        Store<EntityStore> store = buffer.getStore();
        PlayerRef playerRef = store.getComponent(player, PlayerRef.getComponentType());
        if (entry == null || playerRef == null || NPCPlugin.get().getIndex(entry.roleId()) < 0) {
            context.getState().state = InteractionState.Failed;
            return;
        }
        // Not inside a town the player does not belong to.
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin != null) {
            TownRecord town = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin)
                .findTownContainingBlock(world.getName(), targetBlock.x, targetBlock.z);
            if (town != null && !town.hasMemberOrOwner(playerRef.getUuid())) {
                playerRef.sendMessage(Message.translation("aetherhaven_critters.critters.notYourTown"));
                context.getState().state = InteractionState.Failed;
                return;
            }
        }
        if (!removeOneFromActiveHotbar(player, store, itemInHand)) {
            context.getState().state = InteractionState.Failed;
            return;
        }
        Vector3d at = new Vector3d(targetBlock.x + 0.5, targetBlock.y + 1.0, targetBlock.z + 0.5);
        CritterEffects.puff(at, buffer);
        String roleId = entry.roleId();
        world.execute(() -> {
            Store<EntityStore> live = world.getEntityStore().getStore();
            if (live.isShutdown()) {
                return;
            }
            NPCPlugin.get().spawnNPC(live, roleId, null, at, Rotation3f.ZERO);
        });
        playerRef.sendMessage(Message.translation("aetherhaven_critters.critters.released"));
        context.getState().state = InteractionState.Finished;
    }

    @Override
    protected void simulateInteractWithBlock(
        @Nonnull InteractionType type,
        @Nonnull InteractionContext context,
        @Nullable ItemStack itemInHand,
        @Nonnull World world,
        @Nonnull ChunkGrid chunkGrid,
        @Nonnull Vector3i targetBlock
    ) {}

    private static boolean removeOneFromActiveHotbar(
        @Nonnull Ref<EntityStore> player, @Nonnull Store<EntityStore> store, @Nonnull ItemStack inHand
    ) {
        InventoryComponent.Hotbar hotbar = store.getComponent(player, InventoryComponent.Hotbar.getComponentType());
        if (hotbar == null) {
            return false;
        }
        byte slot = hotbar.getActiveSlot();
        if (slot < 0) {
            return false;
        }
        ItemContainer container = hotbar.getInventory();
        int q = inHand.getQuantity();
        ItemStack replacement = q <= 1 ? ItemStack.EMPTY : inHand.withQuantity(q - 1);
        // Only a critter that really left the hand is set free. Otherwise it would exist twice.
        return container.replaceItemStackInSlot(slot, inHand, replacement != null ? replacement : ItemStack.EMPTY).succeeded();
    }
}
