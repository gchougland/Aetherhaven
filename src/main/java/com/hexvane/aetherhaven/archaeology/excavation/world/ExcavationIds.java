package com.hexvane.aetherhaven.archaeology.excavation.world;

import com.hexvane.aetherhaven.archaeology.excavation.core.PitWorld;
import com.hexvane.aetherhaven.archaeology.excavation.core.Slot;
import com.hexvane.aetherhaven.archaeology.excavation.core.Tool;
import java.util.Set;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Block and item ids of the excavation. The board itself never names an id. */
public final class ExcavationIds {
    public static final String LOAM = "Aetherhaven_Strata_Loam";
    public static final String CLAY = "Aetherhaven_Strata_Clay";
    public static final String ROOTS = "Aetherhaven_Strata_Roots";
    public static final String CRUST = "Aetherhaven_Strata_Crust";
    public static final String BED = "Aetherhaven_Strata_Bed";
    public static final String ENCRUSTED = "Aetherhaven_Find_Encrusted";
    public static final String FIND = "Aetherhaven_Find_Uncovered";
    public static final String PENNANT_EMBER = "Aetherhaven_Dig_Pennant_Ember";
    public static final String PENNANT_BRICK = "Aetherhaven_Dig_Pennant_Brick";
    public static final String PENNANT_RUST = "Aetherhaven_Dig_Pennant_Rust";
    public static final String PENNANT_SLATE = "Aetherhaven_Dig_Pennant_Slate";

    public static final String BRUSH_ITEM = "Aetherhaven_Dig_Brush";
    public static final String ROD_ITEM = "Aetherhaven_Sounding_Rod";
    public static final String TROWEL_ITEM = "Aetherhaven_Trowel";

    /** The pit's own sounds: each tool, a find coming free, and the scratch when a find is damaged. */
    public static final String SOUND_BRUSH = "Aetherhaven_Dig_Brush_Stroke";
    public static final String SOUND_TROWEL = "Aetherhaven_Dig_Trowel_Cut";
    public static final String SOUND_ROD = "Aetherhaven_Dig_Rod_Push";
    public static final String SOUND_FIND_FREE = "Aetherhaven_Dig_Find_Free";
    public static final String SOUND_SCRATCH = "Aetherhaven_Dig_Scratch";

    /** Every block that only ever stands in a pit. None can be broken, picked up or built against by ordinary means. */
    public static final Set<String> PIT_BLOCKS = Set.of(
        LOAM, CLAY, ROOTS, CRUST, BED, ENCRUSTED, FIND, PENNANT_EMBER, PENNANT_BRICK, PENNANT_RUST, PENNANT_SLATE);

    private ExcavationIds() {}

    @Nonnull
    public static String key(@Nonnull Slot slot) {
        return switch (slot) {
            case AIR -> PitWorld.EMPTY;
            case LOAM -> LOAM;
            case CLAY -> CLAY;
            case ROOTS -> ROOTS;
            case CRUST -> CRUST;
            case ENCRUSTED -> ENCRUSTED;
            case BED -> BED;
            case FIND -> FIND;
            case PENNANT_EMBER -> PENNANT_EMBER;
            case PENNANT_BRICK -> PENNANT_BRICK;
            case PENNANT_RUST -> PENNANT_RUST;
            case PENNANT_SLATE -> PENNANT_SLATE;
        };
    }

    public static boolean isPitBlock(@Nullable String key) {
        return key != null && PIT_BLOCKS.contains(key);
    }

    /** The excavation tool an item is, or null. */
    @Nullable
    public static Tool tool(@Nullable String itemId) {
        if (itemId == null) {
            return null;
        }
        return switch (itemId) {
            case BRUSH_ITEM -> Tool.BRUSH;
            case TROWEL_ITEM -> Tool.TROWEL;
            case ROD_ITEM -> Tool.ROD;
            default -> null;
        };
    }
}
