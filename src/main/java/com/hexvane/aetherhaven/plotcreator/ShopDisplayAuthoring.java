package com.hexvane.aetherhaven.plotcreator;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.shopdisplay.NpcShopStock;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Villager-run shops are authored with displays, not configured plates: the shop type's stock list says how many of
 * each display the building needs, both writers require exactly those, and each display gets its table when the
 * building is finished. An edited building that still sells from plates keeps the old plate step.
 */
public final class ShopDisplayAuthoring {
    private ShopDisplayAuthoring() {}

    /** The stock list this draft is authored against, or null when it is not a villager-run shop with displays. */
    @Nullable
    public static NpcShopStock.Entry stockFor(@Nonnull PlotCreatorDraft draft, @Nullable AetherhavenPlugin plugin) {
        if (draft.isDecorationOnly() || draft.isFestivalMode() || draft.isPropMode() || draft.isWallMode()
            || draft.hasLegacyShopPlates()
            // A rentable shop's tenant stocks its displays.
            || CoreBuildingSpecialties.audited(draft, plugin).containsKey(com.hexvane.aetherhaven.tenancy.TenancyConstants.SIGN_ID)) {
            return null;
        }
        Set<String> ids = new LinkedHashSet<>();
        ids.add(draft.getConstructionId());
        ids.add(draft.getEditingConstructionId());
        ids.addAll(draft.getCountsAsConstructionIds());
        ids.remove(null);
        return NpcShopStock.forConstructions(plugin, ids);
    }

    /** How many of each display block the draft must place; empty when it is not authored with displays. */
    @Nonnull
    public static Map<String, Integer> requiredDisplays(@Nonnull PlotCreatorDraft draft, @Nullable AetherhavenPlugin plugin) {
        NpcShopStock.Entry stock = stockFor(draft, plugin);
        return stock == null ? Map.of() : new LinkedHashMap<>(stock.counts());
    }

    /** True for a display block some shop type's stock list asks for. */
    public static boolean isShopDisplay(@Nullable String block) {
        if (block == null) {
            return false;
        }
        for (NpcShopStock.Entry e : NpcShopStock.all().values()) {
            if (e.counts().containsKey(block)) {
                return true;
            }
        }
        return false;
    }
}
