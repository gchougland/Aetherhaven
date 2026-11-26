package com.hexvane.aetherhaven.dialogue;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hexvane.aetherhaven.inventory.ItemTags;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The dialogue condition {@code item_tag}: carried items counted by the tags their item JSON declares. */
class ItemTagConditionTest {
    /** A player who carries the given number of items per tag. */
    private static DialogueConditionEvaluator carrying(Map<String, Integer> byTag) {
        return new DialogueConditionEvaluator(new DialogueWorldView() {
            @Override public boolean hasAchievement(String id) { return false; }
            @Override public boolean getFlag(String id) { return false; }
            @Override public boolean hasItem(Ref<EntityStore> p, Store<EntityStore> s, String itemId, int minCount) { return false; }
            @Override public boolean isVillagerInTown(String villagerId) { return false; }
            @Override public int countItemsWithTag(Ref<EntityStore> p, Store<EntityStore> s, String tag) {
                return byTag.getOrDefault(tag, 0);
            }
        });
    }

    private static JsonObject json(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }

    @Test
    void rawTagsMatchByKeyAndValueOrByKeyAlone() {
        Map<String, String[]> tags = new HashMap<>();
        tags.put("Family", new String[] {"CozyBugs", "Critter"});
        tags.put("Type", new String[] {"Jar"});
        assertTrue(ItemTags.matches(tags, "Family=CozyBugs"));
        assertTrue(ItemTags.matches(tags, " Family = Critter "));
        assertTrue(ItemTags.matches(tags, "Type"));
        assertFalse(ItemTags.matches(tags, "Family=Fish"));
        assertFalse(ItemTags.matches(tags, "family=CozyBugs"), "keys are matched exactly");
        assertFalse(ItemTags.matches(tags, "Rarity"));
        assertFalse(ItemTags.matches(tags, "Family="));
        assertFalse(ItemTags.matches(tags, "=CozyBugs"));
        assertFalse(ItemTags.matches(tags, ""));
        assertFalse(ItemTags.matches(tags, null));
        assertFalse(ItemTags.matches(null, "Family=CozyBugs"));
        assertFalse(ItemTags.matches(Map.of(), "Family"));
    }

    @Test
    void theConditionCountsCarriedItemsOfTheTag() {
        DialogueConditionEvaluator three = carrying(Map.of("Family=CozyBugs", 3));
        assertTrue(three.evaluate(json("{\"type\":\"item_tag\",\"tag\":\"Family=CozyBugs\",\"count\":3}"), null, null, null));
        assertTrue(three.evaluate(json("{\"type\":\"item_tag\",\"tag\":\"Family=CozyBugs\"}"), null, null, null), "count defaults to 1");
        assertFalse(three.evaluate(json("{\"type\":\"item_tag\",\"tag\":\"Family=CozyBugs\",\"count\":4}"), null, null, null));
        assertFalse(three.evaluate(json("{\"type\":\"item_tag\",\"tag\":\"Family=Fish\"}"), null, null, null));
    }

    @Test
    void aConditionWithNoTagIsFalseAndAZeroCountMeansOne() {
        DialogueConditionEvaluator none = carrying(Map.of());
        assertFalse(none.evaluate(json("{\"type\":\"item_tag\"}"), null, null, null));
        assertFalse(none.evaluate(json("{\"type\":\"item_tag\",\"tag\":\"Family=CozyBugs\",\"count\":0}"), null, null, null));
        assertTrue(carrying(Map.of("Family=CozyBugs", 1))
            .evaluate(json("{\"type\":\"item_tag\",\"tag\":\"Family=CozyBugs\",\"count\":0}"), null, null, null));
    }

    @Test
    void itWorksInsideAndOrNot() {
        DialogueConditionEvaluator two = carrying(Map.of("Family=CozyBugs", 2));
        assertTrue(two.evaluate(json(
            "{\"type\":\"not\",\"condition\":{\"type\":\"item_tag\",\"tag\":\"Family=CozyBugs\",\"count\":3}}"), null, null, null));
    }
}
