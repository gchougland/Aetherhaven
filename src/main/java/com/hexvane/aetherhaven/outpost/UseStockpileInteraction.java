package com.hexvane.aetherhaven.outpost;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.landmark.LandmarksFeature;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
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
import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * Using an outpost's stockpile (design 12.4). A member of the town takes what the crib holds into their bag; an empty
 * crib opens the outpost's resident page instead, where residents and the specialty are set.
 */
public final class UseStockpileInteraction extends SimpleBlockInteraction {
    public static final String TYPE_ID = "AetherhavenOutpostStockpile";
    @Nonnull
    public static final BuilderCodec<UseStockpileInteraction> CODEC =
        BuilderCodec.builder(UseStockpileInteraction.class, UseStockpileInteraction::new, SimpleBlockInteraction.CODEC)
            .documentation("Outpost stockpile: take the goods residents made, or open the resident page.")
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
            Message answer = use(world, plugin, store, ref, uuid.getUuid(), x, y, z);
            if (answer != null) {
                player.sendMessage(answer);
            }
        });
    }

    /** The outpost whose stockpile stands in this cell, or null. */
    @Nullable
    static OutpostClaimService.Found findByStockpile(@Nonnull World world, @Nonnull AetherhavenPlugin plugin, int x, int y, int z) {
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        for (TownRecord town : tm.allTowns()) {
            List<OutpostRecord> outposts = town.peekOutposts();
            if (outposts == null || !world.getName().equals(town.getWorldName())) {
                continue;
            }
            for (OutpostRecord o : outposts) {
                Vector3i cell = OutpostResidentsService.stockpileCell(town, o);
                if (cell != null && cell.x == x && cell.y == y && cell.z == z) {
                    return new OutpostClaimService.Found(town, o);
                }
            }
        }
        return null;
    }

    /** One use of the crib in this cell. World thread. Returns a line for the player, or null when a page opened. */
    @Nullable
    static Message use(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
        @Nonnull UUID playerUuid, int x, int y, int z
    ) {
        if (!LandmarksFeature.enabled()) {
            return OutpostClaimService.text("refuse.feature_off");
        }
        OutpostClaimService.Found found = findByStockpile(world, plugin, x, y, z);
        if (found == null) {
            return OutpostResidentsService.text("stockpile.not_an_outpost");
        }
        if (!found.town().hasMemberOrOwner(playerUuid)) {
            return OutpostClaimService.text("standard.not_member").param("town", found.town().getDisplayName());
        }
        int taken = OutpostResidentsService.take(world, plugin, store, ref, playerUuid, found.town(), found.outpost());
        if (taken < 0) {
            return OutpostResidentsService.text("stockpile.no_permission");
        }
        if (taken > 0) {
            OutpostRecord.Production p = found.outpost().productionOrNull();
            int left = p == null ? 0 : p.total();
            return OutpostResidentsService.text(left > 0 ? "stockpile.took_some" : "stockpile.took")
                .param("count", Integer.toString(taken)).param("left", Integer.toString(left));
        }
        OutpostResidentsPage.open(ref, store, found.town().getTownId(), found.outpost().id(), OutpostResidentsService.text("stockpile.empty"));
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
