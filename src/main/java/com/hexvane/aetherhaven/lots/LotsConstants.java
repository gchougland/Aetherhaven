package com.hexvane.aetherhaven.lots;

/** Ids shared by the Deeded lots feature. */
public final class LotsConstants {
    /** The Lot Sign item and block. */
    public static final String LOT_SIGN_ITEM_ID = "Aetherhaven_Lot_Sign";
    /** Page id used by the Lot Sign block's {@code OpenCustomUI} interaction. */
    public static final String PAGE_LOT_SIGN = "AetherhavenLotsSign";

    public static final String KEY_NOT_IN_TOWN = "aetherhaven_lots.sign.notInTown";
    public static final String KEY_SIGN_HELD = "aetherhaven_lots.sign.breakHeld";
    public static final String KEY_SIGN_NOT_YOURS = "aetherhaven_lots.sign.breakDenied";
    public static final String KEY_RENT_PAID = "aetherhaven_lots.rent.paid";
    public static final String KEY_RENT_MISSED = "aetherhaven_lots.rent.missed";
    public static final String KEY_RENT_RETURNED = "aetherhaven_lots.rent.returned";
    public static final String KEY_EVICTED = "aetherhaven_lots.evicted";

    public static final String LOG_SOLD = "aetherhaven_lots.log.sold";
    public static final String LOG_RENTED = "aetherhaven_lots.log.rented";
    public static final String LOG_RENT_PAID = "aetherhaven_lots.log.rentPaid";
    public static final String LOG_RETURNED = "aetherhaven_lots.log.returned";
    public static final String LOG_LAPSED = "aetherhaven_lots.log.lapsed";
    public static final String LOG_EVICTED = "aetherhaven_lots.log.evicted";

    /** The Lot Sign's block state while someone holds its lot (model {@code Lot_Sign_Held}). */
    public static final String LOT_SIGN_HELD_STATE = "Held";
    /** The id the game gives a block state of the Lot Sign: {@code *Aetherhaven_Lot_Sign_State_Definitions_Held}. */
    private static final String LOT_SIGN_STATE_PREFIX = "*" + LOT_SIGN_ITEM_ID + "_State_Definitions_";

    /**
     * True for the Lot Sign block in any of its states. A block state is its own block id, so comparing with
     * {@link #LOT_SIGN_ITEM_ID} alone would miss a sign whose lot is held.
     */
    public static boolean isLotSignId(@javax.annotation.Nullable String blockId) {
        return blockId != null && (LOT_SIGN_ITEM_ID.equals(blockId) || blockId.startsWith(LOT_SIGN_STATE_PREFIX));
    }

    public static boolean isLotSign(@javax.annotation.Nullable com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType blockType) {
        return blockType != null && isLotSignId(blockType.getId());
    }

    private LotsConstants() {}
}
