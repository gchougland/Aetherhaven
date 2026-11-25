package com.hexvane.aetherhaven.archaeology.excavation;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hexvane.aetherhaven.archaeology.excavation.world.ExcavationIds;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The pit's blocks cannot be broken by ordinary means (no Gathering), every one runs the stroke interaction with a key
 * prompt, the core of the minigame stays free of the game and the mod (the Cozy Tales seam), and the Curator's lesson
 * and the tools are wired.
 */
@Tag("curiosities")
class ExcavationAssetsTest {
    static final Path RES = Path.of("src/main/resources");
    static final Path ITEMS = RES.resolve("Server/Item/Items/Aetherhaven/Archaeology");

    static JsonObject item(String id) throws IOException {
        return JsonParser.parseString(Files.readString(ITEMS.resolve(id + ".json"), StandardCharsets.UTF_8)).getAsJsonObject();
    }

    @Test void everyPitBlockIsUnbreakableAndRunsTheStroke() throws IOException {
        for (String id : ExcavationIds.PIT_BLOCKS) {
            JsonObject block = item(id).getAsJsonObject("BlockType");
            assertFalse(block.has("Gathering"), id + " must have no Gathering, or tools and explosions can break it");
            assertFalse(block.has("Support"), id + " must need no support, or physics could break it");
            String type = block.getAsJsonObject("Interactions").getAsJsonObject("Use").getAsJsonArray("Interactions")
                .get(0).getAsJsonObject().get("Type").getAsString();
            assertEquals("AetherhavenExcavationStroke", type, id);
            assertTrue(block.get("InteractionHint").getAsString().startsWith("aetherhaven_dig.hint."), id);
            assertFalse(item(id).has("Categories"), id + " is not offered in the creative library");
            assertFalse(item(id).has("Recipe"), id + " cannot be crafted");
        }
    }

    @Test void theCustomArtExistsForEveryBlockAndTool() throws IOException {
        Path common = RES.resolve("Common");
        for (String id : ExcavationIds.PIT_BLOCKS) {
            JsonObject block = item(id).getAsJsonObject("BlockType");
            String texture = block.has("Textures")
                ? block.getAsJsonArray("Textures").get(0).getAsJsonObject().get("All").getAsString()
                : block.getAsJsonArray("CustomModelTexture").get(0).getAsJsonObject().get("Texture").getAsString();
            assertTrue(texture.contains("Aetherhaven"), id + " uses its own texture, not vanilla's: " + texture);
            assertTrue(Files.isRegularFile(common.resolve(texture)), texture);
        }
        for (String tool : List.of(ExcavationIds.BRUSH_ITEM, ExcavationIds.ROD_ITEM)) {
            JsonObject json = item(tool);
            assertTrue(Files.isRegularFile(common.resolve(json.get("Model").getAsString())), tool);
            assertTrue(Files.isRegularFile(common.resolve(json.get("Texture").getAsString())), tool);
            assertTrue(Files.isRegularFile(common.resolve(json.get("Icon").getAsString())), tool);
            assertEquals("Aetherhaven_TownPlanningDesk",
                json.getAsJsonObject("Recipe").getAsJsonArray("BenchRequirement").get(0).getAsJsonObject().get("Id").getAsString());
        }
    }

    @Test void theDigSpotHasNoFlag() throws IOException {
        String model = Files.readString(RES.resolve("Common/Blocks/Aetherhaven/Dig_Spot/Dig_Spot.blockymodel"));
        for (String part : List.of("\"Stake\"", "\"Pennant\"", "\"Peg\"", "\"Twine\"")) {
            assertFalse(model.contains("\"name\": " + part), part);
        }
        JsonObject spot = JsonParser.parseString(Files.readString(RES.resolve("Server/Item/Items/Aetherhaven/Aetherhaven_Dig_Spot.json")))
            .getAsJsonObject();
        assertEquals("aetherhaven_dig.hint.stake", spot.getAsJsonObject("BlockType").get("InteractionHint").getAsString());
    }

    @Test void lockpicksAreCraftedAtTheTownPlanningDesk() throws IOException {
        JsonObject pick = JsonParser.parseString(Files.readString(RES.resolve("Server/Item/Items/Aetherhaven/Aetherhaven_Lockpick.json")))
            .getAsJsonObject();
        assertEquals("Aetherhaven_TownPlanningDesk",
            pick.getAsJsonObject("Recipe").getAsJsonArray("BenchRequirement").get(0).getAsJsonObject().get("Id").getAsString());
    }

    @Test void theCuratorTeachesArchaeology() throws IOException {
        String curator = Files.readString(RES.resolve("Server/Aetherhaven/Dialogue/aetherhaven_curator.json"));
        JsonObject nodes = JsonParser.parseString(curator).getAsJsonObject().getAsJsonObject("nodes");
        for (String node : List.of("dig_teach", "dig_taught", "dig_again")) {
            assertTrue(nodes.has(node), node);
        }
        assertTrue(curator.contains("\"archaeology_teach\""));
        assertTrue(curator.contains("\"Aetherhaven_Archaeology\""));
        assertTrue(Files.isRegularFile(RES.resolve("Server/BarterShops/Aetherhaven_Archaeology.json")));
    }

    @Test void everyDigLangKeyUsedInJavaAndJsonExists() throws IOException {
        String lang = Files.readString(RES.resolve("Server/Languages/en-US/aetherhaven_dig.lang"), StandardCharsets.UTF_8);
        java.util.Set<String> keys = new java.util.HashSet<>();
        for (String line : lang.split("\\R")) {
            int eq = line.indexOf('=');
            if (eq > 0 && !line.startsWith("#")) {
                keys.add(line.substring(0, eq).trim());
            }
        }
        Pattern used = Pattern.compile("aetherhaven_dig\\.([A-Za-z0-9_.]+)");
        Pattern javaLang = Pattern.compile("LANG \\+ \"([A-Za-z0-9_.]+)\"|L \\+ \"([A-Za-z0-9_.]+)\"");
        try (Stream<Path> files = Stream.concat(Files.walk(RES.resolve("Server")), Files.walk(Path.of("src/main/java/com/hexvane/aetherhaven/archaeology")))) {
            for (Path file : files.filter(p -> p.toString().endsWith(".json") || p.toString().endsWith(".java")).toList()) {
                String text = Files.readString(file, StandardCharsets.UTF_8);
                Matcher m = used.matcher(text);
                while (m.find()) {
                    String key = m.group(1).replaceAll("\\.$", "");
                    if (!key.endsWith(".")) {
                        assertTrue(keys.contains(key), file + " uses aetherhaven_dig." + key);
                    }
                }
                if (file.toString().contains("excavation")) {
                    Matcher j = javaLang.matcher(text);
                    while (j.find()) {
                        String key = j.group(1) != null ? j.group(1) : j.group(2);
                        if (!key.endsWith(".")) {
                            assertTrue(keys.contains(key), file + " uses " + key);
                        }
                    }
                }
            }
        }
        for (String grade : List.of("pristine", "fine", "worn", "chipped")) {
            assertTrue(keys.contains("grade." + grade));
        }
        for (int i = 0; i <= 3; i++) {
            assertTrue(keys.contains("probe." + i));
        }
        for (String tool : List.of("brush", "trowel", "rod")) {
            assertTrue(keys.contains("tool." + tool));
        }
    }

    @Test void theCoreKnowsNothingOfTheGameOrTheMod() throws IOException {
        Path core = Path.of("src/main/java/com/hexvane/aetherhaven/archaeology/excavation/core");
        try (Stream<Path> files = Files.list(core)) {
            for (Path file : files.toList()) {
                for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                    if (line.startsWith("import ")) {
                        assertFalse(line.contains("com.hypixel"), file + ": " + line);
                        assertFalse(line.contains("com.hexvane.aetherhaven") && !line.contains(".excavation.core."), file + ": " + line);
                    }
                }
            }
        }
    }
}
