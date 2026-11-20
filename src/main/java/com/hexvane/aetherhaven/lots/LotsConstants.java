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

    private LotsConstants() {}
}
