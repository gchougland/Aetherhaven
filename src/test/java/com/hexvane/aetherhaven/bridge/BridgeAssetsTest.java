package com.hexvane.aetherhaven.bridge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hexvane.aetherhaven.ui.ToolKeyPrompts;
import com.hypixel.hytale.protocol.InteractionType;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** The shipped Bridge Builder data: the three styles, the item and every line of text it sends. */
@Tag("curiosities")
class BridgeAssetsTest {
    private static final Path RES = Path.of("src/main/resources");
    private static final Path STYLES = RES.resolve(BridgeStyleCatalog.PATH);
    private static final Path ITEM = RES.resolve("Server/Item/Items/Aetherhaven/Aetherhaven_Bridge_Builder.json");

    @Test
    void threeStylesShipInOrderAndEachNamesItsBlocksAndItsName() throws IOException {
        List<BridgeStyle> entries = new ArrayList<>();
        try (var files = Files.list(STYLES)) {
            for (Path file : files.sorted().toList()) {
                try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                    int before = entries.size();
                    BridgeStyleCatalog.read(reader, entries, file.toString());
                    assertEquals(before + 1, entries.size(), file + " is not a valid style");
                    assertEquals(file.getFileName().toString(), entries.getLast().id() + ".json");
                }
            }
        }
        BridgeStyleCatalog catalog = new BridgeStyleCatalog(entries);
        assertEquals(List.of("wood", "stone", "dark_timber"), catalog.all().stream().map(BridgeStyle::id).toList());
        Map<String, String> lang = lang();
        for (BridgeStyle style : catalog.all()) {
            assertTrue(style.nameLangKey().startsWith("aetherhaven_bridge."), style.id());
            assertNotNull(lang.get(style.nameLangKey().substring("aetherhaven_bridge.".length())), style.nameLangKey());
            for (BridgePlan.Part part : BridgePlan.Part.values()) {
                assertTrue(style.blockId(part).matches("(Wood|Rock)_[A-Za-z_]+"), style.id() + " " + part);
            }
        }
        // The cycle wraps both ways and an empty catalog has nothing to offer.
        assertEquals("wood", catalog.at(3).id());
        assertEquals("dark_timber", catalog.at(-1).id());
        assertEquals(null, new BridgeStyleCatalog(List.of()).at(0));
    }

    @Test
    void theToolBindsOneInteractionOnFiveInputsEachWithItsKeyPrompt() throws IOException {
        JsonObject item = JsonParser.parseString(Files.readString(ITEM, StandardCharsets.UTF_8)).getAsJsonObject();
        JsonObject interactions = item.getAsJsonObject("Interactions");
        assertEquals(List.of("Primary", "Secondary", "Use", "Ability1", "Ability4"), List.copyOf(interactions.keySet()));
        for (String input : interactions.keySet()) {
            JsonObject root = interactions.getAsJsonObject(input);
            assertEquals(
                BridgeBootstrap.INTERACTION_ID,
                root.getAsJsonArray("Interactions").get(0).getAsJsonObject().get("Type").getAsString()
            );
            assertEquals(
                ToolKeyPrompts.BRIDGE_BUILDER.promptKey(InteractionType.valueOf(input)),
                root.get("HudInputBindingEntry").getAsString()
            );
        }
        assertEquals(ToolKeyPrompts.BRIDGE_BUILDER, ToolKeyPrompts.items().get(BridgeBuilderInteraction.ITEM_ID));
        assertFalse(item.get("Categories").toString().contains("Items.Weapons"), "a weapon hides the key list");
        // The far bank must be within reach of a press.
        assertTrue(item.getAsJsonObject("InteractionConfig").getAsJsonObject("UseDistance").get("Adventure").getAsInt()
            > BridgeSpanRules.MAX_LENGTH);
        for (JsonElement input : item.getAsJsonObject("Recipe").getAsJsonArray("Input")) {
            assertEquals(0, input.getAsJsonObject().get("Quantity").getAsInt() % 5, "recipe counts are multiples of five");
        }
        Path icon = RES.resolve("Common").resolve(item.get("Icon").getAsString());
        assertTrue(Files.size(icon) > 0, icon + " is missing");
    }

    @Test
    void everyLineTheToolSendsExistsAndNoneUsesADashAsAPause() throws IOException {
        Map<String, String> lang = lang();
        String service = Files.readString(
            Path.of("src/main/java/com/hexvane/aetherhaven/bridge/BridgeBuildService.java"), StandardCharsets.UTF_8);
        var sent = java.util.regex.Pattern.compile("LANG \\+ \"([A-Za-z]+)\"").matcher(service);
        int count = 0;
        while (sent.find()) {
            assertNotNull(lang.get("msg." + sent.group(1)), "aetherhaven_bridge.msg." + sent.group(1) + " has no text");
            count++;
        }
        assertTrue(count >= 15, "found only " + count + " messages");
        for (BridgeObstacles.Refusal refusal : BridgeObstacles.Refusal.values()) {
            String key = "msg." + BridgeObstacles.messageKey(refusal);
            assertNotNull(lang.get(key), "aetherhaven_bridge." + key + " has no text");
        }
        String hud = Files.readString(
            Path.of("src/main/java/com/hexvane/aetherhaven/bridge/BridgeBuilderHud.java"), StandardCharsets.UTF_8);
        var hudLines = java.util.regex.Pattern.compile("LANG \\+ \"([A-Za-z]+)\"").matcher(hud);
        while (hudLines.find()) {
            assertNotNull(lang.get("hud." + hudLines.group(1)), "aetherhaven_bridge.hud." + hudLines.group(1) + " has no text");
        }
        for (String row : List.of("primary", "ability1", "ability4", "use", "secondary")) {
            assertNotNull(lang.get("hud.row." + row), "aetherhaven_bridge.hud.row." + row + " has no text");
        }
        assertTrue(Files.exists(RES.resolve("Common/UI/Custom/" + BridgeBuilderHud.DOCUMENT)), "the HUD document is missing");
        assertNotNull(lang.get("msg.cancelled"));
        assertNotNull(lang.get("msg.nothingMarked"));
        assertNotNull(lang.get("items.Aetherhaven_Bridge_Builder.name"));
        assertNotNull(lang.get("items.Aetherhaven_Bridge_Builder.description"));
        for (Map.Entry<String, String> line : lang.entrySet()) {
            assertFalse(line.getValue().matches(".*( - |–|—).*"), line.getKey() + " uses a dash as a pause");
        }
    }

    private static Map<String, String> lang() throws IOException {
        Map<String, String> out = new TreeMap<>();
        for (String line : Files.readAllLines(RES.resolve("Server/Languages/en-US/aetherhaven_bridge.lang"), StandardCharsets.UTF_8)) {
            int eq = line.indexOf('=');
            if (eq > 0 && !line.startsWith("#")) {
                out.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
            }
        }
        return out;
    }
}
