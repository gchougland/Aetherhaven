package com.hexvane.aetherhaven.tenancy;

import com.hexvane.aetherhaven.lots.RentMath;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The rules of a rented shop, pure: no game engine, no world, no town manager, so a unit test and the in-game self
 * check ({@code /ah test tenancy}) can walk a lease on throwaway state. The rent arithmetic is the one Deeded lots use
 * ({@link RentMath}).
 *
 * <p>Owner's rulings (2026-11-24 and 2026-11-25) this follows: money from goods sold goes into the shop's safe for
 * the tenant, never to the town; rent goes to the town treasury, taken from the safe's takings first (then prepaid
 * credit) so the tenant need not be online; prices are the catalog prices every shop uses; there is no sales tax yet
 * ({@link #salesTax} is the one place it would go).
 */
public final class TenancyRules {
    /** Game days one rent payment buys. */
    public static final int PERIOD_DAYS = 7;
    /** Unpaid periods that end a lease: the first makes the shop "behind on rent", the second ends it. */
    public static final int MISSED_BEFORE_END = 2;
    public static final int PRICE_STEP = 5;
    public static final int MIN_PRICE = 5;
    public static final int MAX_PRICE = 100_000;
    /** Most weeks of rent a tenant may pay ahead at the sign. */
    public static final int MAX_PREPAID_PERIODS = 4;
    /** A town may have at most this many rentable shops. */
    public static final int MAX_SHOPS_PER_TOWN = 12;
    /** One lease per player per town. */
    public static final int MAX_LEASES_PER_TOWN = 1;
    /** A bought shop whose owner has not joined for this many real days may be reclaimed (stage A3 builds sale). */
    public static final int ABANDON_DAYS = 30;
    /** Most gold one use of the Shop Safe hands over, as the town shop safe does. */
    public static final int MAX_WITHDRAW = 9999;

    /** Why a player may not take the shop now. */
    public enum Problem {
        NONE,
        NOT_ON_OFFER,
        TAKEN,
        ENDING,
        TOWN_OWNER,
        ALREADY_RENTS_HERE,
        OFFER_CHANGED,
        BAD_PRICE
    }

    /** Why a lease ends. */
    public enum EndReason {
        /** Two unpaid periods. */
        RENT,
        /** The landlord's notice ran out at the end of a paid period. */
        NOTICE,
        /** The tenant gave the shop back. */
        GIVEN_BACK,
        /** An admin, the town dissolving, or a ban. The rent held for the current period is refunded. */
        ADMIN
    }

    /**
     * One period's settlement.
     *
     * @param toTreasury gold for the town treasury now (the ended period's held rent, and any arrears paid)
     * @param ends the reason the lease ends now, or null when it goes on
     */
    public record Settlement(@Nonnull RentMath.Outcome outcome, long toTreasury, @Nullable EndReason ends) {}

    /**
     * Everything that leaves a lease when it ends.
     *
     * @param goldToTenant takings, prepaid credit and any refunded rent: all goes to custody for the tenant
     * @param goldToTreasury the held rent of a period the tenant has used
     * @param stockChest the Stock Chest's stacks as saved text
     */
    public record Release(@Nullable UUID tenant, @Nullable String tenantName, long goldToTenant, long goldToTreasury,
                          @Nonnull List<String> stockChest) {}

    private TenancyRules() {}

    /** True when the price is one a landlord may ask: 5 to 100000 in steps of 5. */
    public static boolean isValidPrice(int price) {
        return price >= MIN_PRICE && price <= MAX_PRICE && price % PRICE_STEP == 0;
    }

    /** The key of the offer a player sees; a press only counts for the offer the page showed. */
    @Nonnull
    public static String offerKey(@Nonnull ShopLease lease) {
        if (!ShopLease.OFFER_RENT.equals(lease.getOffer()) || lease.hasTenant() || lease.isEnding()) {
            return "";
        }
        return RentMath.offerKey(lease.getPlotId(), lease.getOffer(), lease.getPrice(), lease.getPeriodDays());
    }

    /**
     * Whether a player may rent the shop now.
     *
     * @param isTownOwner the host town's owner may not rent their own town's shop
     * @param leasesInTown how many shops of this town the player already rents
     * @param shownKey the {@link #offerKey} the page showed
     */
    @Nonnull
    public static Problem canTake(@Nonnull ShopLease lease, @Nonnull UUID player, boolean isTownOwner, int leasesInTown,
                                  @Nullable String shownKey) {
        if (lease.isEnding()) {
            return Problem.ENDING;
        }
        if (lease.hasTenant()) {
            return Problem.TAKEN;
        }
        if (!ShopLease.OFFER_RENT.equals(lease.getOffer())) {
            return Problem.NOT_ON_OFFER;
        }
        if (!isValidPrice(lease.getPrice())) {
            return Problem.BAD_PRICE;
        }
        if (isTownOwner) {
            return Problem.TOWN_OWNER;
        }
        if (leasesInTown >= MAX_LEASES_PER_TOWN) {
            return Problem.ALREADY_RENTS_HERE;
        }
        if (!RentMath.isAsShown(shownKey, offerKey(lease))) {
            return Problem.OFFER_CHANGED;
        }
        return Problem.NONE;
    }

    /**
     * The player takes the shop. The first period's rent was paid from their pack by the caller; it is held on the
     * lease and goes to the treasury when the period ends.
     */
    public static void take(@Nonnull ShopLease lease, @Nonnull UUID player, @Nullable String name, long today) {
        lease.setTenant(player, name);
        lease.setSinceDay(today);
        lease.setPaidThroughDay(RentMath.paidThroughFrom(today, lease.getPeriodDays()));
        lease.setHeldRent(lease.getPrice());
        lease.setArrearsPeriods(0);
        lease.setNoticeEndsDay(null);
        lease.setSafeGold(0L);
        lease.setRentCredit(0L);
        lease.setShopName(null);
        lease.setHours(ShopLease.HOURS_DAY);
        lease.resetStats();
    }

    public static boolean rentIsDue(@Nonnull ShopLease lease, long today) {
        return lease.hasTenant() && !lease.isEnding() && RentMath.isDue(lease.getPaidThroughDay(), today);
    }

    /**
     * Settles a period that has come due, whether the tenant is online or not. The period that just ended gives its
     * held rent to the treasury. The next period's rent (plus any missed one) is taken from the safe's takings, then
     * from prepaid credit; never from the tenant's pack. Unpaid, the shop falls behind; unpaid twice, the lease ends.
     * A landlord's notice ends the lease here, once the paid period it was given in is over.
     */
    @Nonnull
    public static Settlement settle(@Nonnull ShopLease lease, long today) {
        long toTreasury = lease.getHeldRent();
        lease.setHeldRent(0L);
        Long notice = lease.getNoticeEndsDay();
        if (notice != null && today > notice) {
            lease.countPeriod(true);
            return new Settlement(RentMath.Outcome.ENDED, toTreasury, EndReason.NOTICE);
        }
        int price = lease.getPrice();
        long owed = RentMath.owed(price, lease.getArrearsPeriods());
        boolean paid = lease.getSafeGold() + lease.getRentCredit() >= owed;
        RentMath.Settlement s =
            RentMath.settle(lease.getArrearsPeriods(), paid, today, lease.getPeriodDays(), MISSED_BEFORE_END);
        lease.countPeriod(paid);
        switch (s.outcome()) {
            case PAID -> {
                long fromSafe = Math.min(lease.getSafeGold(), owed);
                lease.setSafeGold(lease.getSafeGold() - fromSafe);
                lease.setRentCredit(lease.getRentCredit() - (owed - fromSafe));
                // This period is held; the missed ones are paid to the town at once.
                lease.setHeldRent(price);
                toTreasury += owed - price;
                lease.setArrearsPeriods(0);
                lease.setPaidThroughDay(s.paidThroughDay());
                return new Settlement(s.outcome(), toTreasury, null);
            }
            case MISSED -> {
                lease.setArrearsPeriods(s.missedPeriods());
                lease.setPaidThroughDay(s.paidThroughDay());
                return new Settlement(s.outcome(), toTreasury, null);
            }
            default -> {
                // Written off: the town has its building back.
                lease.setArrearsPeriods(0);
                return new Settlement(s.outcome(), toTreasury, EndReason.RENT);
            }
        }
    }

    /**
     * A shop behind on rent pays its arrears out of new takings as soon as they cover them. Returns the gold for the
     * treasury, 0 when nothing was paid.
     */
    public static long catchUp(@Nonnull ShopLease lease) {
        int missed = lease.getArrearsPeriods();
        if (missed <= 0 || lease.isEnding()) {
            return 0L;
        }
        long owed = (long) lease.getPrice() * missed;
        if (lease.getSafeGold() < owed) {
            return 0L;
        }
        lease.setSafeGold(lease.getSafeGold() - owed);
        lease.setArrearsPeriods(0);
        return owed;
    }

    /**
     * The seam where a sales tax would go. The owner has not decided on a tax yet (2026-11-25), so there is none:
     * every coin of a sale goes to the shop's safe.
     */
    public static long salesTax(long saleTotal) {
        return 0L;
    }

    /**
     * A customer paid for goods at this shop. The takings go to the lease's safe for the tenant. Returns the gold for
     * the treasury, which is {@link #salesTax} (none) plus any arrears the new takings now cover.
     */
    public static long creditSale(@Nonnull ShopLease lease, long total) {
        if (total <= 0L) {
            return 0L;
        }
        long tax = Math.min(total, Math.max(0L, salesTax(total)));
        lease.setSafeGold(lease.getSafeGold() + total - tax);
        lease.countSale(total);
        return tax + catchUp(lease);
    }

    /** Takes up to {@link #MAX_WITHDRAW} gold out of the safe for the tenant; returns how much. */
    public static long withdraw(@Nonnull ShopLease lease, long room) {
        long amount = Math.min(Math.min(lease.getSafeGold(), MAX_WITHDRAW), Math.max(0L, room));
        lease.setSafeGold(lease.getSafeGold() - amount);
        return amount;
    }

    /** Puts back gold a withdrawal could not hand over. */
    public static void undoWithdraw(@Nonnull ShopLease lease, long amount) {
        lease.setSafeGold(lease.getSafeGold() + Math.max(0L, amount));
    }

    /** How many periods of prepaid credit the tenant may still add. */
    public static int prepayRoom(@Nonnull ShopLease lease) {
        int price = Math.max(1, lease.getPrice());
        return (int) Math.max(0L, MAX_PREPAID_PERIODS - lease.getRentCredit() / price);
    }

    /** The tenant pays one more period ahead (the caller took the gold from their pack). */
    public static boolean prepay(@Nonnull ShopLease lease) {
        if (!lease.hasTenant() || lease.isEnding() || prepayRoom(lease) <= 0) {
            return false;
        }
        lease.setRentCredit(lease.getRentCredit() + lease.getPrice());
        return true;
    }

    /** The landlord's notice: the lease ends when the period already paid for ends, never sooner. */
    public static boolean giveNotice(@Nonnull ShopLease lease) {
        if (!lease.hasTenant() || lease.isEnding() || lease.getNoticeEndsDay() != null || lease.getPaidThroughDay() == null) {
            return false;
        }
        lease.setNoticeEndsDay(lease.getPaidThroughDay());
        return true;
    }

    /**
     * Ends the lease on the records: the tenant goes, every coin and stack they are owed is listed for custody, and the
     * shop is back to the town. The caller has written the custody entry first (design A.6) and saves afterwards.
     * Calling it on a lease with no tenant changes nothing and returns an empty release, so a replay is harmless.
     */
    @Nonnull
    public static Release release(@Nonnull ShopLease lease, @Nonnull EndReason reason) {
        UUID tenant = lease.getTenantUuid();
        String name = lease.getTenantName();
        if (tenant == null) {
            return new Release(null, null, 0L, 0L, List.of());
        }
        boolean refundHeld = reason == EndReason.ADMIN;
        long toTenant = lease.getSafeGold() + lease.getRentCredit() + (refundHeld ? lease.getHeldRent() : 0L);
        long toTreasury = refundHeld ? 0L : lease.getHeldRent();
        List<String> chest = lease.stockChest().stream().filter(s -> s != null && !s.isBlank()).toList();
        lease.setTenant(null, null);
        lease.setSinceDay(null);
        lease.setPaidThroughDay(null);
        lease.setHeldRent(0L);
        lease.setRentCredit(0L);
        lease.setSafeGold(0L);
        lease.setArrearsPeriods(0);
        lease.setNoticeEndsDay(null);
        lease.setShopName(null);
        lease.setHours(ShopLease.HOURS_DAY);
        lease.stockChest().clear();
        return new Release(tenant, name, toTenant, toTreasury, List.copyOf(chest));
    }

    /** True while the shop's doors and displays are open to customers at this game hour (0 to 23). */
    public static boolean isOpenAt(@Nonnull ShopLease lease, int hour) {
        if (!lease.hasTenant() || lease.isEnding() || lease.getArrearsPeriods() >= MISSED_BEFORE_END) {
            return false;
        }
        return switch (lease.getHours()) {
            case ShopLease.HOURS_ALL -> true;
            case ShopLease.HOURS_EVENING -> hour >= 14 && hour < 23;
            default -> hour >= 6 && hour < 18;
        };
    }

    /** True when the shop is one unpaid period behind. */
    public static boolean isBehind(@Nonnull ShopLease lease) {
        return lease.hasTenant() && lease.getArrearsPeriods() > 0;
    }

    /** Design Q6: a town may reclaim a bought shop whose owner has not joined the server for 30 real days. */
    public static boolean mayReclaimAbandoned(long realDaysSinceOwnerSeen) {
        return realDaysSinceOwnerSeen >= ABANDON_DAYS;
    }

    /** The name the Shop Sign shows: the tenant's chosen name, or "Pip's Shop". */
    @Nullable
    public static String signName(@Nonnull ShopLease lease) {
        if (!lease.hasTenant()) {
            return null;
        }
        if (lease.getShopName() != null) {
            return lease.getShopName();
        }
        String who = lease.getTenantName() == null || lease.getTenantName().isBlank() ? "A merchant" : lease.getTenantName();
        return lease.commercial() ? who + "'s Shop" : who;
    }

    /** A shop name a tenant may choose: 1 to 24 letters, digits, spaces and simple punctuation. */
    public static boolean isValidShopName(@Nullable String name) {
        if (name == null) {
            return false;
        }
        String t = name.strip();
        return !t.isEmpty() && t.length() <= 24 && t.chars().allMatch(c -> Character.isLetterOrDigit(c) || " '&.-".indexOf(c) >= 0);
    }
}
