package com.hexvane.aetherhaven.diamondui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * The villager's line in the Diamond conversation screen is broken into lines by the server (so a word typed letter by
 * letter never jumps to the next line). Those breaks must fit the text column on the screen: when they were made at
 * 800 units for a column 575 wide, the game wrapped every line again and a four-line page came out seven or eight lines
 * tall, its end below the bottom of the screen.
 */
final class DialogueTextFitTest {
    private static final Path PAGE = Path.of("src/main/resources/Common/UI/Custom/Aetherhaven/DialoguePage_Cinematic.ui");
    /** 17 px Secondary font: one line of the body text. */
    private static final int LINE_H = 21;

    private static String page() throws Exception {
        return Files.readString(PAGE, StandardCharsets.UTF_8);
    }

    private static int intAfter(String text, String regex) {
        Matcher m = Pattern.compile(regex, Pattern.DOTALL).matcher(text);
        assertTrue(m.find(), "not found in DialoguePage_Cinematic.ui: " + regex);
        return Integer.parseInt(m.group(1));
    }

    @Test
    void theTextColumnHasOneWidthOnEveryScreenAndTheBreaksFitIt() throws Exception {
        String ui = page();
        int column = intAfter(ui, "Group #DialogueLeftColumn \\{[^}]*?Anchor: \\(Width: (\\d+)");
        assertTrue(!Pattern.compile("Group #DialogueLeftColumn \\{\\s*FlexWeight").matcher(ui).find(),
            "a column that stretches with the screen cannot match the server's line breaks");
        int padding = intAfter(ui, "Group #TextBlock \\{[^}]*?Padding: \\(Horizontal: (\\d+)");
        int textWidth = column - 2 * padding;
        assertTrue(DialogueAnim.TEXT_WIDTH <= textWidth, "breaks at " + DialogueAnim.TEXT_WIDTH + " in a column of " + textWidth);
        assertTrue(DialogueAnim.TEXT_WIDTH >= textWidth - 20, "the breaks use the column, not a narrow strip of it");
    }

    @Test
    void anOldWideSettingIsHeldToTheColumn() {
        assertEquals(DialogueAnim.TEXT_WIDTH, DialogueAnim.wrapWidth(800), "the 4.x default, still in players' config files");
        assertEquals(DialogueAnim.TEXT_WIDTH, DialogueAnim.wrapWidth(615));
        assertEquals(500, DialogueAnim.wrapWidth(500), "a narrower choice is kept");
        assertEquals(0, DialogueAnim.wrapWidth(0), "0 still lets the game wrap");
    }

    @Test
    void aFullPageOfTheLongestLineFitsTheBox() throws Exception {
        String line = "Gold can be earned by completing quests, found through exploration in chests and caches throughout the "
            + "world, within ruins and other ancient locations. The town maintains its own treasury. Once the town hall is "
            + "built, the treasury will be located inside it. Every morning, a small daily tax from our residents contributes "
            + "to that fund, distinct from visitors passing through. The amount depends on their condition: if they are fed, "
            + "rested, and in decent spirits, we receive more. If they are hungry, tired, or anxious, we receive less. Use the "
            + "block there to deposit your own gold or withdraw town funds if the charter permits.";
        int pageLines = new Config().dialoguePageLines;
        String ui = page();
        int panel = intAfter(ui, "Group #DialoguePanel \\{[^}]*?Height: (\\d+)");
        int padTop = intAfter(ui, "Group #DialoguePanel \\{[^}]*?Padding: \\([^)]*Top: (\\d+)");
        int padBottom = intAfter(ui, "Group #DialoguePanel \\{[^}]*?Padding: \\([^)]*Bottom: (\\d+)");
        int header = intAfter(ui, "Group #AWHeaderStack \\{[^}]*?Height: (\\d+)");
        int rule = intAfter(ui, "Group #NameRule \\{[^}]*?Height: (\\d+), Bottom: (?:\\d+)") + 2;
        int box = panel - padTop - padBottom - header - 2 - rule - 4;
        for (int width : new int[] {DialogueAnim.TEXT_WIDTH, DialogueAnim.TEXT_WIDTH - 64}) {
            for (int[] p : DialogueWords.paginate(line, width, pageLines)) {
                String text = DialogueWords.wrap(line.substring(p[0], p[1]).trim(), width);
                for (String l : text.split("\n")) {
                    assertTrue(DialogueWords.width(l, 0, l.length()) <= width, "line wider than the column: " + l);
                }
                int lines = text.split("\n").length;
                assertTrue(lines <= pageLines, "page of " + lines + " lines");
                assertTrue(lines * LINE_H <= box, lines + " lines of " + LINE_H + " in a box " + box + " tall");
            }
        }
    }
}
