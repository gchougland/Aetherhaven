package com.hexvane.aetherhaven.town;

import com.google.gson.annotations.SerializedName;
import com.hexvane.aetherhaven.construction.ConstructionDefinition;
import com.hexvane.aetherhaven.construction.MaterialRequirement;
import com.hexvane.aetherhaven.construction.assembly.AssemblySectionMapper;
import org.joml.Vector3i;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** One placed building plot: blueprint sign phase or completed prefab. */
public final class PlotInstance {
    /** Frozen when placed, not looked up from later marketplace downloads. Missing old saves remain legacy. */
    @SerializedName("productionLayout")
    private com.hexvane.aetherhaven.production.BuildingProductionLayout productionLayout;

    public com.hexvane.aetherhaven.production.BuildingProductionLayout getProductionLayout() {
        return productionLayout == null ? com.hexvane.aetherhaven.production.BuildingProductionLayout.LEGACY : productionLayout;
    }

    /** Placement only. A future editor conversion must use its own validated transaction. */
    public void captureProductionLayout(ConstructionDefinition definition) {
        if (productionLayout == null) productionLayout = definition.getProductionLayout();
    }

    /** Explicit conversion only. Caller validates every loaded cell before committing this snapshot. */
    public boolean adoptMiningLayout(com.hexvane.aetherhaven.production.BuildingProductionLayout layout) {
        if (!getProductionLayout().legacy() || layout == null || layout.legacy() || layout.validationError() != null) return false;
        productionLayout = layout;
        return true;
    }

    /** Stable Townsfolk identity, retained across entity unloads and resurrection. */
    private String shopClerkId;
    public String getShopClerkId() { return shopClerkId; }
    public void setShopClerkId(String id) { shopClerkId = id == null || id.isBlank() ? null : id.toLowerCase(java.util.Locale.ROOT); }
    @SerializedName("plotId")
    private String plotId;
    private transient volatile UUID parsedPlotId;

    @SerializedName("constructionId")
    private String constructionId;

    @SerializedName("state")
    private String state = PlotInstanceState.BLUEPRINTING.name();

    @SerializedName("minX")
    private int minX;

    @SerializedName("minY")
    private int minY;

    @SerializedName("minZ")
    private int minZ;

    @SerializedName("maxX")
    private int maxX;

    @SerializedName("maxY")
    private int maxY;

    @SerializedName("maxZ")
    private int maxZ;

    @SerializedName("signX")
    private int signX;

    @SerializedName("signY")
    private int signY;

    @SerializedName("signZ")
    private int signZ;

    @SerializedName("lastStateChangeEpochMs")
    private long lastStateChangeEpochMs;

    /** World-space prefab anchor after COMPLETE; when null, derived from sign + plotAnchorOffset. */
    @Nullable
    @SerializedName("prefabAnchorX")
    private Integer prefabAnchorX;

    @Nullable
    @SerializedName("prefabAnchorY")
    private Integer prefabAnchorY;

    @Nullable
    @SerializedName("prefabAnchorZ")
    private Integer prefabAnchorZ;

    @Nullable
    @SerializedName("prefabYaw")
    private String prefabYaw;

    /**
     * Legacy single home resident. Prefer {@link #homeResidentEntityUuids}; still read for migration when the list is
     * empty.
     */
    @Nullable
    @SerializedName("homeResidentEntityUuid")
    private String homeResidentEntityUuid;

    /** Entity UUIDs of villagers assigned to this home (town records slots); index = slot. */
    @Nullable
    @SerializedName("homeResidentEntityUuids")
    private ArrayList<String> homeResidentEntityUuids;

    /**
     * Legacy linear assembly: value was the next sequence index to place (equal to count of blocks already placed).
     * Superseded by {@link #assemblyPlacedIndices} when non-empty.
     */
    @Nullable
    @SerializedName("assemblyBlockIndex")
    private Integer assemblyBlockIndex;

    /** Explicit indices placed during frontier assembly; sorted unique. When null/empty, {@link #assemblyBlockIndex} applies. */
    @Nullable
    @SerializedName("assemblyPlacedIndices")
    private ArrayList<Integer> assemblyPlacedIndices;

    /**
     * Millis of {@link com.hypixel.hytale.server.core.modules.time.TimeResource#getNow()} when assembly pacing began
     * (dilated world clock; scales with time dilation). Not wall-clock epoch.
     */
    @Nullable
    @SerializedName("assemblyStartEpochMs")
    private Long assemblyStartEpochMs;

    /**
     * {@link com.hypixel.hytale.server.core.modules.time.TimeResource#getNow()} millis when passive assembly may place
     * the next block. Cadence is a fixed sim-time interval between passive placements (see assembly slot in
     * {@code PlotAssemblyService}); staff placements do not push this forward.
     * staff placements do not push this forward.
     */
    @Nullable
    @SerializedName("assemblyNextPassiveDueSimMs")
    private Long assemblyNextPassiveDueSimMs;

    /** Matches {@link com.hypixel.hytale.server.core.prefab.event.PrefabPasteEvent} id for this assembly. */
    @Nullable
    @SerializedName("assemblyPrefabId")
    private Integer assemblyPrefabId;

    /** Player who pressed Build; used for {@link com.hexvane.aetherhaven.construction.ConstructionCompleter#finishBuild} permission. */
    @Nullable
    @SerializedName("assemblyOwnerUuid")
    private String assemblyOwnerUuid;

    /**
     * Legacy uniform split ({@code N} per axis). Superseded by {@link #assemblySectionDivisionsX} and siblings; still read
     * for in-flight saves from older versions.
     */
    @Nullable
    @SerializedName("assemblySectionDivisions")
    private Integer assemblySectionDivisions;

    @Nullable
    @SerializedName("assemblySectionDivisionsX")
    private Integer assemblySectionDivisionsX;

    @Nullable
    @SerializedName("assemblySectionDivisionsY")
    private Integer assemblySectionDivisionsY;

    @Nullable
    @SerializedName("assemblySectionDivisionsZ")
    private Integer assemblySectionDivisionsZ;

    /** Flat index {@code 0..nx·ny·nz-1} (x + y·nx + z·nx·ny) of the section currently accepting frontier placements. */
    @Nullable
    @SerializedName("assemblyActiveSectionIndex")
    private Integer assemblyActiveSectionIndex;

    /** Materials deposited at the plot sign while {@link PlotInstanceState#BLUEPRINTING}. */
    @Nullable
    @SerializedName("depositedMaterials")
    private ArrayList<MaterialRequirement> depositedMaterials;

    /** When false, villagers and tourists may visit but not buy from this player shop plot. */
    @Nullable
    @SerializedName("allowNpcShopPurchases")
    private Boolean allowNpcShopPurchases;

    /**
     * Per-category active block palette id for this plot ({@code walls} → {@code walls_blue}). Missing category means
     * prefab default.
     */
    @Nullable
    @SerializedName("blockPaletteSelections")
    private LinkedHashMap<String, String> blockPaletteSelections;

    /**
     * Set once this project has been put on a Builder's yard for the player. An order the player then removes from
     * the project board is not added again.
     */
    @Nullable
    @SerializedName("builderYardOffered")
    private Boolean builderYardOffered;

    public boolean isBuilderYardOffered() {
        return Boolean.TRUE.equals(builderYardOffered);
    }

    public void setBuilderYardOffered(boolean offered) {
        this.builderYardOffered = offered ? Boolean.TRUE : null;
    }

    /** Chosen on the plot sign. Assembly reads it to the end, so it must survive saves while the build runs. */
    @Nullable
    @SerializedName("buildAsDecoration")
    private Boolean buildAsDecoration;

    public boolean isBuildAsDecoration() {
        return Boolean.TRUE.equals(buildAsDecoration);
    }

    public void setBuildAsDecoration(boolean decoration) {
        this.buildAsDecoration = decoration ? Boolean.TRUE : null;
    }

    /**
     * The outpost this plot repairs (an {@code OutpostRecord} id), or null for every ordinary plot. Such a plot has
     * no sign: the outpost's raised standard plays the sign's part, and {@code signX/Y/Z} hold the standard's cell.
     */
    @Nullable
    @SerializedName("outpostId")
    private String outpostId;

    /**
     * Only a posted repair crew may advance this plot. Passive assembly, the Building Staff, the Builder, yard
     * builders and the Build click all leave it alone.
     */
    @Nullable
    @SerializedName("crewOnly")
    private Boolean crewOnly;

    @Nullable
    public String getOutpostId() {
        return outpostId == null || outpostId.isBlank() ? null : outpostId;
    }

    public void setOutpostId(@Nullable String id) {
        this.outpostId = id == null || id.isBlank() ? null : id;
    }

    public boolean isCrewOnly() {
        return Boolean.TRUE.equals(crewOnly);
    }

    public void setCrewOnly(boolean value) {
        this.crewOnly = value ? Boolean.TRUE : null;
    }

    /**
     * A building a player placed inside an outpost's ring (a house at a Hold), as opposed to the outpost's own fort:
     * it has a sign and goes through the ordinary plot flows, but {@link #getOutpostId()} links it to its outpost and
     * only that outpost's posted crew builds it.
     */
    @Nullable
    @SerializedName("ringBuilding")
    private Boolean ringBuilding;

    public boolean isRingBuilding() {
        return Boolean.TRUE.equals(ringBuilding);
    }

    public void setRingBuilding(boolean value) {
        this.ringBuilding = value ? Boolean.TRUE : null;
    }

    /** The outpost's own fort (its repair or a stage of it): linked to an outpost and not a ring building. */
    public boolean isOutpostFort() {
        return getOutpostId() != null && !isRingBuilding();
    }

    /**
     * A bridge waiting for its materials or being built: every block of it, fixed when the player confirmed it, and
     * what it costs. Null for every other plot.
     */
    @Nullable
    @SerializedName("bridgeSite")
    private com.hexvane.aetherhaven.bridge.BridgeSite bridgeSite;

    @Nullable
    public com.hexvane.aetherhaven.bridge.BridgeSite getBridgeSite() {
        return bridgeSite;
    }

    public void setBridgeSite(@Nullable com.hexvane.aetherhaven.bridge.BridgeSite site) {
        this.bridgeSite = site;
    }

    public PlotInstance() {}

    public PlotInstance(
        @Nonnull UUID plotId,
        @Nonnull String constructionId,
        @Nonnull PlotInstanceState state,
        @Nonnull PlotFootprintRecord footprint,
        int signX,
        int signY,
        int signZ,
        long lastStateChangeEpochMs
    ) {
        this.plotId = plotId.toString();
        this.parsedPlotId = plotId;
        this.constructionId = constructionId != null ? constructionId : "";
        this.state = state.name();
        this.minX = footprint.getMinX();
        this.minY = footprint.getMinY();
        this.minZ = footprint.getMinZ();
        this.maxX = footprint.getMaxX();
        this.maxY = footprint.getMaxY();
        this.maxZ = footprint.getMaxZ();
        this.signX = signX;
        this.signY = signY;
        this.signZ = signZ;
        this.lastStateChangeEpochMs = lastStateChangeEpochMs;
    }

    @Nonnull
    public UUID getPlotId() {
        UUID parsed = parsedPlotId;
        if (parsed == null) {
            parsed = UUID.fromString(plotId);
            parsedPlotId = parsed;
        }
        return parsed;
    }

    public void setPlotId(@Nonnull UUID id) {
        this.plotId = id.toString();
        this.parsedPlotId = id;
    }

    @Nonnull
    public String getConstructionId() {
        return constructionId != null ? constructionId : "";
    }

    public void setConstructionId(@Nonnull String id) {
        this.constructionId = id;
    }

    @Nonnull
    public PlotInstanceState getState() {
        try {
            return PlotInstanceState.valueOf(state != null ? state : PlotInstanceState.BLUEPRINTING.name());
        } catch (IllegalArgumentException e) {
            return PlotInstanceState.BLUEPRINTING;
        }
    }

    public void setState(@Nonnull PlotInstanceState s) {
        this.state = s.name();
    }

    @Nonnull
    public PlotFootprintRecord toFootprint() {
        return new PlotFootprintRecord(minX, minY, minZ, maxX, maxY, maxZ);
    }

    /** Updates logical sign position and axis-aligned footprint (e.g. building relocation). */
    public void applySignAndFootprint(int signX, int signY, int signZ, @Nonnull PlotFootprintRecord footprint) {
        this.signX = signX;
        this.signY = signY;
        this.signZ = signZ;
        this.minX = footprint.getMinX();
        this.minY = footprint.getMinY();
        this.minZ = footprint.getMinZ();
        this.maxX = footprint.getMaxX();
        this.maxY = footprint.getMaxY();
        this.maxZ = footprint.getMaxZ();
    }

    public int getSignX() {
        return signX;
    }

    public int getSignY() {
        return signY;
    }

    public int getSignZ() {
        return signZ;
    }

    public long getLastStateChangeEpochMs() {
        return lastStateChangeEpochMs;
    }

    public void setLastStateChangeEpochMs(long lastStateChangeEpochMs) {
        this.lastStateChangeEpochMs = lastStateChangeEpochMs;
    }

    public void setPrefabWorldPlacement(int anchorX, int anchorY, int anchorZ, @Nonnull Rotation yaw) {
        this.prefabAnchorX = anchorX;
        this.prefabAnchorY = anchorY;
        this.prefabAnchorZ = anchorZ;
        this.prefabYaw = yaw.name();
    }

    public boolean hasStoredPrefabWorldAnchor() {
        return prefabAnchorX != null && prefabAnchorY != null && prefabAnchorZ != null;
    }

    @Nonnull
    public Vector3i getStoredPrefabWorldAnchor() {
        if (!hasStoredPrefabWorldAnchor()) {
            throw new IllegalStateException("plot has no stored prefab anchor");
        }
        return new Vector3i(prefabAnchorX, prefabAnchorY, prefabAnchorZ);
    }

    /**
     * When registering a plot from the placement UI, the prefab yaw matches the sign block; needed so
     * {@link #resolvePrefabAnchorWorld(ConstructionDefinition)} can rotate {@code plotAnchorOffset} before the build
     * completes and stores the final anchor.
     */
    public void setPlacementPrefabYaw(@Nonnull Rotation yaw) {
        this.prefabYaw = yaw.name();
    }

    @Nonnull
    public Vector3i resolvePrefabAnchorWorld(@Nonnull ConstructionDefinition def) {
        if (prefabAnchorX != null && prefabAnchorY != null && prefabAnchorZ != null) {
            return new Vector3i(prefabAnchorX, prefabAnchorY, prefabAnchorZ);
        }
        return def.resolvePrefabAnchorWorld(new Vector3i(signX, signY, signZ), resolvePrefabYaw());
    }

    @Nonnull
    public Rotation resolvePrefabYaw() {
        if (prefabYaw == null || prefabYaw.isBlank()) {
            return Rotation.None;
        }
        try {
            return Rotation.valueOf(prefabYaw.trim());
        } catch (IllegalArgumentException e) {
            return Rotation.None;
        }
    }

    public boolean footprintIntersects(@Nonnull PlotFootprintRecord other) {
        return toFootprint().intersects(other);
    }

    /** True if this plot's AABB intersects {@code candidate} (same rule as legacy overlap). */
    public boolean intersectsFootprint(@Nonnull PlotFootprintRecord candidate) {
        return toFootprint().intersects(candidate);
    }

    /** True when this plot is complete and the block lies inside its inclusive AABB footprint. */
    public boolean containsWorldBlock(int x, int y, int z) {
        if (getState() != PlotInstanceState.COMPLETE) {
            return false;
        }
        return x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
    }

    /**
     * Slot 0 resident (legacy convenience). Prefer {@link #getHomeResidentEntityUuids()} /
     * {@link #getHomeResidentAt(int)}.
     */
    @Nullable
    public UUID getHomeResidentEntityUuid() {
        return getHomeResidentAt(0);
    }

    /** Sets slot 0 only; prefer {@link #setHomeResidentAt(int, UUID)}. */
    public void setHomeResidentEntityUuid(@Nullable UUID uuid) {
        setHomeResidentAt(0, uuid);
    }

    /** All assigned home residents in slot order (null/blank slots omitted from the returned list). */
    @Nonnull
    public List<UUID> getHomeResidentEntityUuids() {
        ensureHomeResidentListMigrated();
        if (homeResidentEntityUuids == null || homeResidentEntityUuids.isEmpty()) {
            return List.of();
        }
        List<UUID> out = new ArrayList<>(homeResidentEntityUuids.size());
        for (String raw : homeResidentEntityUuids) {
            UUID u = parseUuidOrNull(raw);
            if (u != null) {
                out.add(u);
            }
        }
        return Collections.unmodifiableList(out);
    }

    /** True when {@code entityUuid} is assigned to any home resident slot. */
    public boolean hasHomeResident(@Nonnull UUID entityUuid) {
        ensureHomeResidentListMigrated();
        if (homeResidentEntityUuids == null) {
            return false;
        }
        String want = entityUuid.toString();
        for (String raw : homeResidentEntityUuids) {
            if (raw != null && want.equalsIgnoreCase(raw.trim())) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    public UUID getHomeResidentAt(int slot) {
        if (slot < 0) {
            return null;
        }
        ensureHomeResidentListMigrated();
        if (homeResidentEntityUuids == null || slot >= homeResidentEntityUuids.size()) {
            return null;
        }
        return parseUuidOrNull(homeResidentEntityUuids.get(slot));
    }

    /**
     * Sets or clears the resident at {@code slot}. Grows the list with nulls as needed. Syncs legacy
     * {@link #homeResidentEntityUuid} to slot 0.
     */
    public void setHomeResidentAt(int slot, @Nullable UUID uuid) {
        if (slot < 0) {
            return;
        }
        ensureHomeResidentListMigrated();
        if (homeResidentEntityUuids == null) {
            homeResidentEntityUuids = new ArrayList<>();
        }
        while (homeResidentEntityUuids.size() <= slot) {
            homeResidentEntityUuids.add(null);
        }
        homeResidentEntityUuids.set(slot, uuid != null ? uuid.toString() : null);
        trimTrailingEmptyHomeResidentSlots();
        syncLegacyHomeResidentField();
    }

    /** Clears every home resident slot. */
    public void clearHomeResidents() {
        homeResidentEntityUuids = null;
        homeResidentEntityUuid = null;
    }

    /** Removes {@code entityUuid} from any slot on this plot. */
    public void clearHomeResidentUuid(@Nonnull UUID entityUuid) {
        ensureHomeResidentListMigrated();
        if (homeResidentEntityUuids == null) {
            return;
        }
        String want = entityUuid.toString();
        boolean changed = false;
        for (int i = 0; i < homeResidentEntityUuids.size(); i++) {
            String raw = homeResidentEntityUuids.get(i);
            if (raw != null && want.equalsIgnoreCase(raw.trim())) {
                homeResidentEntityUuids.set(i, null);
                changed = true;
            }
        }
        if (changed) {
            trimTrailingEmptyHomeResidentSlots();
            syncLegacyHomeResidentField();
        }
    }

    private void ensureHomeResidentListMigrated() {
        if (homeResidentEntityUuids != null && !homeResidentEntityUuids.isEmpty()) {
            return;
        }
        if (homeResidentEntityUuid != null && !homeResidentEntityUuid.isBlank()) {
            if (homeResidentEntityUuids == null) {
                homeResidentEntityUuids = new ArrayList<>(1);
            }
            homeResidentEntityUuids.clear();
            homeResidentEntityUuids.add(homeResidentEntityUuid.trim());
        }
    }

    private void trimTrailingEmptyHomeResidentSlots() {
        if (homeResidentEntityUuids == null) {
            return;
        }
        while (!homeResidentEntityUuids.isEmpty()) {
            String last = homeResidentEntityUuids.get(homeResidentEntityUuids.size() - 1);
            if (last != null && !last.isBlank()) {
                break;
            }
            homeResidentEntityUuids.remove(homeResidentEntityUuids.size() - 1);
        }
        if (homeResidentEntityUuids.isEmpty()) {
            homeResidentEntityUuids = null;
        }
    }

    private void syncLegacyHomeResidentField() {
        UUID slot0 = null;
        if (homeResidentEntityUuids != null && !homeResidentEntityUuids.isEmpty()) {
            slot0 = parseUuidOrNull(homeResidentEntityUuids.get(0));
        }
        homeResidentEntityUuid = slot0 != null ? slot0.toString() : null;
    }

    @Nullable
    private static UUID parseUuidOrNull(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(raw.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * @deprecated Prefer {@link #getAssemblyPlacedBlockCount()}. Historically the next linear index (= placed count).
     */
    @Deprecated
    public int getAssemblyBlockIndex() {
        return getAssemblyPlacedBlockCount();
    }

    @Deprecated
    public void setAssemblyBlockIndex(int index) {
        this.assemblyBlockIndex = index;
        this.assemblyPlacedIndices = null;
    }

    /** Blocks already committed during ASSEMBLING (frontier growth). */
    public int getAssemblyPlacedBlockCount() {
        if (assemblyPlacedIndices != null && !assemblyPlacedIndices.isEmpty()) {
            return assemblyPlacedIndices.size();
        }
        return assemblyBlockIndex != null ? assemblyBlockIndex : 0;
    }

    public void resetAssemblyPlacementProgress() {
        this.assemblyPlacedIndices = new ArrayList<>();
        this.assemblyBlockIndex = null;
    }

    /** Clears passive assembly clock fields when a new build starts or assembly is abandoned. */
    public void resetAssemblyPassiveTimers() {
        this.assemblyStartEpochMs = null;
        this.assemblyNextPassiveDueSimMs = null;
    }

    public void fillAssemblyPlacedSet(@Nonnull IntOpenHashSet out, int pendingSize) {
        out.clear();
        if (assemblyPlacedIndices != null && !assemblyPlacedIndices.isEmpty()) {
            for (Integer i : assemblyPlacedIndices) {
                if (i != null && i >= 0 && i < pendingSize) {
                    out.add(i.intValue());
                }
            }
            return;
        }
        int nextLinear = assemblyBlockIndex != null ? assemblyBlockIndex : 0;
        for (int i = 0; i < nextLinear && i < pendingSize; i++) {
            out.add(i);
        }
    }

    public void addAssemblyPlacedIndex(int index) {
        ArrayList<Integer> list = ensureAssemblyPlacedIndicesMutable();
        int pos = Collections.binarySearch(list, index);
        if (pos >= 0) {
            return;
        }
        list.add(-pos - 1, index);
        this.assemblyBlockIndex = null;
    }

    @Nonnull
    private ArrayList<Integer> ensureAssemblyPlacedIndicesMutable() {
        if (assemblyPlacedIndices == null) {
            assemblyPlacedIndices = new ArrayList<>();
        } else if (assemblyPlacedIndices.isEmpty()
            && assemblyBlockIndex != null
            && assemblyBlockIndex > 0) {
            for (int i = 0; i < assemblyBlockIndex; i++) {
                assemblyPlacedIndices.add(i);
            }
            assemblyBlockIndex = null;
        }
        return assemblyPlacedIndices;
    }

    public long getAssemblyStartEpochMs() {
        return assemblyStartEpochMs != null ? assemblyStartEpochMs : 0L;
    }

    public void setAssemblyStartEpochMs(long ms) {
        this.assemblyStartEpochMs = ms;
    }

    public long getAssemblyNextPassiveDueSimMs() {
        return assemblyNextPassiveDueSimMs != null ? assemblyNextPassiveDueSimMs : 0L;
    }

    public void setAssemblyNextPassiveDueSimMs(long ms) {
        this.assemblyNextPassiveDueSimMs = ms;
    }

    public int getAssemblyPrefabId() {
        return assemblyPrefabId != null ? assemblyPrefabId : 0;
    }

    public void setAssemblyPrefabId(int id) {
        this.assemblyPrefabId = id;
    }

    @Nullable
    public UUID getAssemblyOwnerUuid() {
        if (assemblyOwnerUuid == null || assemblyOwnerUuid.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(assemblyOwnerUuid.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public void setAssemblyOwnerUuid(@Nonnull UUID uuid) {
        this.assemblyOwnerUuid = uuid.toString();
    }

    @Nullable
    @Deprecated
    public Integer getAssemblySectionDivisions() {
        return assemblySectionDivisions;
    }

    /**
     * Writes per-axis division counts for an in-flight assembly. When all are {@code 1}, clears split state.
     */
    public void setAssemblySectionDivisions(int divisionsX, int divisionsY, int divisionsZ) {
        int nx = Math.max(1, divisionsX);
        int ny = Math.max(1, divisionsY);
        int nz = Math.max(1, divisionsZ);
        if (nx <= 1 && ny <= 1 && nz <= 1) {
            this.assemblySectionDivisions = null;
            this.assemblySectionDivisionsX = null;
            this.assemblySectionDivisionsY = null;
            this.assemblySectionDivisionsZ = null;
            return;
        }
        this.assemblySectionDivisions = null;
        this.assemblySectionDivisionsX = nx > 1 ? nx : null;
        this.assemblySectionDivisionsY = ny > 1 ? ny : null;
        this.assemblySectionDivisionsZ = nz > 1 ? nz : null;
    }

    /**
     * Fills {@code out[0..2]} with resolved X/Y/Z division counts (legacy uniform {@code assemblySectionDivisions}
     * when new fields are absent).
     */
    public void resolveAssemblySectionDivisions(@Nonnull int[] out) {
        if (out.length < 3) {
            throw new IllegalArgumentException("out must have length >= 3");
        }
        if (assemblySectionDivisionsX != null || assemblySectionDivisionsY != null || assemblySectionDivisionsZ != null) {
            out[0] = assemblySectionDivisionsX != null ? assemblySectionDivisionsX : 1;
            out[1] = assemblySectionDivisionsY != null ? assemblySectionDivisionsY : 1;
            out[2] = assemblySectionDivisionsZ != null ? assemblySectionDivisionsZ : 1;
            return;
        }
        if (assemblySectionDivisions != null && assemblySectionDivisions > 1) {
            int n = AssemblySectionMapper.clampAxisDivisions(assemblySectionDivisions);
            out[0] = n;
            out[1] = n;
            out[2] = n;
            return;
        }
        out[0] = 1;
        out[1] = 1;
        out[2] = 1;
    }

    public boolean hasAssemblySectionSplit() {
        int[] d = new int[3];
        resolveAssemblySectionDivisions(d);
        return d[0] > 1 || d[1] > 1 || d[2] > 1;
    }

    public int getAssemblyActiveSectionIndex() {
        return assemblyActiveSectionIndex != null ? assemblyActiveSectionIndex : 0;
    }

    public void setAssemblyActiveSectionIndex(@Nullable Integer flatIndex) {
        this.assemblyActiveSectionIndex = flatIndex;
    }

    /** Clears persisted assembly fields when leaving ASSEMBLING. */
    public void clearAssemblyPersistence() {
        this.assemblyBlockIndex = null;
        this.assemblyPlacedIndices = null;
        this.assemblyStartEpochMs = null;
        this.assemblyNextPassiveDueSimMs = null;
        this.assemblyPrefabId = null;
        this.assemblyOwnerUuid = null;
        this.assemblySectionDivisions = null;
        this.assemblySectionDivisionsX = null;
        this.assemblySectionDivisionsY = null;
        this.assemblySectionDivisionsZ = null;
        this.assemblyActiveSectionIndex = null;
    }

    @Nonnull
    public List<MaterialRequirement> getDepositedMaterials() {
        if (depositedMaterials == null || depositedMaterials.isEmpty()) {
            return List.of();
        }
        return Collections.unmodifiableList(depositedMaterials);
    }

    public void setDepositedMaterials(@Nonnull List<MaterialRequirement> materials) {
        if (materials.isEmpty()) {
            this.depositedMaterials = null;
        } else {
            this.depositedMaterials = new ArrayList<>(materials);
        }
    }

    /** True when villagers and tourists may purchase listings on this player shop plot. */
    public boolean isAllowNpcShopPurchases() {
        return allowNpcShopPurchases == null || allowNpcShopPurchases;
    }

    public void setAllowNpcShopPurchases(boolean allowNpcShopPurchases) {
        this.allowNpcShopPurchases = allowNpcShopPurchases;
    }

    @Nonnull
    public Map<String, String> getBlockPaletteSelections() {
        if (blockPaletteSelections == null || blockPaletteSelections.isEmpty()) {
            return Map.of();
        }
        return Collections.unmodifiableMap(new LinkedHashMap<>(blockPaletteSelections));
    }

    @Nullable
    public String getBlockPaletteSelection(@Nonnull String category) {
        if (blockPaletteSelections == null) {
            return null;
        }
        String v = blockPaletteSelections.get(category.trim());
        return v != null && !v.isBlank() ? v.trim() : null;
    }

    public void setBlockPaletteSelection(@Nonnull String category, @Nullable String paletteId) {
        String cat = category.trim();
        if (cat.isEmpty()) {
            return;
        }
        if (paletteId == null || paletteId.isBlank()) {
            if (blockPaletteSelections != null) {
                blockPaletteSelections.remove(cat);
                if (blockPaletteSelections.isEmpty()) {
                    blockPaletteSelections = null;
                }
            }
            return;
        }
        if (blockPaletteSelections == null) {
            blockPaletteSelections = new LinkedHashMap<>();
        }
        blockPaletteSelections.put(cat, paletteId.trim());
    }

    public void clearBlockPaletteSelections() {
        blockPaletteSelections = null;
    }
}
