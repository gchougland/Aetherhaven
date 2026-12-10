package com.hexvane.aetherhaven.archaeology.excavation.world;

import com.hexvane.aetherhaven.archaeology.DigSpotService;
import com.google.gson.JsonObject;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.archaeology.excavation.core.PitSiteStore;
import com.hexvane.aetherhaven.dialogue.DialogueActionBatchResult;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hexvane.aetherhaven.inventory.InventoryMaterials;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The Curator teaches archaeology. The first time a member asks, Professor Quillfeather explains the dig and hands over
 * a Field Brush and a Sounding Rod (and a Trowel if they have none yet); after that his shop sells spares.
 */
public final class ExcavationDialogue {
    /** Dialogue action: teach and hand over the first set of tools. */
    public static final String TEACH = "archaeology_teach";
    /** The node shown after the first lesson, and the one shown to a player he already taught. */
    static final String NODE_TAUGHT = "dig_taught";
    static final String NODE_AGAIN = "dig_again";
    /** Dialogue action: hand over a practice mound, which digs like a real one and gives nothing. */
    public static final String PRACTICE = "archaeology_practice";
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    private ExcavationDialogue() {}

    public static void register(@Nonnull AetherhavenPlugin core) {
        core.getDialogueActionRegistry().register(TEACH, ExcavationDialogue::teach);
        core.getDialogueActionRegistry().register(PRACTICE, ExcavationDialogue::practice);
    }

    private static void teach(
        @Nonnull JsonObject action, @Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store,
        @Nonnull DialogueActionBatchResult out, @Nullable Ref<EntityStore> npc
    ) {
        try {
            PlayerRef identity = store.getComponent(playerRef, PlayerRef.getComponentType());
            Player player = store.getComponent(playerRef, Player.getComponentType());
            TownVillagerBinding binding = npc == null || !npc.isValid() ? null : store.getComponent(npc, TownVillagerBinding.getComponentType());
            AetherhavenPlugin plugin = AetherhavenPlugin.get();
            if (identity == null || player == null || binding == null || binding.getTownId() == null || plugin == null) {
                out.setCloseDialogue(true);
                return;
            }
            World world = store.getExternalData().getWorld();
            TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
            TownRecord town = tm.getTown(binding.getTownId());
            UUID uuid = identity.getUuid();
            if (town == null || !town.hasMemberOrOwner(uuid)) {
                out.setCloseDialogue(true);
                return;
            }
            if (town.getArchaeology().wasTaught(uuid)) {
                out.setGotoNodeId(NODE_AGAIN);
                return;
            }
            var inventory = InventoryComponent.getCombined(store, playerRef, InventoryComponent.EVERYTHING);
            boolean hasTrowel = inventory != null && com.hexvane.aetherhaven.backpack.ToolBags.has(inventory, ExcavationIds.TROWEL_ITEM);
            PitSiteStore pits = ExcavationService.store(world);
            for (String itemId : firstTools(hasTrowel)) {
                var tx = player.giveItem(new ItemStack(itemId, 1), playerRef, store);
                if ((!tx.succeeded() || !ItemStack.isEmpty(tx.getRemainder())) && pits != null) {
                    // A full pack loses nothing: the tool waits and is handed over once there is room.
                    try {
                        pits.hold(new PitSiteStore.HeldFind(uuid, itemId, 1, -1));
                    } catch (java.io.IOException e) {
                        LOGGER.atWarning().withCause(e).log("Archaeology: could not keep a tool for a full pack");
                    }
                }
            }
            town.getArchaeology().markTaught(uuid);
            tm.updateTown(town);
            out.setGotoNodeId(NODE_TAUGHT);
        } catch (RuntimeException e) {
            LOGGER.atWarning().withCause(e).log("Archaeology: the Curator's lesson failed");
        }
    }

    private static void practice(
        @Nonnull JsonObject action, @Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store,
        @Nonnull DialogueActionBatchResult out, @Nullable Ref<EntityStore> npc
    ) {
        try {
            PlayerRef identity = store.getComponent(playerRef, PlayerRef.getComponentType());
            Player player = store.getComponent(playerRef, Player.getComponentType());
            TownVillagerBinding binding = npc == null || !npc.isValid() ? null : store.getComponent(npc, TownVillagerBinding.getComponentType());
            AetherhavenPlugin plugin = AetherhavenPlugin.get();
            if (identity == null || player == null || binding == null || binding.getTownId() == null || plugin == null) {
                out.setCloseDialogue(true);
                return;
            }
            World world = store.getExternalData().getWorld();
            TownRecord town = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin).getTown(binding.getTownId());
            if (town == null || !town.hasMemberOrOwner(identity.getUuid())) {
                out.setCloseDialogue(true);
                return;
            }
            var tx = player.giveItem(new ItemStack(DigSpotService.PRACTICE_MOUND_BLOCK, 1), playerRef, store);
            PitSiteStore pits = ExcavationService.store(world);
            if ((!tx.succeeded() || !ItemStack.isEmpty(tx.getRemainder())) && pits != null) {
                try {
                    pits.hold(new PitSiteStore.HeldFind(identity.getUuid(), DigSpotService.PRACTICE_MOUND_BLOCK, 1, -1));
                } catch (java.io.IOException e) {
                    LOGGER.atWarning().withCause(e).log("Archaeology: could not keep a practice mound for a full pack");
                }
            }
        } catch (RuntimeException e) {
            LOGGER.atWarning().withCause(e).log("Archaeology: the Curator's practice mound failed");
        }
    }

    /** The tools of the first lesson. */
    @Nonnull
    static List<String> firstTools(boolean hasTrowel) {
        return hasTrowel
            ? List.of(ExcavationIds.BRUSH_ITEM, ExcavationIds.ROD_ITEM)
            : List.of(ExcavationIds.BRUSH_ITEM, ExcavationIds.ROD_ITEM, ExcavationIds.TROWEL_ITEM);
    }
}
