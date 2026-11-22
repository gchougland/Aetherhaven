package com.hexvane.aetherhaven.shopspot;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.museum.MuseumCatalog;
import com.hexvane.aetherhaven.museum.MuseumNotesRead;
import com.hexvane.aetherhaven.museum.MuseumPlanGenerator;
import com.hexvane.aetherhaven.museum.MuseumService;
import com.hexvane.aetherhaven.museum.MuseumWing;
import com.hexvane.aetherhaven.museum.TownMuseum;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BiPredicate;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The tooltip line "The Museum would take this." on an item the player's town Museum has not put on show yet. It rides
 * on the shop price tooltip: {@link ShopPriceTooltipPacketAdapter} adds it to the same outbound inventory packets, after
 * the gold line, without touching the item on the server.
 *
 * <p>Cost: the packet path only reads an immutable per-town snapshot (the set of item ids the Museum still wants). The
 * snapshot is built on the town's home world thread, where the Museum record is written, and a slow poll compares a
 * fingerprint of the record there; when a piece is placed or taken back the snapshot is rebuilt and the town's online
 * members are sent their inventories again, the way a price change refreshes the gold line. A world without a town or a
 * town without a Museum never builds anything.
 */
public final class MuseumExhibitTooltip {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    static final String LINE_KEY = "aetherhaven_shop.aetherhaven.shop.items.tooltipMuseumWants";
    /** A soft rose, in the mod's maroon family, so it reads apart from the gold price line. */
    private static final String LINE_COLOR = "#e3a5a5";
    private static final long POLL_SECONDS = 2;

    /** What one town's Museum still wants. {@code wanted} is empty when the town has no Museum. */
    record Snapshot(long fingerprint, boolean hasMuseum, Set<String> wanted) {}

    private static final Map<UUID, Snapshot> TOWNS = new ConcurrentHashMap<>();
    private static final Set<UUID> BUILDING = ConcurrentHashMap.newKeySet();
    private static final Message LINE = Message.translation(LINE_KEY).color(LINE_COLOR);
    @Nullable
    private static ScheduledFuture<?> poll;

    private MuseumExhibitTooltip() {}

    /** Starts the slow poll. Called with the price tooltip adapter's registration. */
    static synchronized void start() {
        if (poll == null) {
            poll = HytaleServer.SCHEDULED_EXECUTOR.scheduleWithFixedDelay(
                MuseumExhibitTooltip::pollTowns, POLL_SECONDS, POLL_SECONDS, TimeUnit.SECONDS);
        }
    }

    static synchronized void stop() {
        if (poll != null) {
            poll.cancel(false);
            poll = null;
        }
        TOWNS.clear();
        BUILDING.clear();
    }

    @Nonnull
    static Message line() {
        return LINE;
    }

    /**
     * Any thread (the packet path). The item ids this player's town Museum would still take, or null when there are
     * none to show: no Museum feature, no town, no town with a Museum, or its snapshot is not built yet (it is then
     * asked for, and the inventory is sent again once it is ready).
     */
    @Nullable
    static Set<String> wantedFor(@Nonnull UUID playerUuid) {
        if (!MuseumService.available()) {
            return null;
        }
        List<TownRecord> towns;
        try {
            towns = AetherhavenWorldRegistries.listTownsForPlayerAcrossWorlds(playerUuid);
        } catch (RuntimeException e) {
            return null;
        }
        for (TownRecord town : towns) {
            Snapshot snapshot = TOWNS.get(town.getTownId());
            if (snapshot == null) {
                requestBuild(town.getTownId(), town.getWorldName());
                continue;
            }
            if (snapshot.hasMuseum()) {
                return snapshot.wanted().isEmpty() ? null : snapshot.wanted();
            }
        }
        return null;
    }

    /**
     * Pure: every held item id (an exhibit's own id or one of its aliases) that fills an exhibit not yet on show. A
     * reading-room note is never one.
     *
     * @param hasSeat  whether an exhibit (wing id, exhibit id) has a place to be shown
     * @param shown    whether the town's record holds an exhibit (wing id, exhibit id)
     */
    @Nonnull
    static Set<String> wantedItemIds(
        @Nonnull List<MuseumWing> wings,
        @Nonnull Predicate<String> isNote,
        @Nonnull BiPredicate<String, String> hasSeat,
        @Nonnull BiPredicate<String, String> shown
    ) {
        Set<String> wanted = new HashSet<>();
        for (MuseumWing wing : wings) {
            for (MuseumWing.Exhibit exhibit : wing.exhibits()) {
                String id = exhibit.itemId();
                if (id.isEmpty() || isNote.test(id) || !hasSeat.test(wing.id(), id) || shown.test(wing.id(), id)) {
                    continue;
                }
                wanted.add(id);
                for (String alias : exhibit.alsoAccepts()) {
                    if (alias != null && !alias.isBlank() && !isNote.test(alias)) {
                        wanted.add(alias);
                    }
                }
            }
        }
        return Set.copyOf(wanted);
    }

    /** Pure: a number that changes whenever a piece is placed or taken back. */
    static long fingerprint(boolean hasMuseum, @Nullable TownMuseum museum, int catalogIdentity, int planIdentity) {
        long h = hasMuseum ? 1 : 0;
        h = h * 31 + catalogIdentity;
        h = h * 31 + planIdentity;
        if (museum == null) {
            return h;
        }
        long sum = 0;
        int count = 0;
        for (Map.Entry<String, TownMuseum.WingState> wing : museum.wings().entrySet()) {
            if (wing.getValue() == null) {
                continue;
            }
            for (String itemId : wing.getValue().donated().keySet()) {
                sum += (wing.getKey() + ":" + itemId).hashCode() * 0x9E3779B97F4A7C15L;
                count++;
            }
        }
        return h * 1_000_003L + sum * 31 + count;
    }

    private static void requestBuild(@Nonnull UUID townId, @Nonnull String worldName) {
        if (!BUILDING.add(townId)) {
            return;
        }
        World home = homeWorld(worldName);
        if (home == null) {
            BUILDING.remove(townId);
            return;
        }
        home.execute(() -> {
            try {
                refresh(home, townId);
            } finally {
                BUILDING.remove(townId);
            }
        });
    }

    private static void pollTowns() {
        try {
            for (UUID townId : List.copyOf(TOWNS.keySet())) {
                TownRecord town = AetherhavenWorldRegistries.getTownAcrossWorlds(townId, null);
                if (town == null) {
                    TOWNS.remove(townId);
                    continue;
                }
                if (!anyMemberOnline(town)) {
                    continue;
                }
                requestBuild(townId, town.getWorldName());
            }
        } catch (RuntimeException e) {
            LOG.atWarning().withCause(e).log("Museum tooltip poll failed");
        }
    }

    /** Home world thread. Rebuilds the snapshot when the record changed and sends members their inventories again. */
    private static void refresh(@Nonnull World home, @Nonnull UUID townId) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        TownRecord town = plugin == null ? null : AetherhavenWorldRegistries.getTownAcrossWorlds(townId, null);
        if (town == null) {
            TOWNS.remove(townId);
            return;
        }
        boolean hasMuseum = MuseumService.hasMuseum(plugin, town);
        TownMuseum museum = town.peekMuseum();
        MuseumCatalog catalog = hasMuseum ? MuseumCatalog.current() : MuseumCatalog.empty();
        MuseumPlanGenerator.Plan plan = hasMuseum ? MuseumPlanGenerator.current() : null;
        long fingerprint = fingerprint(hasMuseum, museum, System.identityHashCode(catalog), System.identityHashCode(plan));
        Snapshot old = TOWNS.get(townId);
        if (old != null && old.fingerprint() == fingerprint) {
            return;
        }
        Set<String> wanted = !hasMuseum
            ? Set.of()
            : wantedItemIds(
                catalog.wings(),
                MuseumExhibitTooltip::isNote,
                (wingId, itemId) -> plan == null || plan.isEmpty() || plan.seatFor(wingId, itemId) != null,
                (wingId, itemId) -> museum != null && museum.donation(wingId, itemId) != null
            );
        TOWNS.put(townId, new Snapshot(fingerprint, hasMuseum, wanted));
        if (old != null && old.wanted().equals(wanted) && old.hasMuseum() == hasMuseum) {
            return;
        }
        if (hasMuseum || old != null && old.hasMuseum()) {
            ShopPriceLiveRefresh.afterChangeFor(town::hasMemberOrOwner);
        }
    }

    private static boolean isNote(@Nonnull String itemId) {
        try {
            return MuseumNotesRead.isNote(Item.getAssetMap().getAsset(itemId));
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static boolean anyMemberOnline(@Nonnull TownRecord town) {
        Universe universe = Universe.get();
        if (universe == null) {
            return false;
        }
        for (World world : universe.getWorlds().values()) {
            for (var player : world.getPlayerRefs()) {
                if (town.hasMemberOrOwner(player.getUuid())) {
                    return true;
                }
            }
        }
        return false;
    }

    @Nullable
    private static World homeWorld(@Nonnull String worldName) {
        Universe universe = Universe.get();
        return universe == null ? null : universe.getWorld(worldName);
    }
}
