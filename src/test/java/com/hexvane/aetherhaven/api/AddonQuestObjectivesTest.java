package com.hexvane.aetherhaven.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** The registry of objective types addons count. */
class AddonQuestObjectivesTest {
    private final Ref<EntityStore> player = new Ref<>(null, 1);

    @AfterEach
    void clear() {
        AddonQuestObjectives.clearForTests();
    }

    private static JsonObject objective(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }

    @Test
    void withNothingRegisteredEveryTypeIsUnavailable() {
        assertFalse(AddonQuestObjectives.isRegistered("magpies.coins"));
        AddonQuestObjectives.Progress progress =
            AddonQuestObjectives.read(objective("{\"kind\":\"addon\",\"type\":\"magpies.coins\",\"required\":4}"), player, null);
        assertEquals(new AddonQuestObjectives.Progress(false, 0, 4), progress);
        assertFalse(progress.complete());
    }

    @Test
    void aRegisteredTypeIsAskedAndComparedWithRequired() {
        AddonRegistration registration = AddonQuestObjectives.register("magpies.coins", (o, who, store) -> 4);
        assertTrue(AddonQuestObjectives.isRegistered("magpies.coins"));
        assertTrue(AddonQuestObjectives.read(objective("{\"type\":\"magpies.coins\",\"required\":4}"), player, null).complete());
        assertFalse(AddonQuestObjectives.read(objective("{\"type\":\"magpies.coins\",\"required\":5}"), player, null).complete());
        assertEquals(4, AddonQuestObjectives.read(objective("{\"type\":\"magpies.coins\",\"required\":2}"), player, null).current());
        assertEquals(2, AddonQuestObjectives.read(objective("{\"type\":\"magpies.coins\",\"required\":2}"), player, null).shown());

        registration.unregister();
        registration.unregister();
        assertFalse(AddonQuestObjectives.isRegistered("magpies.coins"));
    }

    @Test
    void requiredDefaultsToOneAndBadValuesAreTamed() {
        AddonQuestObjectives.register("magpies.coins", (o, who, store) -> -7);
        assertEquals(new AddonQuestObjectives.Progress(true, 0, 1),
            AddonQuestObjectives.read(objective("{\"type\":\"magpies.coins\"}"), player, null));
        assertEquals(1, AddonQuestObjectives.read(objective("{\"type\":\"magpies.coins\",\"required\":0}"), player, null).required());
        assertEquals(1, AddonQuestObjectives.read(objective("{\"type\":\"magpies.coins\",\"required\":\"many\"}"), player, null).required());
        assertFalse(AddonQuestObjectives.read(objective("{\"required\":2}"), player, null).available(), "no type");
        assertFalse(AddonQuestObjectives.read(null, player, null).available());
        // Nobody looking: the type is known, the count is 0, the provider is not asked.
        assertEquals(new AddonQuestObjectives.Progress(true, 0, 3),
            AddonQuestObjectives.read(objective("{\"type\":\"magpies.coins\",\"required\":3}"), null, null));
    }

    @Test
    void aThrowingProviderCountsAsZero() {
        AddonQuestObjectives.register("magpies.coins", (o, who, store) -> { throw new NoClassDefFoundError("gone"); });
        assertEquals(new AddonQuestObjectives.Progress(true, 0, 2),
            AddonQuestObjectives.read(objective("{\"type\":\"magpies.coins\",\"required\":2}"), player, null));
    }

    @Test
    void typesAreNamespacedAndCannotBeTakenTwice() {
        assertThrows(IllegalArgumentException.class, () -> AddonQuestObjectives.register("coins", (o, who, store) -> 1));
        assertThrows(IllegalArgumentException.class, () -> AddonQuestObjectives.register("Magpies.Coins", (o, who, store) -> 1));
        AddonQuestObjectives.register("magpies.coins", (o, who, store) -> 1);
        assertThrows(IllegalStateException.class, () -> AddonQuestObjectives.register("magpies.coins", (o, who, store) -> 2));
    }
}
