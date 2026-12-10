package com.hexvane.aetherhaven.dialogue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hypixel.hytale.server.core.Message;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * A line split over {@code K.page2 ...} keys is shown a page at a time: Continue on every page but the last, the
 * node's real choices on the last, node-enter actions and body resolution once per visit, and lines without page keys
 * exactly as before. The build steps below follow {@code DialoguePage.build}: entry actions, then the body, then
 * either the Continue row or the node's choices.
 */
final class DialogueNodePagingTest {
    private static final String KEY = "aetherhaven_dialogue_elder.aetherhaven.dialogue.aetherhaven_elder.quest_accepted.body";
    private static final Set<String> LANG = Set.of(KEY, KEY + ".page2", KEY + ".page3");

    /** What one DialoguePage.build shows; counts entry actions and body resolutions the way the page runs them. */
    private static final class Page {
        final DialogueNodePaging paging = new DialogueNodePaging();
        final AtomicInteger entryActions = new AtomicInteger();
        final AtomicInteger resolutions = new AtomicInteger();
        String nodeId = "quest_accepted";
        Message body = Message.translation(KEY);

        Message build() {
            if (paging.shouldRunEntryActions(nodeId)) {
                entryActions.incrementAndGet();
                paging.entryActionsRan(nodeId);
            }
            return paging.body(nodeId, () -> {
                resolutions.incrementAndGet();
                return DialogueNodePaging.split(body, LANG::contains);
            });
        }

        /** Mirrors DialoguePage.handleDataEvent for the Continue row. */
        boolean clickContinue() {
            return paging.advance();
        }

        /** Mirrors a real choice leading to {@code next} (applyBatchNavigation). */
        void choose(String next) {
            nodeId = next;
            paging.navigated();
        }
    }

    @Test
    void longLineShowsContinueUntilItsLastPageThenTheRealChoices() {
        Page page = new Page();
        assertEquals(KEY, page.build().getMessageId());
        assertTrue(page.paging.showContinue(), "page 1 of 3 offers Continue, not the node's choices");
        assertTrue(page.clickContinue());
        assertEquals(KEY + ".page2", page.build().getMessageId());
        assertTrue(page.paging.showContinue());
        assertTrue(page.clickContinue());
        assertEquals(KEY + ".page3", page.build().getMessageId());
        assertFalse(page.paging.showContinue(), "the last page shows the node's real choices");
        assertFalse(page.clickContinue(), "a stale Continue on the last page does nothing");
        assertEquals(KEY + ".page3", page.build().getMessageId(), "a rebuild on the last page stays there");
    }

    @Test
    void entryActionsAndTheBodyRunOnceForTheWholeLine() {
        Page page = new Page();
        page.build();
        page.clickContinue();
        page.build();
        page.clickContinue();
        page.build();
        page.build();
        assertEquals(1, page.entryActions.get(), "quests, gifts and other node actions fire once, not per page");
        assertEquals(1, page.resolutions.get(), "the body (a random greeting, a one-time opener) is not picked again");
    }

    @Test
    void choosingANodeStartsItsLineAfreshEvenTheSameNode() {
        Page page = new Page();
        page.build();
        page.clickContinue();
        page.clickContinue();
        page.build();
        page.choose("main_hub");
        page.body = Message.translation("x.short");
        assertEquals("x.short", page.build().getMessageId());
        assertFalse(page.paging.showContinue());
        assertEquals(2, page.entryActions.get());
        page.choose("quest_accepted");
        page.body = Message.translation(KEY);
        assertEquals(KEY, page.build().getMessageId(), "back on a split line, it starts at page 1");
        assertTrue(page.paging.showContinue());
        page.choose("quest_accepted");
        page.build();
        assertEquals(0, page.paging.pageIndex(), "a choice that leads back to the same node starts its line again");
        assertEquals(3, page.entryActions.get(), "node-enter actions for the same node are not run again, as before");
    }

    @Test
    void lineWithoutPageKeysIsUnchanged() {
        Message plain = Message.translation("aetherhaven_dialogue_elder.aetherhaven.dialogue.aetherhaven_elder.main_hub.fallback");
        List<Message> pages = DialogueNodePaging.split(plain, LANG::contains);
        assertEquals(1, pages.size());
        assertSame(plain, pages.get(0), "an old single-text node gets back the very message it built");
        Page page = new Page();
        page.body = plain;
        assertSame(plain, page.build());
        assertFalse(page.paging.showContinue());
        assertEquals(1, page.paging.pageCount());
        page.build();
        assertEquals(2, page.resolutions.get(), "single-page lines are resolved on every build, as before");
    }

    @Test
    void pagesKeepTheLineParametersAndStopAtTheFirstMissingPage() {
        Message withParams = Message.translation(KEY).param("playerName", "Vann");
        List<String> seen = new ArrayList<>();
        List<Message> pages = DialogueNodePaging.split(withParams, k -> {
            seen.add(k);
            return k.equals(KEY + ".page2") || k.equals(KEY + ".page4");
        });
        assertEquals(2, pages.size(), "page4 without page3 is not reached");
        assertEquals(KEY + ".page2", pages.get(1).getMessageId());
        assertEquals(withParams.getFormattedMessage().params, pages.get(1).getFormattedMessage().params);
        assertEquals(KEY, withParams.getMessageId(), "the first page is not changed by copying it");
        assertEquals(List.of(KEY + ".page2", KEY + ".page3"), seen);
    }

    @Test
    void rawAndJoinedBodiesStayOnePage() {
        assertEquals(1, DialogueNodePaging.split(Message.raw("Hello there."), k -> true).size());
        Message joined = Message.translation(KEY).insert(Message.raw(" ")).insert(Message.translation(KEY));
        assertEquals(1, DialogueNodePaging.split(joined, k -> true).size());
    }
}
