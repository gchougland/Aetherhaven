package com.hexvane.aetherhaven.plotcreator;

import com.hexvane.aetherhaven.AetherhavenConstants;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.construction.ConstructionCatalog;
import com.hexvane.aetherhaven.festival.CustomFestivalPaths;
import java.nio.file.Files;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

public final class PlotCreatorValidator {
    private PlotCreatorValidator() {}

    @Nullable
    public static String validateId(@Nullable String raw, @Nonnull ConstructionCatalog catalog, @Nullable String editingId) {
        return validateId(raw, catalog, editingId, false);
    }

    /**
     * @param wallStyle true for the wall style flow, which owns the {@code plot_wall_} id space
     */
    @Nullable
    public static String validateId(
        @Nullable String raw,
        @Nonnull ConstructionCatalog catalog,
        @Nullable String editingId,
        boolean wallStyle
    ) {
        if (raw == null) {
            return "id_empty";
        }
        String id = raw.trim().toLowerCase(Locale.ROOT);
        if (id.isEmpty()) {
            return "id_empty";
        }
        if (!id.startsWith("plot_")) {
            return "id_prefix";
        }
        if (id.startsWith("plot_wall") && !wallStyle) {
            return "id_wall";
        }
        if (!id.matches("plot_[a-z0-9_]+")) {
            return "id_chars";
        }
        if (!id.equals(editingId) && catalog.get(id) != null) {
            return "id_taken";
        }
        return null;
    }

    /** Festival ids and prefab names that would write over the shared festival square are rejected. */
    @Nullable
    public static String validateFestivalBeforeSave(
        @Nonnull PlotCreatorDraft draft,
        @Nonnull AetherhavenPlugin plugin
    ) {
        String id = draft.getFestivalId();
        if (id == null || id.isBlank() || draft.getDisplayName() == null || draft.getPrefabPath() == null) {
            return "incomplete";
        }
        if (CustomFestivalPaths.isReserved(id) || CustomFestivalPaths.isReserved(draft.getPrefabPath())) {
            return "festivalIdReserved";
        }
        String prefabFileName = draft.getPrefabFileName();
        if (prefabFileName != null && CustomFestivalPaths.isReserved(prefabFileName)) {
            return "festivalIdReserved";
        }
        if (draft.getPlotAnchor() == null) {
            return "incomplete";
        }
        if (!Files.isRegularFile(CustomFestivalPaths.prefabFile(plugin.getDataDirectory(), id))
            && com.hexvane.aetherhaven.prefab.PrefabResolveUtil.resolvePrefabBuffer(draft.getPrefabPath()) == null) {
            return "prefab_missing";
        }
        List<PlotBuildingKindRequirements.SubstepRequirement> steps =
            PlotBuildingKindRequirements.forDraft(draft, plugin);
        for (PlotBuildingKindRequirements.SubstepRequirement req : steps) {
            if (countForRequirement(draft, req) < req.minCount()) {
                return "substep_" + req.type().name();
            }
        }
        return null;
    }

    /** A wall style is five buildings, so it checks the derived piece ids and each piece's shape instead of one prefab. */
    @Nullable
    public static String validateWallStyleBeforeSave(
        @Nonnull PlotCreatorDraft draft,
        @Nonnull AetherhavenPlugin plugin
    ) {
        if (draft.getDisplayName() == null || draft.getDisplayName().isBlank()) {
            return "id_empty";
        }
        String idErr =
            validateId(draft.getConstructionId(), plugin.getConstructionCatalog(), draft.getEditingConstructionId(), true);
        if (idErr != null) {
            return idErr;
        }
        // Saving a style loaded in the building editor writes over its own pieces, so those ids are not clashes.
        String base = PlotCreatorWallStyleIds.baseId(draft);
        boolean overwriting = base != null && PlotCreatorWallStyleIds.isSavingLoadedStyle(draft, base);
        for (String pieceId : PlotCreatorWallStyleIds.pieceConstructionIds(draft)) {
            String pieceErr =
                validateId(pieceId, plugin.getConstructionCatalog(), overwriting ? pieceId : null, true);
            if (pieceErr != null) {
                return pieceErr;
            }
        }
        return PlotCreatorWallPieceAuthoring.validateStyle(draft);
    }

    /** Props use {@code prop_} ids and write under Prefabs/Props, not the construction catalog. */
    @Nullable
    public static String validatePropBeforeSave(
        @Nonnull PlotCreatorDraft draft,
        @Nonnull AetherhavenPlugin plugin
    ) {
        if (draft.getConstructionId() == null || draft.getDisplayName() == null || draft.getPrefabPath() == null) {
            return "incomplete";
        }
        Vector3i anchor = draft.getPlotAnchor();
        if (anchor == null) {
            return "incomplete";
        }
        if (!draft.isInsideBounds(anchor)) {
            return "anchorOutsideBounds";
        }
        String idErr = validatePropId(draft.getConstructionId(), plugin, draft.getEditingConstructionId());
        if (idErr != null) {
            return idErr;
        }
        var prefabFile = CustomBuildingsPaths.resolvePrefabFile(plugin.getDataDirectory(), draft.getPrefabPath());
        if (prefabFile == null || !Files.isRegularFile(prefabFile)) {
            return "prefab_missing";
        }
        return null;
    }

    @Nullable
    public static String validatePropId(
        @Nullable String raw,
        @Nonnull AetherhavenPlugin plugin,
        @Nullable String editingId
    ) {
        if (raw == null) {
            return "id_empty";
        }
        String id = raw.trim().toLowerCase(Locale.ROOT);
        if (id.isEmpty()) {
            return "id_empty";
        }
        if (!id.startsWith("prop_")) {
            return "prop_id_prefix";
        }
        if (!id.matches("prop_[a-z0-9_]+")) {
            return "id_chars";
        }
        if (!id.equals(editingId) && plugin.getPropCatalog().contains(id)) {
            return "id_taken";
        }
        return null;
    }

    @Nullable
    public static String validateBeforeSave(@Nonnull PlotCreatorDraft draft, @Nonnull AetherhavenPlugin plugin) {
        String productionError = PlotCreatorProductionRules.validationError(draft,plugin);
        if (productionError != null) return productionError;
        if (draft.isFestivalMode()) {
            return validateFestivalBeforeSave(draft, plugin);
        }
        if (draft.isWallMode()) {
            return validateWallStyleBeforeSave(draft, plugin);
        }
        if (draft.isPropMode()) {
            return validatePropBeforeSave(draft, plugin);
        }
        if (draft.getConstructionId() == null || draft.getDisplayName() == null || draft.getPrefabPath() == null) {
            return "incomplete";
        }
        Vector3i anchor = draft.getPlotAnchor();
        if (anchor == null) {
            return "incomplete";
        }
        // Existing catalog buildings anchor the prefab at plot sign + plotAnchorOffset; do not require the sign
        // cell to sit inside the solid footprint (would force re-centering and shift in-world plots on reconstruct).
        if (!draft.isBuildingEditorMode() && !draft.isInsideBounds(anchor)) {
            return "anchorOutsideBounds";
        }
        String idErr = validateId(draft.getConstructionId(), plugin.getConstructionCatalog(), draft.getEditingConstructionId());
        if (idErr != null) {
            return idErr;
        }
        if (draft.isBuildingEditorMode()) {
            if (!BuildingEditorSavePaths.prefabExistsForEditor(plugin, draft)) {
                return "prefab_missing";
            }
        } else {
            var prefabFile = CustomBuildingsPaths.resolvePrefabFile(plugin.getDataDirectory(), draft.getPrefabPath());
            if (prefabFile == null || !Files.isRegularFile(prefabFile)) {
                return "prefab_missing";
            }
        }
        List<PlotBuildingKindRequirements.SubstepRequirement> steps =
            PlotBuildingKindRequirements.forDraft(draft, plugin);
        for (int i = 0; i < steps.size(); i++) {
            PlotBuildingKindRequirements.SubstepRequirement req = steps.get(i);
            if (countForRequirement(draft, req) < req.minCount()) {
                return "substep_" + req.type().name();
            }
        }
        return null;
    }

    /** Count of placed items matching this important-spot requirement. */
    public static int countForRequirement(
        @Nonnull PlotCreatorDraft draft,
        @Nonnull PlotBuildingKindRequirements.SubstepRequirement req
    ) {
        PlotCreatorSubstepType type = req.type();
        return switch (type) {
            case SPECIALTY_BLOCK -> countPoiRequirement(draft, req);
            case MINING_NODE -> draft.getMiningNodes().size();
            case MANAGEMENT_BLOCK -> draft.getManagementBlockLocalPos() != null ? 1 : 0;
            case PRODUCTION_STORAGE -> draft.getProductionStorageLocalPos() != null ? 1 : 0;
            case TREASURY_BLOCK -> draft.getTreasuryLocalPos() != null ? 1 : 0;
            case SHOP_SAFE_BLOCK -> draft.getShopSafeLocalPos() != null ? 1 : 0;
            case INN_BELL_BLOCK -> draft.getInnBellLocalPos() != null ? 1 : 0;
            case GAIA_STATUE_BLOCK -> draft.getGaiaStatueLocalPos() != null ? 1 : 0;
            case SHOP_SPOT, TOURIST_PORTAL_BLOCK -> draft.getPlacedSpecialBlocks().size();
            case PLANNING_DESK_POI, WORK_POI, BARD_WORK_POI, SLEEP_POI, EAT_POI, FUN_POI, SHOP_POI, TOURIST_VISIT_POI,
                QUEST_BOARD_POI, BARN_PEN, CLERK_STAND, HORSE_PADDOCK -> countPoiRequirement(draft, req);
            case INNKEEPER_SPAWN -> draft.getInnkeeperSpawnLocal() != null ? 1 : 0;
            case VISITOR_SPAWN -> draft.getVisitorSpawnLocals().size();
            case GUILD_MASTER_SPAWN -> draft.getGuildMasterSpawnLocal() != null ? 1 : 0;
            case ADVENTURER_SPAWN -> draft.getAdventurerSpawns().size();
            case FESTIVAL_NPC -> countFestivalNpcs(draft, req.workResidentKind());
            case FESTIVAL_TOURIST_SPOT -> draft.getFestivalTouristSpots().size();
            case FESTIVAL_CENTERPIECE -> draft.getFestivalCenterpieceLocal() != null ? 1 : 0;
            case FESTIVAL_RACE_LANE -> draft.getFestivalRaceLanes().size();
            case FESTIVAL_BALLOON_SPAWN -> draft.getFestivalBalloonSpawns().size();
            case FESTIVAL_WHACK_SPAWN -> draft.getFestivalWhackSpawns().size();
            case FESTIVAL_WHEEL -> draft.getFestivalWheelLocal() != null ? 1 : 0;
            case FESTIVAL_TREE_CLIMB_START -> draft.getFestivalRaceStartSpots().size();
            case FESTIVAL_TREE_CLIMB_FINISH -> draft.getFestivalRaceFinishLocal() != null ? 1 : 0;
            case FESTIVAL_MAZE_START -> draft.getFestivalMazeStartLocal() != null ? 1 : 0;
            case FESTIVAL_MAZE_ORB_SPAWN -> draft.getFestivalOrbSpawns().size();
            case FESTIVAL_MARKET_STAND -> draft.getFestivalMarketStands().size();
            case FESTIVAL_MARKET_DISPLAY -> draft.getFestivalMarketDisplaySlots().size();
            case FESTIVAL_SNOWBALL_PILE -> draft.getFestivalSnowballPileSpots().size();
            case FESTIVAL_SNOWBALL_TEAM_A -> draft.getFestivalSnowballTeamASpots().size();
            case FESTIVAL_SNOWBALL_TEAM_B -> draft.getFestivalSnowballTeamBSpots().size();
            case FESTIVAL_SNOWBALL_OUT -> draft.getFestivalSnowballOutLocal() != null ? 1 : 0;
        };
    }

    private static int countFestivalNpcs(@Nonnull PlotCreatorDraft draft, @Nullable String npcRoleId) {
        int n = 0;
        for (var npc : draft.getFestivalNpcs()) {
            if (npcRoleId == null || npcRoleId.isBlank() || npcRoleId.equals(npc.getNpcRoleId())) {
                n++;
            }
        }
        return n;
    }

    private static int countPoiRequirement(
        @Nonnull PlotCreatorDraft draft,
        @Nonnull PlotBuildingKindRequirements.SubstepRequirement req
    ) {
        int n = 0;
        for (PlotCreatorPoiDraft p : draft.getPois()) {
            if (matchesPoiRequirement(p, req)) {
                n++;
            }
        }
        return n;
    }

    /** Whether a draft POI row satisfies the given important-spot requirement. */
    public static boolean matchesPoiRequirement(
        @Nonnull PlotCreatorPoiDraft p,
        @Nonnull PlotBuildingKindRequirements.SubstepRequirement req
    ) {
        PlotCreatorSubstepType type = req.type();
        return switch (type) {
            case SPECIALTY_BLOCK -> CoreBuildingSpecialties.matches(p,req.workResidentKind());
            case WORK_POI -> {
                if (!p.getTags().contains("WORK") || p.getTags().contains(AetherhavenConstants.POI_TAG_BARD)) {
                    yield false;
                }
                String want = req.workResidentKind();
                String have = p.getWorkResidentKind();
                if (want == null || want.isBlank()) {
                    yield have == null || have.isBlank();
                }
                // Untyped WORK spots (common in shipped buildings) match any role requirement.
                if (have == null || have.isBlank()) {
                    yield true;
                }
                yield Objects.equals(want, have);
            }
            case BARD_WORK_POI -> p.getTags().contains(AetherhavenConstants.POI_TAG_BARD)
                || com.hexvane.aetherhaven.villager.TownVillagerBinding.KIND_BARD.equals(p.getWorkResidentKind());
            case QUEST_BOARD_POI -> p.getTags().contains(AetherhavenConstants.POI_TAG_QUEST_BOARD)
                || AetherhavenConstants.QUEST_BOARD_ITEM_ID.equals(p.getBlockTypeId());
            case BARN_PEN -> p.getTags().contains("BARN_PEN");
            case CLERK_STAND -> p.getTags().contains(com.hexvane.aetherhaven.shop.ShopClerkStand.TAG);
            case HORSE_PADDOCK -> p.getTags().contains(com.hexvane.aetherhaven.stables.StablesPaddock.TAG);
            case SLEEP_POI -> p.getTags().contains("SLEEP") || p.getTags().contains("ENERGY");
            case EAT_POI -> p.getTags().contains("EAT");
            case FUN_POI -> p.getTags().contains("FUN") || p.getTags().contains("SIT");
            case SHOP_POI -> p.getTags().contains("SHOP") && !p.getTags().contains("WORK");
            case TOURIST_VISIT_POI -> p.getTags().contains(AetherhavenConstants.POI_TAG_TOURIST_VISIT);
            case PLANNING_DESK_POI -> "Aetherhaven_Town_Planning_Desk".equals(p.getBlockTypeId());
            default -> false;
        };
    }
}
