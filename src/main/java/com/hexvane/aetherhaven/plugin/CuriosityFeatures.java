package com.hexvane.aetherhaven.plugin;

import com.hypixel.hytale.common.plugin.PluginIdentifier;
import com.hypixel.hytale.logger.HytaleLogger;
import javax.annotation.Nonnull;

/** Reloads the data of the 5.0 feature packs whenever the asset catalogs reload. One pack failing never stops the rest. */
public final class CuriosityFeatures {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    private CuriosityFeatures() {}

    public static void reloadCatalogs(@Nonnull ClassLoader loader) {
        reload(AetherhavenPluginIds.MUSEUM, () -> com.hexvane.aetherhaven.museum.MuseumBootstrap.reloadCatalogs(loader));
        reload(AetherhavenPluginIds.ARCHAEOLOGY, () -> com.hexvane.aetherhaven.archaeology.ArchaeologyBootstrap.reloadCatalogs(loader));
        reload(AetherhavenPluginIds.CRITTERS, () -> com.hexvane.aetherhaven.critters.CrittersBootstrap.reloadCatalogs(loader));
        reload(AetherhavenPluginIds.MAIL, () -> com.hexvane.aetherhaven.mail.MailBootstrap.reloadCatalogs(loader));
        reload(AetherhavenPluginIds.LOCKPICKING, () -> com.hexvane.aetherhaven.lockpick.LockpickBootstrap.reloadCatalogs(loader));
        reload(AetherhavenPluginIds.CHARTER_RING, () -> com.hexvane.aetherhaven.charterring.CharterRingBootstrap.reloadCatalogs(loader));
        reload(AetherhavenPluginIds.DEEDED_LOTS, () -> com.hexvane.aetherhaven.lots.LotsBootstrap.reloadCatalogs(loader));
        reload(AetherhavenPluginIds.RENTABLE_SHOPS, () -> com.hexvane.aetherhaven.tenancy.TenancyBootstrap.reloadCatalogs(loader));
        reload(AetherhavenPluginIds.SAPLING_SHEARS,() -> com.hexvane.aetherhaven.shears.ShearsBootstrap.reloadCatalogs(loader));
        reload(AetherhavenPluginIds.BRIDGE_BUILDER, () -> com.hexvane.aetherhaven.bridge.BridgeBootstrap.reloadCatalogs(loader));
        reload(AetherhavenPluginIds.NOTICE_BOARD, () -> com.hexvane.aetherhaven.noticeboard.NoticeBoardBootstrap.reloadCatalogs(loader));
        reload(AetherhavenPluginIds.TOWN_PROJECTS, () -> com.hexvane.aetherhaven.projects.TownProjectsBootstrap.reloadCatalogs(loader));
        reload(AetherhavenPluginIds.STABLES, () -> com.hexvane.aetherhaven.stables.StablesBootstrap.reloadCatalogs(loader));
        reload(AetherhavenPluginIds.FESTIVAL_TROPHIES, () -> com.hexvane.aetherhaven.trophies.TrophiesBootstrap.reloadCatalogs(loader));
        reload(AetherhavenPluginIds.VILLAGER_TUTORS, () -> com.hexvane.aetherhaven.tutors.TutorsBootstrap.reloadCatalogs(loader));
        reload(AetherhavenPluginIds.LANDMARKS, () -> com.hexvane.aetherhaven.landmark.LandmarksBootstrap.reloadCatalogs(loader));
    }

    private static void reload(@Nonnull PluginIdentifier id, @Nonnull Runnable task) {
        if (!AetherhavenFeatures.isEnabledInServerConfig(id)) {
            return;
        }
        try {
            task.run();
        } catch (RuntimeException | LinkageError e) {
            LOGGER.atSevere().withCause(e).log("Failed to load data for feature pack %s", id);
        }
    }
}
