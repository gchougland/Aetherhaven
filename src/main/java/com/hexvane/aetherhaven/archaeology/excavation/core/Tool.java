package com.hexvane.aetherhaven.archaeology.excavation.core;

/** What a player can work a dig column with. */
public enum Tool {
    /** One layer, never harms a find, costs one Patience. Cannot cut roots. */
    BRUSH,
    /** Up to two layers for one Patience. Going through crust scratches the find. */
    TROWEL,
    /** Reads how near the find is. Costs a probe charge, never Patience. */
    ROD
}
