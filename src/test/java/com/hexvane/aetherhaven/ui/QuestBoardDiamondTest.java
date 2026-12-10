package com.hexvane.aetherhaven.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * The Diamond UI quest board takes the same commands as the classic one. QuestBoardPage and WorldQuestBoardPage pick
 * the document once per page; after that every selector they send must land in either document on an element of the
 * same type (a set the Diamond document cannot take disconnects the player).
 */
class QuestBoardDiamondTest {
    private static final Path CLASSIC = Path.of("subplugin-assets/Quests/Common/UI/Custom/Aetherhaven");
    private static final Path DIAMOND = Path.of("src/main/resources/Common/UI/Custom/Aetherhaven");
    private static final String[] DOCUMENTS = {"QuestBoardPage", "QuestBoardCard", "QuestBoardItemSlot", "QuestBoardXpBarSeparator", "QuestBoardXpBarFlex"};
    /** {@code Type #Id} or {@code $C.@Template #Id}; a bare {@code #Id {} } reaches into a template and is not an element of its own. */
    /** Classic layout pieces no Java addresses: the centring spacers (the Diamond row scrolls instead) and the tick picture. */
    private static final List<String> CLASSIC_ONLY = List.of("CardRowSpacerL", "CardRowSpacerR", "SepImage");
    private static final Pattern ELEMENT = Pattern.compile("(?:\\$\\w+\\.@)?([A-Za-z]+)\\s+#([A-Za-z0-9]+)\\s*\\{");

    @Test void everyClassicElementHasADiamondTwinOfTheSameType() throws Exception {
        var missing = new ArrayList<String>();
        for (String name : DOCUMENTS) {
            var classic = elements(CLASSIC.resolve(name + ".ui"));
            var diamond = elements(DIAMOND.resolve(name + "_Diamond.ui"));
            classic.forEach((id, type) -> {
                if (!CLASSIC_ONLY.contains(id) && !type.equals(diamond.get(id))) missing.add(name + " #" + id + ": " + type + " in the classic document, " + diamond.get(id) + " in the Diamond one");
            });
        }
        assertTrue(missing.isEmpty(), "The Diamond quest board would not take commands the classic one takes:\n" + String.join("\n", missing));
    }

    @Test void theDiamondExtrasAreThereForThePagesThatSetThem() throws Exception {
        var card = elements(DIAMOND.resolve("QuestBoardCard_Diamond.ui"));
        assertEquals("Group", card.get("KindBand"));
        assertEquals("ItemIcon", card.get("KindIcon"));
        assertEquals("Group", card.get("RequestedRow"));
        assertEquals("Group", card.get("RewardHeadRow"));
        var page = Files.readString(DIAMOND.resolve("QuestBoardPage_Diamond.ui"), StandardCharsets.UTF_8);
        // TitlePlate draws the title into these (page("QuestBoardPage_Diamond.ui", "QuestBoardTitleText", ...)).
        for (String part : List.of("RL", "RR", "Cl", "Pl", "DR", "G", "Fb")) assertTrue(page.contains("#AfTQuestBoardTitleText" + part + " "), part);
        for (int g = 0; g < 40; g++) assertTrue(page.contains("#AfTQuestBoardTitleTextg" + g + " "), "glyph " + g);
    }

    /** Both pages choose every document they append by the same switch, so no Diamond page gets a classic row or the reverse. */
    @Test void bothPagesSwitchEveryDocumentTheyAppend() throws Exception {
        for (String page : List.of("QuestBoardPage", "WorldQuestBoardPage", "QuestBoardRankBarUi")) {
            String source = Files.readString(Path.of("src/main/java/com/hexvane/aetherhaven/ui/" + page + ".java"), StandardCharsets.UTF_8);
            Matcher doc = Pattern.compile("\"Aetherhaven/(QuestBoard\\w+)\\.ui\"").matcher(source);
            var seen = new HashSet<String>();
            while (doc.find()) {
                String name = doc.group(1);
                if (name.endsWith("_Diamond") || !seen.add(name)) continue;
                assertEquals(count(source, "\"Aetherhaven/" + name + ".ui\""), count(source, "diamond ? \"Aetherhaven/" + name + "_Diamond.ui\" : \"Aetherhaven/" + name + ".ui\""),
                    page + " appends Aetherhaven/" + name + ".ui without its Diamond twin");
            }
            assertTrue(!seen.isEmpty(), page);
        }
    }

    @Test void kindsFollowTheRequestedLabel() {
        assertEquals(QuestBoardDiamond.KIND_RESCUE, QuestBoardDiamond.kind(true, true, false, true));
        assertEquals(QuestBoardDiamond.KIND_RAID, QuestBoardDiamond.kind(false, true, false, true));
        assertEquals(QuestBoardDiamond.KIND_MINE, QuestBoardDiamond.kind(false, false, true, true));
        assertEquals(QuestBoardDiamond.KIND_HUNT, QuestBoardDiamond.kind(false, false, false, true));
        assertEquals(QuestBoardDiamond.KIND_SUPPLY, QuestBoardDiamond.kind(false, false, false, false));
        var icons = new HashSet<String>();
        var colours = new HashSet<String>();
        for (String kind : List.of("hunt", "raid", "rescue", "mine", "supply")) {
            icons.add(QuestBoardDiamond.kindIcon(kind));
            colours.add(QuestBoardDiamond.kindColor(kind));
        }
        assertEquals(5, icons.size(), "each kind has its own picture");
        assertEquals(5, colours.size(), "each kind has its own band");
    }

    @Test void rankLettersExistAndOtherRanksKeepTheCatalogIcon() {
        for (String rank : QuestBoardDiamond.LETTERS) {
            String path = QuestBoardDiamond.rankIcon(rank.toLowerCase(), "fallback.png");
            assertTrue(Files.exists(Path.of("src/main/resources/Common").resolve(path.replace(".png", "@2x.png"))), path);
        }
        assertEquals("UI/Custom/custom.png", QuestBoardDiamond.rankIcon("Mythic", "UI/Custom/custom.png"));
        assertEquals("UI/Custom/e.png", QuestBoardDiamond.rankIcon(null, "UI/Custom/e.png"));
    }

    private static int count(String text, String part) {
        int n = 0;
        for (int at = text.indexOf(part); at >= 0; at = text.indexOf(part, at + part.length())) n++;
        return n;
    }

    private static Map<String, String> elements(Path document) throws Exception {
        var out = new LinkedHashMap<String, String>();
        String text = Files.readString(document, StandardCharsets.UTF_8).replaceAll("//[^\\n]*", "");
        Matcher m = ELEMENT.matcher(text);
        while (m.find()) out.putIfAbsent(m.group(2), m.group(1).replace("SecondaryTextButton", "TextButton"));
        return out;
    }
}
