package com.hexvane.aetherhaven.lots;

import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * One deeded lot: the sign it hangs on, the box in front of that sign, what the town asks for it and who holds it.
 * Saved by Gson inside {@link TownLots}; every getter tolerates a field missing from an older save.
 */
public final class Lot {
    public static final String OFFER_PRIVATE = "private";
    public static final String OFFER_SALE = "sale";
    public static final String OFFER_RENT = "rent";

    private String id;
    private int signX;
    private int signY;
    private int signZ;
    /** 0 = towards +Z, 1 = towards -X, 2 = towards -Z, 3 = towards +X. */
    private int facing;
    private int width;
    private int depth;
    private int up;
    private int down;
    private String offer;
    private int price;
    private String holderUuid;
    private String holderName;
    private boolean rented;
    /** Last game day the rent covers. Null when no rent is running; game days are negative, so never compare to 0. */
    private Long paidThroughDay;
    private int missedWeeks;

    public Lot() {}

    public Lot(int signX, int signY, int signZ, int facing) {
        this.id = TownLots.idFor(signX, signY, signZ);
        this.signX = signX;
        this.signY = signY;
        this.signZ = signZ;
        this.facing = Math.floorMod(facing, 4);
        this.width = LotRules.DEFAULT_SIZE;
        this.depth = LotRules.DEFAULT_SIZE;
        this.up = LotRules.DEFAULT_UP;
        this.down = LotRules.DEFAULT_DOWN;
        this.offer = OFFER_PRIVATE;
        this.price = LotRules.DEFAULT_PRICE;
    }

    /** A detached copy, so a page can edit a draft without touching the saved lot. */
    @Nonnull
    public Lot copy() {
        Lot c = new Lot(signX, signY, signZ, facing);
        c.width = width;
        c.depth = depth;
        c.up = up;
        c.down = down;
        c.offer = offer;
        c.price = price;
        c.holderUuid = holderUuid;
        c.holderName = holderName;
        c.rented = rented;
        c.paidThroughDay = paidThroughDay;
        c.missedWeeks = missedWeeks;
        return c;
    }

    @Nonnull
    public String getId() {
        return id != null ? id : TownLots.idFor(signX, signY, signZ);
    }

    public int getSignX() {
        return signX;
    }

    public int getSignY() {
        return signY;
    }

    public int getSignZ() {
        return signZ;
    }

    public int getFacing() {
        return Math.floorMod(facing, 4);
    }

    public void setFacing(int facing) {
        this.facing = Math.floorMod(facing, 4);
    }

    public int getWidth() {
        return width;
    }

    public void setWidth(int width) {
        this.width = width;
    }

    public int getDepth() {
        return depth;
    }

    public void setDepth(int depth) {
        this.depth = depth;
    }

    public int getUp() {
        return up;
    }

    public void setUp(int up) {
        this.up = up;
    }

    public int getDown() {
        return down;
    }

    public void setDown(int down) {
        this.down = down;
    }

    @Nonnull
    public String getOffer() {
        return OFFER_SALE.equals(offer) || OFFER_RENT.equals(offer) ? offer : OFFER_PRIVATE;
    }

    public void setOffer(@Nullable String offer) {
        this.offer = OFFER_SALE.equals(offer) || OFFER_RENT.equals(offer) ? offer : OFFER_PRIVATE;
    }

    public int getPrice() {
        return price;
    }

    public void setPrice(int price) {
        this.price = price;
    }

    /** The holder, or null when the town holds the lot itself or the saved id cannot be read. */
    @Nullable
    public UUID getHolder() {
        if (holderUuid == null || holderUuid.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(holderUuid);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public boolean hasHolder() {
        return getHolder() != null;
    }

    @Nonnull
    public String getHolderName() {
        return holderName != null ? holderName : "";
    }

    void setHolder(@Nullable UUID holder, @Nullable String name) {
        this.holderUuid = holder != null ? holder.toString() : null;
        this.holderName = holder != null ? name : null;
    }

    /** True while the holder pays rent; false for a lot that was bought outright or has no holder. */
    public boolean isRented() {
        return rented && hasHolder();
    }

    void setRented(boolean rented) {
        this.rented = rented;
    }

    @Nullable
    public Long getPaidThroughDay() {
        return paidThroughDay;
    }

    void setPaidThroughDay(@Nullable Long paidThroughDay) {
        this.paidThroughDay = paidThroughDay;
    }

    public int getMissedWeeks() {
        return Math.max(0, missedWeeks);
    }

    void setMissedWeeks(int missedWeeks) {
        this.missedWeeks = Math.max(0, missedWeeks);
    }

    /** The lot's box: it starts one block in front of the sign and is centred on it. */
    @Nonnull
    public LotBox box() {
        int f = getFacing();
        int dirX = f == 3 ? 1 : f == 1 ? -1 : 0;
        int dirZ = f == 0 ? 1 : f == 2 ? -1 : 0;
        int sideX = dirZ;
        int sideZ = -dirX;
        int left = -((width - 1) / 2);
        int right = width / 2;
        int ax = signX + dirX + sideX * left;
        int az = signZ + dirZ + sideZ * left;
        int bx = signX + dirX * depth + sideX * right;
        int bz = signZ + dirZ * depth + sideZ * right;
        return new LotBox(
            Math.min(ax, bx), signY - down, Math.min(az, bz), Math.max(ax, bx), signY + up, Math.max(az, bz));
    }
}
