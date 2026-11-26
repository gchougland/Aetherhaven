package com.hexvane.aetherhaven.landmark.roster;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import javax.annotation.Nonnull;

/**
 * Guardian rosters and clearing (design 7). Called once from {@code LandmarksBootstrap.register}.
 *
 * <p>The systems are always registered (so the entity store layout does not depend on the switch); each returns at
 * once while {@code LandmarksFeature} is off or the world has no landmark. The once a second pass starts only when a
 * spawn marker loads with the feature on.
 */
public final class LandmarkRosterBootstrap {
    private LandmarkRosterBootstrap() {}

    public static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {
        var registry = host.getEntityStoreRegistry();
        registry.registerSystem(new RosterSystems.MarkerTracker());
        registry.registerSystem(new RosterSystems.FreshSpawnTagger());
        registry.registerSystem(new RosterSystems.LoadedMemberTagger());
        registry.registerSystem(new RosterSystems.MemberDeathSystem());
        core.registerAetherhavenSubcommand(new LandmarkRosterCommand());
        // One line per clearing, so a server log shows how often the event went out.
        com.hexvane.aetherhaven.plugin.CuriosityEvents.subscribe(com.hexvane.aetherhaven.plugin.CuriosityEvents.LANDMARK_CLEARED,
            e -> LOG.atInfo().log("Event %s landmark=%s player=%s", e.type(), e.get("landmarkId"), e.playerUuid()));
    }

    private static final com.hypixel.hytale.logger.HytaleLogger LOG = com.hypixel.hytale.logger.HytaleLogger.forEnclosingClass();
}
