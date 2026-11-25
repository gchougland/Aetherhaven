package com.hexvane.aetherhaven.post;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;

/** Every refusal of a player letter (design B.4, with the owner's rulings: no postage). */
final class PostRulesTest {
    private static final UUID PIP = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID ODO = UUID.fromString("00000000-0000-0000-0000-0000000000b2");
    private static final PostRules.Limits LIMITS = PostRules.Limits.DEFAULTS;

    private static PostRules.Enclosure iron(int n) {
        return new PostRules.Enclosure("Ingredient_Bar_Iron", n, Set.of());
    }

    /** A letter that may go: Pip writes to Odo with one stack and 10 gold. */
    private static PostRules.SendCheck ok() {
        return new PostRules.SendCheck(true, true, PIP, "Odo", ODO, false, "Iron for the forge", "Here you are.",
            List.of(iron(7)), 10, 40, 0, 0, 0);
    }

    private static PostRules.SendCheck with(UnaryOperator<Builder> change) {
        return change.apply(new Builder(ok())).build();
    }

    /** A copy of a check with one field changed. */
    private static final class Builder {
        boolean enabled, ready, blocks;
        String name, subject, body;
        UUID recipient;
        List<PostRules.Enclosure> stacks;
        int gold, hour, day, waiting;
        long goldInBag;

        Builder(PostRules.SendCheck c) {
            enabled = c.enabled(); ready = c.postReady(); name = c.typedName(); recipient = c.recipient();
            blocks = c.recipientBlocksSender(); subject = c.subject(); body = c.body(); stacks = new ArrayList<>(c.enclosures());
            gold = c.gold(); goldInBag = c.goldInBag(); hour = c.sentLastHour(); day = c.sentLastDay(); waiting = c.recipientWaiting();
        }

        PostRules.SendCheck build() {
            return new PostRules.SendCheck(enabled, ready, PIP, name, recipient, blocks, subject, body, stacks, gold, goldInBag,
                hour, day, waiting);
        }
    }

    @Test
    void aGoodLetterGoes() {
        assertNull(PostRules.checkSend(ok(), LIMITS));
        assertNull(PostRules.checkSend(with(b -> { b.stacks = List.of(); b.gold = 0; return b; }), LIMITS), "text only");
        assertNull(PostRules.checkSend(with(b -> { b.body = ""; return b; }), LIMITS), "a subject alone is enough");
    }

    @Test
    void everyRefusal() {
        EnumSet<PostRules.Refusal> seen = EnumSet.noneOf(PostRules.Refusal.class);
        seen.add(expect(PostRules.Refusal.DISABLED, b -> { b.enabled = false; return b; }));
        seen.add(expect(PostRules.Refusal.UNAVAILABLE, b -> { b.ready = false; return b; }));
        seen.add(expect(PostRules.Refusal.NO_NAME, b -> { b.name = "  "; return b; }));
        seen.add(expect(PostRules.Refusal.UNKNOWN_NAME, b -> { b.name = "Nobody"; b.recipient = null; return b; }));
        seen.add(expect(PostRules.Refusal.SELF, b -> { b.recipient = PIP; return b; }));
        seen.add(expect(PostRules.Refusal.EMPTY_SUBJECT, b -> { b.subject = ""; return b; }));
        seen.add(expect(PostRules.Refusal.SUBJECT_TOO_LONG, b -> { b.subject = "x".repeat(PostRules.SUBJECT_MAX + 1); return b; }));
        seen.add(expect(PostRules.Refusal.BODY_TOO_LONG, b -> { b.body = "x".repeat(PostRules.BODY_MAX + 1); return b; }));
        seen.add(expect(PostRules.Refusal.TOO_MANY_STACKS, b -> { b.stacks = List.of(iron(1), iron(1), iron(1), iron(1), iron(1)); return b; }));
        seen.add(expect(PostRules.Refusal.EMPTY_STACK, b -> { b.stacks = List.of(iron(0)); return b; }));
        seen.add(expect(PostRules.Refusal.CANNOT_TRAVEL,
            b -> { b.stacks = List.of(new PostRules.Enclosure("Aetherhaven_Plot_Token_Inn", 1, Set.of())); return b; }));
        seen.add(expect(PostRules.Refusal.BAD_GOLD, b -> { b.gold = 7; return b; }));
        seen.add(expect(PostRules.Refusal.NOT_ENOUGH_GOLD, b -> { b.gold = 50; return b; }));
        seen.add(expect(PostRules.Refusal.HOURLY_LIMIT, b -> { b.hour = LIMITS.sendsPerHour(); return b; }));
        seen.add(expect(PostRules.Refusal.DAILY_LIMIT, b -> { b.day = LIMITS.sendsPerDay(); return b; }));
        seen.add(expect(PostRules.Refusal.BLOCKED, b -> { b.blocks = true; return b; }));
        seen.add(expect(PostRules.Refusal.INBOX_FULL, b -> { b.waiting = LIMITS.inboxCap(); return b; }));
        // The rest are refused by the flows, not the send check (PostServiceTest covers them).
        EnumSet<PostRules.Refusal> flows = EnumSet.of(PostRules.Refusal.BAG_CHANGED, PostRules.Refusal.BUSY,
            PostRules.Refusal.NO_ROOM, PostRules.Refusal.NOTHING_TO_TAKE, PostRules.Refusal.BEING_OPENED);
        for (PostRules.Refusal r : PostRules.Refusal.values()) {
            assertTrue(seen.contains(r) || flows.contains(r), "untested refusal " + r);
        }
    }

    private static PostRules.Refusal expect(PostRules.Refusal want, UnaryOperator<Builder> change) {
        assertEquals(want, PostRules.checkSend(with(change), LIMITS));
        return want;
    }

    @Test
    void theStacksThatCannotTravel() {
        assertFalse(PostRules.canTravel("Aetherhaven_Plot_Token", Set.of()));
        assertFalse(PostRules.canTravel("Aetherhaven_Plot_Token_House", Set.of()));
        assertFalse(PostRules.canTravel("Aetherhaven_Charter", Set.of()));
        assertFalse(PostRules.canTravel("Anything", Set.of("Quest_Item")));
        assertFalse(PostRules.canTravel("Anything", Set.of("Untradeable")));
        assertTrue(PostRules.canTravel("Aetherhaven_Mailbox", Set.of("Furniture")));
        assertTrue(PostRules.canTravel("Ingredient_Bar_Iron", Set.of()));
    }

    @Test
    void textIsPlain() {
        assertEquals("bHello/b Odo", PostRules.clean("  <b>Hello</b> {Odo}\t", false), "brackets and braces go");
        assertEquals("a b", PostRules.clean("a\nb", false));
        assertEquals("a\nb", PostRules.clean("a\r\nb", true));
        assertEquals("", PostRules.clean(null, true));
    }

    @Test
    void goldStepsStayInTheBag() {
        assertEquals(5, PostRules.stepGold(0, 1, 40));
        assertEquals(0, PostRules.stepGold(0, -1, 40));
        assertEquals(40, PostRules.stepGold(40, 1, 40));
        assertEquals(35, PostRules.stepGold(35, 1, 38), "never past what the bag holds, in whole steps");
    }

    @Test
    void sendsAreCountedInTheirWindow() {
        long now = 10 * PostRules.DAY;
        List<Long> times = List.of(now - 10, now - PostRules.HOUR - 1, now - PostRules.DAY + 5, now - 2 * PostRules.DAY);
        assertEquals(1, PostRules.countSince(times, now, PostRules.HOUR));
        assertEquals(3, PostRules.countSince(times, now, PostRules.DAY));
    }
}
