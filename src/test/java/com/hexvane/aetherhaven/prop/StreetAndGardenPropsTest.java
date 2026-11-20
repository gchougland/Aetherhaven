package com.hexvane.aetherhaven.prop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hexvane.aetherhaven.crafter.WorkshopParts;
import com.hexvane.aetherhaven.placement.FrontFacing;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** The ten street and garden props added in 5.0: each must load, have its prefab and icon, and stay small. */
@Tag("curiosities")
@Tag("prop")
class StreetAndGardenPropsTest {
    private static final Path ROOT = Path.of("src/main/resources");
    private static final Gson GSON = new Gson();

    private static final List<String> IDS = List.of(
        "stone_well", "market_stall", "goods_cart", "flower_arch", "lantern_trio",
        "barrel_table", "scarecrow_patch", "bird_roost", "town_fountain", "supply_stack"
    );

    /**
     * No prop may be larger than the largest prop that already shipped (Plant Arch, 3 by 7 by 10): at most ten cells
     * along either horizontal axis and seven cells of listed height.
     */
    private static final int MAX_HORIZONTAL = 10;
    private static final int MAX_HEIGHT = 7;

    @Test
    void everyPropLoadsThroughTheCatalogWithItsShippedValues() throws Exception {
        PropCatalog catalog = PropCatalog.loadFromAssetPacksOrClasspath(getClass().getClassLoader());
        for (String id : IDS) {
            PropDefinition loaded = catalog.get(id);
            assertNotNull(loaded, id + " must be in the prop catalog");
            PropDefinition file = GSON.fromJson(Files.readString(ROOT.resolve("Server/Aetherhaven/Props/" + id + ".json")), PropDefinition.class);
            assertEquals(id, file.getId(), "The file name is the prop id");
            assertEquals(file.getPrefabPath(), loaded.getPrefabPath(), id);
            assertEquals(file.getGoldPrice(), loaded.getGoldPrice(), id);
            assertNotNull(file.getDisplayName(), id);
            assertFalse(file.getDisplayName().isBlank(), id + " needs a name");
            assertTrue(file.getGoldPrice() > 0 && file.getGoldPrice() % 5 == 0, id + " must cost a multiple of five");
            assertEquals(0, WorkshopParts.total(file.getGoldPrice()) % WorkshopParts.STEP, id);
            assertTrue(Set.of(FrontFacing.NORTH, FrontFacing.SOUTH, FrontFacing.EAST, FrontFacing.WEST).contains(loaded.getFrontFacing()), id);
        }
    }

    @Test
    void everyPropHasASmallPrefabOfVanillaBlocksThatStandsOnItsAnchor() throws Exception {
        for (String id : IDS) {
            JsonObject def = read("Server/Aetherhaven/Props/" + id + ".json");
            String prefabPath = def.get("prefabPath").getAsString();
            assertTrue(prefabPath.startsWith(PropPaths.PREFAB_KEY_PREFIX), id);
            assertEquals(PropPaths.prefabPathKeyFromPropId(id), prefabPath, id + " uses the prefab name the prop system derives from its id");
            Path prefabFile = ROOT.resolve("Server/Prefabs/" + prefabPath);
            assertTrue(Files.isRegularFile(prefabFile), id + " needs its prefab at " + prefabFile);
            JsonObject prefab = JsonParser.parseString(Files.readString(prefabFile)).getAsJsonObject();
            assertEquals(0, prefab.get("anchorX").getAsInt(), id);
            assertEquals(0, prefab.get("anchorY").getAsInt(), id);
            assertEquals(0, prefab.get("anchorZ").getAsInt(), id);

            int[] min = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE};
            int[] max = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
            Set<String> blockIds = new LinkedHashSet<>();
            int cells = 0;
            for (String list : List.of("blocks", "fluids")) {
                if (!prefab.has(list)) {
                    continue;
                }
                for (JsonElement element : prefab.getAsJsonArray(list)) {
                    JsonObject cell = element.getAsJsonObject();
                    String name = cell.get("name").getAsString();
                    assertFalse(name.equals("Empty"), id + " must not clear the ground around it");
                    assertFalse(name.startsWith("Aetherhaven_") || name.startsWith("Bench_"), id + " must be built from vanilla decoration only: " + name);
                    int[] at = {cell.get("x").getAsInt(), cell.get("y").getAsInt(), cell.get("z").getAsInt()};
                    for (int axis = 0; axis < 3; axis++) {
                        min[axis] = Math.min(min[axis], at[axis]);
                        max[axis] = Math.max(max[axis], at[axis]);
                    }
                    if (list.equals("blocks")) {
                        blockIds.add(name);
                    }
                    cells++;
                }
            }
            assertTrue(cells > 0, id + " must not be empty");
            assertEquals(0, min[1], id + " must stand on the ground it is placed on");
            assertTrue(min[0] <= 0 && max[0] >= 0 && min[2] <= 0 && max[2] >= 0, id + " must sit over its anchor");
            assertTrue(max[0] - min[0] + 1 <= MAX_HORIZONTAL, id + " is too wide");
            assertTrue(max[2] - min[2] + 1 <= MAX_HORIZONTAL, id + " is too deep");
            assertTrue(max[1] - min[1] + 1 <= MAX_HEIGHT, id + " is too tall");
            assertTrue(!prefab.has("entities") || prefab.getAsJsonArray("entities").isEmpty(), id + " is blocks only");
            assertFalse(WorkshopParts.weights(blockIds).isEmpty(), id + " must be made of something Tobin can price");
        }
    }

    @Test
    void everyPropHasAnIconOfTheSizeTheOtherPropsUse() throws Exception {
        for (String id : IDS) {
            JsonObject def = read("Server/Aetherhaven/Props/" + id + ".json");
            String iconPath = def.get("iconPath").getAsString();
            assertEquals(PropPaths.iconAssetPath(id), iconPath, id + " uses the icon name the prop system derives from its id");
            Path iconFile = ROOT.resolve("Common/" + iconPath);
            assertTrue(Files.isRegularFile(iconFile), id + " needs its icon at " + iconFile);
            BufferedImage icon = ImageIO.read(iconFile.toFile());
            assertNotNull(icon, id + " icon must be a real PNG");
            assertEquals(64, icon.getWidth(), id);
            assertEquals(64, icon.getHeight(), id);
        }
    }

    private static JsonObject read(String path) throws Exception {
        return JsonParser.parseString(Files.readString(ROOT.resolve(path))).getAsJsonObject();
    }
}
