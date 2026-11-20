package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The Wanted line (DESIGN 5.3): each in-game week one missing piece the town can reach; placing it that week pays
 * double curator reputation, once per piece for ever ({@code TownMuseum.wantedPaid}).
 * OWNER: m2-extras (Wave 3). Empty in B0: nothing is wanted and no bonus is paid.
 * Callers: m2-screens (the Ledger shows {@link #wanted}); m2-mounts (MuseumDonations calls {@link #claim} when it
 * pays a placing's curator reputation).
 */
public final class MuseumWanted {
    private MuseumWanted() {}

    /** The last game day read on each town's HOME world thread (m2-glue; m2-screens' review). */
    private static final java.util.Map<UUID, Long> HOME_DAY = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Home world thread. The Wanted week is counted in the town's HOME world days, whatever world the reader stands
     * in (the interior has a clock of its own). The open, every reconcile and every placing note the day here.
     */
    public static void noteHomeDay(@Nonnull UUID townId, long homeEpochDay) {
        HOME_DAY.put(townId, homeEpochDay);
    }

    /**
     * Any thread. The day to pass to {@link #wanted} and {@link #claim}: the town's home world day as last noted, or
     * {@code ownDay} when this server run never read it (the reader is then in the home world or nothing was opened).
     */
    public static long homeDay(@Nonnull UUID townId, long ownDay) {
        Long noted = HOME_DAY.get(townId);
        return noted == null ? ownDay : noted;
    }

    /**
     * The piece wanted this week as a slot key {@code wing:itemId}, or null. Derived from the town id and the game
     * week, weighted by each exhibit's {@code wantedWeight}; nothing is stored for the choice itself.
     */
    @Nullable
    public static String wanted(@Nonnull UUID townId, @Nullable TownMuseum museum, long gameEpochDay) {
        return null;
    }

    /**
     * Town thread, under the placing's reservation. True when this placing is this week's wanted piece and its bonus
     * was never paid: the bonus is then marked paid in the record and the caller doubles the curator reputation.
     */
    public static boolean claim(@Nonnull UUID townId, @Nonnull TownMuseum museum, @Nonnull String wingId, @Nonnull String itemId, long gameEpochDay) {
        return false;
    }

    /** Called once from MuseumBootstrap.register. */
    static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {}
}
