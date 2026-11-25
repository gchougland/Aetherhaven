package com.hexvane.aetherhaven.tenancy;

import com.hexvane.aetherhaven.post.Custody;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The pure half of ending a lease (design A.6): what goes into the custody entry, what clearing the shop does, and when
 * a recovered HELD entry may be replayed. No engine, so the kill-between-steps cases are proven by a unit test.
 */
public final class TenancyReturns {
    /** A display's listing, as far as ending a lease needs it. */
    public interface Listing {
        @Nullable
        UUID seller();

        /** The stock as custody stacks (saved text), split into whole stacks; empty when there is none. */
        @Nonnull
        List<String> stacks();

        /** Empties the display. Doing it twice does nothing more. */
        void clear();
    }

    /** What a recovered HELD entry means for its lease. */
    public enum Replay {
        /** The clear did not land (or landed): run it, it changes nothing a second time. Then release. */
        REPLAY,
        /** The entry does not belong to this lease as it stands: leave it held for an admin. */
        LEAVE
    }

    private TenancyReturns() {}

    /** The goods of one lease end: every listing of the tenant, the Stock Chest, and the gold owed to them. */
    @Nonnull
    public static Custody.Draft draft(@Nonnull ShopLease lease, @Nonnull List<? extends Listing> listings,
                                      @Nonnull TenancyRules.EndReason reason, @Nonnull Map<String, String> refs) {
        UUID tenant = lease.getTenantUuid();
        List<String> stacks = new ArrayList<>();
        for (Listing l : listings) {
            if (tenant != null && tenant.equals(l.seller())) {
                stacks.addAll(l.stacks());
            }
        }
        for (String s : lease.stockChest()) {
            if (s != null && !s.isBlank()) {
                stacks.add(s);
            }
        }
        long gold = lease.getSafeGold() + lease.getRentCredit() + (reason == TenancyRules.EndReason.ADMIN ? lease.getHeldRent() : 0L);
        String from = TenancyRules.signName(lease);
        return new Custody.Draft(Custody.Kind.SHOP_RETURN, tenant, null, from, stacks, (int) Math.min(Integer.MAX_VALUE, gold), 0,
            null, "Your goods from " + (from == null ? "your shop" : from), refs);
    }

    /**
     * Step 3 for one entry: empties the owner's listings and, if the lease is still theirs, releases it. Returns the
     * gold for the town treasury (held rent of a used period). Idempotent: once the lease is cleared for this entry, a
     * second call changes nothing and returns 0.
     */
    public static long clear(@Nonnull ShopLease lease, @Nonnull Custody.Entry entry, @Nonnull List<? extends Listing> listings) {
        lease.setEndingCustodyId(entry.id());
        for (Listing l : listings) {
            if (entry.owner().equals(l.seller())) {
                l.clear();
            }
        }
        if (!lease.isTenant(entry.owner())) {
            return 0L;
        }
        return TenancyRules.release(lease, reasonOf(entry)).goldToTreasury();
    }

    /** Step 4 done: the lease is free to let again. */
    public static void released(@Nonnull ShopLease lease, @Nonnull Custody.Entry entry) {
        if (entry.id().equals(lease.getEndingCustodyId())) {
            lease.setEndingCustodyId(null);
        }
    }

    /**
     * May a HELD entry found at load be replayed on this lease? Yes when the lease is still the entry owner's (the
     * clear never landed) or is already cleared for exactly this entry. Never on a lease another tenant holds.
     */
    @Nonnull
    public static Replay replay(@Nonnull ShopLease lease, @Nonnull Custody.Entry entry) {
        String mark = lease.getEndingCustodyId();
        boolean ours = lease.isTenant(entry.owner())
            && (mark == null || TenancyService.PENDING.equals(mark) || entry.id().equals(mark));
        boolean cleared = !lease.hasTenant() && entry.id().equals(mark);
        return ours || cleared ? Replay.REPLAY : Replay.LEAVE;
    }

    /**
     * A freeze mark whose entry never reached the ledger (or is no longer held) is dropped at load: nothing moved.
     *
     * @param entryState the state of the marked entry in the ledger, or null when it has none
     * @return true when the mark was dropped
     */
    public static boolean dropStaleMark(@Nonnull ShopLease lease, @Nullable Custody.State entryState) {
        if (lease.getEndingCustodyId() == null) {
            return false;
        }
        if (entryState == Custody.State.HELD) {
            return false;
        }
        lease.setEndingCustodyId(null);
        return true;
    }

    /** Sets the freeze mark (step 1). */
    public static void freeze(@Nonnull ShopLease lease) {
        lease.setEndingCustodyId(TenancyService.PENDING);
    }

    /** Drops the freeze mark when the ledger write failed (nothing moved). */
    public static void unfreeze(@Nonnull ShopLease lease) {
        if (TenancyService.PENDING.equals(lease.getEndingCustodyId())) {
            lease.setEndingCustodyId(null);
        }
    }

    @Nonnull
    static TenancyRules.EndReason reasonOf(@Nonnull Custody.Entry entry) {
        try {
            return TenancyRules.EndReason.valueOf(entry.refs().getOrDefault(TenancyService.REF_REASON, "GIVEN_BACK"));
        } catch (IllegalArgumentException e) {
            return TenancyRules.EndReason.GIVEN_BACK;
        }
    }
}
