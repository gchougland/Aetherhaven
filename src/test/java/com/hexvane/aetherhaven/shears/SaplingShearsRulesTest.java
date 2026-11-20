package com.hexvane.aetherhaven.shears;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hexvane.aetherhaven.production.NativeTimberGrowth;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.TreeSet;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("curiosities")
class SaplingShearsRulesTest {
    private static final Path ITEM = Path.of("src/main/resources/Server/Item/Items/Aetherhaven/Aetherhaven_Sapling_Shears.json");

    private static SaplingShearsRules shipped() throws Exception {
        try (InputStream in = SaplingShearsRulesTest.class.getResourceAsStream("/Server/Aetherhaven/Shears/sapling_shears.json")) {
            assertNotNull(in, "sapling_shears.json must ship on the classpath");
            return SaplingShearsRules.merge(List.of(SaplingShearsRules.parse(new InputStreamReader(in, StandardCharsets.UTF_8))));
        }
    }

    @Test
    void shippedDataHasTheTuningInData() throws Exception {
        SaplingShearsRules rules = shipped();
        assertEquals("Aetherhaven_Sapling_Shears", rules.shearsItemId());
        assertEquals(0.25, rules.dropChance(), 1e-9);
        assertEquals(1, rules.wearPerLeaf());
        assertTrue(rules.leaves().size() >= 30, "expected every vanilla tree, found " + rules.leaves().size());
        assertTrue(rules.isShears("Aetherhaven_Sapling_Shears"));
        assertFalse(rules.isShears("Tool_Shears_Basic"));
        assertEquals(List.of("Plant_Sapling_Oak"), rules.saplingsFor("Plant_Leaves_Oak"));
        assertEquals(List.of(), rules.saplingsFor("Rock_Stone"));
    }

    @Test
    void seededRollsAreRepeatableAndNearTheChance() throws Exception {
        SaplingShearsRules rules = shipped();
        int hits = 0;
        SplittableRandom random = new SplittableRandom(20261119L);
        int n = 20000;
        for (int i = 0; i < n; i++) {
            String s = rules.rollSapling("Plant_Leaves_Oak", random);
            if (s != null) {
                assertEquals("Plant_Sapling_Oak", s);
                hits++;
            }
        }
        double rate = hits / (double) n;
        assertTrue(rate > 0.23 && rate < 0.27, "rate " + rate);

        SplittableRandom a = new SplittableRandom(7L);
        SplittableRandom b = new SplittableRandom(7L);
        for (int i = 0; i < 200; i++) {
            assertEquals(rules.rollSapling("Plant_Leaves_Bottle", a), rules.rollSapling("Plant_Leaves_Bottle", b));
        }
    }

    @Test
    void sharedLeavesCanGiveEveryTreeThatUsesThem() throws Exception {
        SaplingShearsRules rules = shipped();
        Set<String> seen = new HashSet<>();
        SplittableRandom random = new SplittableRandom(3L);
        for (int i = 0; i < 2000; i++) {
            String s = rules.rollSapling("Plant_Leaves_Bottle", random);
            if (s != null) seen.add(s);
        }
        assertEquals(Set.of("Plant_Sapling_Bottletree", "Plant_Sapling_Gumboab"), seen);
    }

    @Test
    void unmappedLeavesAndZeroChanceNeverDrop() {
        SaplingShearsRules never = new SaplingShearsRules(null, 0.0, 1, null, null, Map.of("Plant_Leaves_Oak", List.of("Plant_Sapling_Oak")));
        SaplingShearsRules always = new SaplingShearsRules(null, 1.0, 1, null, null, Map.of("Plant_Leaves_Oak", List.of("Plant_Sapling_Oak")));
        SplittableRandom random = new SplittableRandom(1L);
        for (int i = 0; i < 100; i++) {
            assertNull(never.rollSapling("Plant_Leaves_Oak", random));
            assertEquals("Plant_Sapling_Oak", always.rollSapling("Plant_Leaves_Oak", random));
            assertNull(always.rollSapling("Plant_Leaves_Birch", random));
            assertNull(always.rollSapling(null, random));
        }
        SaplingShearsRules clamped = new SaplingShearsRules(" ", 7.0, -3, " ", null, null);
        assertEquals(SaplingShearsRules.DEFAULT_SHEARS_ITEM_ID, clamped.shearsItemId());
        assertEquals(1.0, clamped.dropChance(), 1e-9);
        assertEquals(0, clamped.wearPerLeaf());
        assertNull(clamped.snipSoundEventId());
    }

    @Test
    void aPackFileAddsLeavesButTheModFileKeepsItsTuning() throws Exception {
        SaplingShearsRules.FileData mod = SaplingShearsRules.parse(new StringReader(
            "{\"dropChance\":0.25,\"leaves\":{\"Plant_Leaves_Oak\":[\"Plant_Sapling_Oak\"]}}"));
        SaplingShearsRules.FileData pack = SaplingShearsRules.parse(new StringReader(
            "{\"dropChance\":0.9,\"leaves\":{\"Plant_Leaves_Oak\":[\"Plant_Sapling_Oak\",\"My_Sapling\"],\"My_Leaves\":[\"My_Sapling\"]}}"));
        SaplingShearsRules merged = SaplingShearsRules.merge(List.of(mod, pack));
        assertEquals(0.25, merged.dropChance(), 1e-9);
        assertEquals(List.of("Plant_Sapling_Oak", "My_Sapling"), merged.saplingsFor("Plant_Leaves_Oak"));
        assertEquals(List.of("My_Sapling"), merged.saplingsFor("My_Leaves"));
    }

    @Test
    void everyTreeTheSingingGroveGrowsHasALeafThatGivesItsSapling() throws Exception {
        Set<String> given = shipped().allSaplings();
        List<String> missing = new ArrayList<>();
        int grove = 0;
        for (NativeTimberGrowth.Species species : NativeTimberGrowth.species()) {
            // Other tests register made-up species into the same static registry; only vanilla saplings count here.
            if (!species.sapling().startsWith("Plant_Sapling_")) {
                continue;
            }
            grove++;
            if (!given.contains(species.sapling())) {
                missing.add(species.sapling());
            }
        }
        assertTrue(grove >= 30, "expected the grove's native trees, found " + grove);
        assertTrue(missing.isEmpty(), "Grove saplings no leaf gives: " + missing);
    }

    @Test
    void theItemIsCraftedAtTheTownPlanningDeskAndWears() throws Exception {
        JsonObject item = JsonParser.parseString(Files.readString(ITEM)).getAsJsonObject();
        assertEquals("Tool_Shears_Basic", item.get("Parent").getAsString());
        assertTrue(item.get("MaxDurability").getAsInt() > 0);
        JsonObject recipe = item.getAsJsonObject("Recipe");
        Map<String, Integer> inputs = new HashMap<>();
        for (var e : recipe.getAsJsonArray("Input")) {
            JsonObject o = e.getAsJsonObject();
            inputs.put(o.get("ItemId").getAsString(), o.get("Quantity").getAsInt());
        }
        assertEquals(Map.of("Ingredient_Bar_Iron", 5, "Ingredient_Stick", 5), inputs);
        assertEquals("Aetherhaven_TownPlanningDesk",
            recipe.getAsJsonArray("BenchRequirement").get(0).getAsJsonObject().get("Id").getAsString());
        try (InputStream in = SaplingShearsRulesTest.class.getResourceAsStream("/Server/Languages/en-US/aetherhaven_shears.lang")) {
            assertNotNull(in);
            String lang = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(lang.contains("items.Aetherhaven_Sapling_Shears.name="));
            assertTrue(lang.contains("items.Aetherhaven_Sapling_Shears.description="));
        }
    }

    @Test
    void everyMappedIdIsInTheReleaseGame() throws Exception {
        String appData = System.getenv("APPDATA");
        assumeTrue(appData != null, "No APPDATA, so no installed game");
        Path assets = Path.of(appData, "Hytale/install/release/package/game/latest/Assets.zip");
        assumeTrue(Files.isRegularFile(assets), "Release Assets.zip is not installed here");
        Set<String> items = new HashSet<>();
        Set<String> sounds = new HashSet<>();
        Set<String> particles = new HashSet<>();
        boolean leafTexture;
        try (ZipFile zip = new ZipFile(assets.toFile())) {
            leafTexture = zip.getEntry("Common/Particles/Textures/Nature/Leave_GS.png") != null;
            zip.stream().forEach(e -> {
                String name = e.getName();
                String file = name.substring(name.lastIndexOf('/') + 1);
                if (name.startsWith("Server/Item/Items/") && file.endsWith(".json")) {
                    items.add(file.substring(0, file.length() - 5));
                } else if (name.startsWith("Server/Audio/SoundEvents/") && file.endsWith(".json")) {
                    sounds.add(file.substring(0, file.length() - 5));
                } else if (name.startsWith("Server/Particles/") && file.endsWith(".particlesystem")) {
                    particles.add(file.substring(0, file.length() - ".particlesystem".length()));
                }
            });
        }
        SaplingShearsRules rules = shipped();
        Set<String> missing = new TreeSet<>();
        for (var e : rules.leaves().entrySet()) {
            if (!items.contains(e.getKey())) missing.add(e.getKey());
            for (String s : e.getValue()) if (!items.contains(s)) missing.add(s);
        }
        for (String id : List.of("Tool_Shears_Basic", "Ingredient_Bar_Iron", "Ingredient_Stick")) {
            if (!items.contains(id)) missing.add(id);
        }
        if (!sounds.contains(rules.snipSoundEventId())) missing.add("sound " + rules.snipSoundEventId());
        assertTrue(missing.isEmpty(), "Not in release 0.7.7: " + missing);
        // The snip puff is the mod's own particle; it borrows the vanilla leaf texture.
        assertTrue(Files.isRegularFile(Path.of("src/main/resources/Server/Particles/Aetherhaven/Shears/"
            + rules.snipParticleSystemId() + ".particlesystem")), "snip particle file");
        assertTrue(particles.contains("Block_Break_Leaves_Light"), "vanilla leaf particle the snip puff copies");
        assertTrue(leafTexture, "vanilla leaf particle texture");
    }
}
