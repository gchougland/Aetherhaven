package com.hexvane.aetherhaven.outpost;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.hexvane.aetherhaven.construction.MaterialRequirement;
import com.hexvane.aetherhaven.construction.assembly.PlotAssemblyBuildStartResult;
import com.hexvane.aetherhaven.construction.assembly.PlotAssemblyService;
import com.hexvane.aetherhaven.landmark.LandmarkRotation;
import com.hexvane.aetherhaven.town.PlotFootprintRecord;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.PlotInstanceState;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.workplace.BuildingOrders;
import com.hexvane.aetherhaven.workplace.NativeBuildingWork;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.prefab.PrefabRotation;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.joml.Vector3i;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The rules of an outpost repair (design 10.3 to 10.5). The world side (blocks, the crew walking, the portal) is
 * shown on a test server; what is tested here is each rule the services call, and that every other source of
 * assembly progress refuses a crew only plot.
 */
@Tag("town")
class OutpostRepairTest {
    private static final Path MAIN = Path.of("src/main/java/com/hexvane/aetherhaven");

    @Test
    void templeCrewsClearMossVinesAndRootsFromExplicitAirCells() {
        for (String biome : List.of("grasslands", "drylands", "snowlands", "firelands")) {
            for (String id : List.of("Plant_Moss_Rug_Green", "Plant_Roots_Cave_Small", "Plant_Vine", "Plant_Vine_Wall_Dead")) {
                boolean countsAsAir = !TempleFinishes.clearOvergrowth("outpost_forgotten_temple_" + biome, id);
                assertEquals(OutpostRepair.CellAction.CLEAR, OutpostRepair.diff(id, 0, countsAsAir, null, 0, false));
            }
        }
        assertFalse(TempleFinishes.clearOvergrowth("outpost_quartzite_001", "Plant_Vine"));
        assertFalse(TempleFinishes.clearOvergrowth("outpost_forgotten_temple_grasslands", "Plant_Grass"));
    }

    @Test
    void capitalTouchupOnlyReorientsTheMatchingUprightBase() {
        String id = "Rock_Stone_Pillar_Base";
        for (int yaw = 0; yaw < 4; yaw++) {
            assertTrue(TempleFinishes.oldCapital(id, 8 + yaw, id, yaw));
            assertFalse(TempleFinishes.oldCapital(id, 8 + yaw, id, 8 + yaw));
            assertFalse(TempleFinishes.oldCapital(id, 8 + yaw, "Rock_Other_Pillar_Base", yaw));
            assertFalse(TempleFinishes.oldCapital(id, yaw, id, yaw));
        }
    }

    private static PlotInstance crewPlot() {
        PlotInstance plot = new PlotInstance(UUID.randomUUID(), "outpost_quartzite_001", PlotInstanceState.ASSEMBLING,
            new PlotFootprintRecord(0, 60, 0, 20, 80, 20), 5, 64, 5, 0L);
        plot.setOutpostId(UUID.randomUUID().toString());
        plot.setCrewOnly(true);
        return plot;
    }

    @Test
    void salvageGoesToThePersistedStockpileOnce() {
        OutpostRecord outpost = new OutpostRecord(UUID.randomUUID(), UUID.randomUUID(), 0, 0, 30, 60);
        outpost.production().stock().put("Wood_Softwood_Planks", 4);
        Map<String, Integer> salvage = new HashMap<>(Map.of("Wood_Softwood_Planks", 6, "Rock_Stone", 3));
        OutpostRepairService.stockSalvage(outpost, salvage);
        OutpostRepairService.stockSalvage(outpost, salvage);
        Gson gson = new Gson();
        OutpostRecord loaded = gson.fromJson(gson.toJson(outpost), OutpostRecord.class);
        assertEquals(Map.of("Wood_Softwood_Planks", 10, "Rock_Stone", 3), loaded.production().stock());
        assertTrue(salvage.isEmpty());
    }

    @Test
    void shippedVillageWallsMatchTheirVerticalNeighboursAtEveryOutpostStage() throws IOException {
        Path dir = Path.of("src/main/resources/Server/Prefabs/Aetherhaven/Outposts");
        try (var files = Files.list(dir)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".prefab.json")).toList()) {
                Map<Vector3i, String> walls = new HashMap<>();
                var blocks = com.google.gson.JsonParser.parseString(Files.readString(file)).getAsJsonObject().getAsJsonArray("blocks");
                for (var entry : blocks) {
                    var block = entry.getAsJsonObject();
                    String id = block.get("name").getAsString();
                    if (id.contains("Wood_Village_Wall_Full")) {
                        walls.put(new Vector3i(block.get("x").getAsInt(), block.get("y").getAsInt(), block.get("z").getAsInt()), id);
                    }
                }
                assertFalse(walls.isEmpty(), file.toString());
                walls.forEach((cell, id) -> {
                    boolean above = walls.containsKey(new Vector3i(cell).add(0, 1, 0));
                    boolean below = walls.containsKey(new Vector3i(cell).add(0, -1, 0));
                    String expected = above && below ? "Middle" : above ? "Bottom" : below ? "Top" : null;
                    assertEquals(expected == null ? "Wood_Village_Wall_Full" : "*Wood_Village_Wall_Full_State_Definitions_" + expected,
                        id, file + " " + cell);
                });
            }
        }
    }

    // ---- speed: the sum of per worker rates (10.3) ----

    /** Soil left in a bed's cells stops the bed being placed, so the crew clears it; the bed itself is left. */
    @Test
    void whatStandsInABedsCellsIsClearedButNotTheBed() {
        assertTrue(OutpostRepair.blocksFootprint("Soil_Grass", "Furniture_Tavern_Bed"));
        assertTrue(OutpostRepair.blocksFootprint("Plant_Grass_Sharp", "Furniture_Tavern_Bed"));
        assertFalse(OutpostRepair.blocksFootprint("Furniture_Tavern_Bed", "Furniture_Tavern_Bed"));
        assertFalse(OutpostRepair.blocksFootprint("Empty", "Furniture_Tavern_Bed"));
        assertFalse(OutpostRepair.blocksFootprint(null, "Furniture_Tavern_Bed"));
    }

    @Test
    void theCrewRateIsTheSumOfEachWorkersOwnRate() {
        // The design's example: skills 4, 6 and 8 take 3.8, 3.2 and 2.6 seconds a block; together about 0.96 a second.
        assertEquals(3.8, BuildingOrders.duration(4, OutpostRepair.BENCH_TIER), 1e-9);
        assertEquals(3.2, BuildingOrders.duration(6, OutpostRepair.BENCH_TIER), 1e-9);
        assertEquals(2.6, BuildingOrders.duration(8, OutpostRepair.BENCH_TIER), 1e-9);
        List<OutpostRepair.Worker> crew = List.of(
            new OutpostRepair.Worker("townsfolk:a", 4, 1.0),
            new OutpostRepair.Worker("townsfolk:b", 6, 1.0),
            new OutpostRepair.Worker("townsfolk:c", 8, 1.0));
        double expected = 1 / 3.8 + 1 / 3.2 + 1 / 2.6;
        assertEquals(expected, OutpostRepair.crewRate(crew), 1e-9);
        assertEquals(0.96, OutpostRepair.crewRate(crew), 0.005);
        // Skills are never added into one call: that would stop at skill 10 and give one worker's pace.
        assertNotEquals(1 / BuildingOrders.duration(4 + 6 + 8, OutpostRepair.BENCH_TIER), OutpostRepair.crewRate(crew), 1e-6);
        assertEquals(0.0, OutpostRepair.crewRate(List.of()), 0.0);
        // Each added worker adds their own rate, and the profession kit multiplies as it does in town.
        assertEquals(2 * OutpostRepair.workerRate(5, 1.0), OutpostRepair.crewRate(List.of(
            new OutpostRepair.Worker("townsfolk:a", 5, 1.0), new OutpostRepair.Worker("townsfolk:b", 5, 1.0))), 1e-9);
        assertEquals(1.5 * OutpostRepair.workerRate(5, 1.0), OutpostRepair.workerRate(5, 1.5), 1e-9);
        assertEquals(4, OutpostRepair.crewCap(OutpostRecord.STAGE_RUIN));
        assertEquals(4, OutpostRepair.crewCap(OutpostRecord.STAGE_CAMP));
        assertEquals(6, OutpostRepair.crewCap("HOLD"));
        assertEquals(8, OutpostRepair.crewCap("STRONGHOLD"));
    }

    // ---- nobody but the crew (10.3) ----

    @Test
    void theStaffAYardBuilderAndTheBuildClickAreRefusedBeforeAnythingIsRead() {
        PlotInstance plot = crewPlot();
        TownRecord town = new TownRecord(UUID.randomUUID(), UUID.randomUUID(), "default", 0, 64, 0, 1, 2, 0L);
        // No world, store or job is given: the refusal comes before any of them is looked at. The same call with the
        // crew's own entry point goes on to read the world (and so cannot run here).
        assertFalse(PlotAssemblyService.advancePlacementAtIndex(null, null, null, town, plot, null, 0, true, town.getOwnerUuid(), true, false).progressed(),
            "the Building Staff");
        assertFalse(PlotAssemblyService.advancePlacementAtIndex(null, null, null, town, plot, null, 0, false, null, true, false).progressed(),
            "a yard builder and the Builder's own steps");
        assertFalse(PlotAssemblyService.advanceClearingAtCell(null, null, null, null, town, plot, null, new Vector3i(1, 64, 1), null, null).progressed(),
            "clearing by the staff or a yard builder");
        assertEquals(PlotAssemblyBuildStartResult.BUILDER_UNAVAILABLE, PlotAssemblyService.startFromBuildClick(
            null, null, town, plot, new Vector3i(), UUID.randomUUID(), new Vector3i(), Rotation.None, null, null, 0L, true),
            "the Build click");
        // A Builder's yard never takes the project either.
        BuildingOrders orders = new BuildingOrders();
        town.addPlotInstance(plot);
        assertNull(orders.add(plot.getPlotId(), town.getOwnerUuid()));
        String issue = NativeBuildingWork.issue(null, town, orders.list().get(0));
        assertTrue(issue != null && issue.contains("crew"), issue);
    }

    @Test
    void passiveAssemblyTheBuilderTheStaffAndTheYardsSkipCrewOnlyPlotsInSource() throws IOException {
        Map<String, List<String>> expected = new HashMap<>();
        expected.put("construction/assembly/PlotAssemblyService.java", List.of(
            "if (clearingPlot.isCrewOnly())", "if (plot.isCrewOnly()) {\n                // Passive assembly never advances",
            "plot.isCrewOnly() && !CREW_CALL.get()", "boolean pastClearing = plot.isCrewOnly()"));
        expected.put("construction/assembly/BuildingStaffAssemblyChannelExecutor.java", List.of(
            "if (plot.isCrewOnly())", "CREW_ONLY_MESSAGE_KEY"));
        expected.put("builder/BuilderConstructionAssistSystem.java", List.of(
            "!cached.isCrewOnly()", "plot.getState() != PlotInstanceState.ASSEMBLING || plot.isCrewOnly()"));
        expected.put("workplace/BuildingProjectAutoQueue.java", List.of("plot.isCrewOnly()"));
        expected.put("workplace/BuildingProjectsPage.java", List.of("plot.isCrewOnly()"));
        expected.put("town/TownDissolutionService.java", List.of("if (p.isOutpostFort())"));
        expected.put("ui/QuestJournalPage.java", List.of("plot.isOutpostFort()"));
        for (Map.Entry<String, List<String>> e : expected.entrySet()) {
            String source = Files.readString(MAIN.resolve(e.getKey()), StandardCharsets.UTF_8).replace("\r\n", "\n");
            for (String needle : e.getValue()) {
                assertTrue(source.contains(needle), e.getKey() + " no longer has: " + needle);
            }
        }
        String lang = Files.readString(Path.of("src/main/resources/Server/Languages/en-US/aetherhaven_outposts.lang"));
        assertTrue(lang.contains("repair.staff_refused = Only your crew can repair an outpost."));
    }

    @Test
    void anOrdinaryPlotIsNotCrewOnlyAndSavesNoNewFields() {
        PlotInstance plain = new PlotInstance(UUID.randomUUID(), "plot_barn", PlotInstanceState.BLUEPRINTING,
            new PlotFootprintRecord(0, 60, 0, 20, 80, 20), 5, 64, 5, 0L);
        assertFalse(plain.isCrewOnly());
        assertNull(plain.getOutpostId());
        String json = new Gson().toJson(plain);
        assertFalse(json.contains("crewOnly") || json.contains("outpostId"), json);
        PlotInstance back = new Gson().fromJson(new Gson().toJson(crewPlot()), PlotInstance.class);
        assertTrue(back.isCrewOnly());
        assertTrue(back.getOutpostId() != null);
    }

    // ---- accrual (10.4) ----

    @Test
    void progressAccruesOnlyInWorkHoursWithAMemberOnline() {
        double rate = 0.5;
        assertEquals(10.5, OutpostRepair.accrue(10.0, rate, 1.0, 12, true, 900), 1e-9);
        // Nobody of the town online: absence never builds.
        assertEquals(10.0, OutpostRepair.accrue(10.0, rate, 1.0, 12, false, 900), 0.0);
        // Outside 7:00 to 19:00.
        assertEquals(10.0, OutpostRepair.accrue(10.0, rate, 1.0, 6, true, 900), 0.0);
        assertEquals(10.0, OutpostRepair.accrue(10.0, rate, 1.0, 19, true, 900), 0.0);
        assertEquals(10.5, OutpostRepair.accrue(10.0, rate, 1.0, 7, true, 900), 1e-9);
        assertEquals(10.5, OutpostRepair.accrue(10.0, rate, 1.0, 18, true, 900), 1e-9);
        // No crew, or no time.
        assertEquals(10.0, OutpostRepair.accrue(10.0, 0.0, 1.0, 12, true, 900), 0.0);
        assertEquals(10.0, OutpostRepair.accrue(10.0, rate, 0.0, 12, true, 900), 0.0);
        // Never beyond the work there is, and a stall or a clock jump earns one step, not the whole gap.
        assertEquals(900.0, OutpostRepair.accrue(899.9, rate, 1.0, 12, true, 900), 0.0);
        assertEquals(10.0 + OutpostRepair.MAX_STEP_SECONDS * rate, OutpostRepair.accrue(10.0, rate, 3600.0, 12, true, 900), 1e-9);
    }

    @Test
    void aLoadedAndAnUnloadedCrewEarnTheSame() {
        // Loading plays no part in accrual: the same steps give the same number, whoever is watching.
        double watched = 0.0;
        double away = 0.0;
        double rate = OutpostRepair.crewRate(List.of(new OutpostRepair.Worker("townsfolk:a", 5, 1.0), new OutpostRepair.Worker("townsfolk:b", 3, 1.0)));
        for (int tick = 0; tick < 600; tick++) {
            watched = OutpostRepair.accrue(watched, rate, 0.5, 10, true, 900);
            away = OutpostRepair.accrue(away, rate, 0.5, 10, true, 900);
        }
        assertEquals(watched, away, 0.0);
        assertEquals(300 * rate, watched, 1e-6);
        assertEquals(OutpostRepair.owed(watched, 0), (int) Math.floor(300 * rate + 1e-9));
    }

    // ---- the catch up pass (10.4, 10.5) ----

    /** A repair as a row of cells: true needs a block, false already holds it. */
    private static final class Cells implements OutpostRepair.Stepper {
        final boolean[] needs;
        final boolean[] changed;
        int at;

        Cells(boolean... needs) {
            this.needs = needs;
            this.changed = new boolean[needs.length];
        }

        @Override
        public OutpostRepair.Step next() {
            if (at >= needs.length) {
                return OutpostRepair.Step.STOP;
            }
            int i = at++;
            if (!needs[i]) {
                return OutpostRepair.Step.FREE;
            }
            changed[i] = true;
            return OutpostRepair.Step.WORKED;
        }

        int changedCount() {
            int n = 0;
            for (boolean c : changed) {
                n += c ? 1 : 0;
            }
            return n;
        }
    }

    @Test
    void theCatchUpPassPlacesExactlyTheEarnedBlocksInOrder() {
        // 900 cells, every third already standing (the ruin's own walls): 600 need work. 400 were earned away.
        boolean[] needs = new boolean[900];
        for (int i = 0; i < needs.length; i++) {
            needs[i] = i % 3 != 0;
        }
        Cells cells = new Cells(needs);
        double earned = 400.7;
        int owed = OutpostRepair.owed(earned, 0);
        assertEquals(400, owed);
        int spent = OutpostRepair.runPass(owed, cells, 20_000);
        assertEquals(400, spent);
        assertEquals(400, cells.changedCount(), "exactly the earned blocks, no more");
        // In the crew's order: every changed cell comes before every cell still waiting.
        int lastChanged = -1;
        int firstWaiting = -1;
        for (int i = 0; i < needs.length; i++) {
            if (cells.changed[i]) {
                lastChanged = i;
            } else if (needs[i] && firstWaiting < 0) {
                firstWaiting = i;
            }
        }
        assertTrue(lastChanged < firstWaiting, lastChanged + " < " + firstWaiting);
        // Nothing more is owed until more is earned; then the crew carries on one block at a time.
        assertEquals(0, OutpostRepair.runPass(OutpostRepair.owed(earned, spent), cells, 20_000));
        assertEquals(1, OutpostRepair.runPass(OutpostRepair.owed(earned + 0.5, spent), cells, 20_000));
        assertEquals(401, cells.changedCount());
    }

    @Test
    void aPassStopsWhenTheWorkRunsOutOrSomethingIsInTheWay() {
        Cells few = new Cells(true, false, true);
        assertEquals(2, OutpostRepair.runPass(50, few, 20_000), "earned more than there was left");
        OutpostRepair.Stepper blocked = () -> OutpostRepair.Step.STOP;
        assertEquals(0, OutpostRepair.runPass(50, blocked, 20_000));
        // A long run of cells that need nothing does not hold the world thread: the pass comes back to it later.
        OutpostRepair.Stepper allFree = () -> OutpostRepair.Step.FREE;
        assertEquals(0, OutpostRepair.runPass(5, allFree, 100));
        assertEquals(0, OutpostRepair.owed(3.2, 5));
        assertEquals(-1.0, OutpostRepair.secondsToFinish(100, 0, 0), 0.0);
        assertEquals(100.0, OutpostRepair.secondsToFinish(100, 50, 0.5), 1e-9);
    }

    // ---- diff aware clearing (10.4) ----

    @Test
    void onlyCellsThatDifferFromTheRepairedPrefabAreTouched() {
        // The ruin as it stands, and the repaired prefab, cell by cell.
        String[] world = {"Rock_Quartzite_Brick", "Rock_Quartzite_Cobble", null, "Plant_Grass_Sharp", "Rock_Quartzite_Cobble_Half",
            "Soil_Dirt", null, "Aetherhaven_Town_Standard_Raised", "Wood_Softwood_Planks"};
        String[] prefab = {"Rock_Quartzite_Brick", "Rock_Quartzite_Brick", "Rock_Quartzite_Brick", null, null,
            null, null, "Rock_Quartzite_Brick", "Wood_Softwood_Planks"};
        boolean[] soft = {false, false, false, true, false, false, false, false, false};
        OutpostRepair.CellAction[] expected = {
            OutpostRepair.CellAction.LEAVE,   // a standing wall the prefab keeps
            OutpostRepair.CellAction.PLACE,   // cobble where the prefab wants brick
            OutpostRepair.CellAction.PLACE,   // a gap in the wall
            OutpostRepair.CellAction.LEAVE,   // grass counts as air
            OutpostRepair.CellAction.CLEAR,   // rubble where the prefab wants air
            OutpostRepair.CellAction.CLEAR,   // hill soil filling a doorway (the generator pastes with a mask)
            OutpostRepair.CellAction.LEAVE,   // air stays air
            OutpostRepair.CellAction.LEAVE,   // the standard's own cell, whatever the prefab says
            OutpostRepair.CellAction.LEAVE};
        int touched = 0;
        for (int i = 0; i < world.length; i++) {
            OutpostRepair.CellAction action = OutpostRepair.diff(world[i], 0, soft[i], prefab[i], 0, i == 7);
            assertSame(expected[i], action, "cell " + i);
            touched += action == OutpostRepair.CellAction.LEAVE ? 0 : 1;
        }
        assertEquals(4, touched);
        // A ruin cell the generator never placed is simply a cell that needs its block: nothing is assumed.
        assertSame(OutpostRepair.CellAction.PLACE, OutpostRepair.diff(null, 0, false, "Rock_Quartzite", 0, false));
        assertSame(OutpostRepair.CellAction.PLACE, OutpostRepair.diff("Empty", 0, false, "Rock_Quartzite", 0, false));
    }

    @Test
    void whatAPlayerPutInTheWayIsSalvagedAndTheRuinsOwnKindsAndTheGroundAreNot() {
        Set<String> ruin = Set.of("Rock_Quartzite", "Rock_Quartzite_Cobble", "Rock_Quartzite_Cobble_Half", "Wood_Softwood_Planks");
        assertFalse(OutpostRepair.salvages("Rock_Quartzite_Cobble_Half", false, ruin), "the ruin's own rubble");
        assertFalse(OutpostRepair.salvages("Rock_Quartzite_Cobble", false, ruin), "a ragged wall cell a rebuilt wall replaces");
        assertFalse(OutpostRepair.salvages("Wood_Softwood_Planks", false, ruin), "a kind the ruin is made of, whoever set it");
        assertFalse(OutpostRepair.salvages("Soil_Dirt", false, ruin), "terrain under a wider footing");
        assertFalse(OutpostRepair.salvages("Plant_Grass_Sharp", true, ruin), "grass");
        assertFalse(OutpostRepair.salvages(null, false, ruin), "air");
        assertTrue(OutpostRepair.salvages("Furniture_Crude_Chest_Small", false, ruin), "a player's chest in the yard");
        assertTrue(OutpostRepair.salvages("Wood_Oak_Planks", false, ruin), "a player's block of a kind the ruin has none of");
        // When the ruin's own layout cannot be read, plain rock and soil are taken to be its own; the rest is kept.
        assertFalse(OutpostRepair.salvages("Rock_Quartzite_Cobble_Half", false, null));
        assertTrue(OutpostRepair.salvages("Furniture_Crude_Chest_Small", false, null));
    }

    // ---- refund on lowering (design 8.5 with 10.1) ----

    @Test
    void loweringRefundsEveryDepositNotAlreadyBuiltIntoTheWalls() {
        List<MaterialRequirement> deposited = List.of(
            MaterialRequirement.ofItem("Aetherhaven_Ruin_Keystone", 1),
            MaterialRequirement.ofItem("Rock_Quartzite_Brick", 60),
            MaterialRequirement.ofItem("Wood_Softwood_Planks", 20));
        // Before the crew placed anything: everything comes back.
        Map<String, Integer> all = asMap(OutpostRepair.refund(deposited, null));
        assertEquals(Map.of("Aetherhaven_Ruin_Keystone", 1, "Rock_Quartzite_Brick", 60, "Wood_Softwood_Planks", 20), all);
        // Mid repair: 25 bricks are in the walls and stay there; the rest comes back. Nothing is voided, nothing doubled.
        Map<String, Integer> mid = asMap(OutpostRepair.refund(deposited, Map.of("Rock_Quartzite_Brick", 25)));
        assertEquals(Map.of("Aetherhaven_Ruin_Keystone", 1, "Rock_Quartzite_Brick", 35, "Wood_Softwood_Planks", 20), mid);
        // Every brick used: that line is simply gone.
        Map<String, Integer> done = asMap(OutpostRepair.refund(deposited, Map.of("Rock_Quartzite_Brick", 60, "Wood_Softwood_Planks", 20)));
        assertEquals(Map.of("Aetherhaven_Ruin_Keystone", 1), done);
        assertTrue(OutpostRepair.refund(List.of(), Map.of("Rock_Quartzite_Brick", 3)).isEmpty());
    }

    @Test
    void aBillTakenFromThePlanIsRefundedByTheShareOfWorkLeft() {
        List<MaterialRequirement> deposited = List.of(
            MaterialRequirement.ofItem("Aetherhaven_Ruin_Keystone", 1),
            MaterialRequirement.ofItem("Wood_Oak_Trunk", 200),
            MaterialRequirement.ofItem("Ingredient_Bar_Iron", 12));
        // Nothing built: everything back. Half built: half back, the keystone whole. All built: only the keystone.
        assertEquals(Map.of("Aetherhaven_Ruin_Keystone", 1, "Wood_Oak_Trunk", 200, "Ingredient_Bar_Iron", 12),
            asMap(OutpostRepair.refundByShare(deposited, 0, 698, "Aetherhaven_Ruin_Keystone")));
        assertEquals(Map.of("Aetherhaven_Ruin_Keystone", 1, "Wood_Oak_Trunk", 100, "Ingredient_Bar_Iron", 6),
            asMap(OutpostRepair.refundByShare(deposited, 349, 698, "Aetherhaven_Ruin_Keystone")));
        assertEquals(Map.of("Aetherhaven_Ruin_Keystone", 1),
            asMap(OutpostRepair.refundByShare(deposited, 698, 698, "Aetherhaven_Ruin_Keystone")));
        // A part used block is not handed back: one block of 698 done keeps one log of 200 and one bar of 12.
        assertEquals(Map.of("Aetherhaven_Ruin_Keystone", 1, "Wood_Oak_Trunk", 199, "Ingredient_Bar_Iron", 11),
            asMap(OutpostRepair.refundByShare(deposited, 1, 698, "Aetherhaven_Ruin_Keystone")));
    }

    @Test
    void aPlanBillIsChargedOnlyForTheWorkStillToDo() {
        // A whole ruin pays the plan's bill; one lowered at 80 percent and raised again pays a fifth of it.
        assertEquals(300, OutpostRepair.shareOfBill(300, 698, 698));
        assertEquals(300, OutpostRepair.shareOfBill(300, 720, 698), "more left than the plan knew of: never more than the plan");
        assertEquals(60, OutpostRepair.shareOfBill(300, 140, 698 + 2));
        assertEquals(1, OutpostRepair.shareOfBill(12, 1, 698), "a part of one is one");
        assertEquals(0, OutpostRepair.shareOfBill(300, 0, 698));
        assertEquals(300, OutpostRepair.shareOfBill(300, 140, 0), "the whole is not known: charged whole");
    }

    @Test
    void furnitureSetAtTheFinishTakesUpAllOfItsCells() throws IOException {
        // Furniture with a block entity (a bed, a chest, a bench) is set at the finish with the engine told not to
        // set its other cells, and the prefab's entries for them are never written. The finishing call fills them.
        String paste = Files.readString(MAIN.resolve("construction/ConstructionPasteOps.java"), StandardCharsets.UTF_8);
        int start = paste.indexOf("private static boolean placeInteractiveBlockEntityCell(");
        int end = paste.indexOf("private static WorldChunk resolveTickingChunk(", start);
        assertTrue(start > 0 && end > start);
        assertTrue(paste.substring(start, end).contains("ensureFillerCells("), "the finishing call fills the other cells");
        assertTrue(paste.contains("INTERACTIVE_BLOCK_PLACE_SETTINGS = 10;"), "8 is SetBlockSettings.NO_SET_FILLER");
        assertEquals(8, com.hypixel.hytale.server.core.universe.world.SetBlockSettings.NO_SET_FILLER);
    }

    @Test
    void theOtherCellsOfABlockSeveralCellsBigAreFilledOnlyWhereFree() {
        String bed = "Furniture_Tavern_Bed";
        // A rotated bed's second cell: free, so it is written as part 1 of the bed.
        assertTrue(com.hexvane.aetherhaven.construction.ConstructionPasteOps.shouldWriteFillerCell(null, false, 0, bed, 1));
        assertTrue(com.hexvane.aetherhaven.construction.ConstructionPasteOps.shouldWriteFillerCell("Plant_Grass_Sharp", true, 0, bed, 1));
        // Already that part: left. Another part of the same bed by mistake: set right.
        assertFalse(com.hexvane.aetherhaven.construction.ConstructionPasteOps.shouldWriteFillerCell(bed, false, 1, bed, 1));
        assertTrue(com.hexvane.aetherhaven.construction.ConstructionPasteOps.shouldWriteFillerCell(bed, false, 32, bed, 1));
        // A neighbouring bed's own origin, a wall, a chest: never written over. The origin itself is no part.
        assertFalse(com.hexvane.aetherhaven.construction.ConstructionPasteOps.shouldWriteFillerCell(bed, false, 0, bed, 1));
        assertFalse(com.hexvane.aetherhaven.construction.ConstructionPasteOps.shouldWriteFillerCell("Rock_Quartzite_Brick", false, 0, bed, 1));
        assertFalse(com.hexvane.aetherhaven.construction.ConstructionPasteOps.shouldWriteFillerCell(null, false, 0, bed, 0));
    }

    @Test
    void outpostBuildingsCanBeMarkedNotPlaceableAndEveryPlacementListAsks() throws IOException {
        com.hexvane.aetherhaven.construction.ConstructionDefinition plain =
            new Gson().fromJson("{\"id\":\"plot_barn\"}", com.hexvane.aetherhaven.construction.ConstructionDefinition.class);
        assertFalse(plain.isNotPlaceable());
        assertTrue(new Gson().fromJson("{\"id\":\"outpost_quartzite_001\",\"notPlaceable\":true}",
            com.hexvane.aetherhaven.construction.ConstructionDefinition.class).isNotPlaceable());
        for (String file : List.of("ui/BuildingEditorPage.java", "plot/PlotCraftingCatalog.java",
            "plotcreator/PlotCreatorMainConstructions.java", "plot/PlotTokenInventory.java", "placement/PlotPlacementService.java")) {
            assertTrue(Files.readString(MAIN.resolve(file), StandardCharsets.UTF_8).contains("isNotPlaceable()"), file);
        }
        // Every outpost command needs operator rights, as the mod's other test commands do.
        for (String file : List.of("outpost/OutpostCommand.java", "outpost/OutpostRepairCommand.java")) {
            String source = Files.readString(MAIN.resolve(file), StandardCharsets.UTF_8);
            int supers = source.split("            super\\(", -1).length - 1 + source.split("\n        super\\(", -1).length - 1;
            int guards = source.split("setPermissionGroups\\(\"hytale:WorldEditor\"\\)", -1).length - 1;
            assertEquals(supers, guards, file + ": every command and subcommand sets the operator group");
        }
    }

    private static Map<String, Integer> asMap(List<MaterialRequirement> list) {
        Map<String, Integer> out = new HashMap<>();
        for (MaterialRequirement m : list) {
            out.put(m.getItemId(), m.getCount());
        }
        return out;
    }

    // ---- who may be chosen (10.3) ----

    @Test
    void onlyEmployedMembersNotPostedElsewhereMayJoinUpToTheCap() {
        assertNull(OutpostRepair.eligibility(true, false, true, false, false, 0, 4));
        assertSame(OutpostRepair.Ineligible.NOT_EMPLOYED, OutpostRepair.eligibility(false, false, true, false, false, 0, 4));
        assertSame(OutpostRepair.Ineligible.GUARD, OutpostRepair.eligibility(true, true, true, false, false, 0, 4));
        assertSame(OutpostRepair.Ineligible.VISITOR, OutpostRepair.eligibility(true, false, false, false, false, 0, 4));
        assertSame(OutpostRepair.Ineligible.POSTED_ELSEWHERE, OutpostRepair.eligibility(true, false, true, false, true, 0, 4));
        assertSame(OutpostRepair.Ineligible.CREW_FULL, OutpostRepair.eligibility(true, false, true, false, false, 4, 4));
        // Somebody already on the crew can always be unticked, even when the crew is full.
        assertNull(OutpostRepair.eligibility(true, false, true, true, false, 4, 4));
    }

    // ---- the frame and what is saved ----

    @Test
    void theRepairedPrefabTurnsExactlyAsTheRuinDid() {
        Set<Rotation> used = new HashSet<>();
        for (int quarterTurns = 0; quarterTurns < 4; quarterTurns++) {
            Rotation yaw = OutpostRepairService.yawFor(quarterTurns);
            used.add(yaw);
            for (int[] cell : new int[][] {{1, 0, 2}, {-7, 3, 5}, {8, 0, 1}, {0, 9, -4}}) {
                Vector3i turned = new Vector3i(cell[0], cell[1], cell[2]);
                PrefabRotation.fromRotation(yaw).rotate(turned);
                int[] want = LandmarkRotation.rotate(cell[0], cell[1], cell[2], quarterTurns);
                assertEquals(want[0], turned.x, "x at " + quarterTurns + " quarter turns");
                assertEquals(want[1], turned.y);
                assertEquals(want[2], turned.z, "z at " + quarterTurns + " quarter turns");
            }
        }
        assertEquals(4, used.size(), "each rotation of a ruin has its own prefab yaw");
    }

    @Test
    void progressSurvivesASaveAndAnOutpostFromBeforeRepairsLoads() {
        OutpostRecord outpost = new OutpostRecord(UUID.randomUUID(), UUID.randomUUID(), 10, 20, 24, 64);
        assertFalse(outpost.isRepaired());
        assertNull(outpost.repairOrNull());
        String before = new Gson().toJson(outpost);
        assertFalse(before.contains("repair") || before.contains("plotId"), "an untouched outpost saves nothing new: " + before);
        UUID plot = UUID.randomUUID();
        outpost.setPlotId(plot);
        OutpostRecord.Repair r = outpost.repair();
        r.phase = OutpostRecord.Repair.WORKING;
        r.workTotal = 86;
        r.earned = 41.25;
        r.spent = 41;
        r.bill = new ArrayList<>(List.of(MaterialRequirement.ofItem("Rock_Quartzite_Brick", 60)));
        r.used = new java.util.LinkedHashMap<>(Map.of("Rock_Quartzite_Brick", 30));
        OutpostRecord back = new Gson().fromJson(new Gson().toJson(outpost), OutpostRecord.class);
        assertEquals(plot, back.plotId());
        assertEquals(OutpostRecord.Repair.WORKING, back.repair().phase());
        assertEquals(41.25, back.repair().earned, 0.0);
        assertEquals(41, back.repair().spent);
        assertEquals(86, back.repair().workTotal);
        assertEquals(60, back.repair().bill.get(0).getCount());
        assertEquals(30, back.repair().used.get("Rock_Quartzite_Brick"));
        // A row saved before this stage has neither field and reads as a ruin with no repair begun.
        OutpostRecord old = new Gson().fromJson("{\"id\":\"" + UUID.randomUUID() + "\",\"stage\":\"RUIN\"}", OutpostRecord.class);
        assertNull(old.plotId());
        assertNull(old.repairOrNull());
        assertFalse(old.isRepaired());
        back.setStage(OutpostRecord.STAGE_CAMP);
        assertTrue(back.isRepaired());
    }

    @Test
    void everyLineThePagesCanShowExists() throws IOException {
        Set<String> keys = new HashSet<>();
        for (String line : Files.readAllLines(Path.of("src/main/resources/Server/Languages/en-US/aetherhaven_outposts.lang"))) {
            int eq = line.indexOf('=');
            if (eq > 0 && !line.startsWith("#")) {
                keys.add(line.substring(0, eq).trim());
            }
        }
        for (OutpostRepairService.Blocker b : OutpostRepairService.Blocker.values()) {
            assertTrue(keys.contains("page.repair.status." + b.name().toLowerCase(Locale.ROOT)), b.name());
        }
        for (OutpostRepair.Ineligible why : OutpostRepair.Ineligible.values()) {
            assertTrue(keys.contains("crewpage.why." + why.name().toLowerCase(Locale.ROOT)), why.name());
            assertTrue(keys.contains("repair.crew.refuse." + why.name().toLowerCase(Locale.ROOT)), why.name());
        }
        for (com.hexvane.aetherhaven.posting.PostingPlace.Kind kind : com.hexvane.aetherhaven.posting.PostingPlace.Kind.values()) {
            assertTrue(keys.contains("crewpage.posting." + kind.name().toLowerCase(Locale.ROOT)), kind.name());
        }
        for (String row : OutpostStandardPage.ROWS) {
            assertTrue(keys.contains("page.row." + row.toLowerCase(Locale.ROOT)), row);
        }
        for (String key : List.of("page.row.locked", "page.row.coming", "page.notice.repair_first", "repair.title", "repair.done",
            "standard.not_member", "repair.journal_refused", "crewpage.posting.here")) {
            assertTrue(keys.contains(key), key);
        }
    }
}
