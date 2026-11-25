package com.hexvane.aetherhaven.stables;

import com.hexvane.aetherhaven.construction.ConstructionDefinition;
import com.hexvane.aetherhaven.construction.PrefabLocalOffset;
import com.hexvane.aetherhaven.construction.PrefabYaw;
import com.hexvane.aetherhaven.poi.BuildingPoisDefinition;
import com.hexvane.aetherhaven.town.PlotInstance;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * Where a bought horse appears: the Stables' authored paddock spot. Plot Creator and Building Editor record it as an
 * important spot tagged {@link #TAG}, in the prefab's own coordinates (the cell the horse stands in) with the way the
 * horse faces. A Stables saved before the spot existed has none, and keeps the old constant spot
 * ({@link StablesPolicy#PADDOCK_LOCAL_X}...), so older community Stables still sell horses.
 */
public final class StablesPaddock {
    /** Tag of the important spot. Not a work, visit or pen spot, so no villager or herd animal is sent to it. */
    public static final String TAG = "HORSE_PADDOCK";

    /** The spot itself: a horse stands in this cell, facing {@link #yawDegrees}. */
    public record Spot(int x, int y, int z, float yawDegrees, boolean authored) {}

    private StablesPaddock() {}

    /** The building's authored paddock spot row, or null when it marks none. */
    @Nullable
    public static BuildingPoisDefinition.PoiRow marker(@Nullable ConstructionDefinition definition) {
        if (definition == null) {
            return null;
        }
        for (BuildingPoisDefinition.PoiRow row : definition.getPois()) {
            if (row != null && row.getTags().contains(TAG)) {
                return row;
            }
        }
        return null;
    }

    /** The authored spot, or the old constant spot (facing south) for a Stables saved without one. */
    @Nonnull
    public static Spot spot(@Nullable ConstructionDefinition definition) {
        BuildingPoisDefinition.PoiRow row = marker(definition);
        if (row == null) {
            return new Spot(StablesPolicy.PADDOCK_LOCAL_X, StablesPolicy.PADDOCK_LOCAL_Y, StablesPolicy.PADDOCK_LOCAL_Z, 0f, false);
        }
        Float yaw = row.getInteractionTargetYawDegrees();
        return new Spot(row.getLocalX(), row.getLocalY(), row.getLocalZ(), yaw == null ? 0f : yaw, true);
    }

    /** The cell the horse stands in, in the world, turned with the building; null before the plot is built. */
    @Nullable
    public static Vector3i worldCell(@Nonnull Spot spot, @Nonnull PlotInstance plot) {
        if (!plot.hasStoredPrefabWorldAnchor()) {
            return null;
        }
        return plot.getStoredPrefabWorldAnchor().add(PrefabLocalOffset.rotate(plot.resolvePrefabYaw(), spot.x(), spot.y(), spot.z()));
    }

    /** The horse's world yaw in radians: the authored facing turned with the building, as barn pens do. */
    public static float worldYawRadians(@Nonnull Spot spot, @Nonnull PlotInstance plot) {
        return PrefabYaw.worldFromPrefabLocal(plot.resolvePrefabYaw(), (float) Math.toRadians(spot.yawDegrees()));
    }
}
