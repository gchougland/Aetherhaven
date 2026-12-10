package com.hexvane.aetherhaven.outpost;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import com.hexvane.aetherhaven.construction.PrefabLocalOffset;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.prefab.PrefabRotation;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;
import org.joml.Vector3i;
import org.junit.jupiter.api.Test;

/** Landmarks stage 5: outpost production by accrual on game time, catch up, caps and the zone factor (design 12.3, 12.4). */
final class OutpostProductionTest {
    private static final long H = 3600L;
    private static final long DAY = OutpostProduction.DAY;
    private static final ToIntFunction<String> STACK_100 = id -> 100;
    private static final OutpostProduction.Specialty MINING = new OutpostProduction.Specialty(
        "mining", "mining", "mining", "Ore", "Ore_Iron", 0.75,
        Map.of(0, List.of(new OutpostProduction.Line("Rock_Stone_Cobble", 0.5), new OutpostProduction.Line("Ore_Copper", 0.3),
            new OutpostProduction.Line("Ore_Iron", 0.2))));

    private static OutpostProduction.Conditions online(Integer zone) {
        return new OutpostProduction.Conditions(true, zone, 2.0, 1.0, 4, STACK_100);
    }

    private static List<OutpostProduction.Resident> crew(int... skills) {
        List<OutpostProduction.Resident> out = new java.util.ArrayList<>();
        for (int i = 0; i < skills.length; i++) {
            out.add(new OutpostProduction.Resident("townsfolk:r" + i, skills[i]));
        }
        return out;
    }

    @Test void alchemistsDistillAllSixVanillaEssencesIntoTheTowerStockpile() {
        var specialty = OutpostProductionCatalog.get().specialty("essences");
        assertEquals(com.hexvane.aetherhaven.townsfolk.TownsfolkSkill.ALCHEMY, OutpostResidentsService.skillOf(specialty));
        var production = new OutpostRecord.Production();
        var conditions = online(null);
        OutpostProduction.advance(production, specialty, crew(5, 5), 7 * H, conditions);
        OutpostProduction.advance(production, specialty, List.of(), DAY + 7 * H, conditions);
        assertEquals(0, production.total());
        OutpostProduction.advance(production, specialty, crew(5, 5), 3 * DAY + 19 * H, conditions);
        assertEquals(java.util.Set.of("Ingredient_Life_Essence", "Ingredient_Water_Essence", "Ingredient_Fire_Essence",
            "Ingredient_Ice_Essence", "Ingredient_Lightning_Essence", "Ingredient_Void_Essence"), production.stock().keySet());
        assertTrue(production.stock().get("Ingredient_Life_Essence") > production.stock().get("Ingredient_Void_Essence"));
    }

    /** Goods made, whole and part. */
    private static double amount(OutpostRecord.Production p) {
        double n = p.total();
        for (double v : p.part().values()) {
            n += v;
        }
        return n;
    }

    private static OutpostRecord.Production started(long at) {
        OutpostRecord.Production p = new OutpostRecord.Production();
        OutpostProduction.choose(p, "mining", at);
        return p;
    }

    @Test
    void workHoursAreSevenToNineteenOnTheGameClock() {
        assertEquals(12 * H, OutpostProduction.workSeconds(6 * H, 20 * H));
        assertEquals(0, OutpostProduction.workSeconds(20 * H, DAY + 6 * H), "the night earns nothing");
        assertEquals(2 * H, OutpostProduction.workSeconds(18 * H, DAY + 8 * H), "an hour each side of midnight's gap");
        assertEquals(0, OutpostProduction.workSeconds(10 * H, 10 * H));
        assertEquals(0, OutpostProduction.workSeconds(10 * H, 9 * H), "a clock set back earns nothing");
        assertEquals(36 * H, OutpostProduction.workSeconds(0, 400 * DAY), "one count never takes more than three days");
    }

    @Test
    void accrualFollowsResidentsSkillAndShares() {
        OutpostRecord.Production p = started(7 * H);
        // Skill 0 makes 0.75 an hour, skill 10 makes 1.5: 2.25 an hour together, for four work hours = 9 goods,
        // of which 7 are whole so far (4.5 cobble, 2.7 copper, 1.8 iron).
        OutpostProduction.Step step = OutpostProduction.advance(p, MINING, crew(0, 10), 11 * H, online(1));
        assertEquals(7, step.made());
        assertEquals(9.0, amount(p), 1e-9);
        assertEquals(4 * H, step.workSeconds());
        assertEquals(Integer.valueOf(4), p.stock().get("Rock_Stone_Cobble"), "4.5 cobble: 4 whole, half a stone kept");
        assertEquals(0.5, p.part().get("Rock_Stone_Cobble"), 1e-9);
        assertEquals(Integer.valueOf(2), p.stock().get("Ore_Copper"));
        assertEquals(Integer.valueOf(1), p.stock().get("Ore_Iron"));
        assertEquals(11 * H, p.cursor);
    }

    @Test
    void catchUpWhenTheFootprintLoadsEqualsWatchingEveryMinute() {
        OutpostRecord.Production watched = started(5 * H);
        OutpostRecord.Production away = started(5 * H);
        long end = 2 * DAY + 15 * H;
        for (long t = 5 * H; t <= end; t += 60) {
            OutpostProduction.advance(watched, MINING, crew(3, 7), t, online(1));
        }
        // Away: counted twice only, as when the stockpile's chunk loads again after a day and a half.
        OutpostProduction.advance(away, MINING, crew(3, 7), DAY + 2 * H, online(1));
        OutpostProduction.Step catchUp = OutpostProduction.advance(away, MINING, crew(3, 7), end, online(1));
        assertTrue(catchUp.made() > 0);
        assertEquals(watched.stock(), away.stock(), "a fort nobody watches makes exactly what a watched one does");
        for (String item : watched.part().keySet()) {
            assertEquals(watched.part().get(item), away.part().get(item), 1e-6, item);
        }
        assertEquals(end, away.cursor);
    }

    @Test
    void absenceNeverBuildsAndTheCursorStillMoves() {
        OutpostRecord.Production p = started(7 * H);
        OutpostProduction.Conditions offline = new OutpostProduction.Conditions(false, 1, 2.0, 1.0, 4, STACK_100);
        OutpostProduction.Step step = OutpostProduction.advance(p, MINING, crew(5), 18 * H, offline);
        assertEquals(0, step.made());
        assertEquals(18 * H, p.cursor, "time with no member online is passed over, never owed later");
        assertEquals(0, OutpostProduction.advance(p, MINING, crew(5), 18 * H + 1, online(1)).made());
        assertEquals(0, OutpostProduction.advance(p, null, crew(5), 30 * H, online(1)).made(), "no specialty, nothing made");
        assertEquals(0, OutpostProduction.advance(p, MINING, crew(), 40 * H, online(1)).made(), "no residents, nothing made");
        assertEquals(40 * H, p.cursor);
    }

    @Test
    void theStockpileHoldsFourStacksPerResidentThenProductionPauses() {
        ToIntFunction<String> stack10 = id -> 10;
        OutpostProduction.Conditions c = new OutpostProduction.Conditions(true, 1, 2.0, 1.0, 4, stack10);
        OutpostRecord.Production p = started(7 * H);
        // One skilled resident, ten days of work counted day by day: far more than four stacks of ten.
        OutpostProduction.Step step = null;
        for (long t = DAY; t <= 10 * DAY; t += DAY) {
            step = OutpostProduction.advance(p, MINING, crew(10), t, c);
        }
        assertTrue(step.full());
        assertEquals(4, OutpostProduction.stacksUsed(p.stock(), stack10));
        assertEquals(40, p.total(), "four stacks of ten, every stack full");
        assertTrue(OutpostProduction.isFull(p, MINING, 1, c));
        assertEquals(0, OutpostProduction.advance(p, MINING, crew(10), 11 * DAY, c).made(), "a full crib pauses production");
        for (double part : p.part().values()) {
            assertTrue(part < 1.0, "nothing beyond the cap is banked");
        }
        // A second resident brings four more stacks of room.
        assertTrue(OutpostProduction.advance(p, MINING, crew(10, 10), 12 * DAY, c).made() > 0);
        assertEquals(8, OutpostProduction.capacity(2, 4));
        assertFalse(OutpostProduction.fits(Map.of("A", 10, "B", 10, "C", 10, "D", 10), "E", 4, stack10));
        assertTrue(OutpostProduction.fits(Map.of("A", 10, "B", 10, "C", 10, "D", 9), "D", 4, stack10), "a stack with room takes one more");
    }

    @Test
    void zoneFactorSlowsGoodsOutsideTheirHomeZone() {
        // Copper and iron are Zone 1 ores; the workplaces' mismatch multiplier (here 2) halves them elsewhere. Stone has
        // no home zone and is never slowed. With no zone known (no zone generator), nothing is slowed.
        assertEquals(1.0, OutpostProduction.zoneFactor("Ore_Copper", 1, 2.0), 1e-9);
        assertEquals(0.5, OutpostProduction.zoneFactor("Ore_Copper", 2, 2.0), 1e-9);
        assertEquals(1.0, OutpostProduction.zoneFactor("Rock_Stone_Cobble", 3, 2.0), 1e-9);
        assertEquals(1.0, OutpostProduction.zoneFactor("Ore_Iron", null, 2.0), 1e-9);

        OutpostRecord.Production home = started(7 * H);
        OutpostRecord.Production away = started(7 * H);
        OutpostProduction.advance(home, MINING, crew(0, 0, 0, 0), 17 * H, online(1));
        OutpostProduction.advance(away, MINING, crew(0, 0, 0, 0), 17 * H, online(2));
        // Four residents, ten hours: 30 goods at home. Copper 9 and iron 6 at home; half that in Zone 2.
        assertEquals(Integer.valueOf(15), home.stock().get("Rock_Stone_Cobble"));
        assertEquals(Integer.valueOf(15), away.stock().get("Rock_Stone_Cobble"));
        assertEquals(Integer.valueOf(9), home.stock().get("Ore_Copper"));
        assertEquals(Integer.valueOf(4), away.stock().get("Ore_Copper"));
        assertEquals(Integer.valueOf(6), home.stock().get("Ore_Iron"));
        assertEquals(Integer.valueOf(3), away.stock().get("Ore_Iron"));
    }

    @Test
    void aMatchingCharterDoublesOutput() {
        OutpostRecord.Production plain = started(7 * H);
        OutpostRecord.Production charter = started(7 * H);
        OutpostProduction.advance(plain, MINING, crew(0), 15 * H, online(1));
        OutpostProduction.advance(charter, MINING, crew(0), 15 * H,
            new OutpostProduction.Conditions(true, 1, 2.0, 2.0, 4, STACK_100));
        assertEquals(6.0, amount(plain), 1e-9);
        assertEquals(12.0, amount(charter), 1e-9);
    }

    @Test
    void changingTheSpecialtyCostsADayOfOutput() {
        OutpostRecord.Production p = new OutpostRecord.Production();
        assertTrue(OutpostProduction.choose(p, "mining", 7 * H));
        assertNull(p.idleUntil, "the first choice starts at once");
        assertFalse(OutpostProduction.choose(p, "mining", 8 * H));
        OutpostProduction.advance(p, MINING, crew(0), 9 * H, online(1));
        assertTrue(OutpostProduction.choose(p, "woodcutting", 9 * H));
        assertEquals(9 * H + DAY, p.idleUntil);
        assertEquals(0, OutpostProduction.advance(p, MINING, crew(0), DAY + 8 * H, online(1)).made(), "moving the tools: nothing");
        assertEquals(DAY + 8 * H, p.cursor);
        OutpostProduction.Step after = OutpostProduction.advance(p, MINING, crew(0), DAY + 13 * H, online(1));
        assertEquals(4 * H, after.workSeconds(), "work counts again from 9:00 the next day");
        assertNull(p.idleUntil);
    }

    @Test
    void dawnComesOnceADayAtSix() {
        OutpostRecord.Production p = new OutpostRecord.Production();
        assertFalse(OutpostProduction.dawnCame(p, 12 * H), "the first look only notes the day");
        assertFalse(OutpostProduction.dawnCame(p, 23 * H));
        assertFalse(OutpostProduction.dawnCame(p, DAY + 5 * H + 3599));
        assertTrue(OutpostProduction.dawnCame(p, DAY + 6 * H));
        assertFalse(OutpostProduction.dawnCame(p, DAY + 7 * H), "once a day");
        assertTrue(OutpostProduction.dawnCame(p, 3 * DAY + 9 * H), "a night slept through still brings one carry");
    }

    @Test
    void theCribLooksAsFullAsItIs() {
        assertEquals(OutpostProduction.Fill.EMPTY, OutpostProduction.fill(0, 16));
        assertEquals(OutpostProduction.Fill.LOW, OutpostProduction.fill(5, 16));
        assertEquals(OutpostProduction.Fill.HALF, OutpostProduction.fill(10, 16));
        assertEquals(OutpostProduction.Fill.FULL, OutpostProduction.fill(11, 16));
        // The look follows the goods, not how many kinds there are: three ores of three kinds are a sliver of room.
        double three = OutpostProduction.stacksFilled(Map.of("Ore_Iron", 1, "Ore_Copper", 1, "Rock_Stone_Cobble", 1), STACK_100);
        assertEquals(0.03, three, 1e-9);
        assertEquals(OutpostProduction.Fill.LOW, OutpostProduction.fill(three, 4));
        assertEquals(OutpostProduction.Fill.HALF, OutpostProduction.fill(OutpostProduction.stacksFilled(Map.of("Ore_Iron", 250), STACK_100), 4));
        assertEquals(OutpostProduction.Fill.FULL, OutpostProduction.fill(OutpostProduction.stacksFilled(Map.of("Ore_Iron", 400), STACK_100), 4));
        assertNull(OutpostProduction.stateFor("Ore", OutpostProduction.Fill.EMPTY));
        assertEquals("Logs_Half", OutpostProduction.stateFor("Logs", OutpostProduction.Fill.HALF));
        assertEquals("Sacks_Full", OutpostProduction.stateFor("Sacks", OutpostProduction.Fill.FULL));
    }

    @Test
    void theShippedCatalogHasEverySpecialtyAndEveryLookIsAState() throws Exception {
        OutpostProductionCatalog catalog = OutpostProductionCatalog.parse(new StringReader(
            Files.readString(Path.of("src/main/resources", OutpostProductionCatalog.RESOURCE))));
        var item = JsonParser.parseString(Files.readString(
            Path.of("src/main/resources/Server/Item/Items/Aetherhaven/Aetherhaven_Outpost_Stockpile.json"))).getAsJsonObject();
        var states = item.getAsJsonObject("BlockType").getAsJsonObject("State").getAsJsonObject("Definitions");
        for (String id : List.of("mining", "woodcutting", "farming", "essences")) {
            OutpostProduction.Specialty s = catalog.specialty(id);
            assertNotNull(s, id);
            for (OutpostProduction.Fill f : List.of(OutpostProduction.Fill.LOW, OutpostProduction.Fill.HALF, OutpostProduction.Fill.FULL)) {
                assertTrue(states.has(OutpostProduction.stateFor(s.look(), f)), id + " " + f + " has a look");
            }
            double shares = 0;
            for (OutpostProduction.Line l : s.table(0)) {
                shares += l.share();
            }
            assertEquals(1.0, shares, 1e-9, id + " shares add up to one");
        }
        assertEquals(4, catalog.stacksPerResident());
        // Every repaired outpost's plan names a specialty the catalog knows.
        for (int n = 1; n <= 4; n++) {
            var plan = JsonParser.parseString(Files.readString(
                Path.of("src/main/resources/Server/Aetherhaven/Landmarks/Quartzite_Outpost_00" + n + ".json"))).getAsJsonObject().getAsJsonObject("outpost");
            for (var sp : plan.getAsJsonArray("specialties")) {
                assertNotNull(catalog.specialty(sp.getAsString()), "outpost " + n + " specialty " + sp.getAsString());
            }
        }
    }

    /** Every line the resident page and the resident messages can show exists in English. */
    @Test
    void everyLineTheResidentPageCanShowExists() throws Exception {
        java.util.Set<String> keys = new java.util.HashSet<>();
        for (String line : Files.readAllLines(Path.of("src/main/resources/Server/Languages/en-US/aetherhaven_outposts.lang"))) {
            int eq = line.indexOf('=');
            if (eq > 0 && !line.startsWith("#")) {
                keys.add(line.substring(0, eq).trim());
            }
        }
        java.util.List<String> wanted = new java.util.ArrayList<>(List.of("stockpile.hint", "items.Aetherhaven_Outpost_Stockpile.name",
            "residents.carried", "residents.joined", "residents.left", "residents.unknown", "residents.specialty.set",
            "residents.specialty.changed", "residents.specialty.same", "residents.specialty.not_here",
            "residents.stockpile.took", "residents.stockpile.took_some", "residents.stockpile.empty",
            "residents.stockpile.no_permission", "residents.stockpile.bag_full", "residents.stockpile.not_an_outpost",
            "residentspage.specialty.note.change", "residentspage.specialty.note.settling", "residentspage.why.house_quest",
            "residentspage.stock.carry", "residentspage.stock.carry.last", "residentspage.stock.carry.no_warehouse",
            "residentspage.stock.room", "residentspage.stock.room.none"));
        for (OutpostResidentsService.Why why : OutpostResidentsService.Why.values()) {
            String w = why.name().toLowerCase(java.util.Locale.ROOT);
            wanted.add("residents.refuse." + w);
            wanted.add("residentspage.why." + w);
        }
        for (var outcome : com.hexvane.aetherhaven.town.HouseResidentAssignment.Outcome.values()) {
            if (!outcome.changed()) {
                wanted.add("residents.refuse.outcome." + outcome.name().toLowerCase(java.util.Locale.ROOT));
            }
        }
        for (String place : List.of("here", "town", "visitor", "outpost", "landmark", "away", "point")) {
            wanted.add("residentspage.posting." + place);
        }
        for (String s : List.of("mining", "woodcutting", "farming", "essences")) {
            wanted.add("residents.specialty." + s);
            wanted.add("residentspage.specialty." + s);
            wanted.add("residentspage.specialty.note.chosen." + s);
            wanted.add("residentspage.specialty.note.pick." + s);
        }
        for (String k : wanted) {
            assertTrue(keys.contains(k), "missing English line " + k);
        }
        assertTrue(Files.readString(Path.of("src/main/resources/Server/Languages/en-US/aetherhaven_outposts.lang")).contains("stockpile.hint = Press [{key}]"),
            "the stockpile's hint names its key");
    }

    /**
     * AGENTS.md: the stockpile is functional equipment of the four repaired outposts. The catalog names its cell, the
     * shipped prefab carries it exactly there, and the runtime places it with the paste's own rotation at every turn.
     */
    @Test
    void eachRepairedOutpostShipsItsStockpileWhereTheCatalogSays() throws Exception {
        OutpostProductionCatalog catalog = OutpostProductionCatalog.parse(new StringReader(
            Files.readString(Path.of("src/main/resources", OutpostProductionCatalog.RESOURCE))));
        for (int n = 1; n <= 4; n++) {
            String id = "outpost_quartzite_00" + n;
            int[] local = catalog.stockpileLocal(id);
            assertNotNull(local, id);
            var prefab = JsonParser.parseString(Files.readString(
                Path.of("src/main/resources/Server/Prefabs/Aetherhaven/Outposts/Quartzite_Outpost_00" + n + "_Repaired.prefab.json"))).getAsJsonObject();
            int ax = prefab.get("anchorX").getAsInt(), ay = prefab.get("anchorY").getAsInt(), az = prefab.get("anchorZ").getAsInt();
            int found = 0;
            for (var e : prefab.getAsJsonArray("blocks")) {
                var b = e.getAsJsonObject();
                if (OutpostResidentsService.STOCKPILE_BLOCK.equals(b.get("name").getAsString())) {
                    found++;
                    assertEquals(local[0], b.get("x").getAsInt() - ax, id);
                    assertEquals(local[1], b.get("y").getAsInt() - ay, id);
                    assertEquals(local[2], b.get("z").getAsInt() - az, id);
                }
                // The crib stands on a floor block and has air above it.
                if (b.get("x").getAsInt() - ax == local[0] && b.get("z").getAsInt() - az == local[2]
                    && b.get("y").getAsInt() - ay == local[1] + 1) {
                    assertEquals("Empty", b.get("name").getAsString(), id + " keeps the cell above the crib clear");
                }
            }
            assertEquals(1, found, id + " ships one stockpile");
            for (Rotation yaw : Rotation.values()) {
                Vector3i placed = PrefabLocalOffset.rotate(yaw, local[0], local[1], local[2]);
                Vector3i paste = new Vector3i(local[0], local[1], local[2]);
                PrefabRotation.fromRotation(yaw).rotate(paste);
                assertEquals(paste, placed, id + " at " + yaw);
            }
        }
    }
}
