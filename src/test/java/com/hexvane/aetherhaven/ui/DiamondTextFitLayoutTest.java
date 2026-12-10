package com.hexvane.aetherhaven.ui;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Room for the longest real text on two Diamond pages, checked from the documents' own numbers. The owner saw text
 * overlap in the Hand Mirror (three worn slots taller than the window, so the necklace slot ran over the note line, and
 * the bag cards wider than their column) and text cut short with "..." in plot crafting (the Load preview and Craft
 * test token buttons, long building names, and the sort box that pushed the grid button off the column).
 */
@Tag("town")
class DiamondTextFitLayoutTest {
    private static final Path DIR = Path.of("src/main/resources/Common/UI/Custom/Aetherhaven");

    private static String read(String name) throws IOException {
        return Files.readString(DIR.resolve(name));
    }

    private static int number(String text, String regex) {
        Matcher m = Pattern.compile(regex).matcher(text);
        assertTrue(m.find(), "pattern not found: " + regex);
        return Integer.parseInt(m.group(1));
    }

    @Test
    void handMirrorWornSlotsFitAboveTheNoteLine() throws IOException {
        String page = read("HandMirror_Walk.ui");
        String slot = read("HandMirrorSlot_Walk.ui");
        int windowHeight = number(page, "Anchor: \\(Width: \\d+, Height: (\\d+)\\);");
        int slotHeight = number(slot, "Button \\{ Anchor: \\(Height: (\\d+), Bottom: 10\\);");
        // Vanilla's title strip (Common.ui @TitleHeight) measures 38 in ui_inspect; 90 leaves room for a taller one.
        // The rest is this document's padding, the worn heading and the note row with its gap.
        int titleAllowance = 90;
        int chrome = 10 + 32 + 40 + 26 + 44 + 12;
        int slots = 3 * (slotHeight + 10);
        assertTrue(windowHeight - titleAllowance - chrome >= slots,
            "three worn slots (" + slots + ") do not fit a " + windowHeight + " high window");
    }

    @Test
    void handMirrorFacetLinesAndBagCardsFitTheirColumns() throws IOException {
        String page = read("HandMirror_Walk.ui");
        String card = read("HandMirrorPiece_Walk.ui");
        int windowWidth = number(page, "Anchor: \\(Width: (\\d+), Height: \\d+\\);");
        int worn = number(page, "Group #WornColumn \\{ LayoutMode: Top; Anchor: \\(Width: (\\d+), Right: 16\\);");
        int cardWidth = number(card, "Button \\{ Anchor: \\(Width: (\\d+), Height: \\d+, Right: 8\\);");
        // "+2.4 Signature max  · Voidstone (facet 3)" at 13 pt needs about 280 px; the slot's padding (28), icon (92)
        // and gap (14) take 134.
        assertTrue(worn - 134 >= 280, "worn slot detail is too narrow for a facet line");
        int bagInner = windowWidth - 2 * 36 - 2 * 20 - worn - 16 - 2 * 6 - (6 + 8);
        assertTrue(bagInner >= 2 * (cardWidth + 8), "two bag cards (" + cardWidth + ") do not fit " + bagInner);
    }

    @Test
    void plotCraftingButtonsAndToolRowHaveRoomForTheirText() throws IOException {
        String page = read("PlotCraftingPage_Walk.ui");
        String community = page.substring(page.indexOf("Group #CommunityActionRow {"), page.indexOf("Group #ModerationActionRow {"));
        assertTrue(community.contains("LayoutMode: Top;"), "Load preview shares its row with two other buttons");
        String moderationTop = page.substring(page.indexOf("Group #ModerationActionRowTop {"), page.indexOf("Group #ModerationActionRowBottom {"));
        assertTrue(moderationTop.contains("LayoutMode: Top;"), "Craft test token shares its row");
        String toolRow = page.substring(page.indexOf("Group #MarketplaceRefreshRow {"), page.indexOf("Group #BuildingListScroll {"));
        assertFalse(toolRow.contains("#CommunitySort"), "the sort box crowds the page arrows and view buttons");
        assertTrue(page.contains("TextButton #CraftButton {\r\n          Style: @WPrimaryCraft;")
            || page.contains("TextButton #CraftButton {\n          Style: @WPrimaryCraft;"), "Craft button lost its tighter label");
    }

    @Test
    void plotCraftingBuildingNamesGetThreeLinesAndTheRoomForThem() throws IOException {
        String row = read("PlotCraftingBuildingRow_Walk.ui");
        assertTrue(row.contains("WrapMaxLines: 3"), "long building names are cut after two lines");
        int height = number(row, "Anchor: \\(Height: (\\d+), Bottom: 6\\);");
        // Three lines of 14 pt (19 px each), the creator line (16), its gap (1) and 4 px padding top and bottom.
        assertTrue(height >= 3 * 19 + 16 + 1 + 8, "a three line name and its creator overflow a " + height + " row");
    }
}
