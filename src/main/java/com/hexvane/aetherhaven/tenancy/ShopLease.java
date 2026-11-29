package com.hexvane.aetherhaven.tenancy;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * One rentable shop building and, while it is let, its lease. Saved inside the town record by Gson: plain fields, a
 * no-argument constructor, and getters that tolerate fields missing from older saves. Game days are negative in this
 * game, so every "unset" day is a null {@code Long}, never 0.
 *
 * <p>Money here is the tenant's or is owed to them, never the town's: {@link #safeGold} is the takings, {@link
 * #rentCredit} is prepaid rent, {@link #heldRent} is the current period's rent, which goes to the town treasury only
 * when the period ends.
 */
public final class ShopLease {
    public static final String OFFER_PRIVATE = "private";
    public static final String OFFER_RENT = "rent";

    public static final String HOURS_DAY = "day";
    public static final String HOURS_ALL = "all";
    public static final String HOURS_EVENING = "evening";

    private String plotId;
    private int[] placedSignLocal;
    private boolean shopPlot;

    public boolean hasPlacedSign() { return placedSignLocal != null && placedSignLocal.length == 3; }
    public boolean commercial() { return !hasPlacedSign() || shopPlot; }
    public int[] placedSignLocal() { return hasPlacedSign() ? placedSignLocal.clone() : null; }
    void bindSign(int[] local, boolean shop) { placedSignLocal = local.clone(); shopPlot = shop; }
    void detachSign() { placedSignLocal = null; setOffer(OFFER_PRIVATE); setPrice(0); }

    private String offer;
    private int price;
    private int periodDays;

    private String tenantUuid;
    private String tenantName;
    private Long sinceDay;
    private Long paidThroughDay;
    private long heldRent;
    private long rentCredit;
    private int arrearsPeriods;
    private Long noticeEndsDay;

    private long safeGold;
    private String shopName;
    private String hours;
    /** The Stock Chest's slots, each a stack as saved text or null. Kept on the record so a lease can end unloaded. */
    private List<String> stockChest;

    /** Set while a lease is being ended (design A.6): the custody entry that holds the goods. */
    private String endingCustodyId;

    /** The building's starter displays went into its Stock Chest. Null in saves older than player-placed displays. */
    private Boolean starterDisplaysGiven;
    /**
     * Displays a former tenant placed, now in their custody, whose blocks still stand because their chunk was not
     * loaded when the lease ended: "x,y,z" cells, cleared as soon as they load. Never registered again meanwhile.
     */
    private List<String> displaysToClear;

    private int sales;
    private long goldTaken;
    private int periodsPaid;
    private int periodsLate;

    public ShopLease() {}

    public ShopLease(@Nonnull UUID plotId) {
        this.plotId = plotId.toString();
    }

    @Nullable
    public UUID getPlotId() {
        return parse(plotId);
    }

    @Nonnull
    public String getOffer() {
        return OFFER_RENT.equals(offer) ? OFFER_RENT : OFFER_PRIVATE;
    }

    public void setOffer(@Nullable String offer) {
        this.offer = OFFER_RENT.equals(offer) ? OFFER_RENT : OFFER_PRIVATE;
    }

    public int getPrice() {
        return Math.max(0, price);
    }

    public void setPrice(int price) {
        this.price = Math.max(0, price);
    }

    public int getPeriodDays() {
        return periodDays <= 0 ? TenancyRules.PERIOD_DAYS : periodDays;
    }

    public void setPeriodDays(int periodDays) {
        this.periodDays = periodDays;
    }

    @Nullable
    public UUID getTenantUuid() {
        return parse(tenantUuid);
    }

    public boolean hasTenant() {
        return getTenantUuid() != null;
    }

    public boolean isTenant(@Nullable UUID player) {
        return player != null && player.equals(getTenantUuid());
    }

    @Nullable
    public String getTenantName() {
        return tenantName;
    }

    void setTenant(@Nullable UUID uuid, @Nullable String name) {
        this.tenantUuid = uuid == null ? null : uuid.toString();
        this.tenantName = uuid == null ? null : name;
    }

    @Nullable
    public Long getSinceDay() {
        return sinceDay;
    }

    void setSinceDay(@Nullable Long sinceDay) {
        this.sinceDay = sinceDay;
    }

    @Nullable
    public Long getPaidThroughDay() {
        return paidThroughDay;
    }

    void setPaidThroughDay(@Nullable Long paidThroughDay) {
        this.paidThroughDay = paidThroughDay;
    }

    public long getHeldRent() {
        return Math.max(0L, heldRent);
    }

    void setHeldRent(long heldRent) {
        this.heldRent = Math.max(0L, heldRent);
    }

    public long getRentCredit() {
        return Math.max(0L, rentCredit);
    }

    void setRentCredit(long rentCredit) {
        this.rentCredit = Math.max(0L, rentCredit);
    }

    public int getArrearsPeriods() {
        return Math.max(0, arrearsPeriods);
    }

    void setArrearsPeriods(int arrearsPeriods) {
        this.arrearsPeriods = Math.max(0, arrearsPeriods);
    }

    @Nullable
    public Long getNoticeEndsDay() {
        return noticeEndsDay;
    }

    void setNoticeEndsDay(@Nullable Long noticeEndsDay) {
        this.noticeEndsDay = noticeEndsDay;
    }

    public long getSafeGold() {
        return Math.max(0L, safeGold);
    }

    void setSafeGold(long safeGold) {
        this.safeGold = Math.max(0L, safeGold);
    }

    @Nullable
    public String getShopName() {
        return shopName == null || shopName.isBlank() ? null : shopName;
    }

    public void setShopName(@Nullable String shopName) {
        this.shopName = shopName == null ? null : shopName.strip();
    }

    @Nonnull
    public String getHours() {
        return HOURS_ALL.equals(hours) || HOURS_EVENING.equals(hours) ? hours : HOURS_DAY;
    }

    public void setHours(@Nullable String hours) {
        this.hours = HOURS_ALL.equals(hours) || HOURS_EVENING.equals(hours) ? hours : HOURS_DAY;
    }

    /** The Stock Chest's slots as saved text, a live list (never null). */
    @Nonnull
    public List<String> stockChest() {
        if (stockChest == null) {
            stockChest = new ArrayList<>();
        }
        return stockChest;
    }

    /** Null: a lease from an older save, which never gets a starter set. */
    @Nullable
    public Boolean getStarterDisplaysGiven() {
        return starterDisplaysGiven;
    }

    public void setStarterDisplaysGiven(boolean given) {
        this.starterDisplaysGiven = given;
    }

    /** The cells of handed-back displays still to take out of the world, a live list (never null). */
    @Nonnull
    public List<String> displaysToClear() {
        if (displaysToClear == null) {
            displaysToClear = new ArrayList<>();
        }
        return displaysToClear;
    }

    @Nullable
    public String getEndingCustodyId() {
        return endingCustodyId == null || endingCustodyId.isBlank() ? null : endingCustodyId;
    }

    void setEndingCustodyId(@Nullable String endingCustodyId) {
        this.endingCustodyId = endingCustodyId;
    }

    public boolean isEnding() {
        return getEndingCustodyId() != null;
    }

    public int getSales() {
        return Math.max(0, sales);
    }

    public long getGoldTaken() {
        return Math.max(0L, goldTaken);
    }

    public int getPeriodsPaid() {
        return Math.max(0, periodsPaid);
    }

    public int getPeriodsLate() {
        return Math.max(0, periodsLate);
    }

    void countSale(long gold) {
        sales = getSales() + 1;
        goldTaken = getGoldTaken() + Math.max(0L, gold);
    }

    void countPeriod(boolean paid) {
        if (paid) {
            periodsPaid = getPeriodsPaid() + 1;
        } else {
            periodsLate = getPeriodsLate() + 1;
        }
    }

    void resetStats() {
        sales = 0;
        goldTaken = 0L;
        periodsPaid = 0;
        periodsLate = 0;
    }

    @Nullable
    private static UUID parse(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
