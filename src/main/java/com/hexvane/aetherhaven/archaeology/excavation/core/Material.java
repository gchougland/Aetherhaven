package com.hexvane.aetherhaven.archaeology.excavation.core;

/** One layer of a dig column. Each is a real block in the pit; the world side maps them to block ids. */
public enum Material {
    /** Loose dark earth. Every tool takes it. */
    LOAM,
    /** Packed red clay. Every tool takes it. */
    CLAY,
    /** Earth bound with roots. Too tough for the brush; the trowel takes it one layer at a time. */
    ROOTS,
    /** The cracked crust over a find. Only the brush takes it off safely. */
    CRUST,
    /** A find cell with its crust gone. One more brush stroke finishes it. */
    ENCRUSTED;

    /** True for the layers a brush can take. */
    public boolean brushable() {
        return this != ROOTS;
    }
}
