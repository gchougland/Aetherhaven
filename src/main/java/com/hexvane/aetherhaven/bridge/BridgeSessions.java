package com.hexvane.aetherhaven.bridge;

import com.hypixel.hytale.protocol.packets.player.ShowTriggerVolumePastePrefabPreview;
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
        int width = BridgePlan.DECK_WIDTH;
        @Nullable
        ShowTriggerVolumePastePrefabPreview preview;
        /**
         * Set while blocks are being placed, so a second bridge cannot start on top of the first. It is a deadline
         * and not a flag: if a world closes in the middle of a build, the player is not locked out for good.
         */
        private long buildingUntilMillis;
        /** Deck blocks of the plan last shown, or -1 when no plan is shown. Read by the held-tool HUD. */
        int plannedLength = -1;
        /** What the plan last shown costs, in the player's language, or null. */
        @Nullable
        String plannedCost;
        /** Why the plan last shown cannot be built, or null when nothing protected is in its way. */
        @Nullable
        com.hypixel.hytale.server.core.Message plannedBlocker;
        /** When the guide line from the first end was last drawn, and whether it is on screen. */
        long guideDrawnAtMillis;
        boolean guideShown;
        /** Bumped on every change the HUD shows, so it only redraws when something changed. */
        int revision;

        boolean isBuilding() {
            return System.currentTimeMillis() < buildingUntilMillis;
        }

        void startBuilding() {
            buildingUntilMillis = System.currentTimeMillis() + BUILD_LOCK_MILLIS;
            revision++;
        }

        void stopBuilding() {
            buildingUntilMillis = 0L;
            revision++;
        }

        void clearEnds() {
            first = null;
            second = null;
            clearPlan();
        }

        void clearPlan() {
            preview = null;
            plannedLength = -1;
            plannedCost = null;
            plannedBlocker = null;
            revision++;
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

    /** The session of a player who has used the tool, or null. Never creates one. */
    @Nullable
    static Session peek(@Nonnull UUID player) {
        return SESSIONS.get(player);
    }

    static void clearAll() {
        SESSIONS.clear();
    }
}
