package com.hexvane.aetherhaven.placement;

import com.hypixel.hytale.component.Ref;
import org.joml.Vector3i;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Server-side state while a player is positioning a plot (preview + UI). */
public final class PlotPlacementSession {
    @Nonnull
    private final World world;

    @Nonnull
    private Vector3i anchor;

    /** 0 = Rotation.None, 1 = Ninety, … */
    private int rotationSteps;

    @Nonnull
    private String constructionId;

    /** When non-null, placement commits relocate this existing plot instead of consuming a token / new plot id. */
    @Nullable
    private UUID movePlotId;

    /** When true, a successful move commit consumes a move plot token from inventory. */
    private boolean moveViaToken;

    @Nonnull
    private final List<Ref<EntityStore>> previewEntityRefs = new ArrayList<>();

    /**
     * World-space point the birds-eye rig looks at when first enabled (footprint center or anchor).
     * Not updated when the preview moves — only captured once per birds-eye session.
     */
    private boolean birdsEyeSnapshotValid;
    private double birdsEyeSnapshotX;
    private double birdsEyeSnapshotY;
    private double birdsEyeSnapshotZ;

    /** Extra pan in world space (blocks), on top of the snapshot. */
    private double birdsEyePanX;
    private double birdsEyePanZ;

    @Nullable
    private String clientPrefabPreviewPathKey;
    private int clientPrefabPreviewRotationSteps = -1;
    @Nullable
    private PlotPlacementClientPrefabPreview.Payload clientPrefabPreviewPayload;

    @Nonnull
    private final Set<UUID> spectatorPreviewActive = new HashSet<>();

    @Nullable
    private String lastSpectatorPreviewConstructionId;
    private int lastSpectatorPreviewRotationSteps = -1;
    @Nullable
    private Vector3i lastSpectatorPreviewOriginFloored;

    /** How a key-driven session (started from the staff) moves the building. */
    public enum ControlMode {
        /** The player stands still; the nudge keys move the building relative to where they look. */
        MOVE,
        /** The player walks freely; Back brings the building to them. */
        WALK,
        /** The player stands still under a top-down camera; the nudge keys move the building on the map's axes. */
        OVERHEAD
    }

    /** Started from the Plot Placement Staff and driven by keys, with no page. False for the page flows. */
    private boolean keyControlled;
    @Nonnull
    private ControlMode controlMode = ControlMode.MOVE;
    /** The overhead camera's distance from the building, in blocks. */
    private float overheadDistance = PlotPlacementCameraUtil.DEFAULT_DISTANCE;
    /** Index into {@link PlotPlacementCameraUtil#OVERHEAD_PITCHES}: straight down, then tilted views. */
    private int overheadAngle;
    /** The mode to return to when the overhead camera is left. */
    @Nonnull
    private ControlMode modeBeforeOverhead = ControlMode.MOVE;
    /** Moving an existing building: the first Confirm arms, the second moves. */
    private boolean confirmArmed;
    /** Why the building cannot go here, from the last preview check; null when it can. */
    @Nullable
    private String validationError;
    /** The last refusal from a Confirm, shown until the building is moved or changed. */
    @Nullable
    private String commitError;
    /** Bumped whenever anything the window shows changes. */
    private int revision;

    // Client preview state (what the placing player's client is showing), formerly kept by the placement page.
    private boolean clientPreviewActive;
    @Nullable
    private String lastPreviewConstructionId;
    private int lastPreviewRotationSteps = -1;
    @Nullable
    private Vector3i lastPreviewOriginFloored;

    public PlotPlacementSession(@Nonnull World world, @Nonnull Vector3i anchor, int rotationSteps, @Nonnull String constructionId) {
        this(world, anchor, rotationSteps, constructionId, null);
    }

    private PlotPlacementSession(
        @Nonnull World world,
        @Nonnull Vector3i anchor,
        int rotationSteps,
        @Nonnull String constructionId,
        @Nullable UUID movePlotId
    ) {
        this.world = world;
        this.anchor = new Vector3i(anchor);
        this.rotationSteps = rotationSteps;
        this.constructionId = constructionId;
        this.movePlotId = movePlotId;
    }

    /**
     * Relocate preview: {@code previewSignAnchor} is the session pose that reproduces the stored building height
     * (inverse of prefab placement), not the terrain-snapped plot sign cell.
     */
    @Nonnull
    public static PlotPlacementSession forRelocatingPlot(
        @Nonnull World world,
        @Nonnull Vector3i previewSignAnchor,
        int rotationSteps,
        @Nonnull String constructionId,
        @Nonnull UUID plotIdBeingMoved
    ) {
        return new PlotPlacementSession(world, previewSignAnchor, rotationSteps, constructionId, plotIdBeingMoved);
    }

    public static int rotationStepsFromPrefabYaw(@Nonnull Rotation yaw) {
        return switch (yaw) {
            case Ninety -> 1;
            case OneEighty -> 2;
            case TwoSeventy -> 3;
            default -> 0;
        };
    }

    public boolean isMoveMode() {
        return movePlotId != null;
    }

    @Nullable
    public UUID getMovePlotId() {
        return movePlotId;
    }

    public void setMovePlotId(@Nullable UUID movePlotId) {
        this.movePlotId = movePlotId;
    }

    public boolean isMoveViaToken() {
        return moveViaToken;
    }

    public void setMoveViaToken(boolean moveViaToken) {
        this.moveViaToken = moveViaToken;
    }

    @Nonnull
    public World getWorld() {
        return world;
    }

    @Nonnull
    public Vector3i getAnchor() {
        return new Vector3i(anchor);
    }

    public void setAnchor(@Nonnull Vector3i anchor) {
        this.anchor = new Vector3i(anchor);
        touch();
    }

    public int getRotationSteps() {
        return rotationSteps;
    }

    public void setRotationSteps(int rotationSteps) {
        this.rotationSteps = (rotationSteps % 4 + 4) % 4;
        touch();
    }

    public void rotateClockwise90() {
        setRotationSteps(rotationSteps + 1);
    }

    @Nonnull
    public Rotation getPrefabYaw() {
        return switch (rotationSteps) {
            case 1 -> Rotation.Ninety;
            case 2 -> Rotation.OneEighty;
            case 3 -> Rotation.TwoSeventy;
            default -> Rotation.None;
        };
    }

    @Nonnull
    public String getConstructionId() {
        return constructionId;
    }

    public void setConstructionId(@Nonnull String constructionId) {
        this.constructionId = constructionId;
        touch();
    }

    @Nonnull
    public List<Ref<EntityStore>> getPreviewEntityRefs() {
        return previewEntityRefs;
    }

    public void nudge(int dx, int dy, int dz) {
        anchor = new Vector3i(anchor).add(dx, dy, dz);
        touch();
    }

    public void clearBirdsEyeSnapshot() {
        this.birdsEyeSnapshotValid = false;
    }

    public void setBirdsEyeSnapshot(double x, double y, double z) {
        this.birdsEyeSnapshotX = x;
        this.birdsEyeSnapshotY = y;
        this.birdsEyeSnapshotZ = z;
        this.birdsEyeSnapshotValid = true;
    }

    public boolean hasBirdsEyeSnapshot() {
        return birdsEyeSnapshotValid;
    }

    public double getBirdsEyeSnapshotX() {
        return birdsEyeSnapshotX;
    }

    public double getBirdsEyeSnapshotY() {
        return birdsEyeSnapshotY;
    }

    public double getBirdsEyeSnapshotZ() {
        return birdsEyeSnapshotZ;
    }

    public void resetBirdsEyePan() {
        this.birdsEyePanX = 0.0;
        this.birdsEyePanZ = 0.0;
    }

    public void addBirdsEyePan(double dx, double dz) {
        this.birdsEyePanX += dx;
        this.birdsEyePanZ += dz;
    }

    public double getBirdsEyePanX() {
        return birdsEyePanX;
    }

    public double getBirdsEyePanZ() {
        return birdsEyePanZ;
    }

    @Nullable
    public PlotPlacementClientPrefabPreview.Payload getClientPrefabPreviewPayload() {
        return clientPrefabPreviewPayload;
    }

    @Nullable
    public String getClientPrefabPreviewPathKey() {
        return clientPrefabPreviewPathKey;
    }

    public int getClientPrefabPreviewRotationSteps() {
        return clientPrefabPreviewRotationSteps;
    }

    public void setClientPrefabPreviewCache(
        @Nonnull String prefabPathKey,
        int rotationSteps,
        @Nonnull PlotPlacementClientPrefabPreview.Payload payload
    ) {
        this.clientPrefabPreviewPathKey = prefabPathKey;
        this.clientPrefabPreviewRotationSteps = (rotationSteps % 4 + 4) % 4;
        this.clientPrefabPreviewPayload = payload;
    }

    public void clearClientPrefabPreviewCache() {
        this.clientPrefabPreviewPathKey = null;
        this.clientPrefabPreviewRotationSteps = -1;
        this.clientPrefabPreviewPayload = null;
    }

    public boolean isKeyControlled() {
        return keyControlled;
    }

    public void setKeyControlled(boolean keyControlled) {
        this.keyControlled = keyControlled;
    }

    @Nonnull
    public ControlMode getControlMode() {
        return controlMode;
    }

    public void setControlMode(@Nonnull ControlMode controlMode) {
        this.controlMode = controlMode;
        touch();
    }

    public float getOverheadDistance() {
        return overheadDistance;
    }

    public void setOverheadDistance(float overheadDistance) {
        this.overheadDistance = Math.max(PlotPlacementCameraUtil.MIN_DISTANCE, Math.min(PlotPlacementCameraUtil.MAX_DISTANCE, overheadDistance));
        touch();
    }

    public int getOverheadAngle() {
        return overheadAngle;
    }

    public void setOverheadAngle(int overheadAngle) {
        this.overheadAngle = overheadAngle;
        touch();
    }

    @Nonnull
    public ControlMode getModeBeforeOverhead() {
        return modeBeforeOverhead;
    }

    public void setModeBeforeOverhead(@Nonnull ControlMode modeBeforeOverhead) {
        this.modeBeforeOverhead = modeBeforeOverhead;
    }

    public boolean isConfirmArmed() {
        return confirmArmed;
    }

    public void setConfirmArmed(boolean confirmArmed) {
        if (this.confirmArmed != confirmArmed) {
            this.confirmArmed = confirmArmed;
            touch();
        }
    }

    @Nullable
    public String getValidationError() {
        return validationError;
    }

    public void setValidationError(@Nullable String validationError) {
        if (!java.util.Objects.equals(this.validationError, validationError)) {
            this.validationError = validationError;
            touch();
        }
    }

    @Nullable
    public String getCommitError() {
        return commitError;
    }

    public void setCommitError(@Nullable String commitError) {
        if (!java.util.Objects.equals(this.commitError, commitError)) {
            this.commitError = commitError;
            touch();
        }
    }

    public int getRevision() {
        return revision;
    }

    /** Marks the window as out of date. */
    public void touch() {
        revision++;
    }

    public boolean isClientPreviewActive() {
        return clientPreviewActive;
    }

    @Nullable
    public String getLastPreviewConstructionId() {
        return lastPreviewConstructionId;
    }

    public int getLastPreviewRotationSteps() {
        return lastPreviewRotationSteps;
    }

    @Nullable
    public Vector3i getLastPreviewOriginFloored() {
        return lastPreviewOriginFloored;
    }

    public void markClientPreviewShown(@Nonnull String constructionId, int rotationSteps, @Nonnull Vector3i originFloored) {
        clientPreviewActive = true;
        lastPreviewConstructionId = constructionId;
        lastPreviewRotationSteps = rotationSteps;
        lastPreviewOriginFloored = new Vector3i(originFloored);
    }

    public void setLastPreviewOriginFloored(@Nonnull Vector3i originFloored) {
        lastPreviewOriginFloored = new Vector3i(originFloored);
    }

    public void markClientPreviewHidden() {
        clientPreviewActive = false;
        lastPreviewConstructionId = null;
        lastPreviewRotationSteps = -1;
        lastPreviewOriginFloored = null;
    }

    @Nonnull
    public Set<UUID> getSpectatorPreviewActive() {
        return spectatorPreviewActive;
    }

    public boolean hasSpectatorPreviewActive() {
        return !spectatorPreviewActive.isEmpty();
    }

    @Nullable
    public String getLastSpectatorPreviewConstructionId() {
        return lastSpectatorPreviewConstructionId;
    }

    public int getLastSpectatorPreviewRotationSteps() {
        return lastSpectatorPreviewRotationSteps;
    }

    @Nullable
    public Vector3i getLastSpectatorPreviewOriginFloored() {
        return lastSpectatorPreviewOriginFloored != null ? new Vector3i(lastSpectatorPreviewOriginFloored) : null;
    }

    public void setLastSpectatorPreviewState(
        @Nonnull String constructionId,
        int rotationSteps,
        @Nonnull Vector3i originFloored
    ) {
        this.lastSpectatorPreviewConstructionId = constructionId;
        this.lastSpectatorPreviewRotationSteps = rotationSteps;
        this.lastSpectatorPreviewOriginFloored = new Vector3i(originFloored);
    }

    public void clearSpectatorPreviewState() {
        spectatorPreviewActive.clear();
        lastSpectatorPreviewConstructionId = null;
        lastSpectatorPreviewRotationSteps = -1;
        lastSpectatorPreviewOriginFloored = null;
    }
}
