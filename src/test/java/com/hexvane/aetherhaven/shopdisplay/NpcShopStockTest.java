package com.hexvane.aetherhaven.shopdisplay;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;
import com.hexvane.aetherhaven.plotcreator.CoreBuildingSpecialties;
import com.hexvane.aetherhaven.plotcreator.PlotBuildingKind;
import com.hexvane.aetherhaven.plotcreator.PlotBuildingKindRequirements;
import com.hexvane.aetherhaven.plotcreator.PlotCreatorDraft;
import com.hexvane.aetherhaven.plotcreator.PlotCreatorPoiDraft;
import com.hexvane.aetherhaven.plotcreator.PlotCreatorProductionRules;
import com.hexvane.aetherhaven.plotcreator.PlotCreatorSubstepType;
import com.hexvane.aetherhaven.tenancy.ShopFixtureCatalog;
import com.hexvane.aetherhaven.testsupport.GameItems;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.zip.ZipFile;
import org.joml.Vector3i;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Villager-run shops sell from displays: what each shop type stocks, and how the Plot Creator asks for them. */
class NpcShopStockTest {
    private static final Path RES = Path.of("src/main/resources");
    private static final Path STOCK = RES.resolve("Server/Aetherhaven/ShopStock");

    private Map<String, NpcShopStock.Entry> previous;

    @BeforeEach
    void loadShipped() throws Exception {
        previous = NpcShopStock.all();
        Map<String, NpcShopStock.Entry> map = new LinkedHashMap<>();
        for (var e : NpcShopStock.shippedForTests(STOCK)) {
            for (String b : e.buildings()) {
                map.put(b, e);
            }
        }
        NpcShopStock.replaceForTests(map);
    }

    @AfterEach
    void restore() {
        NpcShopStock.replaceForTests(previous);
    }

    private static Map<String, ShopFixtureCatalog.Fixture> fixtures() throws Exception {
        Map<String, ShopFixtureCatalog.Fixture> out = new HashMap<>();
        try (var files = Files.list(RES.resolve("Server/Aetherhaven/ShopFixtures"))) {
            for (Path p : files.toList()) {
                var f = ShopFixtureCatalog.parseForTests(Files.readString(p));
                out.put(f.blockId(), f);
            }
        }
        return out;
    }

    /** Every shipped villager shop and its style variants: the displays its stock list asks for, no old plates, no preset data. */
    @Test
    void shippedShopPrefabsHoldTheirStockListsDisplays() throws Exception {
        var fixtures = fixtures();
        List<Path> buildings;
        try (var walk = Files.walk(RES.resolve("Server/Aetherhaven/Buildings"))) {
            buildings = walk.filter(p -> p.toString().endsWith(".json") && !p.toString().contains("PrefabMaterials")).toList();
        }
        int checked = 0;
        for (Path file : buildings) {
            JsonObject b = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            if (!b.has("id") || !b.has("prefabPath") || !b.get("prefabPath").isJsonPrimitive()) {
                continue;
            }
            String id = b.get("id").getAsString();
            NpcShopStock.Entry entry = NpcShopStock.all().get(id);
            JsonElement countsAs = b.get("countsAsConstructionId");
            if (entry == null && countsAs != null) {
                for (JsonElement c : countsAs.isJsonArray() ? countsAs.getAsJsonArray() : List.of(countsAs)) {
                    if (entry == null) {
                        entry = NpcShopStock.all().get(c.getAsString());
                    }
                }
            }
            if (entry == null) {
                continue;
            }
            Path prefab = RES.resolve("Server/Prefabs").resolve(b.get("prefabPath").getAsString());
            Map<String, Integer> found = new LinkedHashMap<>();
            int plates = 0;
            for (JsonElement e : JsonParser.parseString(Files.readString(prefab)).getAsJsonObject().getAsJsonArray("blocks")) {
                JsonObject block = e.getAsJsonObject();
                String name = block.get("name").getAsString();
                if (name.equals("Aetherhaven_Shop_Spot")) {
                    plates++;
                }
                if (!fixtures.containsKey(name) || block.has("filler")) {
                    continue;
                }
                found.merge(name, 1, Integer::sum);
                assertFalse(block.has("components"), id + ": the display at " + block.get("x") + "," + block.get("y") + "," + block.get("z")
                    + " carries preset data, so the shop could not stock it");
            }
            assertEquals(0, plates, id + " still has old shop plates");
            assertEquals(entry.counts(), found, id + ": displays in " + prefab.getFileName());
            checked++;
        }
        assertEquals(10, checked, "the five villager shops and their five Stormwind variants");
    }

    @Test
    void everyShopTypesStockNamesARealBuildingDisplayAndTable() throws Exception {
        var shipped = NpcShopStock.shippedForTests(STOCK);
        assertEquals(5, shipped.size());
        var fixtures = fixtures();
        for (var entry : shipped) {
            assertNotNull(entry);
            for (String building : entry.buildings()) {
                assertTrue(Files.isRegularFile(RES.resolve("Server/Aetherhaven/Buildings/" + building + ".json")), building);
                assertTrue(CoreBuildingSpecialties.auditedBuildings().containsKey(building), building + " is audited");
            }
            for (var row : entry.displays()) {
                assertTrue(fixtures.containsKey(row.block()), row.block());
                assertTrue(row.count() >= 1, row.block());
                for (String table : row.tables()) {
                    assertTrue(Files.isRegularFile(RES.resolve("defaults/shop_loot/" + table + ".json")), table);
                }
            }
        }
    }

    /**
     * Every item a shop's table can roll is one its display shows: the display's kinds, read by the real classifier
     * from the installed game's own item data. A table that rolled goods the display refuses would leave it empty.
     */
    @Test
    void everyItemATableRollsFitsTheDisplayItIsOn() throws Exception {
        Path zip = GameItems.installedAssets();
        assumeTrue(zip != null && Files.isRegularFile(zip), "game not installed");
        ShopDisplayRules rules = ShopDisplayRules.parse(Files.readString(RES.resolve("Server/Aetherhaven/ShopDisplays/shop_displays.json")));
        var fixtures = fixtures();
        try (var facts = new ItemFacts(zip)) {
            List<String> refused = new ArrayList<>();
            for (var entry : NpcShopStock.shippedForTests(STOCK)) {
                for (var row : entry.displays()) {
                    var fixture = fixtures.get(row.block());
                    for (String table : row.tables()) {
                        var json = JsonParser.parseString(Files.readString(RES.resolve("defaults/shop_loot/" + table + ".json"))).getAsJsonObject();
                        for (JsonElement e : json.getAsJsonArray("entries")) {
                            String item = e.getAsJsonObject().get("itemId").getAsString();
                            var f = facts.of(item);
                            if (f == null) {
                                continue; // a missing item is never rolled
                            }
                            String kind = ShopDisplayKinds.kindOf(f, rules);
                            if (!ShopDisplayKinds.accepts(fixture.accepts(), kind)) {
                                refused.add(table + ": " + item + " (" + kind + ") on " + row.block());
                            }
                        }
                    }
                }
            }
            assertTrue(refused.isEmpty(), String.join("\n", refused));
        }
    }

    @Test
    void displaysCoverEveryTableBeforeRepeatingAndARebuildFillsOnlyWhatWasLost() {
        var row = NpcShopStock.parseForTests("""
            {"buildings":["x"],"displays":[{"block":"B","count":5,"tables":["a","b","c","a"]}]}""").displays().get(0);
        List<String> carried = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            carried.add(NpcShopStock.nextTable(row, carried));
        }
        // a is listed twice, so it gets twice the displays; every table is out before any repeat.
        assertEquals(List.of("a", "b", "c", "a", "a"), carried);
        assertEquals(3, carried.stream().filter("a"::equals).count());
        // Losing one b display: the next one is b again.
        carried.remove("b");
        assertEquals("b", NpcShopStock.nextTable(row, carried));
    }

    @Test
    void aStockFileWithoutTablesOrCountsIsRefused() {
        assertFalse(valid("{\"buildings\":[\"x\"],\"displays\":[{\"block\":\"B\",\"count\":1,\"tables\":[]}]}"));
        assertFalse(valid("{\"buildings\":[\"x\"],\"displays\":[{\"block\":\"B\",\"count\":0,\"tables\":[\"t\"]}]}"));
        assertFalse(valid("{\"buildings\":[],\"displays\":[{\"block\":\"B\",\"count\":1,\"tables\":[\"t\"]}]}"));
        assertTrue(valid("{\"buildings\":[\"x\"],\"displays\":[{\"block\":\"B\",\"count\":1,\"tables\":[\"t\"]}]}"));
    }

    private static boolean valid(String json) {
        return NpcShopStock.parseForTests(json).valid();
    }

    private static PlotCreatorDraft shopDraft(String id, String countsAs) {
        var d = new PlotCreatorDraft();
        d.setConstructionId(id);
        d.setKinds(List.of(PlotBuildingKind.SHOP));
        if (countsAs != null) {
            d.setCountsAsConstructionIds(List.of(countsAs));
        }
        d.setCornerFirst(new Vector3i(-20, 0, -20));
        d.setCornerSecond(new Vector3i(20, 12, 20));
        d.setPlotAnchor(new Vector3i(0, 1, 0));
        d.setDisplayName("Test");
        d.setPrefabPath("test.prefab.json");
        d.setImportantSpotsConfirmed(true);
        return d;
    }

    private static void place(PlotCreatorDraft d, String block, int x) {
        var p = new PlotCreatorPoiDraft();
        p.setLocal(x, 0, 0);
        p.setBlockTypeId(block);
        p.setTags(List.of(CoreBuildingSpecialties.TAG));
        p.setInteractionKind("NONE");
        d.getPois().add(p);
    }

    /** New, variant and edited bomb shops ask for each display as many times as the stock list says, never plates. */
    @Test
    void theCreatorAsksForEachDisplayAsManyTimesAsTheShopStocksIt() {
        for (var d : List.of(shopDraft("plot_bomb_shop", null), shopDraft("plot_community_bombs", "plot_bomb_shop"))) {
            assertEquals(Map.of("Aetherhaven_Display_Shelf", 2, "Aetherhaven_Goods_Bin", 1), CoreBuildingSpecialties.requiredCounts(d, null));
            assertFalse(PlotBuildingKindRequirements.requiresNpcShopSpots(d, null));
            var steps = PlotBuildingKindRequirements.forDraft(d, null);
            assertTrue(steps.stream().noneMatch(r -> r.type() == PlotCreatorSubstepType.SHOP_SPOT));
            var shelf = steps.stream().filter(r -> r.type() == PlotCreatorSubstepType.SPECIALTY_BLOCK
                && "Aetherhaven_Display_Shelf".equals(r.workResidentKind())).findFirst().orElseThrow();
            assertEquals(2, shelf.minCount());
            // One shelf is not enough, and the same shelf recorded twice is still one.
            place(d, "Aetherhaven_Goods_Bin", 0);
            place(d, "Aetherhaven_Display_Shelf", 2);
            assertEquals("specialtyRequired", PlotCreatorProductionRules.validationError(d, null));
            place(d, "Aetherhaven_Display_Shelf", 2);
            assertEquals("specialtyRequired", PlotCreatorProductionRules.validationError(d, null));
            place(d, "Aetherhaven_Display_Shelf", 4);
            assertNull(PlotCreatorProductionRules.validationError(d, null));
        }
    }

    /** A community shop edited in the Building Editor that still sells from plates keeps its plate step. */
    @Test
    void anEditedShopThatStillHasPlatesKeepsThePlateStep() {
        var d = shopDraft("plot_community_flowers", "plot_flower_shop");
        d.setLegacyShopPlates(true);
        assertTrue(CoreBuildingSpecialties.requiredCounts(d, null).isEmpty());
        assertTrue(PlotBuildingKindRequirements.requiresNpcShopSpots(d, null));
        assertNull(PlotCreatorProductionRules.validationError(d, null));
    }

    @Test
    void aShopWithoutAStockListStillUsesPlates() {
        var d = shopDraft("plot_community_bakery", null);
        assertTrue(CoreBuildingSpecialties.requiredCounts(d, null).isEmpty());
        assertTrue(PlotBuildingKindRequirements.requiresNpcShopSpots(d, null));
    }

    /** Reads an item's categories, Type tags and stat blocks the way the server does, following Parent. */
    static final class ItemFacts implements AutoCloseable {
        private final ZipFile zip;
        private final Map<String, Object> where = new HashMap<>();

        ItemFacts(Path assets) throws Exception {
            zip = new ZipFile(assets.toFile());
            zip.stream().filter(e -> e.getName().startsWith("Server/Item/Items/") && e.getName().endsWith(".json"))
                .forEach(e -> where.put(base(e.getName()), e));
            for (Path root : List.of(RES, Path.of("subplugin-assets"))) {
                try (var walk = Files.walk(root)) {
                    for (Path p : walk.filter(f -> f.toString().replace('\\', '/').contains("Server/Item/Items/")
                        && f.toString().endsWith(".json")).toList()) {
                        where.put(base(p.getFileName().toString()), p);
                    }
                }
            }
        }

        private static String base(String name) {
            String n = name.substring(name.lastIndexOf('/') + 1);
            return n.substring(0, n.length() - 5);
        }

        private JsonObject raw(String id) throws Exception {
            Object at = where.get(id);
            if (at == null) {
                return null;
            }
            String text = at instanceof Path p ? Files.readString(p, StandardCharsets.UTF_8)
                : new String(zip.getInputStream((java.util.zip.ZipEntry) at).readAllBytes(), StandardCharsets.UTF_8);
            if (!text.isEmpty() && text.charAt(0) == '﻿') {
                text = text.substring(1);
            }
            JsonReader reader = new JsonReader(new StringReader(text));
            reader.setStrictness(com.google.gson.Strictness.LENIENT);
            return JsonParser.parseReader(reader).getAsJsonObject();
        }

        ShopDisplayKinds.Facts of(String id) throws Exception {
            List<String> cats = null;
            List<String> types = null;
            boolean armor = false, weapon = false, tool = false;
            String at = id;
            for (int depth = 0; at != null && depth < 8; depth++) {
                JsonObject d = raw(at);
                if (d == null) {
                    if (depth == 0) {
                        return null;
                    }
                    break;
                }
                if (cats == null && d.has("Categories")) {
                    cats = strings(d.get("Categories"));
                }
                if (types == null && d.has("Tags") && d.getAsJsonObject("Tags").has("Type")) {
                    types = strings(d.getAsJsonObject("Tags").get("Type"));
                }
                armor |= d.has("Armor");
                weapon |= d.has("Weapon");
                tool |= d.has("Tool");
                at = d.has("Parent") ? d.get("Parent").getAsString() : null;
            }
            return new ShopDisplayKinds.Facts(id, armor, weapon, tool, cats == null ? List.of() : cats, types == null ? List.of() : types);
        }

        private static List<String> strings(JsonElement e) {
            if (e.isJsonArray()) {
                return e.getAsJsonArray().asList().stream().map(JsonElement::getAsString).collect(Collectors.toList());
            }
            return List.of(e.getAsString());
        }

        @Override
        public void close() throws Exception {
            zip.close();
        }
    }
}
