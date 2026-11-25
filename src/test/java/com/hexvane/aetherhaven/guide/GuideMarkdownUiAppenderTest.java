package com.hexvane.aetherhaven.guide;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("crossmod")
class GuideMarkdownUiAppenderTest {
    @Test void villagerPortraitIsAlwaysFirstAndLegacyHeroDoesNotDuplicateIt() {
        for(String article : new String[] {"Hello", "![Farmer](wiki/villager_farmer.png)\n\nHello", ""}) {
            var commands=new com.hypixel.hytale.server.core.ui.builder.UICommandBuilder();
            int count=GuideMarkdownUiAppender.appendMarkdown(commands,"#Article",article,getClass().getClassLoader(),"Aetherhaven_Farmer",32);
            var all=commands.getCommands();
            assertEquals(com.hypixel.hytale.protocol.packets.interface_.CustomUICommandType.Append,all[1].type);
            assertEquals("#Article",all[1].selector);
            assertEquals("#Article[0] #MdImage.AssetPath",all[2].selector);
            assertTrue(all[2].data.contains("Aetherhaven_Farmer.png"));
            assertEquals(article.isEmpty()?1:2,count);
        }
    }

    /** Website-only pictures (wiki/...) are not in the game pack, so a page draws no row and asks for no texture. */
    @Test void websitePicturesAreSkippedInGameWithoutLeavingAnEmptyRow() {
        var commands=new com.hypixel.hytale.server.core.ui.builder.UICommandBuilder();
        int count=GuideMarkdownUiAppender.appendMarkdown(commands,"#Article",
            "![Jewelry bench](wiki/mechanic_jewelry.png)\n\n# Jewelry\n\nText ![inline](/wiki/x.png) here.\n\n![](UI/Custom/Aetherhaven/wiki/welcome_banner.png)",
            getClass().getClassLoader(),null,32);
        assertEquals(2,count);
        for(var c : commands.getCommands()) {
            assertFalse(c.selector!=null&&c.selector.contains("MdImage"),"image row sent: "+c.selector);
            assertFalse("Aetherhaven/GuideMdImageRow.ui".equals(c.text),"image row appended");
        }
        assertTrue(GuideMarkdownUiAppender.isWebsiteOnlyImage("wiki/villager_farmer.png"));
        assertFalse(GuideMarkdownUiAppender.isWebsiteOnlyImage("Icons/ModelsGenerated/Aetherhaven_Farmer.png"));
    }

    /** The pictures moved out of the pack; nothing under Common/UI/Custom/Aetherhaven/wiki may come back. */
    @Test void noGuidePicturesShipInThePack() throws java.io.IOException {
        java.nio.file.Path wiki=java.nio.file.Path.of("src/main/resources/Common/UI/Custom/Aetherhaven/wiki");
        if(java.nio.file.Files.isDirectory(wiki)) try(var s=java.nio.file.Files.list(wiki)) {
            assertEquals(java.util.List.of(),s.map(p->p.getFileName().toString()).toList());
        }
    }

    @Test
    void defaultFallbackUsesSquareSizeForPortraitIcons() {
        assertArrayEquals(
            new int[] { 128, 128 },
            GuideMarkdownUiAppender.defaultFallbackPixelSize("Icons/ModelsGenerated/Portrait_Hobbit_Bilbo.png")
        );
    }

    @Test
    void defaultFallbackUsesWideHeroSizeForWikiScreenshots() {
        assertArrayEquals(
            new int[] { 560, 280 },
            GuideMarkdownUiAppender.defaultFallbackPixelSize("UI/Custom/Aetherhaven/wiki/villager_farmer.png")
        );
    }
}
