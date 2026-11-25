package com.hexvane.aetherhaven.lockpick.found;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;
import java.util.function.Predicate;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Each source rolled 10000 times against the shipped data, as the server check does. */
@Tag("curiosities")
class FoundStrongboxSourcesTest {
    private static final Predicate<String> ALL = id -> true;

    private static void rollsMatch(String source, String key) throws IOException {
        StrongboxSources data = FoundStrongboxRulesTest.shipped();
        StrongboxSources.Source s = data.source(source);
        StrongboxSources.Rule rule = FoundStrongboxRules.ruleFor(s, key);
        Random random = new Random(source.hashCode() * 31L + key.hashCode());
        Map<String, Integer> seen = new LinkedHashMap<>();
        int hits = 0;
        for (int i = 0; i < FoundStrongboxSourcesCheckCommand.ROLLS; i++) {
            String tier = FoundStrongboxRules.roll(s, key, random, ALL);
            if (tier != null) {
                hits++;
                seen.merge(tier, 1, Integer::sum);
            }
        }
        FoundStrongboxSourcesCheckCommand.Case c = new FoundStrongboxSourcesCheckCommand.Case(source, key, true);
        assertNull(FoundStrongboxSourcesCheckCommand.compare(c, rule, ALL, hits, seen), source + " " + key + ": " + hits + " " + seen);
    }

    @Test
    void raidWarChestsByRank() throws IOException {
        for (String rank : new String[] {"E", "D", "C", "B", "A", "S", "SS", "SSS"}) {
            rollsMatch("raid", rank);
        }
    }

    @Test
    void washedUpAfterRain() throws IOException {
        rollsMatch("washed", "*");
    }

    @Test
    void rescueCampPayChests() throws IOException {
        rollsMatch("rescue", "*");
        rollsMatch("rescue", "SS");
    }

    @Test
    void worldLootChestsByZone() throws IOException {
        for (String zone : new String[] {"1", "2", "3", "4"}) {
            rollsMatch("lootChest", zone);
        }
    }

    @Test
    void monsterHunterBounties() throws IOException {
        for (String family : new String[] {"bone", "web", "goblin", "cinder", "outlander", "void", "voidspawn"}) {
            rollsMatch("hunt", family);
        }
    }

    @Test
    void theWholeServerCheckPassesOnTheShippedData() throws IOException {
        String text = FoundStrongboxSourcesCheckCommand.run(FoundStrongboxRulesTest.shipped(), ALL, ALL, new Random(20261125L));
        assertTrue(text.startsWith("Found strongbox sources check: PASS"), text);
    }
}
