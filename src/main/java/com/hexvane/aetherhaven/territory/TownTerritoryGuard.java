package com.hexvane.aetherhaven.territory;

import com.hexvane.aetherhaven.config.AetherhavenPluginConfig;
import com.hexvane.aetherhaven.lots.LotAccessPolicy;
import com.hexvane.aetherhaven.lots.LotsConstants;
import com.hexvane.aetherhaven.lots.TownLots;
import com.hexvane.aetherhaven.plotcreator.PlotCreatorSession;
import com.hexvane.aetherhaven.plotcreator.PlotCreatorSessions;
import com.hexvane.aetherhaven.plugin.AetherhavenFeatures;
import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hexvane.aetherhaven.town.PlotFootprintRecord;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.town.TownTerritoryBypassAccess;
import com.hexvane.aetherhaven.town.TownTerritoryClaims;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockGathering;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

public final class TownTerritoryGuard {
    public enum UseKind {
        CONTAINER,
        DOOR,
        OTHER
    }

    private TownTerritoryGuard() {}

    @Nullable
    public static TownRecord findClaimTown(@Nonnull TownManager tm, @Nonnull String worldName, @Nonnull Vector3i blockPos) {
        return tm.findTownContainingBlock(worldName, blockPos.x, blockPos.z);
    }

    public static boolean shouldBypassPlayer(
        @Nonnull Player player,
        @Nonnull UUID playerUuid,
        @Nonnull Vector3i blockPos,
        @Nonnull Store<EntityStore> store,
        @Nonnull Ref<EntityStore> ref
    ) {
        if (player.getGameMode() == GameMode.Creative) {
            return true;
        }
        if (TownTerritoryBypassAccess.canModifyAnyTownClaim(store, ref)) {
            return true;
        }
        PlotCreatorSession session = PlotCreatorSessions.get(playerUuid);
        if (session != null && session.getDraft().isInsideBounds(blockPos)) {
            return true;
        }
        return false;
    }

    /**
     * Break protection applies only when the server config and this town both have it enabled.
     */
    public static boolean isBreakProtectionActive(
        @Nonnull AetherhavenPluginConfig cfg,
        @Nonnull TownRecord town
    ) {
        return cfg.isTownTerritoryBreakProtectionEnabled() && town.isTerritoryBreakProtectionEnabled();
    }

    /**
     * Use/interact protection applies only when the server config and this town both have it enabled.
     */
    public static boolean isUseProtectionActive(
        @Nonnull AetherhavenPluginConfig cfg,
        @Nonnull TownRecord town
    ) {
        return cfg.isTownTerritoryUseProtectionEnabled() && town.isTerritoryUseProtectionEnabled();
    }

    public static boolean isHarvestStyleBreak(@Nonnull BlockType blockType) {
        BlockGathering gathering = blockType.getGathering();
        return gathering != null && gathering.getHarvest() != null;
    }

    @Nonnull
    public static UseKind classifyUseBlock(@Nonnull BlockType blockType) {
        if (blockType.getInteractions() != null) {
            for (String interactionId : blockType.getInteractions().values()) {
                if (interactionId == null) {
                    continue;
                }
                if (interactionId.contains("OpenContainer") || interactionId.contains("Container")) {
                    return UseKind.CONTAINER;
                }
                if (interactionId.contains("Door")) {
                    return UseKind.DOOR;
                }
            }
        }
        String id = blockType.getId();
        if (id != null) {
            String lower = id.toLowerCase();
            if (lower.contains("chest") || lower.contains("container") || lower.contains("barrel")) {
                return UseKind.CONTAINER;
            }
            if (lower.contains("door") || lower.contains("gate")) {
                return UseKind.DOOR;
            }
        }
        return UseKind.OTHER;
    }

    public static boolean playerMayBreak(@Nonnull TownRecord town, @Nonnull UUID playerUuid, @Nonnull BlockType blockType) {
        if (town.isOwner(playerUuid)) {
            return true;
        }
        if (!town.hasMemberOrOwner(playerUuid)) {
            return false;
        }
        if (isHarvestStyleBreak(blockType)) {
            return town.playerCanHarvestBlocks(playerUuid);
        }
        return town.playerCanBreakBlocks(playerUuid);
    }

    public static boolean playerMayPlace(@Nonnull TownRecord town, @Nonnull UUID playerUuid) {
        if (town.isOwner(playerUuid)) {
            return true;
        }
        if (!town.hasMemberOrOwner(playerUuid)) {
            return false;
        }
        return town.playerCanPlaceBlocks(playerUuid);
    }

    public static boolean playerMayUse(@Nonnull TownRecord town, @Nonnull UUID playerUuid, @Nonnull UseKind kind) {
        if (town.isOwner(playerUuid)) {
            return true;
        }
        if (!town.hasMemberOrOwner(playerUuid)) {
            return false;
        }
        return switch (kind) {
            case CONTAINER -> town.playerCanOpenContainers(playerUuid);
            case DOOR -> town.playerCanUseDoors(playerUuid);
            case OTHER -> town.playerCanBreakBlocks(playerUuid) || town.playerCanPlaceBlocks(playerUuid);
        };
    }

    /**
     * Adds Deeded lots to a decision the town has already made: a refusal becomes a permission only for the holder of
     * a lot, inside that lot's own box, outside every building plot. A permission is never taken away, and with the
     * lots feature switched off the town's answer is returned untouched.
     */
    public static boolean allowsWithLots(
        boolean townAllows, @Nonnull TownRecord town, @Nonnull UUID playerUuid, @Nonnull Vector3i pos
    ) {
        if (townAllows) {
            return true;
        }
        if (town.peekLots() == null) {
            return false;
        }
        return lotHolderMayEdit(
            town, playerUuid, pos.x, pos.y, pos.z, AetherhavenFeatures.isLoaded(AetherhavenPluginIds.DEEDED_LOTS));
    }

    /**
     * The lot half of {@link #allowsWithLots}, for a block the town itself has refused. Free of the running server so
     * tests can call it on a real town record.
     *
     * @param lotsEnabled whether the Deeded lots feature is switched on; when it is off a lot opens nothing
     */
    public static boolean lotHolderMayEdit(
        @Nonnull TownRecord town, @Nonnull UUID playerUuid, int x, int y, int z, boolean lotsEnabled
    ) {
        TownLots lots = town.peekLots();
        if (!lotsEnabled || lots == null) {
            return false;
        }
        return LotAccessPolicy.mayEdit(false, lots, playerUuid, x, y, z, columnInsideAnyPlot(town, x, z));
    }

    /**
     * True when the column stands inside any building plot's footprint, whatever the plot's state or height, or next
     * to the town's charter, which a lot never opens even if a manager drew one around it.
     */
    public static boolean columnInsideAnyPlot(@Nonnull TownRecord town, int x, int z) {
        if (Math.abs(x - town.getCharterX()) <= 1 && Math.abs(z - town.getCharterZ()) <= 1) {
            return true;
        }
        for (PlotInstance plot : town.getPlotInstances()) {
            if (plot == null) {
                continue;
            }
            PlotFootprintRecord fp = plot.toFootprint();
            if (x >= fp.getMinX() && x <= fp.getMaxX() && z >= fp.getMinZ() && z <= fp.getMaxZ()) {
                return true;
            }
        }
        return false;
    }

    /** True for the Lot Sign block, which anyone may use: its page decides what each player may do. */
    public static boolean isLotSign(@Nonnull BlockType blockType) {
        return LotsConstants.LOT_SIGN_ITEM_ID.equals(blockType.getId())
            && AetherhavenFeatures.isLoaded(AetherhavenPluginIds.DEEDED_LOTS);
    }

    @Nullable
    public static UUID resolvePlayerUuid(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        UUIDComponent uc = store.getComponent(ref, UUIDComponent.getComponentType());
        return uc != null ? uc.getUuid() : null;
    }

    public static boolean blockInTownClaims(
        @Nonnull TownManager tm,
        @Nonnull World world,
        @Nonnull Vector3i pos
    ) {
        TownRecord town = findClaimTown(tm, world.getName(), pos);
        return town != null && TownTerritoryClaims.containsBlock(town, pos.x, pos.z);
    }
}
