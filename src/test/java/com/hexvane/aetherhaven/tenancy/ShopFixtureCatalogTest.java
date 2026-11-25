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
    void everyShippedLayoutIsValidAndNamesARealDisplayFixture() throws IOException {
        Set<String> seen = new HashSet<>();
        try (Stream<Path> files = Files.list(DIR)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".json")).toList()) {
                String json = Files.readString(file);
                assertFalse(json.startsWith("﻿"), file + " has a BOM");
                ShopFixtureCatalog.Fixture f = ShopFixtureCatalog.parse(json);
                assertNotNull(f, file.toString());
                assertTrue(f.valid(), file + " is not a valid layout");
                assertTrue(TenancyConstants.isFixture(f.blockId()), file + " names a block that is not a display fixture");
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
        assertEquals(Set.of(TenancyConstants.COUNTER_ID, TenancyConstants.SHELF_ID, TenancyConstants.STAND_ID), seen,
            "each fixture has a layout, and the plain Shop Spot keeps none (existing shops unchanged)");
    }

    @Test
    void stockShowsOneTwoOrThreeCopies() {
        assertEquals(0, ShopFixtureCatalog.copiesFor(0));
        assertEquals(1, ShopFixtureCatalog.copiesFor(1));
        assertEquals(1, ShopFixtureCatalog.copiesFor(4));
        assertEquals(2, ShopFixtureCatalog.copiesFor(5));
        assertEquals(2, ShopFixtureCatalog.copiesFor(15));
        assertEquals(3, ShopFixtureCatalog.copiesFor(16));
        assertEquals(3, ShopFixtureCatalog.copiesFor(999));
    }

    @Test
    void invalidLayoutsAreRefused() {
        assertFalse(ShopFixtureCatalog.parse("{\"blockId\":\"X\",\"copies\":[],\"soldOut\":[0,1,0]}").valid());
        assertFalse(ShopFixtureCatalog.parse("{\"blockId\":\"X\",\"copies\":[[0,1,0],[0,1,0],[0,1,0],[0,1,0]],\"soldOut\":[0,1,0]}").valid());
        assertFalse(ShopFixtureCatalog.parse("{\"blockId\":\"X\",\"copies\":[[0,5,0]],\"soldOut\":[0,1,0]}").valid(), "a copy outside its block");
        assertFalse(ShopFixtureCatalog.parse("{\"blockId\":\"X\",\"copies\":[[0,1,0]]}").valid(), "no sold out card place");
        assertTrue(ShopFixtureCatalog.parse("{\"blockId\":\"X\",\"copies\":[[0,1,0]],\"soldOut\":[0,1,0]}").valid());
    }
}
