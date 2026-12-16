package com.hexvane.aetherhaven.blockpalette;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * A remap group's palette swaps the built-in blocks of its category into the group's own blocks, keeping each shape.
 * Checked against the Gingerbread add-on's real palette file and block list.
 */
@Tag("crossmod")
public final class BlockPaletteIntoGroupTest {
    private static final Path PACK = Path.of("addons", "Gingerbread", "Server");
    private static final Map<String, BlockPaletteRemapGroup.Variant> VARIANTS = new HashMap<>();
    private static final Set<String> BLOCKS = new HashSet<>();
    /** Block ids that exist: the add-on's items, plus the state twins the server generates as {@code *Id_State_Definitions_X}. */
    private static final Predicate<String> EXISTS = id -> {
        String bare = id.startsWith("*") ? id.substring(1) : id;
        int state = bare.indexOf("_State_Definitions_");
        return state < 0 ? !id.startsWith("*") && BLOCKS.contains(bare) : id.startsWith("*") && BLOCKS.contains(bare.substring(0, state));
    };

    @BeforeAll
    static void load() throws IOException {
        JsonObject root = JsonParser.parseString(Files.readString(PACK.resolve("Aetherhaven/BlockPalettes/gingerbread.json")))
            .getAsJsonObject();
        for (JsonElement g : root.getAsJsonArray("remapGroups")) {
            for (JsonElement v : g.getAsJsonObject().getAsJsonArray("variants")) {
                JsonObject o = v.getAsJsonObject();
                String id = o.get("id").getAsString();
                VARIANTS.put(id, new BlockPaletteRemapGroup.Variant(
                    id, o.get("displayName").getAsString(), id, o.get("iconBlockId").getAsString(), o.get("blockPrefix").getAsString()));
            }
        }
        try (Stream<Path> files = Files.walk(PACK.resolve("Item/Items/Aetherhaven_Gingerbread"))) {
            files.map(p -> p.getFileName().toString())
                .filter(n -> n.endsWith(".json"))
                .forEach(n -> BLOCKS.add(n.substring(0, n.length() - ".json".length())));
        }
    }

    private static String into(String vanilla, String paletteId) {
        BlockPaletteRemapper.ParsedBlock parsed = BlockPaletteRemapper.parse(vanilla);
        assertNotNull(parsed, vanilla + " should be a built-in palette block");
        BlockPaletteRemapGroup.Variant v = VARIANTS.get(paletteId);
        assertNotNull(v, paletteId);
        return BlockPaletteRemapper.remapIntoGroup(parsed, v, EXISTS);
    }

    @Test
    void vanillaBricksCobbleAndPlanksTakeTheCandyBlockOfTheSameShape() {
        assertEquals("Aetherhaven_Gingerbread_Bricks", into("Rock_Stone_Brick", "bricks_gingerbread"));
        assertEquals("Aetherhaven_Gingerbread_Bricks_Half", into("Rock_Stone_Brick_Half", "bricks_gingerbread"));
        assertEquals("Aetherhaven_Gingerbread_Bricks_Stairs", into("Rock_Sandstone_Brick_Stairs", "bricks_gingerbread"));
        assertEquals("Aetherhaven_Chocolate_Tiles_Half", into("Rock_Stone_Brick_Half", "bricks_chocolate"));
        assertEquals("Aetherhaven_Frosting_Block_Half", into("Rock_Stone_Cobble_Half", "cobble_frosting"));
        assertEquals("Aetherhaven_Wafer_Planks", into("Wood_Softwood_Planks", "planks_wafer"));
        assertEquals("Aetherhaven_Wafer_Planks_Half", into("Wood_Hardwood_Planks_Half", "planks_wafer"));
        assertEquals("Aetherhaven_Wafer_Planks_Stairs", into("Wood_Softwood_Stairs", "planks_wafer"));
    }

    @Test
    void vanillaRoofsKeepTheirPitchAndCorners() {
        assertEquals("Aetherhaven_Gingerbread_Roof", into("Wood_Softwood_Roof", "roofs_gingerbread"));
        assertEquals("Aetherhaven_Gingerbread_Roof_Steep", into("Wood_Softwood_Roof_Steep", "roofs_gingerbread"));
        assertEquals("Aetherhaven_Frosted_Roof_Shallow", into("Wood_Hardwood_Roof_Shallow", "roofs_frosted"));
        assertEquals("Aetherhaven_Frosted_Roof_Hollow", into("Wood_Hardwood_Roof_Hollow", "roofs_frosted"));
        assertEquals(
            "*Aetherhaven_Gingerbread_Roof_State_Definitions_Corner_Right",
            into("*Wood_Softwood_Roof_State_Definitions_Corner_Right", "roofs_gingerbread"));
    }

    @Test
    void vanillaTrunksBecomeCandyStripeBlocksAndBranchesStay() {
        assertEquals("Aetherhaven_Candy_Stripe_Block", into("Wood_Oak_Trunk", "trunks_candy_stripe"));
        assertEquals("Aetherhaven_Candy_Stripe_Block", into("Wood_Birch_Trunk_Full", "trunks_candy_stripe"));
        assertNull(into("Wood_Oak_Trunk_Half", "trunks_candy_stripe"));
        assertNull(into("Wood_Oak_Branch_Long", "trunks_candy_stripe"));
        assertNull(into("Wood_Oak_Roots", "trunks_candy_stripe"));
    }

    @Test
    void aShapeTheCandySetLacksKeepsTheOriginalBlock() {
        assertNull(into("Wood_Softwood_Beam", "planks_wafer"));
        assertNull(into("Wood_Softwood_Fence", "planks_wafer"));
    }

    @Test
    void categoriesWithoutAShapeRuleAreLeftAlone() {
        BlockPaletteRemapper.ParsedBlock wall = BlockPaletteRemapper.parse("Wood_Village_Wall_Blue_Full");
        assertNotNull(wall);
        assertNull(BlockPaletteRemapper.remapIntoGroup(wall, VARIANTS.get("bricks_gingerbread"), EXISTS));
    }

    @Test
    void everyPaletteHasItsShopItemAndBaseBlock() {
        for (BlockPaletteRemapGroup.Variant v : VARIANTS.values()) {
            assertTrue(BLOCKS.contains(v.blockPrefix()), v.blockPrefix());
            assertTrue(BLOCKS.contains(BlockPaletteShopItemIds.forPaletteId(v.paletteId())), v.paletteId());
        }
    }
}
