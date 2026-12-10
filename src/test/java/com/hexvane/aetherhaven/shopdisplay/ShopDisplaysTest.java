package com.hexvane.aetherhaven.shopdisplay;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import com.hexvane.aetherhaven.shopdisplay.ShopDisplayAccess.ShopKind;
import com.hexvane.aetherhaven.shopdisplay.ShopDisplayAccess.Verdict;
import com.hexvane.aetherhaven.shopdisplay.ShopDisplayAccess.Who;
import com.hexvane.aetherhaven.shopspot.ShopSpotRecord;
import com.hexvane.aetherhaven.shopspot.ShopSpotRegistry;
import com.hexvane.aetherhaven.tenancy.ShopFixtureCatalog;
import com.hexvane.aetherhaven.tenancy.TenancyDisplays;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.joml.Vector3d;
import org.joml.Vector3i;
import org.junit.jupiter.api.Test;

/** The rules of player-placed shop displays: who and where, the cap, kinds, copies, facing, breaking and the starter set. */
class ShopDisplaysTest {
    private static final UUID TENANT = UUID.randomUUID();
    private static final UUID STRANGER = UUID.randomUUID();
    private static final List<Rotation> FACINGS = List.of(Rotation.None, Rotation.Ninety, Rotation.OneEighty, Rotation.TwoSeventy);

    private static Who survival(UUID player, UUID tenant, boolean manager) {
        return new Who(player, false, false, tenant, false, manager);
    }

    // ---- placing ------------------------------------------------------------------------------------------------

    @Test
    void onlyTheTenantSetsOutDisplaysInARentedShopAndOnlyManagersInThePlayerShop() {
        assertEquals(Verdict.RECORD, ShopDisplayAccess.place(ShopKind.RENTED, survival(TENANT, TENANT, false), 0, 10));
        assertEquals(Verdict.REFUSE_WHO, ShopDisplayAccess.place(ShopKind.RENTED, survival(STRANGER, TENANT, true), 0, 10),
            "the town's owner and members are not the tenant");
        assertEquals(Verdict.REFUSE_NOT_LET, ShopDisplayAccess.place(ShopKind.RENTED, survival(TENANT, null, true), 0, 10));
        assertEquals(Verdict.REFUSE_NOT_LET, ShopDisplayAccess.place(ShopKind.RENTED, new Who(TENANT, false, false, TENANT, true, false), 0, 10),
            "an ending lease takes no new displays");
        assertEquals(Verdict.RECORD, ShopDisplayAccess.place(ShopKind.PLAYER_SHOP, survival(STRANGER, null, true), 0, 16));
        assertEquals(Verdict.REFUSE_WHO, ShopDisplayAccess.place(ShopKind.PLAYER_SHOP, survival(STRANGER, null, false), 0, 16));
        assertEquals(Verdict.RECORD, ShopDisplayAccess.place(ShopKind.PLAYER_SHOP, new Who(STRANGER, true, false, null, false, false), 0, 16),
            "creative arranges any shop");
    }

    @Test
    void outsideAShopADisplayIsFurnitureAndInThePlotCreatorItIsSilent() {
        assertEquals(Verdict.FURNITURE, ShopDisplayAccess.place(ShopKind.NONE, survival(TENANT, TENANT, true), 0, 10));
        assertEquals(Verdict.SILENT, ShopDisplayAccess.place(ShopKind.RENTED, new Who(TENANT, false, true, null, false, false), 0, 10));
    }

    @Test
    void theCapRefusesTheDisplayPastIt() {
        ShopDisplayRules rules = ShopDisplayRules.defaults();
        assertEquals(10, rules.capFor("example_shop"));
        assertEquals(16, rules.capFor("plot_player_shop"));
        assertEquals(16, rules.capFor("plot_community_player_shop", "plot_player_shop"), "a variant takes the cap of what it counts as");
        assertEquals(Verdict.RECORD, ShopDisplayAccess.place(ShopKind.RENTED, survival(TENANT, TENANT, false), 9, 10));
        assertEquals(Verdict.REFUSE_CAP, ShopDisplayAccess.place(ShopKind.RENTED, survival(TENANT, TENANT, false), 10, 10));
        assertEquals(Verdict.REFUSE_CAP, ShopDisplayAccess.place(ShopKind.PLAYER_SHOP, survival(STRANGER, null, true), 16, 16));
        ShopDisplayRules packed = ShopDisplayRules.parse("{\"caps\":{\"example_shop\":4},\"rentedShopBuyChance\":0.25}");
        assertEquals(4, packed.capFor("example_shop"), "another pack may change a cap");
        assertEquals(16, packed.capFor("plot_player_shop"));
        assertEquals(0.25, packed.rentedShopBuyChance(), 1e-9);
        assertEquals(0.5, rules.rentedShopBuyChance(), 1e-9);
    }

    @Test
    void aCancelledPlacementLeavesNoRowAndAReplacedCellLeavesNoStaleRow() {
        ShopSpotRegistry registry = new ShopSpotRegistry(null);
        Vector3i cell = new Vector3i(4, 70, -3);
        // Cancelled: the cell never held the display, so finishPlace stops before any row (it reads the block first).
        assertNull(registry.getAtBlock(cell.x, cell.y, cell.z));
        assertNull(ShopDisplays.retireRow(registry, cell), "nothing to retire on an empty cell");
        // Re-placed on a cell whose old row still holds stock: the old row is retired once, its stock held for its seller.
        ShopSpotRecord old = stocked(cell, "Potion_Health_Lesser", 5);
        registry.put(old);
        assertSame(old, ShopDisplays.retireRow(registry, cell));
        ShopSpotRecord fresh = row(cell);
        registry.put(fresh);
        assertSame(fresh, registry.getAtBlock(cell.x, cell.y, cell.z));
        assertNull(registry.get(old.getSpotId()), "no stale row left by id");
        assertEquals(1, registry.allRecords().size());
        assertEquals(List.of(old), registry.heldReturns(), "the old stock waits for its seller, once");
    }

    // ---- breaking -----------------------------------------------------------------------------------------------

    @Test
    void theTenantMovesTheirOwnDisplaysAndTheBuildingsOwnStay() {
        assertTrue(ShopDisplayAccess.mayBreak(ShopKind.RENTED, survival(TENANT, TENANT, false), TENANT));
        assertFalse(ShopDisplayAccess.mayBreak(ShopKind.RENTED, survival(TENANT, TENANT, false), null), "a display the shop came with stays");
        assertFalse(ShopDisplayAccess.mayBreak(ShopKind.RENTED, survival(STRANGER, TENANT, true), TENANT));
        assertTrue(ShopDisplayAccess.mayBreak(ShopKind.PLAYER_SHOP, survival(STRANGER, null, true), null));
        assertFalse(ShopDisplayAccess.mayBreak(ShopKind.PLAYER_SHOP, survival(STRANGER, null, false), null));
        assertFalse(ShopDisplayAccess.mayBreak(ShopKind.NONE, survival(TENANT, TENANT, true), TENANT), "old stalls stay put in survival");
        assertTrue(ShopDisplayAccess.mayBreak(ShopKind.NONE, new Who(STRANGER, true, false, null, false, false), null), "creative");
        assertTrue(ShopDisplayAccess.mayBreak(ShopKind.RENTED, new Who(STRANGER, false, true, null, false, false), null), "Plot Creator");
    }

    @Test
    void breakingAStockedDisplayReturnsItsStockOnceInEveryMode() {
        // Survival, creative and the Plot Creator all end in the same retire once the block is gone.
        for (Who who : List.of(survival(TENANT, TENANT, false), new Who(STRANGER, true, false, null, false, false),
            new Who(STRANGER, false, true, null, false, false))) {
            ShopSpotRegistry registry = new ShopSpotRegistry(null);
            Vector3i cell = new Vector3i(1, 64, 1);
            ShopSpotRecord shelf = stocked(cell, "Food_Bread", 7);
            shelf.setPlacedBy(TENANT);
            registry.put(shelf);
            assertTrue(ShopDisplayAccess.mayBreak(ShopKind.RENTED, who, TENANT));
            ShopDisplays.retireRow(registry, cell);
            ShopDisplays.retireRow(registry, cell);
            assertEquals(1, registry.heldReturns().size(), "returned exactly once");
            assertEquals(7, registry.heldReturns().get(0).getStock(), "nothing lost");
            assertTrue(registry.allRecords().isEmpty(), "and nothing left on sale to sell twice");
        }
        ShopSpotRegistry registry = new ShopSpotRegistry(null);
        Vector3i cell = new Vector3i(2, 64, 2);
        registry.put(row(cell));
        ShopDisplays.retireRow(registry, cell);
        assertTrue(registry.heldReturns().isEmpty(), "an empty display hands nothing back");
    }

    // ---- kinds --------------------------------------------------------------------------------------------------

    @Test
    void itemsAreSortedIntoKindsFromTheGamesOwnDataAndAPackFile() throws Exception {
        ShopDisplayRules rules = ShopDisplayRules.parse(Files.readString(Path.of("src/main/resources/Server/Aetherhaven/ShopDisplays/shop_displays.json")));
        assertEquals("armor", ShopDisplayKinds.kindOf(facts("Mod_Helm", true, false, false, List.of(), List.of()), rules));
        assertEquals("weapon", ShopDisplayKinds.kindOf(facts("Weapon_Sword_Iron", false, true, false, List.of("Items.Weapons"), List.of("Weapon")), rules));
        assertEquals("tool", ShopDisplayKinds.kindOf(facts("Tool_Pickaxe_Iron", false, false, true, List.of("Items.Tools"), List.of()), rules));
        assertEquals("food", ShopDisplayKinds.kindOf(facts("Food_Bread", false, false, false, List.of("Items.Foods"), List.of()), rules));
        assertEquals("material", ShopDisplayKinds.kindOf(facts("Ingredient_Bar_Iron", false, false, false, List.of("Items.Ingredients"), List.of("Ingredient")), rules));
        assertEquals("material", ShopDisplayKinds.kindOf(facts("Rock_Stone", false, false, false, List.of("Blocks.Rocks"), List.of("Rock")), rules));
        assertEquals("small", ShopDisplayKinds.kindOf(facts("Potion_Health_Lesser", false, false, false, List.of(), List.of("Potion")), rules));
        assertEquals("furnishing", ShopDisplayKinds.kindOf(facts("Furniture_Chair", false, false, false, List.of("Furniture.Furniture"), List.of("Furniture")), rules));
        // Weapon stats win over a tool's: a sword that also mines is still a weapon.
        assertEquals("weapon", ShopDisplayKinds.kindOf(facts("Mod_Blade", false, true, true, List.of(), List.of()), rules));
        // Another pack names its own item.
        ShopDisplayRules extended = ShopDisplayRules.parse(Files.readString(Path.of("src/main/resources/Server/Aetherhaven/ShopDisplays/shop_displays.json")),
            "{\"kinds\":{\"food\":{\"items\":[\"Mod_Pie\"]}}}");
        assertEquals("small", ShopDisplayKinds.kindOf(facts("Mod_Pie", false, false, false, List.of(), List.of()), rules));
        assertEquals("food", ShopDisplayKinds.kindOf(facts("Mod_Pie", false, false, false, List.of(), List.of()), extended));
    }

    @Test
    void shelfAndRackEligibilityUsesTheShippedFixturesAndMerchandiseKind() throws Exception {
        ShopDisplayRules rules = ShopDisplayRules.parse(Files.readString(Path.of("src/main/resources/Server/Aetherhaven/ShopDisplays/shop_displays.json")));
        var fixtures = shippedLayouts().stream().map(ShopFixtureCatalog::parseForTests)
            .collect(java.util.stream.Collectors.toMap(ShopFixtureCatalog.Fixture::blockId, f -> f));
        for (var item : List.of(
            facts("CozyBugs_Glass_Jar", false, false, true, List.of("Items.Tools"), List.of("Tool")),
            facts("CozyBugs_Jar_Tide_Slater", false, true, true, List.of("Items.Utility"), List.of("CozyBugs_Bug")),
            facts("Tool_Fertilizer_Crystal", false, false, true, List.of("Items.Tools"), List.of("Tool")),
            facts("Utility_Bag_Seed", true, false, false, List.of("Items.Armors"), List.of("Utility")),
            facts("Weapon_Bomb_Fire", false, true, false, List.of("Items.Weapons"), List.of("Weapon")),
            facts("Potion_Health", false, true, false, List.of("Items.Potions"), List.of("Potion"))
        )) {
            var kind = ShopDisplayKinds.kindOf(item, rules);
            assertEquals("small", kind, item.itemId());
            assertFalse(ShopDisplayKinds.accepts(fixtures.get("Aetherhaven_Weapon_Rack").accepts(), kind), item.itemId());
            assertTrue(ShopDisplayKinds.accepts(fixtures.get("Aetherhaven_Market_Table").accepts(), kind), item.itemId());
        }
        for (var item : List.of(
            facts("Ore_Copper", false, false, false, List.of("Blocks.Ores"), List.of()),
            facts("Ingredient_Bar_Copper", false, false, false, List.of("Items"), List.of()),
            facts("Wood_Oak_Planks", false, false, false, List.of("Blocks.Wood"), List.of()),
            facts("Furniture_Village_Chair", false, false, false, List.of("Furniture.Furniture"), List.of())
        )) {
            var kind = ShopDisplayKinds.kindOf(item, rules);
            for (String shelf : List.of("Aetherhaven_Display_Shelf", "Aetherhaven_Wall_Shelf")) {
                assertTrue(ShopDisplayKinds.accepts(fixtures.get(shelf).accepts(), kind), item.itemId());
            }
            assertFalse(ShopDisplayKinds.accepts(fixtures.get("Aetherhaven_Weapon_Rack").accepts(), kind), item.itemId());
            assertFalse(ShopDisplayKinds.accepts(fixtures.get("Aetherhaven_Market_Table").accepts(), kind), item.itemId());
        }
    }

    @Test
    void aDisplayTakesOnlyItsKindsAndAtLeastTwoTakeAnything() throws Exception {
        assertTrue(ShopDisplayKinds.accepts(List.of("weapon", "tool"), "weapon"));
        assertFalse(ShopDisplayKinds.accepts(List.of("weapon", "tool"), "food"));
        assertTrue(ShopDisplayKinds.accepts(List.of("any"), "armor"));
        assertTrue(ShopDisplayKinds.accepts(ShopFixtureCatalog.parseForTests("{\"blockId\":\"X\",\"copies\":[[0,1,0]]}").accepts(), "material"),
            "a layout naming nothing takes anything");
        int takesAnything = 0;
        for (String json : shippedLayouts()) {
            if (ShopFixtureCatalog.parseForTests(json).accepts().contains("any")) {
                takesAnything++;
            }
        }
        assertTrue(takesAnything >= 2, "the counter and the stand take anything (" + takesAnything + ")");
    }

    // ---- copies and facing --------------------------------------------------------------------------------------

    @Test
    void copiesFollowTheStockAndTheSoldOutCardComesAtZero() {
        var shelf = ShopFixtureCatalog.parseForTests("{\"blockId\":\"S\",\"copies\":[[-0.19,0.41,-0.19],[0.19,0.41,-0.19],[-0.19,0.72,-0.19],"
            + "[0.19,0.72,-0.19],[-0.19,0.09,-0.19]]}");
        Vector3i at = new Vector3i(10, 64, 10);
        for (int stock = 0; stock <= 9; stock++) {
            assertEquals(Math.min(stock, 5), TenancyDisplays.places(at, Rotation.None, shelf, stock).size(), "stock " + stock);
        }
        var mannequin = ShopFixtureCatalog.parseForTests("{\"blockId\":\"M\",\"show\":\"worn\",\"copies\":[[0,1.08,0],[0,0.5,0]]}");
        assertEquals(1, TenancyDisplays.places(at, Rotation.None, mannequin, 4).size(), "a mannequin wears one piece");
    }

    /**
     * The front of every display is its model's +Z at the default facing (the art agent's models; the shipped shelf
     * opens that way). Checked against the engine's own facing table ({@link Rotation#getAxisDirection}: the way a
     * block at that rotation points its default -Z), not against the turn the code uses: the front is its opposite.
     */
    @Test
    void theCustomersCellAndTheFrontCopiesAreOnTheSameSideAtAllFourFacings() {
        var counter = ShopFixtureCatalog.parseForTests("{\"blockId\":\"C\",\"copies\":[[0,0.91,0.22],[-0.28,0.91,-0.03],[0.28,0.91,-0.03],[0,0.91,-0.28]]}");
        Vector3i at = new Vector3i(0, 64, 0);
        for (Rotation yaw : FACINGS) {
            var axis = yaw.getAxisDirection();
            Vector3i front = ShopDisplayGeometry.front(yaw);
            assertEquals(new Vector3i(-axis.x(), 0, -axis.z()), front, "front at " + yaw);
            List<Vector3i> stands = ShopDisplayGeometry.standOffsets(yaw);
            assertEquals(front, stands.get(0), "the customer stands in front first at " + yaw);
            Set<Vector3i> seen = new HashSet<>();
            for (Vector3i s : stands) {
                assertNotEquals(new Vector3i(-front.x, 0, -front.z), s, "never behind the display at " + yaw);
                assertEquals(1, Math.abs(s.x) + Math.abs(s.z), "a neighbouring cell at " + yaw);
                assertTrue(seen.add(s));
            }
            // The copy at local +Z (the front of the counter top) is nearer the customer's cell than the one at -Z.
            List<Vector3d> places = TenancyDisplays.places(at, yaw, counter, 4);
            Vector3d customer = new Vector3d(front.x + 0.5, 64, front.z + 0.5);
            assertTrue(places.get(0).distance(customer) < places.get(3).distance(customer), "front copy faces the customer at " + yaw);
            // The side copies stay level with the block and swap sides with the turn, never leaving the cell.
            for (Vector3d p : places) {
                assertTrue(p.x > -0.5 && p.x < 1.5 && p.z > -0.5 && p.z < 1.5, "inside the block's neighbourhood at " + yaw);
            }
            // The villager stood at the customer's cell turns to face the display.
            float face = ShopDisplayGeometry.faceYaw(front.x + 0.5, front.z + 0.5, 0.5, 0.5);
            assertEquals(-front.x, -Math.sin(face), 1e-5, "faces the display (x) at " + yaw);
            assertEquals(-front.z, -Math.cos(face), 1e-5, "faces the display (z) at " + yaw);
        }
    }

    /** The indoor shop has room for extra displays and charges exactly once for each starter fixture. */
    @Test
    void playerShopHasSupportedDisplaySitesWithClearApproaches() throws Exception {
        var prefab = JsonParser.parseString(Files.readString(Path.of("src/main/resources/Server/Prefabs/plot_player_shop.prefab.json"))).getAsJsonObject();
        Set<Vector3i> solid = new HashSet<>();
        for (var b : prefab.getAsJsonArray("blocks")) {
            var o = b.getAsJsonObject();
            if ("Empty".equals(o.get("name").getAsString())) {
                continue;
            }
            solid.add(new Vector3i(o.get("x").getAsInt(), o.get("y").getAsInt(), o.get("z").getAsInt()));
        }
        int[][] sites = {{4, -5, 0}, {7, -5, 1}, {9, -5, 0}, {8, -4, 3}};
        for (int[] site : sites) {
            Vector3i front = ShopDisplayGeometry.front(FACINGS.get(site[2]));
            assertTrue(solid.contains(new Vector3i(site[0], 1, site[1])), "display has a floor");
            assertFalse(solid.contains(new Vector3i(site[0], 2, site[1])), "display site is empty");
            assertFalse(solid.contains(new Vector3i(site[0] + front.x, 2, site[1] + front.z)), "customer can approach");
        }
        var buildings = Path.of("src/main/resources/Server/Aetherhaven/Buildings");
        var expected = java.util.Map.of("Aetherhaven_Shop_Counter", 1, "Aetherhaven_Market_Table", 3,
            "Aetherhaven_Display_Stand", 1, "Aetherhaven_Display_Shelf", 2);
        for (String fixture : expected.keySet()) {
            long placed = prefab.getAsJsonArray("blocks").asList().stream()
                .map(b -> b.getAsJsonObject())
                .filter(b -> fixture.equals(b.get("name").getAsString()) && !b.has("filler"))
                .count();
            assertEquals(expected.get(fixture).longValue(), placed, fixture);
            for (String file : List.of("plot_player_shop.json", "PrefabMaterials/plot_player_shop.json")) {
                var costs = JsonParser.parseString(Files.readString(buildings.resolve(file))).getAsJsonObject();
                int required = costs.getAsJsonArray("materials").asList().stream()
                    .map(row -> row.getAsJsonObject())
                    .filter(row -> row.has("itemId") && fixture.equals(row.get("itemId").getAsString()))
                    .mapToInt(row -> row.get("count").getAsInt()).sum();
                assertEquals(placed, required, file + " " + fixture);
            }
        }
    }

    // ---- displays over several cells ----------------------------------------------------------------------------

    /** A wardrobe-sized shelf: two cells wide and two high (a synthetic definition, turned like the game turns fillers). */
    private static List<Vector3i> wardrobe(Rotation yaw) {
        List<Vector3i> out = new ArrayList<>();
        for (int[] c : new int[][] {{0, 0, 0}, {1, 0, 0}, {0, 1, 0}, {1, 1, 0}}) {
            out.add(com.hexvane.aetherhaven.construction.PrefabLocalOffset.rotate(yaw, c[0], c[1], c[2]));
        }
        return out;
    }

    @Test
    void aWardrobeSizedDisplayIsReachedAlongItsFrontAndNeverFromBehindOrInsideIt() {
        for (Rotation yaw : FACINGS) {
            List<Vector3i> cells = wardrobe(yaw);
            List<Vector3i> stands = ShopDisplayGeometry.standOffsets(yaw, cells);
            Vector3i f = ShopDisplayGeometry.front(yaw);
            Set<Vector3i> covered = new HashSet<>();
            for (Vector3i c : cells) {
                covered.add(new Vector3i(c.x, 0, c.z));
            }
            assertEquals(4, stands.size(), "two along the front, one at each end, at " + yaw);
            assertEquals(new Vector3i(f.x, 0, f.z), stands.get(0), "in front of the main cell first at " + yaw);
            assertTrue(covered.contains(new Vector3i(stands.get(1).x - f.x, 0, stands.get(1).z - f.z)), "then in front of its other cell at " + yaw);
            for (Vector3i s : stands) {
                assertFalse(covered.contains(s), "never inside the display at " + yaw);
                assertFalse(covered.contains(new Vector3i(s.x + f.x, 0, s.z + f.z)), "never behind it at " + yaw);
            }
        }
    }

    @Test
    void aBreakOnAnyCellOfAMultiCellDisplayReturnsItsStockOnce() {
        Vector3i main = new Vector3i(20, 64, 20);
        ShopSpotRegistry registry = new ShopSpotRegistry(null);
        registry.put(stocked(main, "Potion_Health", 12));
        for (Vector3i d : wardrobe(Rotation.Ninety)) {
            Vector3i cell = new Vector3i(main.x + d.x, main.y + d.y, main.z + d.z);
            int filler = com.hypixel.hytale.server.core.util.FillerBlockUtil.pack(d.x, d.y, d.z);
            assertEquals(main, ShopDisplays.originOf(cell, d.equals(new Vector3i(0, 0, 0)) ? 0 : filler), "cell " + d + " is the display");
            ShopDisplays.retireRow(registry, ShopDisplays.originOf(cell, filler));
        }
        assertEquals(1, registry.heldReturns().size(), "four cells broken, the stock returned once");
        assertEquals(12, registry.heldReturns().get(0).getStock());
    }

    @Test
    void aMultiCellDisplayIsInsideTheShopOnlyWhenAllItsCellsAre() {
        Object shop = new Object();
        Vector3i main = new Vector3i(5, 64, 5);
        java.util.function.Function<Vector3i, Object> plot = c -> c.x <= 5 ? shop : null;
        assertTrue(ShopDisplays.wholyInside(main, List.of(new Vector3i(0, 0, 0), new Vector3i(0, 1, 0)), plot), "a mannequin against the wall");
        assertFalse(ShopDisplays.wholyInside(main, wardrobe(Rotation.None), plot), "half through the wall is outside");
        // The shelf's copies may spread over its cells: up to 24 places and 2.5 blocks across.
        StringBuilder many = new StringBuilder();
        for (int i = 0; i < 24; i++) {
            many.append(i == 0 ? "" : ",").append("[").append(i % 2 == 0 ? 0.25 : 1.25).append(",").append(0.2 + (i / 6) * 0.45).append(",-0.2]");
        }
        var big = ShopFixtureCatalog.parseForTests("{\"blockId\":\"W\",\"copies\":[" + many + "]}");
        assertTrue(big.valid(), "a wardrobe-sized shelf of 24 places");
        assertEquals(12, TenancyDisplays.places(main, Rotation.None, big, 12).size(), "twelve potions show twelve");
        assertFalse(ShopFixtureCatalog.parseForTests("{\"blockId\":\"W\",\"copies\":[[3,1,0]]}").valid(), "too far from the display");
    }

    // ---- the starter set ----------------------------------------------------------------------------------------

    @Test
    void theStarterSetIsGivenOnceAndNeverToAnOlderShop() {
        assertEquals(ShopDisplays.Starter.GRANT, ShopDisplays.starterDecision(false, null, false), "a new shop");
        assertEquals(ShopDisplays.Starter.NOTHING, ShopDisplays.starterDecision(true, Boolean.TRUE, false), "rebuilt or repaired");
        assertEquals(ShopDisplays.Starter.MARK_ONLY, ShopDisplays.starterDecision(true, null, true), "an older save");
        assertEquals(ShopDisplays.Starter.MARK_ONLY, ShopDisplays.starterDecision(true, null, false), "an older save with no displays");
        assertEquals(ShopDisplays.Starter.MARK_ONLY, ShopDisplays.starterDecision(false, null, true), "a shop already holding displays");
        ShopDisplayRules rules = ShopDisplayRules.parse("{\"starterDisplays\":{\"example_shop\":[{\"item\":\"Aetherhaven_Shop_Counter\",\"count\":1},"
            + "{\"item\":\"Aetherhaven_Display_Shelf\",\"count\":2},{\"item\":\"Aetherhaven_Display_Stand\",\"count\":1}]}}");
        var set = rules.startersFor("example_shop");
        assertEquals(3, set.size());
        assertEquals(4, set.stream().mapToInt(ShopDisplayRules.Starter::count).sum(), "1 counter, 2 shelves, 1 stand");
        List<String> chest = new ArrayList<>(java.util.Arrays.asList("held", null, "held2"));
        assertEquals(3, ShopDisplays.fillChest(chest, List.of("a", "b", "c"), 18));
        assertEquals(List.of("held", "a", "held2", "b", "c"), chest, "empty slots first, nothing overwritten");
        List<String> full = new ArrayList<>(java.util.Collections.nCopies(18, "x"));
        assertEquals(0, ShopDisplays.fillChest(full, List.of("a"), 18), "a full chest takes nothing");
    }

    @Test
    void theRuntimeShopPoiIsStableAndNeverSaved() {
        UUID spot = UUID.randomUUID();
        assertEquals(ShopDisplays.poiIdFor(spot), ShopDisplays.poiIdFor(spot));
        assertNotEquals(ShopDisplays.poiIdFor(spot), ShopDisplays.poiIdFor(UUID.randomUUID()));
        var reg = new com.hexvane.aetherhaven.poi.PoiRegistry(null);
        var poi = new com.hexvane.aetherhaven.poi.PoiEntry(ShopDisplays.poiIdFor(spot), UUID.randomUUID(), 1, 64, 1,
            Set.of("SHOP", ShopDisplays.POI_TAG), 1, UUID.randomUUID(), null, com.hexvane.aetherhaven.poi.PoiInteractionKind.NONE);
        reg.registerEphemeral(poi);
        assertEquals(1, reg.allEntries().size());
        assertTrue(reg.allPersistentEntries().isEmpty(), "never written to pois.json");
    }

    // ---- helpers ------------------------------------------------------------------------------------------------

    private static ShopDisplayKinds.Facts facts(String id, boolean armor, boolean weapon, boolean tool, List<String> cats, List<String> types) {
        return new ShopDisplayKinds.Facts(id, armor, weapon, tool, cats, types);
    }

    private static ShopSpotRecord row(Vector3i cell) {
        ShopSpotRecord r = new ShopSpotRecord();
        r.setSpotId(UUID.randomUUID());
        r.setWorldName("test");
        r.setBlockPosition(cell);
        r.setTownId(UUID.randomUUID());
        r.setPlotId(UUID.randomUUID());
        r.setPlayerControlled(true);
        return r;
    }

    private static ShopSpotRecord stocked(Vector3i cell, String item, int stock) {
        ShopSpotRecord r = row(cell);
        r.setItemId(item);
        r.setStock(stock);
        r.setSellerUuid(TENANT);
        return r;
    }

    private static List<String> shippedLayouts() throws java.io.IOException {
        try (var files = Files.list(Path.of("src/main/resources/Server/Aetherhaven/ShopFixtures"))) {
            var layouts = new java.util.ArrayList<String>();
            for (Path file : files.filter(p -> p.toString().endsWith(".json")).toList()) {
                layouts.add(Files.readString(file));
            }
            return layouts;
        }
    }
}
