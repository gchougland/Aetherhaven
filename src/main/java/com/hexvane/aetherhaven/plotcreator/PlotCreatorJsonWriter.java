package com.hexvane.aetherhaven.plotcreator;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.hexvane.aetherhaven.AetherhavenConstants;
import com.hexvane.aetherhaven.construction.MaterialRequirement;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

public final class PlotCreatorJsonWriter {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private PlotCreatorJsonWriter() {}

    public static void writeBuilding(@Nonnull Path outputFile, @Nonnull PlotCreatorDraft draft) throws IOException {
        String productionError=PlotCreatorProductionRules.validationError(draft,com.hexvane.aetherhaven.AetherhavenPlugin.get());
        if (productionError!=null) throw new IOException(productionError);
        if (PlotBuildingKindRequirements.requiresGaiaStatue(draft, null)) {
            PlotCreatorGaiaStatueSupport.syncPoiFromLocalPos(draft);
        }
        Map<String, Object> root = new LinkedHashMap<>();
        if(!draft.getMiningNodes().isEmpty() || draft.isLoadedPhysicalMining()) root.put("productionLayout",draft.miningLayout());
        root.put("id", draft.getConstructionId());
        root.put("displayName", draft.getDisplayName());
        String description = draft.getDescription();
        if (description != null && !description.isBlank()) {
            root.put("description", description.trim());
        }
        root.put("prefabPath", draft.getPrefabPath());
        root.put("plotTokenItemId", AetherhavenConstants.PLOT_TOKEN_UNIFIED);
        root.put("plotAnchorOffset", List.of(draft.getPlotAnchorOffset()[0], draft.getPlotAnchorOffset()[1], draft.getPlotAnchorOffset()[2]));
        root.put("rotationYaw", draft.getRotationYaw() != null ? draft.getRotationYaw() : "None");
        root.put("frontFacing", draft.getFrontFacing());
        root.put("selfBuildGameDays", draft.getSelfBuildGameDays());
        if (draft.getTreasuryGoldCoinCost() > 0L) {
            root.put("treasuryGoldCoinCost", draft.getTreasuryGoldCoinCost());
        }
        if (PlotBuildingKindRequirements.effectiveKinds(draft, null).contains(PlotBuildingKind.HOME)) {
            root.put("maxHomeResidents", draft.getMaxHomeResidents());
        }
        if (!draft.getMaterials().isEmpty()) {
            root.put("materials", materialMaps(draft.getMaterials()));
        }
        com.hexvane.aetherhaven.tenancy.TenancyAuthoring.write(root, draft, com.hexvane.aetherhaven.AetherhavenPlugin.get());
        if (!draft.getPois().isEmpty()) {
            root.put("pois", draft.getPois());
        }
        if (draft.getManagementBlockLocalPos() != null && !draft.isDecorationOnly()) {
            root.put("managementBlockLocalPos", localPosList(draft.getManagementBlockLocalPos()));
        }
        if (draft.getTreasuryLocalPos() != null) {
            root.put("treasuryLocalPos", localPosList(draft.getTreasuryLocalPos()));
        }
        if (PlotBuildingKindRequirements.requiresShopSafe(draft, null)
            && draft.getShopSafeLocalPos() != null) {
            root.put("shopSafeLocalPos", localPosList(draft.getShopSafeLocalPos()));
        }
        if (draft.getInnBellLocalPos() != null) {
            root.put("innBellLocalPos", localPosList(draft.getInnBellLocalPos()));
        }
        if (draft.getProductionStorageLocalPos() != null) {
            root.put("productionStorageLocalPos", localPosList(draft.getProductionStorageLocalPos()));
        }
        if (draft.getInnkeeperSpawnLocal() != null) {
            root.put("innkeeperSpawnLocal", localPosList(draft.getInnkeeperSpawnLocal()));
        }
        if (!draft.getVisitorSpawnLocals().isEmpty()) {
            root.put("visitorSpawnLocals", spawnLocalsList(draft.getVisitorSpawnLocals()));
        }
        if (draft.getGuildMasterSpawnLocal() != null) {
            root.put("guildMasterSpawnLocal", localPosList(draft.getGuildMasterSpawnLocal()));
        }
        if (!draft.getAdventurerSpawns().isEmpty()) {
            List<List<Integer>> locals = new ArrayList<>();
            List<Double> yaws = new ArrayList<>();
            for (PlotCreatorAdventurerSpawnEntry entry : draft.getAdventurerSpawns()) {
                locals.add(localPosList(entry.localArray()));
                yaws.add((double) entry.getYawRadians());
            }
            root.put("adventurerSpawnLocals", locals);
            root.put("adventurerSpawnYaws", yaws);
        }
        if (draft.getCountsAsConstructionIds().isEmpty()) {
            // no counts-as
        } else if (draft.getCountsAsConstructionIds().size() == 1) {
            root.put("countsAsConstructionId", draft.getCountsAsConstructionIds().get(0));
        } else {
            root.put("countsAsConstructionId", new ArrayList<>(draft.getCountsAsConstructionIds()));
        }
        if (draft.getStyleId() != null && !draft.getStyleId().isBlank()) {
            root.put("styleId", draft.getStyleId());
        }
        if (!draft.getBuildingTags().isEmpty()) {
            root.put("tags", new ArrayList<>(draft.getBuildingTags()));
        }
        if (draft.isScheduleSharedUtilityPick()) {
            root.put("scheduleSharedUtilityPick", true);
        }
        if (draft.isPreferredStyleQuestBuilding()) root.put("preferredStyleQuestBuilding", true);
        if (draft.isTouristDestination()) {
            root.put("touristDestination", true);
        }
        if (draft.isPreserveWater()) {
            root.put("preserveWater", true);
        }
        if (draft.isPlotTokenLockedByDefault()) {
            root.put("plotTokenLockedByDefault", true);
        }
        if (draft.isExcludeFromTownJournal()) {
            root.put("excludeFromTownJournal", true);
        }
        if (draft.isDecorationOnly()) {
            root.put("excludeFromTownJournal", true);
            root.put("decorationPlot", true);
        }
        Map<String, Object> boundsLocal = boundsLocalMap(draft);
        if (boundsLocal != null) {
            root.put("boundsLocal", boundsLocal);
        }
        Files.createDirectories(outputFile.getParent());
        Files.writeString(outputFile, GSON.toJson(root), StandardCharsets.UTF_8);
    }

    /**
     * Inclusive staff-drawn box relative to the plot-sign / prefab anchor. Null when the draft has no corners or
     * anchor yet.
     */
    @Nullable
    static Map<String, Object> boundsLocalMap(@Nonnull PlotCreatorDraft draft) {
        Vector3i anchor = draft.getPlotAnchor();
        if (anchor == null || draft.getCornerFirst() == null || draft.getCornerSecond() == null) {
            return null;
        }
        Vector3i min = draft.boundsMin();
        Vector3i max = draft.boundsMax();
        Map<String, Object> bounds = new LinkedHashMap<>();
        bounds.put("min", List.of(min.x - anchor.x, min.y - anchor.y, min.z - anchor.z));
        bounds.put("max", List.of(max.x - anchor.x, max.y - anchor.y, max.z - anchor.z));
        return bounds;
    }

    @Nonnull
    private static List<Integer> localPosList(@Nonnull int[] pos) {
        return List.of(pos[0], pos[1], pos[2]);
    }

    @Nonnull
    private static List<List<Integer>> spawnLocalsList(@Nonnull List<int[]> locals) {
        List<List<Integer>> out = new ArrayList<>();
        for (int[] pos : locals) {
            out.add(localPosList(pos));
        }
        return out;
    }

    /** Build cost rows as the construction JSON stores them, shared with the wall style writer. */
    @Nonnull
    static List<Map<String, Object>> materialMaps(@Nonnull List<MaterialRequirement> materials) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (MaterialRequirement m : materials) {
            Map<String, Object> row = new LinkedHashMap<>();
            if (m.getItemId() != null && !m.getItemId().isBlank()) {
                row.put("itemId", m.getItemId());
            }
            if (m.getResourceTypeId() != null && !m.getResourceTypeId().isBlank()) {
                row.put("resourceTypeId", m.getResourceTypeId());
            }
            row.put("count", m.getCount());
            out.add(row);
        }
        return out;
    }

    @Nonnull
    public static Rotation parseRotationYaw(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return Rotation.None;
        }
        try {
            return Rotation.valueOf(raw.trim());
        } catch (IllegalArgumentException e) {
            return Rotation.None;
        }
    }
}
