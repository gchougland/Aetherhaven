package com.hexvane.aetherhaven.jewelry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hexvane.aetherhaven.input.AetherhavenInputActions;
import com.hexvane.aetherhaven.input.ToolActionRouter;
import com.hypixel.hytale.protocol.FormattedMessage;
import com.hypixel.hytale.protocol.StringParamValue;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * The accessories key replaced the Hand Mirror: it is a shipped input action with default L, the Jewelry feature
 * registers the handler that opens the accessories page, it keeps the mirror's checks, jewelry tooltips name the key,
 * and nothing in the mod still names the removed item or its interaction.
 */
class AccessoriesKeyTest {
    private static final Path ACTION = Path.of("src/main/resources/Server/InputActions/Aetherhaven_Accessories.json");

    @Test
    void theActionShipsWithDefaultL() throws IOException {
        assertTrue(AetherhavenInputActions.ALL.contains(AetherhavenInputActions.ACCESSORIES));
        JsonObject json = JsonParser.parseString(Files.readString(ACTION, StandardCharsets.UTF_8)).getAsJsonObject();
        assertEquals("L", json.get("Keycode").getAsString());
        assertEquals(AccessoriesKey.DEFAULT_KEY, json.get("Keycode").getAsString(), "keyLabel's fallback must match the asset");
        assertEquals("aetherhaven_controls.accessories.name", json.get("Name").getAsString());
    }

    @Test
    void registeringPutsTheHandlerOnTheAction() {
        AccessoriesKey.register();
        AccessoriesKey.register();
        assertEquals(List.of(AccessoriesKey.OWNER), ToolActionRouter.owners(AetherhavenInputActions.ACCESSORIES),
            "one handler, registered once even if the feature loads twice");
    }

    @Test
    void opensOnPressOnlyWhenJewelryIsLoadedAndNoPageIsOpen() {
        assertTrue(AccessoriesKey.shouldOpen(true, true, false));
        assertFalse(AccessoriesKey.shouldOpen(false, true, false), "release does not open it again");
        assertFalse(AccessoriesKey.shouldOpen(true, false, false), "Jewelry turned off");
        assertFalse(AccessoriesKey.shouldOpen(true, true, true), "another page is open");
    }

    @Test
    void jewelryTooltipsNameTheKey() throws IOException {
        FormattedMessage hint = find(JewelryTooltipMessages.equipHint().getFormattedMessage(),
            "aetherhaven_jewelry_geode.aetherhaven.jewelry.equipHint");
        assertNotNull(hint, "the wear hint every jewelry tooltip ends with");
        assertTrue(hint.params != null && hint.params.get("key") instanceof StringParamValue s && "L".equals(s.value),
            "the hint is given the key");
        String lang = Files.readString(Path.of("src/main/resources/Server/Languages/en-US/aetherhaven_jewelry_geode.lang"), StandardCharsets.UTF_8);
        assertTrue(lang.contains("aetherhaven.jewelry.equipHint=Press [{key}]"), "the hint text shows the key");
    }

    @Test
    void nothingNamesTheRemovedHandMirrorItem() throws IOException {
        List<String> hits = new ArrayList<>();
        for (String root : List.of("src/main/resources", "src/main/java", "subplugin-assets")) {
            try (Stream<Path> files = Files.walk(Path.of(root))) {
                for (Path file : files.filter(Files::isRegularFile).toList()) {
                    String name = file.getFileName().toString();
                    if (name.contains("Hand_Mirror")) {
                        hits.add(file.toString());
                        continue;
                    }
                    if (!(name.endsWith(".json") || name.endsWith(".java") || name.endsWith(".lang") || name.endsWith(".md"))) {
                        continue;
                    }
                    if (file.toString().replace('\\', '/').contains("/Languages/") && !file.toString().contains("en-US")) {
                        continue; // generated locales follow English
                    }
                    String text = Files.readString(file, StandardCharsets.UTF_8);
                    if (text.contains("Aetherhaven_Hand_Mirror") || text.contains("AetherhavenOpenHandMirror")
                        || (!name.endsWith(".java") && text.toLowerCase().contains("hand mirror"))) {
                        hits.add(file.toString());
                    }
                }
            }
        }
        assertEquals(List.of(), hits);
    }

    private static FormattedMessage find(FormattedMessage message, String id) {
        if (message == null) {
            return null;
        }
        if (id.equals(message.messageId)) {
            return message;
        }
        if (message.children != null) {
            for (FormattedMessage child : message.children) {
                FormattedMessage found = find(child, id);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}
