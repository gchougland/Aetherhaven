package com.hexvane.aetherhaven.construction.assembly;

import com.hexvane.aetherhaven.AetherhavenConstants;
import javax.annotation.Nullable;

/**
 * Tiered building staff items: larger assembly brush ({@linkplain #assemblyBrushChebyshevRadius Chebyshev radius})
 * for higher material tiers without changing wand reach ({@code InteractionConfig.UseDistance} in item JSON).
 */
public final class BuildingStaffTiers {
    public static final String STAFF_ITEM_ID_IRON = "Aetherhaven_Building_Staff_Iron";
    public static final String STAFF_ITEM_ID_THORIUM = "Aetherhaven_Building_Staff_Thorium";
    public static final String STAFF_ITEM_ID_COBALT = "Aetherhaven_Building_Staff_Cobalt";
    public static final String STAFF_ITEM_ID_ADAMANTITE = "Aetherhaven_Building_Staff_Adamantite";

    /** Mana spent per assembly block placed with the building staff (secondary channel). */
    public static final float MANA_COST_PER_BLOCK = 1f;

    /** After this long without holding secondary, held-staff mana regen increases further. */
    public static final long IDLE_MANA_REGEN_DELAY_NS = 1_000_000_000L;

    private BuildingStaffTiers() {}

    public static boolean isBuildingStaff(@Nullable String itemId) {
        if (itemId == null || itemId.isEmpty()) {
            return false;
        }
        return AetherhavenConstants.BUILDING_STAFF_ITEM_ID.equals(itemId)
            || "Aetherhaven_Workplace_Tool".equals(itemId) // Hidden alias for early 4.0 test saves.
            || STAFF_ITEM_ID_IRON.equals(itemId)
            || STAFF_ITEM_ID_THORIUM.equals(itemId)
            || STAFF_ITEM_ID_COBALT.equals(itemId)
            || STAFF_ITEM_ID_ADAMANTITE.equals(itemId);
    }

    /**
     * Radius for {@link PlotAssemblyService#frontierPlacementIndicesNearChebyshev}: 1 ⇒ 3×3×3, 2 ⇒ 5×5×5, etc.
     */
    public static int assemblyBrushChebyshevRadius(@Nullable String itemId) {
        if (itemId == null || itemId.isEmpty()) {
            return AetherhavenConstants.BUILDING_STAFF_ASSEMBLY_BRUSH_CHEBYSHEV_RADIUS_DEFAULT;
        }
        if (AetherhavenConstants.BUILDING_STAFF_ITEM_ID.equals(itemId)) {
            return 1;
        }
        if (STAFF_ITEM_ID_IRON.equals(itemId)) {
            return 2;
        }
        if (STAFF_ITEM_ID_THORIUM.equals(itemId)) {
            return 3;
        }
        if (STAFF_ITEM_ID_COBALT.equals(itemId)) {
            return 4;
        }
        if (STAFF_ITEM_ID_ADAMANTITE.equals(itemId)) {
            return 5;
        }
        return AetherhavenConstants.BUILDING_STAFF_ASSEMBLY_BRUSH_CHEBYSHEV_RADIUS_DEFAULT;
    }

    /**
     * Additive max {@code Mana} while the staff is held, applied by {@link BuildingStaffMana#apply}. On top of the
     * player's own 100 (vanilla {@code Mana} since 0.7), so each tier keeps its old total of 150/250/400/600/900.
     * Keep lang strings in sync.
     */
    public static int heldMaxManaBonus(@Nullable String itemId) {
        if (itemId == null || itemId.isEmpty()) {
            return 0;
        }
        if (AetherhavenConstants.BUILDING_STAFF_ITEM_ID.equals(itemId)) {
            return 50;
        }
        if (STAFF_ITEM_ID_IRON.equals(itemId)) {
            return 150;
        }
        if (STAFF_ITEM_ID_THORIUM.equals(itemId)) {
            return 300;
        }
        if (STAFF_ITEM_ID_COBALT.equals(itemId)) {
            return 500;
        }
        if (STAFF_ITEM_ID_ADAMANTITE.equals(itemId)) {
            return 800;
        }
        return 0;
    }

    /**
     * Bonus {@code Mana} regen per second while this staff is in the main hand and secondary has been idle for
     * {@link #IDLE_MANA_REGEN_DELAY_NS}, added on top of vanilla regen (1 per 0.3 s, always on since 0.7). Each tier is its
     * old total (30/48/60/90/120 per second) minus the vanilla rate, rounded.
     */
    public static float heldManaRegenPerSecond(@Nullable String itemId) {
        if (itemId == null || itemId.isEmpty()) {
            return 0f;
        }
        if (AetherhavenConstants.BUILDING_STAFF_ITEM_ID.equals(itemId)) {
            return 27f;
        }
        if (STAFF_ITEM_ID_IRON.equals(itemId)) {
            return 45f;
        }
        if (STAFF_ITEM_ID_THORIUM.equals(itemId)) {
            return 57f;
        }
        if (STAFF_ITEM_ID_COBALT.equals(itemId)) {
            return 87f;
        }
        if (STAFF_ITEM_ID_ADAMANTITE.equals(itemId)) {
            return 117f;
        }
        return 0f;
    }
}
