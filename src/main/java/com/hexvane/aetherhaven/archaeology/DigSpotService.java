package com.hexvane.aetherhaven.archaeology;

import com.hexvane.aetherhaven.AetherhavenConstants;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.economy.TownEconomyPresence;
import com.hexvane.aetherhaven.inventory.InventoryMaterials;
import com.hexvane.aetherhaven.plugin.AetherhavenFeatures;
import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hexvane.aetherhaven.plugin.CuriosityEvents;
import com.hexvane.aetherhaven.reputation.VillagerReputationService;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.PlotFootprintRecord;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.TownLogEntry;
import com.hexvane.aetherhaven.town.TownLogService;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownPopulation;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.town.TownTerritoryClaims;
import com.hexvane.aetherhaven.ui.UiMaterialLabels;
import com.hexvane.aetherhaven.ui.UiSoundEffects;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.protocol.packets.interface_.NotificationStyle;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.transaction.ItemStackTransaction;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.NotificationUtil;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Puts dig spots into the world, takes stale ones away and pays out a dig. Everything here runs on the world thread,
 * outside any tick system, and only ever touches chunks that are already in memory.
 */
public final class DigSpotService {
    public static final String DIG_SPOT_BLOCK = "Aetherhaven_Dig_Spot";
    public static final String TROWEL_ITEM = "Aetherhaven_Trowel";
    public static final String KEY_FIRST_RELIC = "aetherhaven_archaeology.townLog.firstRelic";
    /** The vanilla sound of a dirt block breaking. */
    public static final String DIG_SOUND = "SFX_Dirt_Break";

    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final String LANG = "aetherhaven_archaeology.";
    /** Columns tried for one spot in one pass. A spot that finds no place waits for the next game minute. */
    private static final int ATTEMPTS_PER_SPOT = 32;

    private DigSpotService() {}

    /** One pass over every town of this world that has a member online. */
    public static void tick(@Nonnull World world, @Nonnull AetherhavenPlugin plugin) {
        if (!AetherhavenFeatures.isLoaded(AetherhavenPluginIds.ARCHAEOLOGY)) {
            return;
        }
        Store<EntityStore> store = world.getEntityStore().getStore();
        if (store.getResource(WorldTimeResource.getResourceType()) == null) {
            return;
        }
        Set<UUID> online = TownEconomyPresence.onlinePlayers(store);
        if (online.isEmpty()) {
            return;
        }
        long today = VillagerReputationService.currentGameEpochDay(store);
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        for (TownRecord town : new ArrayList<>(tm.allTowns())) {
            if (!world.getName().equals(town.getWorldName()) || !TownEconomyPresence.hasMember(town, online)) {
                continue;
            }
            try {
                if (tickTown(world, town, today, ThreadLocalRandom.current())) {
                    tm.updateTown(town);
                }
            } catch (RuntimeException e) {
                LOGGER.atWarning().withCause(e).log("Archaeology pass failed for town %s", town.getTownId());
            }
        }
    }

    /** Returns true when the town record changed and must be saved. */
    static boolean tickTown(@Nonnull World world, @Nonnull TownRecord town, long today, @Nonnull Random random) {
        TownArchaeology state = town.getArchaeology();
        boolean changed = false;
        for (TownArchaeology.DigSpot spot : new ArrayList<>(state.getSpots())) {
            if (spot == null) {
                continue;
            }
            if (!ChunkSectionBlockUtil.isChunkInMemory(world, spot.getX(), spot.getZ())) {
                // Never load a chunk for this: the record stays and is looked at again later.
                continue;
            }
            boolean standing = isDigSpot(world, spot.getX(), spot.getY(), spot.getZ());
            if (standing && !DigSpotPolicy.expired(spot.getSpawnDay(), today)) {
                continue;
            }
            if (standing) {
                ChunkSectionBlockUtil.setBlockEmpty(world, spot.getX(), spot.getY(), spot.getZ(), 0);
            }
            // Either it ran out of time, or something else took the block away. Both leave nothing to dig.
            state.removeSpot(spot.getX(), spot.getY(), spot.getZ());
            changed = true;
        }
        if (DigSpotPolicy.isNewDay(state.getLastSpawnDay(), today)) {
            state.setLastSpawnDay(today);
            state.setPendingSpots(DigSpotPolicy.morningTarget(TownPopulation.levelFor(TownPopulation.count(town))));
            changed = true;
        }
        int room = DigSpotPolicy.roomFor(state.getPendingSpots(), state.getSpots().size());
        for (int i = 0; i < room; i++) {
            int[] place = findPlace(world, town, state, random);
            if (place == null
                || !ChunkSectionBlockUtil.setBlockByKey(world, place[0], place[1], place[2], DIG_SPOT_BLOCK, 0)) {
                break;
            }
            state.addSpot(new TownArchaeology.DigSpot(place[0], place[1], place[2], today));
            state.setPendingSpots(state.getPendingSpots() - 1);
            changed = true;
        }
        return changed;
    }

    /** A free cell on natural ground inside the territory and outside every plot, as x, y, z, or null. */
    @Nullable
    private static int[] findPlace(
        @Nonnull World world, @Nonnull TownRecord town, @Nonnull TownArchaeology state, @Nonnull Random random
    ) {
        List<DigSpotPolicy.Box> plots = new ArrayList<>();
        for (PlotInstance plot : town.getPlotInstances()) {
            if (plot == null) {
                continue;
            }
            PlotFootprintRecord f = plot.toFootprint();
            plots.add(new DigSpotPolicy.Box(f.getMinX(), f.getMinZ(), f.getMaxX(), f.getMaxZ()));
        }
        List<DigSpotPolicy.Cell> spots = new ArrayList<>();
        for (TownArchaeology.DigSpot spot : state.getSpots()) {
            if (spot != null) {
                spots.add(new DigSpotPolicy.Cell(spot.getX(), spot.getZ()));
            }
        }
        int reach = TownTerritoryClaims.maxCharterToClaimEdgeBlocks(town);
        for (int attempt = 0; attempt < ATTEMPTS_PER_SPOT; attempt++) {
            DigSpotPolicy.Cell cell = DigSpotPolicy.randomCell(random, town.getCharterX(), town.getCharterZ(), reach);
            int x = cell.x();
            int z = cell.z();
            if (!DigSpotPolicy.cellAllowed(x, z, TownTerritoryClaims.containsBlock(town, x, z), plots, spots)
                || !ChunkSectionBlockUtil.isChunkInMemory(world, x, z)) {
                continue;
            }
            int surface = ChunkSectionBlockUtil.surfaceHeightIfInMemory(world, x, z);
            if (surface == ChunkSectionBlockUtil.NO_SURFACE || surface >= 318) {
                continue;
            }
            BlockType ground = ChunkSectionBlockUtil.blockType(world, x, surface, z);
            if (ground == null
                || !DigSpotPolicy.diggableGround(ground.getId())
                || ChunkSectionBlockUtil.blockId(world, x, surface + 1, z) != BlockType.EMPTY_ID
                || ChunkSectionBlockUtil.blockId(world, x, surface + 2, z) != BlockType.EMPTY_ID) {
                continue;
            }
            return new int[] {x, surface + 1, z};
        }
        return null;
    }

    public static boolean isDigSpot(@Nonnull World world, int x, int y, int z) {
        if (!ChunkSectionBlockUtil.isChunkInMemory(world, x, z)) {
            return false;
        }
        BlockType type = ChunkSectionBlockUtil.blockType(world, x, y, z);
        return type != null && DIG_SPOT_BLOCK.equals(type.getId());
    }

    /**
     * A player used the dig spot at this cell. Checks come first and nothing is taken or given until they all pass:
     * the spot must be one the town knows, the player a member with a trowel, and the find must fit in the pack.
     */
    public static void dig(@Nonnull World world, @Nonnull Ref<EntityStore> playerRef, int x, int y, int z) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null || !playerRef.isValid() || !isDigSpot(world, x, y, z)) {
            return;
        }
        Store<EntityStore> store = playerRef.getStore();
        PlayerRef identity = store.getComponent(playerRef, PlayerRef.getComponentType());
        Player player = store.getComponent(playerRef, Player.getComponentType());
        if (identity == null || player == null) {
            return;
        }
        UUID uuid = identity.getUuid();
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = tm.findTownContainingBlock(world.getName(), x, z);
        // Membership first: an outsider must never change a block inside someone else's town, not even a stray mound.
        if (town != null && !town.hasMemberOrOwner(uuid)) {
            tell(identity, Message.translation(LANG + "dig.notMember").param("town", town.getDisplayName()),
                NotificationStyle.Warning);
            return;
        }
        TownArchaeology state = town == null ? null : town.peekArchaeology();
        TownArchaeology.DigSpot spot = state == null ? null : state.findSpot(x, y, z);
        if (town == null || spot == null) {
            // A mound nobody is keeping track of (placed by hand, or left behind by a town that is gone).
            ChunkSectionBlockUtil.setBlockEmpty(world, x, y, z, 0);
            tell(identity, Message.translation(LANG + "dig.nothing"), NotificationStyle.Default);
            return;
        }
        var inventory = InventoryComponent.getCombined(store, playerRef, InventoryComponent.EVERYTHING);
        if (inventory == null || InventoryMaterials.count(inventory, TROWEL_ITEM) <= 0) {
            tell(identity,
                Message.translation(LANG + "dig.needTrowel").param("item", UiMaterialLabels.itemNameMessage(TROWEL_ITEM)),
                NotificationStyle.Warning);
            return;
        }
        // A find rolled earlier for this spot (the pack was full then) is handed over as it was: no fresh roll, so a
        // nearly full pack cannot be used to throw away finds until a relic comes up.
        ArchaeologyLootPolicy.Drop drop = spot.heldDrop();
        boolean wasHeld = drop != null && itemExists(drop.itemId());
        if (!wasHeld) {
            ArchaeologyCatalog catalog = ArchaeologyCatalog.get();
            catalog.reportUnknownOnce(DigSpotService::itemExists);
            drop = ArchaeologyLootPolicy.roll(
                catalog.tiers(), ThreadLocalRandom.current(), state.getDigsSinceRelic(uuid), catalog.pityDigs(),
                DigSpotService::itemExists);
        }
        if (drop == null) {
            tell(identity, Message.translation(LANG + "dig.nothing"), NotificationStyle.Default);
            return;
        }
        ItemStackTransaction tx = player.giveItem(new ItemStack(drop.itemId(), drop.count()), playerRef, store);
        ItemStack rest = tx.getRemainder();
        int notAdded = ItemStack.isEmpty(rest) ? (tx.succeeded() ? 0 : drop.count()) : Math.min(drop.count(), rest.getQuantity());
        if (notAdded > 0) {
            // Whatever did not fit stays with the spot, which stays in the ground until there is room. The roll has
            // used up this player's wait already, so a full pack cannot hold one promised relic on every spot.
            if (!wasHeld) {
                state.countPity(uuid, drop.relic());
            }
            spot.holdDrop(new ArchaeologyLootPolicy.Drop(
                drop.itemId(), notAdded, drop.tierId(), drop.rarity(), drop.relic()));
            tm.updateTown(town);
            tell(identity, Message.translation(LANG + "dig.packFull"), NotificationStyle.Warning);
            return;
        }
        ChunkSectionBlockUtil.setBlockEmpty(world, x, y, z, 0);
        state.removeSpot(x, y, z);
        boolean firstRelic = state.recordDig(uuid, drop.relic(), wasHeld);
        if (firstRelic) {
            Map<String, String> params = new LinkedHashMap<>();
            params.put("player", identity.getUsername());
            params.put("item", drop.itemId());
            params.put("_itemId", drop.itemId());
            TownLogService.appendEntry(
                town, new TownLogEntry(VillagerReputationService.currentGameEpochDay(store), KEY_FIRST_RELIC, params));
        }
        tm.updateTown(town);
        CuriosityEvents.post(
            CuriosityEvents.ARCHAEOLOGY_UNEARTHED, town.getTownId(), uuid,
            Map.of("itemId", drop.itemId(), "rarity", drop.rarity()));
        Message found = Message.translation(LANG + (drop.relic() ? "dig.relic" : "dig.found"))
            .param("count", String.valueOf(drop.count()))
            .param("item", UiMaterialLabels.itemNameMessage(drop.itemId()));
        tell(identity, found, drop.relic() ? NotificationStyle.Success : NotificationStyle.Default);
        // Both helpers stay silent when the sound is not in this game version.
        UiSoundEffects.play2d(playerRef, store, DIG_SOUND, SoundCategory.SFX, 1f, 1f);
        if (drop.relic()) {
            UiSoundEffects.play2dUi(playerRef, store, AetherhavenConstants.EVENT_TITLE_SHORT_SUCCESS_SOUND_ID);
        }
    }

    static boolean itemExists(@Nonnull String itemId) {
        return Item.getAssetMap().getAsset(itemId) != null;
    }

    private static void tell(@Nonnull PlayerRef player, @Nonnull Message message, @Nonnull NotificationStyle style) {
        NotificationUtil.sendNotification(player.getPacketHandler(), message, style);
    }
}
