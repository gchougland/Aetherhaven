package com.hexvane.aetherhaven.tenancy;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.hexvane.aetherhaven.post.Custody;
import com.hexvane.aetherhaven.post.CustodyLedger;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicLong;
import javax.annotation.Nonnull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Design A.6: when a lease ends every stack and coin goes to custody and nothing stays in the building; a kill between
 * any two steps, then a load, leaves exactly one copy and pays nothing twice. The town file and the shop spot file are
 * modelled as JSON written at the points the service saves them; the custody ledger is the real one, on disk.
 */
@Tag("curiosities")
class ShopLeaseReturnsTest {
    private static final Executor DIRECT = Runnable::run;
    private static final Gson GSON = new Gson();
    private static final UUID PIP = UUID.fromString("00000000-0000-4000-8000-0000000000b2");
    private static final UUID BO = UUID.fromString("00000000-0000-4000-8000-0000000000c3");
    private static final Map<String, String> REFS = Map.of(TenancyService.REF_REASON, "GIVEN_BACK");

    @TempDir
    Path dir;
    private final AtomicLong clock = new AtomicLong(1_000_000L);

    /** A display as saved in shop_spots.json. */
    static final class Spot implements TenancyReturns.Listing {
        String seller;
        List<String> stock = new ArrayList<>();

        @Override
        public UUID seller() {
            return seller == null ? null : UUID.fromString(seller);
        }

        @Override
        public List<String> stacks() {
            return List.copyOf(stock);
        }

        @Override
        public void clear() {
            stock.clear();
            seller = null;
        }
    }

    /** What is on disk for the shop: the lease (towns.json), the displays (shop_spots.json) and the treasury. */
    record Disk(String lease, String spots, long treasury) {}

    private ShopLease lease;
    private List<Spot> spots;
    private long treasury;

    @BeforeEach
    void rentAndStock() {
        lease = new ShopLease(UUID.randomUUID());
        lease.setOffer(ShopLease.OFFER_RENT);
        lease.setPrice(25);
        TenancyRules.take(lease, PIP, "Pip", -719_000L);
        TenancyRules.creditSale(lease, 100);
        TenancyRules.prepay(lease);
        lease.stockChest().add("chest:Ingredient_Fibre x12");
        Spot counter = new Spot();
        counter.seller = PIP.toString();
        counter.stock.add("spot:Ingredient_Stick x20");
        Spot other = new Spot();
        other.seller = BO.toString();
        other.stock.add("spot:not Pip's");
        spots = new ArrayList<>(List.of(counter, other));
        treasury = 0L;
    }

    private CustodyLedger openLedger() throws IOException {
        return CustodyLedger.open(dir.resolve("custody.json"), DIRECT, clock::get);
    }

    private Disk save() {
        return new Disk(GSON.toJson(lease), GSON.toJson(spots), treasury);
    }

    private void load(@Nonnull Disk disk) {
        lease = GSON.fromJson(disk.lease(), ShopLease.class);
        spots = GSON.fromJson(disk.spots(), new TypeToken<List<Spot>>() {}.getType());
        treasury = disk.treasury();
    }

    /** What TenancyService.reconcile does on world load, with the pure rules. */
    private void reconcile(CustodyLedger ledger) {
        for (Custody.Entry entry : ledger.inState(Custody.State.HELD)) {
            if (TenancyReturns.replay(lease, entry) == TenancyReturns.Replay.LEAVE) {
                continue;
            }
            treasury += TenancyReturns.clear(lease, entry, spots);
            Disk saved = save();
            load(saved);
            Custody.Entry waiting = ledger.release(entry.id()).join();
            TenancyReturns.released(lease, waiting);
        }
        String mark = lease.getEndingCustodyId();
        if (mark != null) {
            Custody.Entry e = TenancyService.PENDING.equals(mark) ? null : ledger.get(mark);
            TenancyReturns.dropStaleMark(lease, e == null ? null : e.state());
        }
    }

    private Custody.Entry heldEntry(CustodyLedger ledger) {
        TenancyReturns.freeze(lease);
        Custody.Draft draft = TenancyReturns.draft(lease, spots, TenancyRules.EndReason.GIVEN_BACK, REFS);
        Custody.Entry entry = ledger.create(draft, Custody.State.HELD).join();
        ledger.unreserve(entry.id());
        return entry;
    }

    /** Counts a stack wherever it is: in the shop's displays, its chest, or a custody entry that still holds goods. */
    private static int copies(String stack, List<Spot> spots, ShopLease lease, CustodyLedger ledger) {
        int n = 0;
        for (Spot s : spots) {
            n += (int) s.stock.stream().filter(stack::equals).count();
        }
        n += (int) lease.stockChest().stream().filter(stack::equals).count();
        for (Custody.Entry e : ledger.all()) {
            if (e.holdsGoods()) {
                n += (int) e.stacks().stream().filter(stack::equals).count();
            }
        }
        return n;
    }

    private void assertOneCopyAndAllInCustody(CustodyLedger ledger) {
        assertEquals(1, copies("spot:Ingredient_Stick x20", spots, lease, ledger));
        assertEquals(1, copies("chest:Ingredient_Fibre x12", spots, lease, ledger));
        assertEquals(1, copies("spot:not Pip's", spots, lease, ledger), "another seller's listing is not touched");
        List<Custody.Entry> waiting = ledger.claimableBy(PIP);
        assertEquals(1, waiting.size(), "exactly one entry for Pip to take");
        Custody.Entry e = waiting.get(0);
        assertEquals(Custody.Kind.SHOP_RETURN, e.kind());
        assertEquals(125, e.gold(), "takings 100 and one prepaid week 25");
        assertTrue(e.stacks().containsAll(List.of("spot:Ingredient_Stick x20", "chest:Ingredient_Fibre x12")));
        assertFalse(lease.hasTenant());
        assertFalse(lease.isEnding());
        assertEquals(0L, lease.getSafeGold());
        assertEquals(0L, lease.getRentCredit());
        assertTrue(lease.stockChest().isEmpty(), "nothing stays in the building");
        assertTrue(spots.get(0).stock.isEmpty());
        assertEquals(25L, treasury, "the week in use reached the treasury once");
    }

    @Test
    void aLeaseThatEndsWithoutAKillPutsEverythingInCustodyOnce() throws IOException {
        CustodyLedger ledger = openLedger();
        Custody.Entry entry = heldEntry(ledger);
        assertTrue(ledger.claimableBy(PIP).isEmpty(), "a HELD entry cannot be claimed");
        treasury += TenancyReturns.clear(lease, entry, spots);
        save();
        TenancyReturns.released(lease, ledger.release(entry.id()).join());
        assertOneCopyAndAllInCustody(ledger);
    }

    @Test
    void killAfterTheCustodyWriteBeforeTheShopIsCleared() throws IOException {
        CustodyLedger ledger = openLedger();
        Disk beforeClear = save();
        heldEntry(ledger);
        // Kill: the shop's files are as they were; the ledger has the HELD entry. Then the server starts again.
        load(beforeClear);
        CustodyLedger reopened = openLedger();
        assertEquals(1, reopened.inState(Custody.State.HELD).size());
        reconcile(reopened);
        assertOneCopyAndAllInCustody(reopened);
        reconcile(reopened);
        assertOneCopyAndAllInCustody(reopened);
    }

    @Test
    void killAfterTheShopIsClearedBeforeTheEntryIsReleased() throws IOException {
        CustodyLedger ledger = openLedger();
        Custody.Entry entry = heldEntry(ledger);
        treasury += TenancyReturns.clear(lease, entry, spots);
        Disk cleared = save();
        // Kill before release.
        load(cleared);
        CustodyLedger reopened = openLedger();
        reconcile(reopened);
        assertOneCopyAndAllInCustody(reopened);
    }

    @Test
    void killWithTheFreezeMarkSavedButNoCustodyWriteLeavesTheShopAsItWas() throws IOException {
        TenancyReturns.freeze(lease);
        Disk frozen = save();
        load(frozen);
        CustodyLedger reopened = openLedger();
        reconcile(reopened);
        assertTrue(reopened.all().isEmpty());
        assertTrue(lease.isTenant(PIP));
        assertFalse(lease.isEnding(), "the stale mark is dropped: nothing moved");
        assertEquals(100L, lease.getSafeGold());
        assertEquals(1, copies("spot:Ingredient_Stick x20", spots, lease, reopened));
    }

    @Test
    void aReplayNeverClearsALaterTenantsShop() throws IOException {
        CustodyLedger ledger = openLedger();
        Custody.Entry entry = heldEntry(ledger);
        TenancyRules.release(lease, TenancyRules.EndReason.GIVEN_BACK);
        lease.setOffer(ShopLease.OFFER_RENT);
        TenancyReturns.released(lease, entry);
        TenancyRules.take(lease, BO, "Bo", -718_000L);
        assertEquals(TenancyReturns.Replay.LEAVE, TenancyReturns.replay(lease, entry));
    }
}
