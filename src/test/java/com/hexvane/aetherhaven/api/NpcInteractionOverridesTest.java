package com.hexvane.aetherhaven.api;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Hook H1: villager prompt and interaction overrides. */
class NpcInteractionOverridesTest {
    private static final String DEFAULT_HINT = "server.interactionHints.talk";
    private final Ref<EntityStore> player = new Ref<>(null, 1);
    private final Ref<EntityStore> villager = new Ref<>(null, 2);

    @AfterEach
    void reset() {
        NpcInteractionOverrides.clearForTests();
    }

    @Test
    void nothingRegisteredKeepsTodaysPromptAndDialogue() {
        assertNull(NpcInteractionOverrides.find(player, villager, null));
        assertEquals(DEFAULT_HINT, NpcInteractionOverrides.hintOr(DEFAULT_HINT, player, villager, null));
        assertNull(NpcInteractionOverrides.hintOr(null, player, villager, null));
    }

    @Test
    void aRegisteredProviderReplacesPromptAndActionOnlyWhereItAnswers() {
        AtomicInteger ran = new AtomicInteger();
        var answer = new NpcInteractionOverrides.Answer("magpies.hint.dip", (p, v, s) -> ran.incrementAndGet());
        NpcInteractionOverrides.register((p, v, s) -> v == villager ? answer : null);

        assertEquals("magpies.hint.dip", NpcInteractionOverrides.hintOr(DEFAULT_HINT, player, villager, null));
        assertSame(answer, NpcInteractionOverrides.find(player, villager, null));
        NpcInteractionOverrides.runGuarded(answer, player, villager, null);
        assertEquals(1, ran.get());
        // Another villager: the provider declines and the villager talks as before.
        assertEquals(DEFAULT_HINT, NpcInteractionOverrides.hintOr(DEFAULT_HINT, player, new Ref<>(null, 3), null));
    }

    @Test
    void aThrowingProviderCountsAsNoAndTheNextIsAsked() {
        NpcInteractionOverrides.register((p, v, s) -> { throw new IllegalStateException("broken addon"); });
        var answer = new NpcInteractionOverrides.Answer("other.hint", (p, v, s) -> {});
        NpcInteractionOverrides.register((p, v, s) -> answer);
        assertSame(answer, NpcInteractionOverrides.find(player, villager, null));
        var throwing = new NpcInteractionOverrides.Answer("x.hint", (p, v, s) -> { throw new IllegalStateException("boom"); });
        assertDoesNotThrow(() -> NpcInteractionOverrides.runGuarded(throwing, player, villager, null));
    }

    @Test
    void unregisteringRestoresTodaysBehaviour() {
        AddonRegistration handle = NpcInteractionOverrides.register(
            (p, v, s) -> new NpcInteractionOverrides.Answer("magpies.hint.dip", (a, b, c) -> {}));
        handle.unregister();
        handle.unregister();
        assertNull(NpcInteractionOverrides.find(player, villager, null));
        assertTrue(DEFAULT_HINT.equals(NpcInteractionOverrides.hintOr(DEFAULT_HINT, player, villager, null)));
    }
}
