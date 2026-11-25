package com.hexvane.aetherhaven.plugin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hexvane.aetherhaven.api.AddonRegistration;
import com.hexvane.aetherhaven.town.TownRecord;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Hook H5: listeners that survive the reload clear, and the quest.completed event. */
class CuriosityEventsAddonTest {
    private final List<CuriosityEvents.Event> heard = new CopyOnWriteArrayList<>();
    private AddonRegistration registration;

    @AfterEach
    void reset() {
        if (registration != null) {
            registration.unregister();
        }
        CuriosityEvents.clear();
    }

    @Test
    void aPlainSubscriptionIsLostOnClearButAnOnRegistrationOneComesBack() {
        CuriosityEvents.subscribe(CuriosityEvents.TOWN_CREATED, heard::add);
        CuriosityEvents.clear();
        CuriosityEvents.post(CuriosityEvents.TOWN_CREATED, null, null, Map.of());
        assertTrue(heard.isEmpty(), "today's behaviour: clear() forgets plain listeners");

        registration = CuriosityEvents.onRegistration(() -> CuriosityEvents.subscribe(CuriosityEvents.TOWN_CREATED, heard::add));
        CuriosityEvents.post(CuriosityEvents.TOWN_CREATED, null, null, Map.of());
        assertEquals(1, heard.size(), "subscribed at once, because the base already registered");
        CuriosityEvents.clear();
        CuriosityEvents.post(CuriosityEvents.TOWN_CREATED, null, null, Map.of());
        assertEquals(2, heard.size(), "subscribed again after the reload clear, exactly once");

        registration.unregister();
        CuriosityEvents.clear();
        CuriosityEvents.post(CuriosityEvents.TOWN_CREATED, null, null, Map.of());
        assertEquals(2, heard.size());
    }

    @Test
    void aThrowingRegistrationIsSkipped() {
        registration = CuriosityEvents.onRegistration(() -> { throw new IllegalStateException("broken addon"); });
        CuriosityEvents.clear();
        CuriosityEvents.subscribe(CuriosityEvents.TOWN_DISSOLVED, heard::add);
        CuriosityEvents.post(CuriosityEvents.TOWN_DISSOLVED, null, null, Map.of());
        assertEquals(1, heard.size());
    }

    @Test
    void completingATownQuestPostsOnceWithItsId() {
        CuriosityEvents.subscribe(CuriosityEvents.QUEST_COMPLETED, heard::add);
        UUID townId = UUID.randomUUID();
        TownRecord town = new TownRecord(townId, UUID.randomUUID(), "world", 0, 64, 0, 1, 4, 1_700_000_000_000L);
        town.addActiveQuest("q_house");
        town.completeQuest("q_house");
        town.completeQuest("q_house");
        assertEquals(1, heard.size(), "a completed quest stays completed and is not announced twice");
        assertEquals("q_house", heard.getFirst().get("questId"));
        assertEquals(townId, heard.getFirst().townId());

        UUID resident = UUID.randomUUID();
        town.completeQuestForEntity("q_repeat", resident);
        town.completeQuestForEntity("q_repeat", resident);
        assertEquals(2, heard.size());
        assertEquals(resident.toString(), heard.get(1).get("entity"));
    }

    @Test
    void withNoListenerCompletingAQuestChangesNothingElse() {
        TownRecord town = new TownRecord(UUID.randomUUID(), UUID.randomUUID(), "world", 0, 64, 0, 1, 4, 1_700_000_000_000L);
        town.addActiveQuest("q_house");
        town.completeQuest("q_house");
        assertTrue(town.hasQuestCompleted("q_house"));
        assertTrue(!town.hasQuestActive("q_house"));
    }
}
