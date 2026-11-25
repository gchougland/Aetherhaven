package com.hexvane.aetherhaven.lots;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.economy.GoldCoinPayment;
import com.hexvane.aetherhaven.plugin.AetherhavenFeatures;
import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hexvane.aetherhaven.reputation.VillagerReputationService;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.PlotFootprintRecord;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.TownLogEntry;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** The parts of Deeded lots that touch the game: plot footprints, the town log and the weekly rent. */
public final class LotsService {
    /**
     * The sign's own cell for a cell of it. The sign stands taller than one block, so a press or a break on its board
     * lands on a filler cell above the base; the lot is saved under the base cell.
     */
    @Nonnull
    public static org.joml.Vector3i signBase(@Nonnull World world, int x, int y, int z) {
        int filler = com.hexvane.aetherhaven.world.ChunkSectionBlockUtil.filler(world, x, y, z);
        if (filler == com.hypixel.hytale.server.core.util.FillerBlockUtil.NO_FILLER) {
            return new org.joml.Vector3i(x, y, z);
        }
        return new org.joml.Vector3i(
            x - com.hypixel.hytale.server.core.util.FillerBlockUtil.unpackX(filler),
            y - com.hypixel.hytale.server.core.util.FillerBlockUtil.unpackY(filler),
            z - com.hypixel.hytale.server.core.util.FillerBlockUtil.unpackZ(filler));
    }

    private LotsService() {}

    /** Every building plot of the town as a column box; heights are ignored by the overlap rule. */
    @Nonnull
    public static List<LotBox> plotBoxes(@Nonnull TownRecord town) {
        List<LotBox> out = new ArrayList<>();
        // The charter and the ring of columns around it are never part of a lot.
        int cx = town.getCharterX();
        int cz = town.getCharterZ();
        out.add(new LotBox(cx - 1, town.getCharterY(), cz - 1, cx + 1, town.getCharterY(), cz + 1));
        for (PlotInstance plot : town.getPlotInstances()) {
            if (plot == null) {
                continue;
            }
            PlotFootprintRecord fp = plot.toFootprint();
            out.add(new LotBox(fp.getMinX(), fp.getMinY(), fp.getMinZ(), fp.getMaxX(), fp.getMaxY(), fp.getMaxZ()));
        }
        return out;
    }

    /** Adds a town log line. The caller saves the town. */
    public static void log(
        @Nonnull TownRecord town, long day, @Nonnull String key, @Nonnull String player, @Nullable Integer gold
    ) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("player", player.isBlank() ? "?" : player);
        if (gold != null) {
            params.put("gold", Integer.toString(gold));
        }
        town.appendTownLog(new TownLogEntry(day, key, params));
    }

    /** True when any rented lot of any town in this world has run out of paid days. Reads only; safe in a tick. */
    public static boolean anyRentDue(@Nonnull TownManager tm, long today) {
        for (TownRecord town : tm.allTowns()) {
            TownLots lots = town.peekLots();
            if (lots == null) {
                continue;
            }
            for (Lot lot : lots.all()) {
                if (LotRules.rentIsDue(lot, today)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Charges every rent that is due and whose holder is in this world right now. A holder who is away is not charged
     * and does not miss a week: the rent waits for them. Runs on the world thread.
     */
    public static void settleDueRents(@Nonnull AetherhavenPlugin plugin, @Nonnull World world) {
        if (!AetherhavenFeatures.isLoaded(AetherhavenPluginIds.DEEDED_LOTS) || !world.isAlive()) {
            return;
        }
        Store<EntityStore> store = world.getEntityStore().getStore();
        if (store.isShutdown()) {
            return;
        }
        long today = VillagerReputationService.currentGameEpochDay(store);
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        for (TownRecord town : new ArrayList<>(tm.allTowns())) {
            TownLots lots = town.peekLots();
            if (lots == null) {
                continue;
            }
            boolean changed = false;
            for (Lot lot : lots.all()) {
                if (!LotRules.rentIsDue(lot, today)) {
                    continue;
                }
                UUID holder = lot.getHolder();
                PlayerRef online = holder == null ? null : findInWorld(world, store, holder);
                if (online == null) {
                    continue;
                }
                Ref<EntityStore> ref = online.getReference();
                int rent = LotRules.rentOwed(lot);
                String name = lot.getHolderName();
                var inventory = InventoryComponent.getCombined(store, ref, InventoryComponent.EVERYTHING);
                boolean paid = inventory != null && LotRules.priceIsValid(lot.getPrice())
                    && GoldCoinPayment.trySpend(null, inventory, rent, false);
                if (paid) {
                    town.addTreasuryGoldCoins(rent);
                }
                LotRules.RentOutcome outcome = LotRules.settleRent(lot, today, paid);
                changed = true;
                switch (outcome) {
                    case PAID -> {
                        log(town, today, LotsConstants.LOG_RENT_PAID, name, rent);
                        online.sendMessage(Message.translation(LotsConstants.KEY_RENT_PAID)
                            .param("gold", Integer.toString(rent)).param("town", town.getDisplayName()));
                    }
                    case MISSED -> online.sendMessage(Message.translation(LotsConstants.KEY_RENT_MISSED)
                        .param("gold", Integer.toString(rent)).param("town", town.getDisplayName()));
                    case RETURNED -> {
                        log(town, today, LotsConstants.LOG_LAPSED, name, null);
                        LotSignState.sync(world, lot.getSignX(), lot.getSignY(), lot.getSignZ(), false);
                        online.sendMessage(Message.translation(LotsConstants.KEY_RENT_RETURNED)
                            .param("town", town.getDisplayName()));
                    }
                }
            }
            if (changed) {
                tm.updateTown(town);
            }
        }
    }

    /** The player's reference in this world, or null when they are elsewhere or offline. */
    @Nullable
    public static PlayerRef findInWorld(@Nonnull World world, @Nonnull Store<EntityStore> store, @Nonnull UUID player) {
        for (PlayerRef candidate : world.getPlayerRefs()) {
            if (!player.equals(candidate.getUuid())) {
                continue;
            }
            Ref<EntityStore> ref = candidate.getReference();
            if (ref != null && ref.isValid() && ref.getStore() == store) {
                return candidate;
            }
        }
        return null;
    }
}
