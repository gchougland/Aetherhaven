package com.hexvane.aetherhaven.bridge;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * What each player has marked with the Bridge Builder. Kept in memory only: a plan that was not built is forgotten
 * when the server stops, and nothing about it is saved with the player.
 */
final class BridgeSessions {
    /** One end of a bridge: the solid block on a bank that the player pressed on. */
    record End(int x, int y, int z) {}

    static final class Session {
        @Nullable
        String worldName;
        @Nullable
        End first;
        @Nullable
        End second;
        /** Position in the style cycle. Kept after a bridge is built, so the next one starts in the same style. */
        int styleIndex;
        /**
         * Set while blocks are being placed, so a second bridge cannot start on top of the first. It is a deadline
         * and not a flag: if a world closes in the middle of a build, the player is not locked out for good.
         */
        private long buildingUntilMillis;

        boolean isBuilding() {
            return System.currentTimeMillis() < buildingUntilMillis;
        }

        void startBuilding() {
            buildingUntilMillis = System.currentTimeMillis() + BUILD_LOCK_MILLIS;
        }

        void stopBuilding() {
            buildingUntilMillis = 0L;
        }

        void clearEnds() {
            first = null;
            second = null;
        }
    }

    /** Far longer than the few world tasks a bridge takes. */
    private static final long BUILD_LOCK_MILLIS = 20_000L;

    private static final Map<UUID, Session> SESSIONS = new ConcurrentHashMap<>();

    private BridgeSessions() {}

    @Nonnull
    static Session of(@Nonnull UUID player) {
        return SESSIONS.computeIfAbsent(player, ignored -> new Session());
    }

    static void clearAll() {
        SESSIONS.clear();
    }
}
