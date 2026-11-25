package com.hexvane.aetherhaven.archaeology.excavation;

import static org.junit.jupiter.api.Assertions.*;

import com.hexvane.aetherhaven.archaeology.excavation.core.PitLayout;
import com.hexvane.aetherhaven.archaeology.excavation.core.PitRules;
import com.hexvane.aetherhaven.archaeology.excavation.core.PitRules.Refusal;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** A pit never opens on a plot, near the charter, on a container, on anything built or near fluid. */
@Tag("curiosities")
class PitRulesTest {
    static final PitLayout PIT = new PitLayout(64, 64, 70);

    static PitRules.Context free() {
        return new PitRules.Context(List.of(), 0, 0, List.of(), (x, z) -> 1);
    }

    static FakePitWorld ground() {
        return new FakePitWorld().ground(58, 58, 74, 74, 70);
    }

    @Test void naturalLevelGroundIsAccepted() {
        assertEquals(Refusal.OK, PitRules.check(ground(), PIT, free(), null));
    }

    @Test void plotsAndTheirMarginAreRefused() {
        var near = new PitRules.Context(List.of(new PitRules.DigBox(69, 64, 75, 70)), 0, 0, List.of(), (x, z) -> 1);
        assertEquals(Refusal.PLOT, PitRules.check(ground(), PIT, near, null), "a plot two blocks off");
        var far = new PitRules.Context(List.of(new PitRules.DigBox(70, 64, 75, 70)), 0, 0, List.of(), (x, z) -> 1);
        assertEquals(Refusal.OK, PitRules.check(ground(), PIT, far, null), "three blocks off is fine");
        var over = new PitRules.Context(List.of(new PitRules.DigBox(60, 60, 80, 80)), 0, 0, List.of(), (x, z) -> 1);
        assertEquals(Refusal.PLOT, PitRules.check(ground(), PIT, over, null));
    }

    @Test void theCharterKeepsItsDistance() {
        var charter = new PitRules.Context(List.of(), 70, 66, List.of(), (x, z) -> 1);
        assertEquals(Refusal.CHARTER, PitRules.check(ground(), PIT, charter, null));
        var farCharter = new PitRules.Context(List.of(), 73, 66, List.of(), (x, z) -> 1);
        assertEquals(Refusal.OK, PitRules.check(ground(), PIT, farCharter, null));
    }

    @Test void pitsKeepApartAndStayInTheTerritoryAndInOneChunk() {
        var other = new PitRules.Context(List.of(), 0, 0, List.of(new PitLayout(69, 64, 70)), (x, z) -> 1);
        assertEquals(Refusal.OTHER_PIT, PitRules.check(ground(), PIT, other, null));
        var outside = new PitRules.Context(List.of(), 0, 0, List.of(), (x, z) -> x < 67 ? 1 : 0);
        assertEquals(Refusal.OUTSIDE_TERRITORY, PitRules.check(ground(), PIT, outside, null));
        assertEquals(Refusal.CROSSES_CHUNK, PitRules.check(ground(), new PitLayout(62, 64, 70), free(), null));
        FakePitWorld unloaded = ground();
        unloaded.loaded = false;
        assertEquals(Refusal.NOT_LOADED, PitRules.check(unloaded, PIT, free(), null));
    }

    @Test void containersAndBlocksThatKeepDataAreNeverTouched() {
        FakePitWorld w = ground();
        w.entities.add(FakePitWorld.k(65, 68, 66));
        assertEquals(Refusal.BLOCK_ENTITY, PitRules.check(w, PIT, free(), null));
        FakePitWorld chest = ground();
        chest.blocks.put(FakePitWorld.k(66, 71, 66), "Furniture_Village_Chest");
        chest.entities.add(FakePitWorld.k(66, 71, 66));
        assertEquals(Refusal.BLOCK_ENTITY, PitRules.check(chest, PIT, free(), null));
    }

    @Test void anythingAPlayerBuiltOrShapedIsRefused() {
        for (String built : new String[] {"Rock_Stone_Brick", "Soil_Dirt_Tilled", "Rock_Stone_Cobble", "Wood_Oak_Planks", "Soil_Clay_Smooth"}) {
            FakePitWorld w = ground();
            w.blocks.put(FakePitWorld.k(66, 68, 65), built);
            assertEquals(Refusal.BUILT_BLOCK, PitRules.check(w, PIT, free(), null), built);
        }
        FakePitWorld path = ground();
        path.blocks.put(FakePitWorld.k(64, 70, 64), "Soil_Pathway");
        assertEquals(Refusal.BUILT_BLOCK, PitRules.check(path, PIT, free(), null));
        FakePitWorld cave = ground();
        cave.blocks.remove(FakePitWorld.k(65, 68, 65));
        assertEquals(Refusal.BUILT_BLOCK, PitRules.check(cave, PIT, free(), null), "a hollow under the patch");
        FakePitWorld filler = ground();
        filler.fillers.add(FakePitWorld.k(64, 69, 64));
        assertEquals(Refusal.BUILT_BLOCK, PitRules.check(filler, PIT, free(), null), "part of a bigger block");
    }

    @Test void theGroundMustBeLevelAndClearAbove() {
        FakePitWorld dip = ground();
        dip.blocks.remove(FakePitWorld.k(67, 70, 67));
        assertEquals(Refusal.NOT_LEVEL, PitRules.check(dip, PIT, free(), null));
        FakePitWorld bump = ground();
        bump.blocks.put(FakePitWorld.k(66, 71, 66), "Soil_Dirt");
        assertEquals(Refusal.NOT_CLEAR_ABOVE, PitRules.check(bump, PIT, free(), null));
        FakePitWorld tuft = ground();
        tuft.blocks.put(FakePitWorld.k(66, 71, 66), "Plant_Grass_Lush_Short");
        assertEquals(Refusal.OK, PitRules.check(tuft, PIT, free(), null), "a wild grass tuft is kept and put back");
        FakePitWorld crop = ground();
        crop.blocks.put(FakePitWorld.k(66, 71, 66), "Plant_Crop_Wheat");
        assertEquals(Refusal.NOT_CLEAR_ABOVE, PitRules.check(crop, PIT, free(), null), "crops are never dug up");
        FakePitWorld tall = ground();
        tall.blocks.put(FakePitWorld.k(66, 71, 66), "Plant_Flower_Tall_Yellow");
        tall.blocks.put(FakePitWorld.k(66, 72, 66), "Plant_Flower_Tall_Yellow");
        assertEquals(Refusal.NOT_CLEAR_ABOVE, PitRules.check(tall, PIT, free(), null), "a two-cell plant would be cut in half");
        FakePitWorld mound = ground();
        mound.blocks.put(FakePitWorld.k(65, 71, 65), "Aetherhaven_Dig_Spot");
        assertEquals(Refusal.NOT_CLEAR_ABOVE, PitRules.check(mound, PIT, free(), null));
        assertEquals(Refusal.OK, PitRules.check(mound, PIT, free(), "Aetherhaven_Dig_Spot"), "its own mound is allowed");
    }

    @Test void noFluidInOrBesideThePit() {
        FakePitWorld inside = ground();
        inside.fluids.add(FakePitWorld.k(65, 69, 65));
        assertEquals(Refusal.FLUID, PitRules.check(inside, PIT, free(), null));
        FakePitWorld beside = ground();
        beside.fluids.add(FakePitWorld.k(68, 70, 65));
        assertEquals(Refusal.FLUID, PitRules.check(beside, PIT, free(), null));
        FakePitWorld twoAway = ground();
        twoAway.fluids.add(FakePitWorld.k(69, 70, 65));
        assertEquals(Refusal.OK, PitRules.check(twoAway, PIT, free(), null));
    }

    @Test void onlyUntouchedSoilAndRockCount() {
        assertTrue(PitRules.naturalGround("Soil_Dirt"));
        assertTrue(PitRules.naturalGround("Soil_Grass"));
        assertTrue(PitRules.naturalGround("Rock_Stone"));
        assertFalse(PitRules.naturalGround("Rock_Stone_Brick_Decorative"));
        assertFalse(PitRules.naturalGround("Wood_Oak_Trunk"));
        assertFalse(PitRules.naturalGround("Aetherhaven_Strata_Loam"));
        assertFalse(PitRules.naturalGround(null));
        assertTrue(PitRules.wildPlant("Plant_Grass_Lush"));
        assertFalse(PitRules.wildPlant("Plant_Crop_Carrot"));
        assertFalse(PitRules.wildPlant("Plant_Sapling_Oak"));
    }
}
