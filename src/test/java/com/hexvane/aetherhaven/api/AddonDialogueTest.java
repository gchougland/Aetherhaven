package com.hexvane.aetherhaven.api;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.hexvane.aetherhaven.plugin.DialogueActionRegistry;
import com.hexvane.aetherhaven.plugin.DialogueConditionRegistry;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** Hook H13: addon dialogue conditions and actions go through the base's own dialogue registries. */
class AddonDialogueTest {
    private static JsonObject condition(String type, int rank) {
        JsonObject o = new JsonObject();
        o.addProperty("type", type);
        o.addProperty("rank", rank);
        return o;
    }

    @Test
    void nothingRegisteredLeavesEveryTypeToTheBuiltInList() {
        DialogueConditionRegistry conditions = new DialogueConditionRegistry();
        DialogueActionRegistry actions = new DialogueActionRegistry();
        assertNull(conditions.tryEvaluate("magpies.rank_at_least", condition("magpies.rank_at_least", 2), null, null, null));
        assertFalse(actions.dispatch("magpies.pay_fine", new JsonObject(), null, null, null, null));
    }

    @Test
    void aRegisteredConditionAndActionAreUsed() {
        DialogueConditionRegistry conditions = new DialogueConditionRegistry();
        DialogueActionRegistry actions = new DialogueActionRegistry();
        AddonDialogue.registerCondition(conditions, "magpies.rank_at_least",
            (c, player, store, npc) -> c.get("rank").getAsInt() <= 3);
        AtomicInteger paid = new AtomicInteger();
        AddonRegistration fine = AddonDialogue.registerAction(actions, "magpies.pay_fine",
            (a, player, store, out, npc) -> paid.incrementAndGet());

        assertEquals(Boolean.TRUE, conditions.tryEvaluate("magpies.rank_at_least", condition("magpies.rank_at_least", 2), null, null, null));
        assertEquals(Boolean.FALSE, conditions.tryEvaluate("magpies.rank_at_least", condition("magpies.rank_at_least", 5), null, null, null));
        assertTrue(actions.dispatch("magpies.pay_fine", new JsonObject(), null, null, null, null));
        assertEquals(1, paid.get());

        fine.unregister();
        assertFalse(actions.dispatch("magpies.pay_fine", new JsonObject(), null, null, null, null));
    }

    @Test
    void throwingHandlersCountAsFalseOrNothing() {
        DialogueConditionRegistry conditions = new DialogueConditionRegistry();
        DialogueActionRegistry actions = new DialogueActionRegistry();
        AddonDialogue.registerCondition(conditions, "broken.check", (c, p, s, n) -> { throw new IllegalStateException("x"); });
        AddonDialogue.registerAction(actions, "broken.act", (a, p, s, o, n) -> { throw new IllegalStateException("x"); });
        assertEquals(Boolean.FALSE, conditions.tryEvaluate("broken.check", new JsonObject(), null, null, null));
        assertDoesNotThrow(() -> actions.dispatch("broken.act", new JsonObject(), null, null, null, null));
    }

    @Test
    void addonTypesCannotReplaceBaseTypesOrEachOther() {
        DialogueActionRegistry actions = new DialogueActionRegistry();
        assertThrows(IllegalArgumentException.class, () -> AddonDialogue.registerAction(actions, "start_quest", (a, p, s, o, n) -> {}));
        assertThrows(IllegalArgumentException.class, () -> AddonDialogue.registerAction(actions, "Magpies.Fine", (a, p, s, o, n) -> {}));
        AddonDialogue.registerAction(actions, "magpies.pay_fine", (a, p, s, o, n) -> {});
        assertThrows(IllegalStateException.class, () -> AddonDialogue.registerAction(actions, "magpies.pay_fine", (a, p, s, o, n) -> {}));
    }
}
