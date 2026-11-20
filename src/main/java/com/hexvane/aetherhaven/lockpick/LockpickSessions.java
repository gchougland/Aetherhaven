package com.hexvane.aetherhaven.lockpick;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import javax.annotation.Nonnull;

/**
 * The lock each player is working on, one per strongbox tier. Closing the page keeps the lock as it was, broken picks
 * included, so leaving and coming back cannot turn a rough attempt into a clean open. Kept in memory only: after a
 * server restart the box has a fresh lock.
 */
public final class LockpickSessions {
    private static final Map<String, LockPuzzle> OPEN = new ConcurrentHashMap<>();
    private static final AtomicLong SALT = new AtomicLong(System.nanoTime());

    private LockpickSessions() {}

    /** The lock this player has in hand for the tier, or a new one cut for their level. */
    @Nonnull
    public static LockPuzzle lockFor(@Nonnull UUID player, @Nonnull StrongboxTier tier, int level) {
        return OPEN.computeIfAbsent(key(player, tier), ignored -> {
            long seed = player.getLeastSignificantBits() ^ (SALT.incrementAndGet() * 0x9E3779B97F4A7C15L);
            return tier.newPuzzle(level, seed);
        });
    }

    /** Forgets the lock once its box is open and gone. */
    public static void finish(@Nonnull UUID player, @Nonnull StrongboxTier tier) {
        OPEN.remove(key(player, tier));
    }

    public static void clear() {
        OPEN.clear();
    }

    private static String key(UUID player, StrongboxTier tier) {
        return player + "|" + tier.id();
    }
}
