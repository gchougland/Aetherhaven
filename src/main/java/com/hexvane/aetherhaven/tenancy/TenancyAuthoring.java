package com.hexvane.aetherhaven.tenancy;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.plotcreator.CoreBuildingSpecialties;
import com.hexvane.aetherhaven.plotcreator.PlotCreatorDraft;
import com.hexvane.aetherhaven.plotcreator.PlotCreatorPoiDraft;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The shops-for-rent step of the Plot Creator and the Building Editor (design A.4, stage A1 and A2). A building whose
 * audited equipment ({@code core_building_specialties.json}) includes the Shop Sign is a rentable shop. The audit
 * already makes both tools guide the author to each block, grant it if they lack it, record where it stands and refuse
 * to save without it. This class adds what the lease needs on top: it writes the {@code tenancy} block and the safe's
 * position from those recorded blocks, and refuses a save that could not be let.
 *
 * <p>Interior and strongroom bounds (for the tenant's decorating, stage A3) are not drawn yet.
 */
public final class TenancyAuthoring {
    public static final String ERROR = "tenancyRequired";
    private static final List<String> FIXTURES = List.of(
        TenancyConstants.SPOT_ID, TenancyConstants.COUNTER_ID, TenancyConstants.SHELF_ID, TenancyConstants.STAND_ID);

    private TenancyAuthoring() {}

    /** True when this draft is for a building that is let from a Shop Sign. */
    public static boolean isRentable(@Nonnull PlotCreatorDraft draft, @Nullable AetherhavenPlugin plugin) {
        return CoreBuildingSpecialties.required(draft, plugin).contains(TenancyConstants.SIGN_ID);
    }

    @Nullable
    private static PlotCreatorPoiDraft recorded(@Nonnull PlotCreatorDraft draft, @Nonnull String block) {
        for (PlotCreatorPoiDraft poi : draft.getPois()) {
            if (CoreBuildingSpecialties.matches(poi, block)) {
                return poi;
            }
        }
        return null;
    }

    @Nullable
    private static int[] at(@Nullable PlotCreatorPoiDraft poi) {
        return poi == null ? null : new int[] {poi.getLocalX(), poi.getLocalY(), poi.getLocalZ()};
    }

    /** Displays the building ships with (zero for an empty floor); recorded only as information. */
    private static int displays(@Nonnull PlotCreatorDraft draft) {
        int n = 0;
        for (PlotCreatorPoiDraft poi : draft.getPois()) {
            for (String f : FIXTURES) {
                if (CoreBuildingSpecialties.matches(poi, f)) {
                    n++;
                }
            }
        }
        return n;
    }

    /**
     * The save barrier for both writers: a rentable shop needs its sign, its safe and its Stock Chest recorded.
     * Displays are no longer required: tenants craft and place their own, so a shop may ship with an empty floor.
     */
    @Nullable
    public static String validationError(@Nonnull PlotCreatorDraft draft, @Nullable AetherhavenPlugin plugin) {
        if (!isRentable(draft, plugin)) {
            return null;
        }
        if (recorded(draft, TenancyConstants.SIGN_ID) == null || recorded(draft, TenancyConstants.SAFE_ID) == null
            || recorded(draft, TenancyConstants.STOCK_CHEST_ID) == null) {
            return ERROR;
        }
        return null;
    }

    /**
     * Writes the {@code tenancy} block and {@code shopSafeLocalPos} into a building JSON root from the recorded blocks.
     * Leaves a non-rentable building's root alone, so nothing an older community building holds is overwritten.
     */
    public static void write(@Nonnull Map<String, Object> root, @Nonnull PlotCreatorDraft draft, @Nullable AetherhavenPlugin plugin) {
        int[] safe = at(recorded(draft, TenancyConstants.SAFE_ID));
        if (safe != null) {
            draft.setShopSafeLocalPos(safe);
            root.put("shopSafeLocalPos", list(safe));
        }
        if (!isRentable(draft, plugin)) {
            int[] chest = at(recorded(draft, TenancyConstants.STOCK_CHEST_ID));
            if (chest != null) {
                root.put("stockChestLocalPos", list(chest));
            }
            return;
        }
        Map<String, Object> tenancy = new LinkedHashMap<>();
        tenancy.put("kind", TenancyDefinition.KIND_SHOP);
        tenancy.put("signLocalPos", list(at(recorded(draft, TenancyConstants.SIGN_ID))));
        int[] chest = at(recorded(draft, TenancyConstants.STOCK_CHEST_ID));
        if (chest != null) {
            tenancy.put("stockChestLocalPos", list(chest));
        }
        int[] door = at(recorded(draft, TenancyConstants.STRONGROOM_DOOR_ID));
        if (door != null) {
            tenancy.put("strongroomDoorLocalPos", list(door));
        }
        tenancy.put("displayCount", displays(draft));
        root.put("tenancy", tenancy);

    }

    @Nullable
    private static List<Integer> list(@Nullable int[] p) {
        return p == null ? null : List.of(p[0], p[1], p[2]);
    }
}
