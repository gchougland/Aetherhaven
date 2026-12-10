package com.hexvane.aetherhaven.outpost;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hexvane.aetherhaven.landmark.OutpostPlan;
import com.hexvane.aetherhaven.town.PlotFootprintRecord;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.PlotInstanceState;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.town.TownTerritoryClaims;
import com.hypixel.hytale.math.util.ChunkUtil;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Upgrades (design 13): the ring widens only when the stage is built, a widening another town's land would block is
 * refused before anything is taken and names that town, and an upgrade keeps the outpost's residents, goods and saved
 * state. Also the eight stage prefabs and their data, read from the shipped files.
 */
@Tag("curiosities")
class OutpostUpgradeTest {
    private static final String WORLD = "default";
    private static final int CX = 600;
    private static final int CZ = 600;
    private static final Path RES = Path.of("src/main/resources/Server");

    private final UUID owner = UUID.randomUUID();
    private final TownRecord town = town("Alder", owner, 0, 0);
    private final List<TownRecord> towns = new ArrayList<>(List.of(town));
    private final OutpostRecord outpost = camp();

    private static TownRecord town(String name, UUID owner, int charterX, int charterZ) {
        TownRecord t = new TownRecord(UUID.randomUUID(), owner, WORLD, charterX, 64, charterZ, 1, 2, 1_700_000_000_000L);
        t.setDisplayName(name);
        TownTerritoryClaims.initializeStarterClaims(t);
        return t;
    }

    private OutpostRecord camp() {
        OutpostRecord o = new OutpostRecord(UUID.randomUUID(), UUID.randomUUID(), CX, CZ, 24, 64);
        o.setStage(OutpostRecord.STAGE_CAMP);
        town.addOutpost(o);
        return o;
    }

    private static OutpostPlan plan() {
        List<OutpostPlan.Material> bill = List.of(new OutpostPlan.Material("resource:Rock", 400), new OutpostPlan.Material("resource:Wood_All", 150));
        return new OutpostPlan("test", "Aetherhaven.Outposts.Quartzite_Outpost_001_Repaired", "outpost_quartzite_001", 4, null, List.of(),
            null, List.of("mining"), List.of(
                new OutpostPlan.Stage("camp", 24, null, 0, List.of(), List.of()),
                new OutpostPlan.Stage("hold", 40, "Hold", 400, bill, List.of("house", "storage"), "outpost_quartzite_001_hold", 8),
                new OutpostPlan.Stage("stronghold", 64, "Stronghold", 1200, bill, List.of("house"), "outpost_quartzite_001_stronghold", 12)));
    }

    /** The Hold's building: 30 blocks either side of the centre, so the ring it needs is the stage's 40. */
    private static PlotFootprintRecord holdBuilding() {
        return new PlotFootprintRecord(CX - 30, 60, CZ - 10, CX + 10, 80, CZ + 10);
    }

    private OutpostUpgrade.Request request(long gold) {
        return new OutpostUpgrade.Request(true, plan(), outpost, town, owner, false, true, true, holdBuilding(), gold, towns);
    }

    @Test
    void theRingWidensOnlyWhenTheStageIsBuiltNeverWhenItIsPaidFor() {
        OutpostUpgrade.Decision d = OutpostUpgrade.decide(request(500));
        assertTrue(d.ok(), "a repaired camp with the gold may become a Hold: " + d.refusal());
        assertEquals("hold", d.next().id());
        assertEquals(40, d.newRadius());
        // Deciding (and paying) changes nothing about the land: the ring is still the camp's.
        assertEquals(24, outpost.radius());
        assertFalse(outpost.containsColumn(CX + 35, CZ), "35 blocks out is not yet the outpost's land");
        // While the stage is built the wider ring is only held: no town may grow into it, and it protects nothing yet.
        outpost.setPendingRadius(d.newRadius());
        assertEquals(40, outpost.reservedRadius());
        assertTrue(outpost.reservesChunk(ChunkUtil.chunkCoordinate(CX + 35), ChunkUtil.chunkCoordinate(CZ)));
        assertFalse(outpost.containsColumn(CX + 35, CZ));
        assertEquals(OutpostRecord.STAGE_CAMP, outpost.stage());
        // The finish: the stage and the wider ring together.
        assertNull(OutpostUpgrade.finish(outpost, "hold", d.newRadius(), towns, town));
        assertEquals(OutpostRecord.STAGE_HOLD, outpost.stage());
        assertEquals(40, outpost.radius());
        assertNull(outpost.pendingRadius());
        assertTrue(outpost.containsColumn(CX + 35, CZ));
        assertTrue(outpost.maxRadius() >= 40);
        // The next stage is the Stronghold; after it there is none.
        assertEquals("stronghold", OutpostUpgrade.nextStage(plan(), outpost.stage()).id());
        outpost.setStage(OutpostRecord.STAGE_STRONGHOLD);
        assertNull(OutpostUpgrade.nextStage(plan(), outpost.stage()));
        assertEquals(OutpostUpgrade.Refusal.LAST_STAGE, OutpostUpgrade.decide(request(5000)).refusal());
    }

    @Test
    void aBlockedWideningNamesTheTownAndTakesNothing() {
        // Birch's land begins 40 blocks east of the outpost: outside the camp's ring, inside the Hold's.
        TownRecord birch = town("Birch", UUID.randomUUID(), CX + 80, CZ);
        towns.add(birch);
        assertFalse(OutpostTerritory.ringTouchesChunk(CX, CZ, 24, ChunkUtil.chunkCoordinate(CX + 40), ChunkUtil.chunkCoordinate(CZ)));
        OutpostUpgrade.Decision d = OutpostUpgrade.decide(request(500));
        assertEquals(OutpostUpgrade.Refusal.BLOCKED_TOWN, d.refusal());
        assertSame(birch, d.other(), "the refusal names the town in the way");
        assertEquals("Birch", d.other().getDisplayName());
        // Nothing changed: the ring, the stage and the work list are as they were, and no gold check was even reached.
        assertEquals(24, outpost.radius());
        assertEquals(OutpostRecord.STAGE_CAMP, outpost.stage());
        assertTrue(outpost.worksView().isEmpty());
        assertNull(outpost.pendingRadius());
        assertEquals(OutpostUpgrade.Refusal.BLOCKED_TOWN, OutpostUpgrade.decide(request(0)).refusal(),
            "the town in the way is named before the gold is asked for");
        // Another outpost's ring is in the way too, and its town is named.
        towns.remove(birch);
        TownRecord cedar = town("Cedar", UUID.randomUUID(), 5000, 5000);
        OutpostRecord near = new OutpostRecord(UUID.randomUUID(), UUID.randomUUID(), CX + 60, CZ, 24, 24);
        cedar.addOutpost(near);
        towns.add(cedar);
        OutpostUpgrade.Decision d2 = OutpostUpgrade.decide(request(500));
        assertEquals(OutpostUpgrade.Refusal.BLOCKED_OUTPOST, d2.refusal());
        assertSame(cedar, d2.other());
        // The outpost's own town's land never blocks it.
        assertNull(OutpostUpgrade.blocker(List.of(town), town, outpost, 64));
    }

    @Test
    void aWideningBlockedAtTheFinishWaitsAndTakesTheRingOnceTheLandIsFree() {
        TownRecord birch = town("Birch", UUID.randomUUID(), CX + 80, CZ);
        towns.add(birch);
        OutpostUpgrade.Block b = OutpostUpgrade.finish(outpost, "hold", 40, towns, town);
        assertNotNull(b);
        assertSame(birch, b.town());
        assertEquals(OutpostRecord.STAGE_HOLD, outpost.stage(), "the stage is built whatever the land around it");
        assertEquals(24, outpost.radius(), "the ring stays until the land is free");
        assertEquals(40, outpost.pendingRadius());
        towns.remove(birch);
        assertNull(OutpostUpgrade.widen(outpost, outpost.pendingRadius(), towns, town));
        assertEquals(40, outpost.radius());
        assertNull(outpost.pendingRadius());
    }

    @Test
    void theRingAlwaysCoversWhatTheCrewBuilds() {
        // A stage whose building reaches 50 blocks from the centre takes a ring of 50 + 4, wider than its own 40.
        PlotFootprintRecord wide = new PlotFootprintRecord(CX - 50, 60, CZ, CX, 80, CZ);
        assertEquals(54, OutpostUpgrade.ringRadius(40, 24, CX, CZ, wide));
        assertEquals(40, OutpostUpgrade.ringRadius(40, 24, CX, CZ, holdBuilding()));
        assertEquals(64, OutpostUpgrade.ringRadius(40, 64, CX, CZ, holdBuilding()), "never narrower than the ring it has");
    }

    @Test
    void theOtherRefusalsComeInOrderAndTakeNothing() {
        OutpostRecord ruin = new OutpostRecord(UUID.randomUUID(), UUID.randomUUID(), CX, CZ, 24, 64);
        assertEquals(OutpostUpgrade.Refusal.NOT_REPAIRED, OutpostUpgrade.decide(
            new OutpostUpgrade.Request(true, plan(), ruin, town, owner, false, true, true, holdBuilding(), 500, towns)).refusal());
        assertEquals(OutpostUpgrade.Refusal.FEATURE_OFF, OutpostUpgrade.decide(
            new OutpostUpgrade.Request(false, plan(), outpost, town, owner, false, true, true, holdBuilding(), 500, towns)).refusal());
        assertEquals(OutpostUpgrade.Refusal.BUSY, OutpostUpgrade.decide(
            new OutpostUpgrade.Request(true, plan(), outpost, town, owner, true, true, true, holdBuilding(), 500, towns)).refusal());
        assertEquals(OutpostUpgrade.Refusal.NO_PERMISSION, OutpostUpgrade.decide(
            new OutpostUpgrade.Request(true, plan(), outpost, town, UUID.randomUUID(), false, true, true, holdBuilding(), 500, towns)).refusal());
        assertEquals(OutpostUpgrade.Refusal.NO_PLANS, OutpostUpgrade.decide(
            new OutpostUpgrade.Request(true, plan(), outpost, town, owner, false, false, true, null, 500, towns)).refusal());
        assertEquals(OutpostUpgrade.Refusal.NOT_ENOUGH_GOLD, OutpostUpgrade.decide(request(399)).refusal());
        assertEquals(24, outpost.radius());
    }

    @Test
    void housesMayBePlacedInTheRingFromAHoldOnly() {
        assertFalse(OutpostUpgrade.allowsPlotKind(plan(), outpost, "house"), "a camp takes no plots (design 13.1)");
        outpost.setStage(OutpostRecord.STAGE_HOLD);
        assertTrue(OutpostUpgrade.allowsPlotKind(plan(), outpost, "house"));
        assertFalse(OutpostUpgrade.allowsPlotKind(plan(), outpost, "production"));
        OutpostRecord ruin = new OutpostRecord(UUID.randomUUID(), UUID.randomUUID(), CX, CZ, 24, 64);
        assertFalse(OutpostUpgrade.allowsPlotKind(plan(), ruin, "house"));
    }

    @Test
    void aHousePlacedInTheRingIsBuiltOnlyByTheOutpostsCrew() throws IOException {
        outpost.setStage(OutpostRecord.STAGE_HOLD);
        outpost.setRadius(40);
        PlotInstance house = new PlotInstance(UUID.randomUUID(), "outpost_house_quartzite", PlotInstanceState.BLUEPRINTING,
            new PlotFootprintRecord(CX + 20, 60, CZ - 5, CX + 30, 70, CZ + 5), CX + 20, 61, CZ - 5, 0L);
        assertTrue(OutpostUpgradeService.adoptPlacedPlot(town, house));
        assertEquals(outpost.id(), house.getOutpostId());
        assertTrue(house.isCrewOnly(), "only the outpost's posted crew builds it");
        assertTrue(house.isRingBuilding());
        assertFalse(house.isOutpostFort(), "a ring building is not the fort: it has a sign and the ordinary plot flows");
        // A plot in the town's own land is left alone.
        PlotInstance inTown = new PlotInstance(UUID.randomUUID(), "plot_house", PlotInstanceState.BLUEPRINTING,
            new PlotFootprintRecord(0, 60, 0, 8, 70, 8), 0, 61, 0, 0L);
        assertFalse(OutpostUpgradeService.adoptPlacedPlot(town, inTown));
        assertFalse(inTown.isCrewOnly());
        // A plot across the ring's edge belongs to no single region and is not adopted (the validator refuses it).
        PlotInstance straddle = new PlotInstance(UUID.randomUUID(), "outpost_house_quartzite", PlotInstanceState.BLUEPRINTING,
            new PlotFootprintRecord(CX + 35, 60, CZ - 2, CX + 45, 70, CZ + 2), CX + 35, 61, CZ, 0L);
        assertFalse(OutpostUpgradeService.adoptPlacedPlot(town, straddle));
        // The two places a ring building is made and handed to the crew.
        String placement = Files.readString(Path.of("src/main/java/com/hexvane/aetherhaven/placement/PlotPlacementService.java"));
        assertTrue(placement.contains("OutpostUpgradeService.adoptPlacedPlot(town, inst)"));
        String build = Files.readString(Path.of("src/main/java/com/hexvane/aetherhaven/ui/PlotConstructionPage.java"));
        int handOver = build.indexOf("OutpostUpgradeService.handOver");
        assertTrue(handOver > 0 && handOver < build.indexOf("PlotAssemblyService.startFromBuildClick("),
            "the Build click hands a ring building to the crew before any town build could start");
        String validator = Files.readString(Path.of("src/main/java/com/hexvane/aetherhaven/placement/PlotPlacementValidator.java"));
        assertEquals(2, validator.split("OutpostUpgradeService.placementError", -1).length - 1, "both validators apply the region rule");
    }

    @Test
    void residentsKeepTheirBedsWhenTheFortIsSwappedForItsNextStage() {
        PlotInstance campPlot = new PlotInstance(UUID.randomUUID(), "outpost_quartzite_001", PlotInstanceState.COMPLETE,
            new PlotFootprintRecord(0, 0, 0, 10, 10, 10), 5, 1, 5, 0L);
        PlotInstance holdPlot = new PlotInstance(UUID.randomUUID(), "outpost_quartzite_001_hold", PlotInstanceState.COMPLETE,
            new PlotFootprintRecord(-20, 0, 0, 10, 10, 10), 5, 1, 5, 0L);
        UUID a = UUID.randomUUID();
        UUID c = UUID.randomUUID();
        campPlot.setHomeResidentAt(0, a);
        campPlot.setHomeResidentAt(2, c);
        OutpostUpgradeService.carryResidents(campPlot, holdPlot, 4);
        assertEquals(a, holdPlot.getHomeResidentAt(0));
        assertNull(holdPlot.getHomeResidentAt(1));
        assertEquals(c, holdPlot.getHomeResidentAt(2), "slot for slot: the stage keeps the camp's beds in their cells");
        assertNull(holdPlot.getHomeResidentAt(4), "the stage's new beds start empty");
    }

    @Test
    void anUpgradeKeepsTheStockpileAndEverySavedFieldAndOldSavesLoad() {
        OutpostRecord.Production p = outpost.production();
        p.specialty = "mining";
        p.stock().put("Ore_Iron", 37);
        p.cursor = 12345L;
        outpost.repair().phase = OutpostRecord.Repair.DONE;
        outpost.repair().owedItems = new java.util.LinkedHashMap<>(Map.of("Rock_Stone_Cobble", 3));
        OutpostRecord.Work work = new OutpostRecord.Work(OutpostRecord.Work.UPGRADE, UUID.randomUUID(), "hold");
        work.goldPaid = 400;
        work.progress().workTotal = 900;
        work.progress().earned = 120.5;
        work.progress().spent = 120;
        outpost.works().add(work);
        outpost.setPendingRadius(40);
        Gson gson = new Gson();
        OutpostRecord back = gson.fromJson(gson.toJson(outpost), OutpostRecord.class);
        assertEquals(37, back.productionOrNull().stock().get("Ore_Iron"));
        assertEquals("mining", back.productionOrNull().specialty);
        assertEquals(3, back.repairOrNull().owedItems.get("Rock_Stone_Cobble"));
        assertEquals(1, back.worksView().size());
        OutpostRecord.Work w = back.upgradeWork();
        assertNotNull(w);
        assertEquals("hold", w.toStage);
        assertEquals(400, w.goldPaid);
        assertEquals(120, w.progress().spent);
        assertEquals(120.5, w.progress().earned);
        assertEquals(40, back.pendingRadius());
        assertEquals(24, back.radius(), "a saved upgrade under way has not widened the ring");
        // The finish keeps every one of these: only the stage, the ring and the work list change.
        OutpostUpgrade.finish(back, "hold", 40, towns, town);
        back.removeWork(w);
        assertEquals(37, back.productionOrNull().stock().get("Ore_Iron"));
        assertTrue(back.worksView().isEmpty());
        // A camp saved before upgrades existed has no works and no pending ring.
        OutpostRecord old = gson.fromJson("{\"id\":\"" + UUID.randomUUID() + "\",\"centreX\":1,\"centreZ\":2,\"radius\":24,\"maxRadius\":64,\"stage\":\"CAMP\"}", OutpostRecord.class);
        assertTrue(old.worksView().isEmpty());
        assertNull(old.upgradeWork());
        assertNull(old.pendingRadius());
        assertEquals(24, old.reservedRadius());
        assertFalse(gson.toJson(old).contains("works"), "nothing new is written for an outpost that never upgraded");
    }

    // ---- the shipped stage prefabs and their data ----

    private static JsonObject json(Path p) throws IOException {
        return JsonParser.parseString(Files.readString(p)).getAsJsonObject();
    }

    private static Map<String, JsonObject> cells(JsonObject prefab) {
        Map<String, JsonObject> out = new HashMap<>();
        for (var e : prefab.getAsJsonArray("blocks")) {
            JsonObject b = e.getAsJsonObject();
            out.put(b.get("x").getAsInt() + "," + b.get("y").getAsInt() + "," + b.get("z").getAsInt(), b);
        }
        return out;
    }

    private static boolean solid(JsonObject b) {
        return b != null && !"Empty".equals(b.get("name").getAsString());
    }

    @Test
    void everyStageGrowsThePreviousOneInPlaceAndKeepsItsBedsStockpileAndStandardFree() throws IOException {
        for (int n = 1; n <= 4; n++) {
            JsonObject type = json(RES.resolve("Aetherhaven/Landmarks/Quartzite_Outpost_00" + n + ".json"));
            JsonObject plan = type.getAsJsonObject("outpost");
            String[] files = {"Repaired", "Hold", "Stronghold"};
            JsonObject prev = json(RES.resolve("Prefabs/Aetherhaven/Outposts/Quartzite_Outpost_00" + n + "_Repaired.prefab.json"));
            for (int s = 1; s < 3; s++) {
                String stageId = s == 1 ? "hold" : "stronghold";
                JsonObject stage = null;
                for (var e : plan.getAsJsonArray("stages")) {
                    if (stageId.equals(e.getAsJsonObject().get("id").getAsString())) {
                        stage = e.getAsJsonObject();
                    }
                }
                assertNotNull(stage, n + " has a " + stageId + " stage");
                String id = "outpost_quartzite_00" + n + "_" + stageId;
                assertEquals(id, stage.get("constructionId").getAsString());
                assertEquals("Aetherhaven.Outposts.Quartzite_Outpost_00" + n + "_" + files[s], stage.get("prefab").getAsString());
                JsonObject cur = json(RES.resolve("Prefabs/Aetherhaven/Outposts/Quartzite_Outpost_00" + n + "_" + files[s] + ".prefab.json"));
                // Same anchor and frame as the ruin and every stage before it.
                for (String k : List.of("anchorX", "anchorY", "anchorZ")) {
                    assertEquals(prev.get(k).getAsInt(), cur.get(k).getAsInt(), id + " keeps the " + k);
                }
                Map<String, JsonObject> before = cells(prev), after = cells(cur);
                // Beds and the stockpile stand exactly where they stood (the residents' slots and the crib carry over).
                int keptBeds = 0;
                for (var e : before.entrySet()) {
                    String name = e.getValue().get("name").getAsString();
                    if ((name.endsWith("_Bed") && !e.getValue().has("filler")) || "Aetherhaven_Outpost_Stockpile".equals(name)) {
                        JsonObject now = after.get(e.getKey());
                        assertNotNull(now, id + " keeps the " + name + " at " + e.getKey());
                        assertEquals(name, now.get("name").getAsString(), id + " keeps the " + name + " at " + e.getKey());
                        keptBeds += name.endsWith("_Bed") ? 1 : 0;
                    }
                }
                // Grown, not rebuilt: nearly every standing block of the previous stage is still there.
                int standing = 0, lost = 0;
                for (var e : before.entrySet()) {
                    if (!solid(e.getValue())) {
                        continue;
                    }
                    standing++;
                    if (!solid(after.get(e.getKey()))) {
                        lost++;
                    }
                }
                assertTrue(lost * 100 < standing * 3, id + " removes " + lost + " of " + standing + " standing blocks; a stage grows the fort");
                // Pave both footings and keep headroom clear for the active standard.
                for (var e : type.getAsJsonArray("sockets")) {
                    JsonArray at = e.getAsJsonObject().getAsJsonArray("localPos");
                    for (int up = 0; up <= 4; up++) {
                        String cell = (at.get(0).getAsInt() + cur.get("anchorX").getAsInt()) + "," + (at.get(1).getAsInt() + up + cur.get("anchorY").getAsInt())
                            + "," + (at.get(2).getAsInt() + cur.get("anchorZ").getAsInt());
                        if (up == 0) {
                            assertNotNull(after.get(cell), id + " has a hole in the courtyard at " + cell);
                            assertEquals("Rock_Quartzite_Cobble", after.get(cell).get("name").getAsString());
                        } else {
                            assertFalse(after.containsKey(cell), id + " writes into the standard's place at " + cell);
                        }
                    }
                }
                // Beds: the stage's count, the definition's, and every bed declared; more than the stage before.
                Set<String> beds = new HashSet<>();
                int ax = cur.get("anchorX").getAsInt(), ay = cur.get("anchorY").getAsInt(), az = cur.get("anchorZ").getAsInt();
                for (var e : after.entrySet()) {
                    if (e.getValue().get("name").getAsString().endsWith("_Bed") && !e.getValue().has("filler")) {
                        String[] xyz = e.getKey().split(",");
                        beds.add((Integer.parseInt(xyz[0]) - ax) + "," + (Integer.parseInt(xyz[1]) - ay) + "," + (Integer.parseInt(xyz[2]) - az));
                    }
                }
                assertEquals(stage.get("beds").getAsInt(), beds.size(), id + " bed count");
                assertTrue(beds.size() > keptBeds, id + " adds beds");
                JsonObject def = json(RES.resolve("Aetherhaven/Buildings/Outposts/" + id + ".json"));
                assertEquals(beds.size(), def.get("maxHomeResidents").getAsInt());
                assertTrue(def.get("notPlaceable").getAsBoolean() && !def.get("consumesPlotToken").getAsBoolean(), id + " is never offered at the bench");
                Set<String> declared = new HashSet<>();
                for (var e : def.getAsJsonArray("pois")) {
                    JsonObject row = e.getAsJsonObject();
                    if ("SLEEP".equals(row.get("interactionKind").getAsString())) {
                        declared.add(row.get("localX").getAsInt() + "," + row.get("localY").getAsInt() + "," + row.get("localZ").getAsInt());
                    }
                }
                assertEquals(beds, declared, id + " declares every bed");
                // The bill: the owner's rule from the repair.
                int stone = 0;
                for (var e : stage.getAsJsonArray("materials")) {
                    JsonObject m = e.getAsJsonObject();
                    String item = m.get("item").getAsString();
                    int count = m.get("count").getAsInt();
                    assertTrue(count > 0);
                    if (item.startsWith("Rock_") || item.equals("resource:Rock")) {
                        assertEquals("resource:Rock", item, id + " asks for any stone, not one kind");
                        stone += count;
                    }
                    assertFalse(item.startsWith("Wood_"), id + " asks for any wood, not one kind");
                }
                assertTrue(stone > 0 && stone <= 400, id + " asks for at most 400 stone");
                // The stockpile cell is known for the stage's construction.
                JsonObject production = json(RES.resolve("Aetherhaven/Outposts/outpost_production.json"));
                assertTrue(production.getAsJsonObject("stockpiles").has(id), id + " has its stockpile cell");
                prev = cur;
            }
        }
    }

    @Test
    void theOutpostHouseIsAHouseOnlyARingTakes() throws IOException {
        JsonObject def = json(RES.resolve("Aetherhaven/Buildings/Outposts/outpost_house_quartzite.json"));
        assertTrue(def.getAsJsonArray("tags").toString().contains(OutpostUpgrade.OUTPOST_HOUSE_TAG));
        assertFalse(def.has("notPlaceable") && def.get("notPlaceable").getAsBoolean());
        JsonObject prefab = json(RES.resolve("Prefabs/" + def.get("prefabPath").getAsString()));
        int beds = 0;
        for (var e : prefab.getAsJsonArray("blocks")) {
            JsonObject b = e.getAsJsonObject();
            beds += b.get("name").getAsString().endsWith("_Bed") && !b.has("filler") ? 1 : 0;
        }
        assertEquals(2, beds);
        assertEquals(beds, def.get("maxHomeResidents").getAsInt());
    }

    @Test
    void everyLineTheUpgradePagesCanShowExists() throws IOException {
        String lang = Files.readString(RES.resolve("Languages/en-US/aetherhaven_outposts.lang"));
        for (OutpostUpgrade.Refusal r : OutpostUpgrade.Refusal.values()) {
            assertTrue(lang.contains("\nupgrade.refuse." + r.name().toLowerCase(java.util.Locale.ROOT) + " = "), "missing line for " + r);
        }
        for (String k : List.of("stage.camp", "stage.hold", "stage.stronghold", "page.state.hold", "page.state.stronghold",
            "upgrade.heading", "upgrade.started", "upgrade.started_by", "upgrade.title", "upgrade.subtitle", "upgrade.done",
            "upgrade.done_blocked", "upgrade.widened", "building.heading", "building.started", "building.done", "building.handed_over",
            "building.already_queued", "building.refuse.no_outpost", "building.refuse.gold", "upgrade.page.title",
            "upgrade.page.blocks", "upgrade.page.plots.houses", "upgrade.page.plots.none", "upgrade.page.gold.count",
            "upgrade.page.gold.paid", "upgrade.page.status.ready", "upgrade.page.status.running", "upgrade.page.button.start",
            "upgrade.page.button.standard")) {
            assertTrue(lang.contains("\n" + k + " = "), "missing line " + k);
        }
        // The standard's page asks for the work headings without its own "page." prefix.
        String standard = Files.readString(Path.of("src/main/java/com/hexvane/aetherhaven/outpost/OutpostStandardPage.java"));
        assertTrue(standard.contains("OutpostClaimService.text(\"upgrade.heading\")"));
        assertTrue(standard.contains("OutpostClaimService.text(\"building.heading\")"));
        // The stage pictures the page shows.
        for (String s : List.of("Camp", "Hold", "Stronghold")) {
            assertTrue(Files.exists(Path.of("src/main/resources/Common/UI/Custom/Aetherhaven/Outposts/Stage_" + s + ".png")));
        }
    }
}
