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
    void handlersTypedWithApiInterfacesAreUsedAndGetAnOutcome() {
        DialogueConditionRegistry conditions = new DialogueConditionRegistry();
        DialogueActionRegistry actions = new DialogueActionRegistry();
        DialogueCondition rank = (c, player, store, npc) -> c.get("rank").getAsInt() <= 3;
        DialogueAction leave = (a, player, store, out, npc) -> {
            out.setCloseDialogue(true);
            out.goTo(" fined ");
            out.setAfterClose(() -> {});
        };
        AddonRegistration condition = AddonDialogue.registerCondition(conditions, "magpies.rank_at_least", rank);
        AddonRegistration action = AddonDialogue.registerAction(actions, "magpies.pay_fine", leave);

        assertEquals(Boolean.TRUE, conditions.tryEvaluate("magpies.rank_at_least", condition("magpies.rank_at_least", 2), null, null, null));
        com.hexvane.aetherhaven.dialogue.DialogueActionBatchResult out = new com.hexvane.aetherhaven.dialogue.DialogueActionBatchResult();
        assertTrue(actions.dispatch("magpies.pay_fine", new JsonObject(), null, null, out, null));
        assertTrue(out.isCloseDialogue());
        assertEquals("fined", out.getGotoNodeId());
        assertTrue(out.hasAfterClose());

        condition.unregister();
        action.unregister();
        assertNull(conditions.tryEvaluate("magpies.rank_at_least", condition("magpies.rank_at_least", 2), null, null, null));
        assertFalse(actions.dispatch("magpies.pay_fine", new JsonObject(), null, null, out, null));
    }

    @Test
    void aThrowingApiHandlerCountsAsFalseOrNothing() {
        DialogueConditionRegistry conditions = new DialogueConditionRegistry();
        DialogueActionRegistry actions = new DialogueActionRegistry();
        DialogueCondition broken = (c, p, s, n) -> { throw new IllegalStateException("x"); };
        DialogueAction brokenAct = (a, p, s, o, n) -> { throw new NoClassDefFoundError("gone"); };
        AddonDialogue.registerCondition(conditions, "broken.check", broken);
        AddonDialogue.registerAction(actions, "broken.act", brokenAct);
        assertEquals(Boolean.FALSE, conditions.tryEvaluate("broken.check", new JsonObject(), null, null, null));
        assertDoesNotThrow(() -> actions.dispatch("broken.act", new JsonObject(), null, null,
            new com.hexvane.aetherhaven.dialogue.DialogueActionBatchResult(), null));
    }

    /** The Bug Catching addon was built against these two methods. Their descriptors must not move. */
    @Test
    void theOverloadsAnAddonAlreadyLinksToAreStillThere() throws Exception {
        assertEquals(AddonRegistration.class,
            AddonDialogue.class.getMethod("registerCondition", String.class, DialogueConditionRegistry.Handler.class).getReturnType());
        assertEquals(AddonRegistration.class,
            AddonDialogue.class.getMethod("registerAction", String.class, DialogueActionRegistry.Handler.class).getReturnType());
        assertEquals(AddonRegistration.class,
            AddonDialogue.class.getMethod("registerCondition", String.class, DialogueCondition.class).getReturnType());
        assertEquals(AddonRegistration.class,
            AddonDialogue.class.getMethod("registerAction", String.class, DialogueAction.class).getReturnType());
        // The old handler's one abstract method keeps the shape a compiled lambda implements.
        assertEquals(void.class, DialogueActionRegistry.Handler.class.getMethod("run", JsonObject.class,
            com.hypixel.hytale.component.Ref.class, com.hypixel.hytale.component.Store.class,
            com.hexvane.aetherhaven.dialogue.DialogueActionBatchResult.class, com.hypixel.hytale.component.Ref.class).getReturnType());
        assertTrue(DialogueCondition.class.isAssignableFrom(DialogueConditionRegistry.Handler.class));
        assertTrue(DialogueAction.class.isAssignableFrom(DialogueActionRegistry.Handler.class));
        assertTrue(DialogueOutcome.class.isAssignableFrom(com.hexvane.aetherhaven.dialogue.DialogueActionBatchResult.class));
    }

    /** A lambda written in place, as the addon writes them, must still pick one overload. This test is the compile. */
    @Test
    void lambdasWrittenInPlaceAreNotAmbiguous() {
        DialogueConditionRegistry conditions = new DialogueConditionRegistry();
        DialogueActionRegistry actions = new DialogueActionRegistry();
        AddonDialogue.registerCondition(conditions, "cozybugs.jars_held", (condition, player, store, npc) -> true);
        AddonDialogue.registerAction(actions, "cozybugs.take_jars", (action, player, store, out, npc) -> out.setCloseDialogue(true));
        com.hexvane.aetherhaven.dialogue.DialogueActionBatchResult out = new com.hexvane.aetherhaven.dialogue.DialogueActionBatchResult();
        assertTrue(actions.dispatch("cozybugs.take_jars", new JsonObject(), null, null, out, null));
        assertTrue(out.isCloseDialogue());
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
