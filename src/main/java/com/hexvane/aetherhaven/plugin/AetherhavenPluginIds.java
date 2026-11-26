package com.hexvane.aetherhaven.plugin;

import com.hypixel.hytale.common.plugin.PluginIdentifier;
import javax.annotation.Nonnull;

/** Stable {@link PluginIdentifier} constants for Aetherhaven subplugins. */
public final class AetherhavenPluginIds {
    public static final String GROUP = "Hexvane";

    public static final PluginIdentifier CORE = id("Aetherhaven");
    public static final PluginIdentifier PATH_DESIGNER = id("PathDesigner");
    public static final PluginIdentifier PATROL_ROUTES = id("PatrolRoutes");
    public static final PluginIdentifier RTS = id("Rts");
    public static final PluginIdentifier FLOATING_GIFTS = id("FloatingGifts");
    public static final PluginIdentifier BARD = id("Bard");
    public static final PluginIdentifier REPUTATION = id("Reputation");
    public static final PluginIdentifier CONSTRUCTION = id("Construction");
    public static final PluginIdentifier PRODUCTION = id("Production");
    public static final PluginIdentifier PLOT_CREATOR = id("PlotCreator");
    public static final PluginIdentifier QUESTS = id("Quests");
    public static final PluginIdentifier DIALOGUE = id("Dialogue");
    public static final PluginIdentifier VILLAGERS = id("Villagers");
    public static final PluginIdentifier ECONOMY = id("Economy");
    public static final PluginIdentifier COMMERCE = id("Commerce");
    public static final PluginIdentifier GUILD = id("Guild");
    public static final PluginIdentifier JEWELRY = id("Jewelry");
    public static final PluginIdentifier REPUTATION_UNLOCKS = id("ReputationUnlocks");
    public static final PluginIdentifier ADMIN_TOOLS = id("AdminTools");
    public static final PluginIdentifier WORLD_NPCS = id("WorldNpcs");
    public static final PluginIdentifier FESTIVALS = id("Festivals");
    public static final PluginIdentifier MUSEUM = id("Museum");
    public static final PluginIdentifier ARCHAEOLOGY = id("Archaeology");
    public static final PluginIdentifier CRITTERS = id("Critters");
    public static final PluginIdentifier MAIL = id("Mail");
    public static final PluginIdentifier LOCKPICKING = id("Lockpicking");
    public static final PluginIdentifier CHARTER_RING = id("CharterRing");
    public static final PluginIdentifier DEEDED_LOTS = id("DeededLots");
    public static final PluginIdentifier RENTABLE_SHOPS = id("RentableShops");
    public static final PluginIdentifier SAPLING_SHEARS = id("SaplingShears");
    public static final PluginIdentifier BRIDGE_BUILDER = id("BridgeBuilder");
    public static final PluginIdentifier NOTICE_BOARD = id("NoticeBoard");
    public static final PluginIdentifier TOWN_PROJECTS = id("TownProjects");
    public static final PluginIdentifier STABLES = id("Stables");
    public static final PluginIdentifier FESTIVAL_TROPHIES = id("FestivalTrophies");
    public static final PluginIdentifier VILLAGER_TUTORS = id("VillagerTutors");
    public static final PluginIdentifier LANDMARKS = id("Landmarks");

    private AetherhavenPluginIds() {}

    @Nonnull
    public static PluginIdentifier id(@Nonnull String name) {
        return new PluginIdentifier(GROUP, name);
    }
}
