package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Screen S5 (DESIGN 6): the Prep Desk's report, "14 pieces placed" grouped by room, with "Take me there" per room.
 * OWNER: m2-screens. A plain class in B0 (no page superclass, no .ui template).
 * Callers: m2-mounts (MuseumDonations.useCrate, after the Prep Desk took something).
 */
public final class MuseumPrepReportPage {
    private MuseumPrepReportPage() {}

    /** One piece the desk placed. {@code setCompleted} is the set id this piece finished, or null. */
    public record Placed(@Nonnull String roomId, @Nonnull String wingId, @Nonnull String itemId, @Nullable String setCompleted) {}

    /** One carried piece the desk did not take, and why (a language key of the refusal line). */
    public record Refused(@Nonnull String itemId, @Nonnull String reasonLangKey) {}

    /** What one Use of the Prep Desk did. */
    public record Report(@Nonnull List<Placed> placed, @Nonnull List<Refused> refused) {
        public Report {
            placed = List.copyOf(placed);
            refused = List.copyOf(refused);
        }
    }

    /** World thread of the interior, never inside an interaction tick. Returns false when nothing was opened (B0: always). */
    public static boolean open(
        @Nonnull Ref<EntityStore> player, @Nonnull Store<EntityStore> store, @Nonnull PlayerRef playerRef, @Nonnull UUID townId, @Nonnull Report report
    ) {
        return false;
    }

    /** Called once from MuseumBootstrap.register. */
    static void register(@Nonnull AetherhavenPlugin core) {}
}
