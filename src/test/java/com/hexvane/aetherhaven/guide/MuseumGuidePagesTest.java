package com.hexvane.aetherhaven.guide;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The pages that speak of the Museum describe the museum that is built: no plinths, cases or donation crate from the
 * first one, and each fits the journal's display budget.
 */
class MuseumGuidePagesTest {
    private static final List<String> PAGES = List.of(
        "curiosity_museum", "villager_curator", "curiosity_critters", "curiosity_archaeology", "curiosity_trophies");
    private static final List<String> RETIRED = List.of("plinth", "display case", "donation crate", "brass label", "vivarium wing");

    @Test
    void museumPagesFitTheJournalAndNameNothingTheMuseumNoLongerHas() {
        var repo = GuideTopicRepository.load(getClass().getClassLoader(), "en-US", GuideTopicPackOverlay.empty(), Map.of());
        for (String id : PAGES) {
            var topic = repo.byId(id);
            assertNotNull(topic, id);
            String body = topic.markdownBody().toLowerCase(Locale.ROOT);
            assertTrue(body.contains("museum"), id);
            for (String word : RETIRED) {
                assertFalse(body.contains(word), id + " still speaks of the old museum: " + word);
            }
            int rows = GuideMarkdownUiAppender.appendMarkdown(
                new UICommandBuilder(), "#Article", topic.markdownBody(), getClass().getClassLoader(), topic.npcRoleId(), 257);
            assertTrue(rows > 0 && rows <= 256, id + " exceeds the journal's display budget (" + rows + ")");
        }
    }
}
