package com.hexvane.aetherhaven.archaeology;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.archaeology.excavation.world.ExcavationIds;
import com.hexvane.aetherhaven.archaeology.excavation.world.ExcavationService;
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
 * Puts dig spots into the world, takes stale ones away and stakes an excavation pit on a used one. Everything here runs on the world thread,
 * outside any tick system, and only ever touches chunks that are already in memory.
 */
public final class DigSpotService {
    public static final String DIG_SPOT_BLOCK = "Aetherhaven_Dig_Spot";
    /** The Curator's practice mound: a player places it to learn the dig. It digs like a mound and gives nothing. */
    public static final String PRACTICE_MOUND_BLOCK = "Aetherhaven_Dig_Spot_Practice";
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
            if (!ChunkSectionBlockUtil.isSectionInMemory(world, spot.getX(), spot.getY(), spot.getZ())) {
                // Never load a chunk for this: the record stays and is looked at again later. The section itself must
                // be loaded, not only its column, or the mound reads as air and its record is dropped while it stands.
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
    static int[] findPlace(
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
            // Every mound is a whole excavation now: only where a pit fits round it (natural ground, level, clear of
            // plots, the charter, fluids and anything a player made).
            if (ExcavationService.findLayout(world, town, x, surface, z, null, random) == null) {
                continue;
            }
            return new int[] {x, surface + 1, z};
        }
        return null;
    }

    public static boolean isDigSpot(@Nonnull World world, int x, int y, int z) {
        return DIG_SPOT_BLOCK.equals(blockId(world, x, y, z));
    }

    /** True for a dig spot or a practice mound: both stake a pit when used. */
    public static boolean isMound(@Nonnull World world, int x, int y, int z) {
        String id = blockId(world, x, y, z);
        return DIG_SPOT_BLOCK.equals(id) || PRACTICE_MOUND_BLOCK.equals(id);
    }

    @Nullable
    private static String blockId(@Nonnull World world, int x, int y, int z) {
        if (!ChunkSectionBlockUtil.isChunkInMemory(world, x, z)) {
            return null;
        }
        BlockType type = ChunkSectionBlockUtil.blockType(world, x, y, z);
        return type == null ? null : type.getId();
    }

    /**
     * A player used the dig spot at this cell. Checks come first and nothing is taken or given until they all pass:
     * the spot must be one the town knows, the player a member with a trowel, and the find must fit in the pack.
     */
    public static void dig(@Nonnull World world, @Nonnull Ref<EntityStore> playerRef, int x, int y, int z) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null || !playerRef.isValid() || !isMound(world, x, y, z)) {
            return;
        }
        boolean practice = !isDigSpot(world, x, y, z);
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
        // A ruin's own mound is never swept away as nobody's: it waits for the ruin to be claimed.
        if (!practice && com.hexvane.aetherhaven.landmark.hosts.LandmarkDigMounds.handle(world, playerRef, identity, town, tm, x, y, z)) {
            return;
        }
        if (town == null) {
            // Outside every town: the mound stays, so it can be dug once the land is claimed.
            tell(identity, Message.translation(LANG + "dig.outsideTown"), NotificationStyle.Default);
            return;
        }
        var inventory = InventoryComponent.getCombined(store, playerRef, InventoryComponent.EVERYTHING);
        if (inventory == null
            || (!com.hexvane.aetherhaven.backpack.ToolBags.has(inventory, TROWEL_ITEM)
                && !com.hexvane.aetherhaven.backpack.ToolBags.has(inventory, ExcavationIds.BRUSH_ITEM))) {
            tell(identity,
                Message.translation("aetherhaven_dig.stake.needTool").param("item", UiMaterialLabels.itemNameMessage(TROWEL_ITEM)),
                NotificationStyle.Warning);
            return;
        }
        if (practice) {
            // Nothing is rolled and the town keeps no record: the practice pit only teaches the dig.
            ExcavationService.stakePractice(world, playerRef, town, x, y, z);
            return;
        }
        TownArchaeology state = town.getArchaeology();
        TownArchaeology.DigSpot spot = state.findSpot(x, y, z);
        if (spot == null) {
            // A mound on this town's land that the town lost track of (older versions dropped the record when the
            // mound's section was not loaded), or one placed by hand: it is the town's, and digs like any other.
            spot = new TownArchaeology.DigSpot(x, y, z, VillagerReputationService.currentGameEpochDay(store));
            state.addSpot(spot);
            tm.updateTown(town);
        }
        // The mound becomes an excavation pit. The find only ever comes out of the ground by digging it up there; a
        // find rolled for this spot by an older version (held while the pack was full) becomes this pit's find.
        ExcavationService.stake(world, playerRef, tm, town, spot);
    }

    public static boolean itemExists(@Nonnull String itemId) {
        return Item.getAssetMap().getAsset(itemId) != null;
    }

    private static void tell(@Nonnull PlayerRef player, @Nonnull Message message, @Nonnull NotificationStyle style) {
        NotificationUtil.sendNotification(player.getPacketHandler(), message, style);
    }
}
