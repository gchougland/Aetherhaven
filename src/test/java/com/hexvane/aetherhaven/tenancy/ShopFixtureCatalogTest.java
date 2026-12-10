package com.hexvane.aetherhaven.tenancy;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** The shipped fixture layouts are valid, each names a real fixture block, and every fixture block has one. */
@Tag("curiosities")
class ShopFixtureCatalogTest {
    private static final Path DIR = Path.of("src/main/resources/Server/Aetherhaven/ShopFixtures");
    private static final Path COMMERCE_ITEMS = Path.of("subplugin-assets/Commerce/Server/Item/Items/Aetherhaven");

    @Test
    void shippedDisplaysGroupItemsByTierWeaponHookAndArmorSlot() throws IOException {
        var shelf = ShopFixtureCatalog.parse(Files.readString(DIR.resolve("Aetherhaven_Display_Shelf.json")));
        var rack = ShopFixtureCatalog.parse(Files.readString(DIR.resolve("Aetherhaven_Weapon_Rack.json")));
        var figure = ShopFixtureCatalog.parse(Files.readString(DIR.resolve("Aetherhaven_Armour_Mannequin.json")));
        assertEquals(4, shelf.listingSlots());
        Set<Double> levels = new HashSet<>();
        for (int i = 0; i < 4; i++) {
            var group = shelf.copyIndices(i);
            assertEquals(3, group.size());
            double y = shelf.copies().get(group.getFirst())[1];
            assertTrue(levels.add(y));
            assertTrue(group.stream().allMatch(index -> shelf.copies().get(index)[1] == y));
        }
        assertEquals(3, rack.listingSlots());
        for (int i = 0; i < 3; i++) assertEquals(java.util.List.of(i), rack.copyIndices(i));
        assertEquals(4, figure.listingSlots());
        var table = ShopFixtureCatalog.parse(Files.readString(DIR.resolve("Aetherhaven_Market_Table.json")));
        assertNull(TenancyDisplays.rotationFor(table, 0, "CozyBugs_Jar_Azurewing"));
        assertNull(TenancyDisplays.rotationFor(table, 0, "CozyBugs_Glass_Jar"));
        assertNull(TenancyDisplays.rotationFor(table, 0, "Potion_Health"));
        assertArrayEquals(table.rotation(0), TenancyDisplays.rotationFor(table, 0, "Food_Bread"));
    }

    @Test
    void everyShippedLayoutIsValidAndNamesARealDisplayFixture() throws IOException {
        Set<String> seen = new HashSet<>();
        java.util.Map<String, ShopFixtureCatalog.Fixture> loaded = new java.util.HashMap<>();
        try (Stream<Path> files = Files.list(DIR)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".json")).toList()) {
                String json = Files.readString(file);
                assertFalse(json.startsWith("﻿"), file + " has a BOM");
                ShopFixtureCatalog.Fixture f = ShopFixtureCatalog.parse(json);
                assertNotNull(f, file.toString());
                assertTrue(f.valid(), file + " is not a valid layout");
                loaded.put(f.blockId(), f);
                assertEquals(f.blockId() + ".json", file.getFileName().toString());
                Path item = COMMERCE_ITEMS.resolve(f.blockId() + ".json");
                assertTrue(Files.exists(item), "no item for " + f.blockId());
                var block = JsonParser.parseString(Files.readString(item)).getAsJsonObject().getAsJsonObject("BlockType");
                var stall = block.getAsJsonObject("BlockEntity").getAsJsonObject("Components").getAsJsonObject("AetherhavenShopSpotBlock");
                assertTrue(stall.get("PlayerControlled").getAsBoolean() && stall.get("Configured").getAsBoolean(),
                    f.blockId() + " must place a player stall");
                assertTrue(block.get("InteractionHint").getAsString().startsWith("aetherhaven_shops."));
                seen.add(f.blockId());
            }
        }
        assertTrue(seen.containsAll(Set.of(TenancyConstants.COUNTER_ID, TenancyConstants.SHELF_ID, TenancyConstants.STAND_ID)), String.valueOf(seen));
        assertFalse(seen.contains(TenancyConstants.SPOT_ID), "the plain Shop Spot keeps no layout (existing shops unchanged)");
        // "Is a display" is data: every block with a layout file is one once the catalog has loaded, whatever its id.
        var before = new java.util.HashMap<String, ShopFixtureCatalog.Fixture>();
        for (var f : ShopFixtureCatalog.all()) {
            before.put(f.blockId(), f);
        }
        try {
            ShopFixtureCatalog.replaceForTests(loaded);
            for (String id : seen) {
                assertTrue(TenancyConstants.isFixture(id), id);
            }
        } finally {
            ShopFixtureCatalog.replaceForTests(before);
        }
    }

    @Test
    void copiesFollowTheStockUpToTheDisplaysPlaces() {
        assertEquals(0, ShopFixtureCatalog.copiesFor(0, 5));
        assertEquals(1, ShopFixtureCatalog.copiesFor(1, 5));
        assertEquals(4, ShopFixtureCatalog.copiesFor(4, 5));
        assertEquals(5, ShopFixtureCatalog.copiesFor(5, 5));
        assertEquals(5, ShopFixtureCatalog.copiesFor(64, 5));
        assertEquals(1, ShopFixtureCatalog.copiesFor(64, 1));
    }

    @Test
    void invalidLayoutsAreRefused() {
        assertFalse(ShopFixtureCatalog.parse("{\"blockId\":\"X\",\"copies\":[],\"soldOut\":[0,1,0]}").valid());
        StringBuilder seventeen = new StringBuilder();
        for (int i = 0; i <= ShopFixtureCatalog.MAX_COPIES; i++) {
            seventeen.append(i == 0 ? "" : ",").append("[0,1,0]");
        }
        assertFalse(ShopFixtureCatalog.parse("{\"blockId\":\"X\",\"copies\":[" + seventeen + "]}").valid(), "too many places");
        assertTrue(ShopFixtureCatalog.parse("{\"blockId\":\"X\",\"copies\":[[0,1,0],[0,1,0],[0,1,0],[0,1,0],[0,1,0],[0,1,0]]}").valid(),
            "a six-place shelf");
        assertFalse(ShopFixtureCatalog.parse("{\"blockId\":\"X\",\"copies\":[[0,5,0]],\"soldOut\":[0,1,0]}").valid(), "a copy outside its block");
        var noCard = ShopFixtureCatalog.parse("{\"blockId\":\"X\",\"copies\":[[0,1,0]]}");
        assertTrue(noCard.valid(), "the Sold out card place is optional");
        assertArrayEquals(new double[] {0, 1, 0}, noCard.soldOut());
        assertTrue(ShopFixtureCatalog.parse("{\"blockId\":\"X\",\"copies\":[[0,1,0]],\"soldOut\":[0,1,0]}").valid());
    }

    @Test
    void theNewFieldsAreOptionalWithTheirDefaults() {
        var plain = ShopFixtureCatalog.parse("{\"blockId\":\"X\",\"copies\":[[0,1,0],[0.2,1,0]]}");
        assertEquals("copies", plain.show());
        assertEquals(java.util.List.of("any"), plain.accepts());
        assertNull(plain.rotation(0));
        assertEquals(2, plain.positions());
        // The weapon rack: upright, one turn per copy; the market table: laid flat; the mannequin: worn, one piece.
        var rack = ShopFixtureCatalog.parse("{\"blockId\":\"R\",\"show\":\"upright\",\"accepts\":[\"weapon\",\"Tool\"],"
            + "\"copies\":[[0,0.5,-0.19],[-0.25,0.5,-0.19]],\"rotation\":[[-16,0,180],[-10,0,90]]}");
        assertEquals("upright", rack.show());
        assertEquals(java.util.List.of("weapon", "tool"), rack.accepts());
        assertArrayEquals(new double[] {-16, 0, 180}, rack.rotation(0));
        assertArrayEquals(new double[] {-10, 0, 90}, rack.rotation(1));
        var flat = ShopFixtureCatalog.parse("{\"blockId\":\"T\",\"copies\":[[0,0.59,0.16],[0.25,0.59,0.16]],\"rotation\":[-90,0,0]}");
        assertArrayEquals(new double[] {-90, 0, 0}, flat.rotation(1), "one triple turns every copy");
        var worn = ShopFixtureCatalog.parse("{\"blockId\":\"M\",\"show\":\"worn\",\"accepts\":[\"armor\"],\"copies\":[[0,1.08,0]],"
            + "\"wearerOrigin\":[0,0,0],\"soldOut\":[0.16,0.13,0.13]}");
        assertTrue(worn.valid());
        assertEquals(1, worn.positions());
        assertEquals("copies", ShopFixtureCatalog.parse("{\"blockId\":\"Y\",\"show\":\"sideways\",\"copies\":[[0,1,0]]}").show(),
            "an unknown way of showing reads as copies");
    }
}
