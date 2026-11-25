package com.hexvane.aetherhaven.tenancy;

import javax.annotation.Nullable;

/** Ids shared by the shops for rent feature. */
public final class TenancyConstants {
    /** The first rentable shop design. */
    public static final String CORNER_SHOP_ID = "plot_shop_corner";
    /** Building tag every rentable shop design carries. */
    public static final String RENTABLE_TAG = "rentable_shop";

    public static final String SIGN_ID = "Aetherhaven_Shop_Sign";
    public static final String COUNTER_ID = "Aetherhaven_Shop_Counter";
    public static final String SHELF_ID = "Aetherhaven_Display_Shelf";
    public static final String STAND_ID = "Aetherhaven_Display_Stand";
    public static final String STOCK_CHEST_ID = "Aetherhaven_Stock_Chest";
    public static final String STRONGROOM_DOOR_ID = "Aetherhaven_Strongroom_Door";
    public static final String SAFE_ID = "Aetherhaven_Shop_Safe";
    public static final String SPOT_ID = "Aetherhaven_Shop_Spot";
    /** Not a block: the small card a display shows when its last copy sold. */
    public static final String SOLD_OUT_CARD_ID = "Aetherhaven_Sold_Out_Card";

    /** Page id of the Shop Sign's {@code OpenCustomUI} interaction. */
    public static final String PAGE_SIGN = "AetherhavenShopsSign";

    /** Sign states (each is its own block id once set): the board under the bracket. */
    public static final String SIGN_STATE_OPEN = "Open";
    public static final String SIGN_STATE_CLOSED = "Closed";
    public static final String SIGN_STATE_BEHIND = "Behind";

    public static final String LANG = "aetherhaven_shops.";

    /** The shops' own sounds: the board flipping, rent paid, goods handed back, the Stock Chest lid. */
    public static final String SOUND_SIGN_FLIP = "Aetherhaven_Shop_Sign_Flip";
    public static final String SOUND_RENT_COINS = "Aetherhaven_Shop_Rent_Coins";
    public static final String SOUND_PARCEL = "Aetherhaven_Shop_Parcel";
    public static final String SOUND_STOCK_CHEST = "Aetherhaven_Shop_Stock_Chest_Open";

    private TenancyConstants() {}

    /** A block state is its own block id ({@code *Id_State_Definitions_Open}); this matches the block in any state. */
    public static boolean isBlock(@Nullable String blockId, String baseId) {
        return blockId != null && (baseId.equals(blockId) || blockId.startsWith("*" + baseId + "_State_Definitions_"));
    }

    public static boolean isSign(@Nullable String blockId) {
        return isBlock(blockId, SIGN_ID);
    }

    /**
     * A display fixture: the plain Shop Spot, one of the shop furniture fixtures, or any block another pack gives a
     * display layout ({@link ShopFixtureCatalog}). The first four are named here too, so they still count before the
     * catalog has loaded.
     */
    public static boolean isFixture(@Nullable String blockId) {
        return isBlock(blockId, SPOT_ID) || isBlock(blockId, COUNTER_ID) || isBlock(blockId, SHELF_ID)
            || isBlock(blockId, STAND_ID) || ShopFixtureCatalog.isDisplay(blockId);
    }

    /** Blocks only the tenant of a rented shop may use. */
    public static boolean isTenantOnly(@Nullable String blockId) {
        return isBlock(blockId, SAFE_ID) || isBlock(blockId, STOCK_CHEST_ID) || isBlock(blockId, STRONGROOM_DOOR_ID);
    }
}
