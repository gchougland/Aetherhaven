package com.hexvane.aetherhaven.museum;

import java.util.Map;

/**
 * Museum exhibits whose survival source the test index ({@code GameItems}) cannot see, each with the source that was
 * checked by hand against the 0.7.7 assets (notes: {@code _notes/v5/museum2/sources.md}). The index reads recipes, drop
 * lists, explicit gathering drops, traders and the mod's shops, loot and production; it does not read code, salvage
 * recipes, farm fields or blocks that drop themselves where world prefabs place them.
 */
final class MuseumSourcesOutsideTheIndex {
    private MuseumSourcesOutsideTheIndex() {}

    private static final String NET = "caught in the wild with the Critter Net (CritterCatchPolicy)";
    private static final String TROPHY = "festival trophy handed out from code (TrophyRules)";
    private static final String DIG = "dug up at dig spots or found in strongboxes (Archaeology/loot.json, Lockpicking/Strongboxes)";
    private static final String NOTE = "a breakable note block standing on desks in world encounter prefabs (Orbis/Goblins)";
    private static final String TEMPLE = "a note block in the Forgotten_Temple_Goblins instance, entered by the portal of the world's temple monuments";
    private static final String DEEPWORKS = "a note block in The_Deepworks instance, whose key (PortalKey_The_Deepworks) is made at the goblin bench in the Forgotten Temple";

    static final Map<String, String> REASONS = Map.ofEntries(
        Map.entry("Aetherhaven_Geode", "a bonus drop while mining stone, from code (PlayerBlockBreakBonusSystem)"),
        Map.entry("Aetherhaven_Snowball", "festival prize handed out from code (SnowballIds)"),
        Map.entry("Aetherhaven_Corin_Plushie", "festival prize handed out from code (MarketIds)"),
        Map.entry("Aetherhaven_Golden_Harvest", "town farm fields (Production/farm_fields.json)"),
        Map.entry("Ingredient_Hide_Storm", "salvaged from mithril gear (Server/Item/Recipes/Salvage)"),
        Map.entry("Plant_Fruit_Mango", "harvest block on the Jungle2 Boulder_Red tree prefabs"),
        Map.entry("Plant_Fruit_Coconut", "harvest block on the palm tree prefabs and in Klops caves"),
        Map.entry("Plant_Fruit_Azure", "harvest block on the azure tree prefabs"),
        Map.entry("Plant_Crop_Mushroom_Glowing_Blue", "harvest block in cave, crypt and goblin lair prefabs"),
        Map.entry("Deco_Coral_Shell_Urchin", "harvest block on the counters of Klops cave homes"),
        Map.entry("Aetherhaven_Artifact_Kweebec_Seed_Urn", DIG),
        Map.entry("Aetherhaven_Artifact_Kweebec_Elder_Carving", DIG),
        Map.entry("Aetherhaven_Artifact_Trork_War_Tally", DIG),
        Map.entry("Aetherhaven_Artifact_Feran_Moon_Mask", DIG),
        Map.entry("Aetherhaven_Artifact_Tidecaller_Shell", DIG),
        Map.entry("Aetherhaven_Artifact_Scribes_Inkwell", DIG),
        Map.entry("Aetherhaven_Artifact_Lost_Charter", DIG),
        Map.entry("Aetherhaven_Artifact_Old_Road_Watcher", DIG),
        Map.entry("Aetherhaven_Artifact_Founders_Chart", DIG),
        Map.entry("Aetherhaven_Artifact_Petrified_Heartberry", DIG),
        Map.entry("Aetherhaven_Artifact_Outlander_Hoard", DIG),
        Map.entry("Aetherhaven_Artifact_Sunstone_Idol", DIG),
        Map.entry("Lore_Note_Enkindled_Journal_Rite", NOTE),
        Map.entry("Lore_Note_Enkindled_Journal_Vermin", NOTE),
        Map.entry("Lore_Note_Enkindled_Ledger_Trade", NOTE),
        Map.entry("Lore_Note_Enkindled_Letter_Workshops", NOTE),
        Map.entry("Lore_Note_Goblin_Feastmaster_Menu", NOTE),
        Map.entry("Lore_Note_Goblin_Why_Purple", NOTE),
        // p3-rooms: placed only in the chunks of two instances (Server/Instances/*/chunks, zstd), never in a prefab
        Map.entry("Lore_Note_Goblin_Commission_Abandoned_Parts", TEMPLE),
        Map.entry("Lore_Note_Died_Improperly", DEEPWORKS),
        Map.entry("Lore_Note_Enkindled_Research_Gateways", DEEPWORKS),
        Map.entry("Lore_Note_Goblin_Musings_Too_Heavy", DEEPWORKS),
        Map.entry("Lore_Note_Goblin_Musings_Translocation", DEEPWORKS),
        Map.entry("Lore_Note_Goblin_Poem", DEEPWORKS),
        Map.entry("Aetherhaven_Critter_Frog_Blue", NET), Map.entry("Aetherhaven_Critter_Frog_Green", NET),
        Map.entry("Aetherhaven_Critter_Frog_Orange", NET), Map.entry("Aetherhaven_Critter_Gecko", NET),
        Map.entry("Aetherhaven_Critter_Meerkat", NET), Map.entry("Aetherhaven_Critter_Mouse", NET),
        Map.entry("Aetherhaven_Critter_Squirrel", NET), Map.entry("Aetherhaven_Critter_Sparrow", NET),
        Map.entry("Aetherhaven_Critter_Finch_Green", NET), Map.entry("Aetherhaven_Critter_Bluebird", NET),
        Map.entry("Aetherhaven_Critter_Crab", NET), Map.entry("Aetherhaven_Critter_Rabbit", NET),
        Map.entry("Aetherhaven_Critter_Snail_Frost", NET),
        Map.entry("Aetherhaven_Trophy_Carnival", TROPHY), Map.entry("Aetherhaven_Trophy_Hallows_Eve", TROPHY),
        Map.entry("Aetherhaven_Trophy_Market", TROPHY), Map.entry("Aetherhaven_Trophy_New_Life", TROPHY),
        Map.entry("Aetherhaven_Trophy_Pig_Race", TROPHY), Map.entry("Aetherhaven_Trophy_Snowball", TROPHY),
        Map.entry("Aetherhaven_Trophy_Tree_Climbing", TROPHY), Map.entry("Aetherhaven_Trophy_Wintertide", TROPHY));
}
