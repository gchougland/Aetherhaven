package com.hexvane.aetherhaven.museum;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.StringReader;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The Museum 2 record fields (DESIGN 4.4) on saves written before them: every field is null after loading an old
 * town, and nothing may throw. Written by the B0 seams review; owner m2-plan (it owns TownMuseum and MuseumWing).
 * The town file is written by a plain {@code new GsonBuilder().create()} (TownWorldFile), so this uses the same.
 */
@Tag("curiosities")
class TownMuseumSaveTest {
    private static final Gson GSON = new GsonBuilder().create();

    /** A town museum as layout version 4 saved it: donations, paid steps, a completed wing, the build and its boxes. */
    private static final String LAYOUT_4 = """
        {"wings":{"angler":{"donated":{"Fish_Pike_Item":{"donor":"Ana","donorUuid":"7b0c1f8e-2a3d-4c5b-9e6f-0a1b2c3d4e5f","day":-12},
                                       "Fish_Trout_Rainbow_Item":{"donor":"Ana"}},
                            "paidSteps":[4,8],"completed":true},
                  "relics":{"donated":{}}},
         "interiorLayout":4,
         "interiorBounds":[[0,100,0,40,108,30],[41,100,0,60,108,15]]}
        """;

    private static void everyGetterTolerates(TownMuseum museum) {
        assertEquals("", museum.builtInteriorSignature());
        assertEquals(0, museum.stage("core_fossil"));
        assertFalse(museum.hasStage("core_fossil"));
        assertEquals(0, museum.owedCount("someone"));
        assertTrue(museum.takeOwed("someone").isEmpty());
        assertFalse(museum.wantedPaid("angler:Fish_Pike_Item"));
        assertNull(museum.wantedClaimWeek("angler:Fish_Pike_Item"), "m2-fix-give: an older save knows no claim week");
        assertNull(museum.donation("nowhere", "Nothing"));
        assertNull(museum.peekWing("nowhere"));
        for (TownMuseum.WingState wing : museum.wings().values()) {
            assertFalse(wing.paidSet("iron"));
            assertNotNull(wing.paidSteps());
            for (TownMuseum.Donation donation : wing.donated().values()) {
                assertNull(donation.stack(), "a record older than Museum 2 keeps no stack: given for good");
                assertNotNull(donation.donor());
            }
        }
        assertNotNull(museum.snapshot());
    }

    /** Hytale 0.8.2 renamed the scrap spyglass: one given under the old id still counts for the exhibit, and saves under the new id. */
    @Test
    void aDonationUnderARenamedItemMovesToTheNewId() {
        TownMuseum loaded = GSON.fromJson(
            "{\"wings\":{\"breach\":{\"donated\":{\"Tool_Spyglass_Scrap\":{\"donor\":\"Ana\"},\"Tool_Hookshot\":{\"donor\":\"Bo\"}}}}}",
            TownMuseum.class
        );
        TownMuseum.Donation spyglass = loaded.donation("breach", "Tool_Spyglass");
        assertNotNull(spyglass, "the old donation counts for the renamed exhibit");
        assertEquals("Ana", spyglass.donor());
        assertNull(loaded.donation("breach", "Tool_Spyglass_Scrap"));
        assertNotNull(loaded.donation("breach", "Tool_Hookshot"), "other donations are left alone");
        assertEquals(2, loaded.wing("breach").donated().size());
        String saved = GSON.toJson(loaded);
        assertTrue(saved.contains("\"Tool_Spyglass\"") && !saved.contains("Tool_Spyglass_Scrap"), saved);
    }

    /** m2-fix-give (D5): the week a Wanted bounty was claimed survives a save and a load, and the snapshot. */
    @Test
    void theWantedClaimWeekIsSavedAndLoaded() {
        TownMuseum museum = new TownMuseum();
        assertTrue(museum.markWantedPaid("library:Lore_Note"));
        museum.noteWantedClaim("library:Lore_Note", -102737L);
        TownMuseum loaded = GSON.fromJson(GSON.toJson(museum), TownMuseum.class);
        assertTrue(loaded.wantedPaid("library:Lore_Note"));
        assertEquals(-102737L, loaded.wantedClaimWeek("library:Lore_Note"));
        assertEquals(-102737L, loaded.snapshot().wantedClaimWeek("library:Lore_Note"));
        assertNull(loaded.wantedClaimWeek("library:Other"));
    }

    @Test
    void anEmptyRecordLoadsAndAnswersEveryGetter() {
        TownMuseum museum = GSON.fromJson("{}", TownMuseum.class);
        assertEquals(-1, museum.builtInteriorLayout());
        assertTrue(museum.builtInteriorBounds().isEmpty());
        everyGetterTolerates(museum);
        everyGetterTolerates(new TownMuseum());
    }

    @Test
    void aLayout4RecordLoadsWithEveryNewFieldNull() {
        TownMuseum museum = GSON.fromJson(LAYOUT_4, TownMuseum.class);
        assertEquals(4, museum.builtInteriorLayout());
        assertEquals(2, museum.builtInteriorBounds().size());
        everyGetterTolerates(museum);
        TownMuseum.WingState angler = museum.peekWing("angler");
        assertNotNull(angler);
        assertTrue(angler.completed());
        assertEquals(List.of(4, 8), angler.paidSteps());
        assertEquals(-12L, museum.donation("angler", "Fish_Pike_Item").day());
        assertNull(museum.donation("angler", "Fish_Trout_Rainbow_Item").day());
    }

    @Test
    void theNewFieldsAreWrittenAndReadBackAndStagesNeverGoDown() {
        TownMuseum museum = GSON.fromJson(LAYOUT_4, TownMuseum.class);
        museum.markInteriorSignature("abc");
        assertTrue(museum.raiseStage("core_fossil", 2));
        assertFalse(museum.raiseStage("core_fossil", 1), "a stage never goes down");
        assertFalse(museum.raiseStage("core_fossil", 2));
        assertTrue(museum.raiseStage("core_fossil", 3));
        assertTrue(museum.raiseStage("core_lamps", 0), "stage 0 is stored once, so the old-save high-water is set once");
        assertTrue(museum.hasStage("core_lamps"));
        museum.owe("p1", "stack-a");
        museum.owe("p1", "stack-b");
        assertTrue(museum.markWantedPaid("angler:Fish_Pike_Item"));
        assertFalse(museum.markWantedPaid("angler:Fish_Pike_Item"));
        assertTrue(museum.wing("angler").markSetPaid("river"));
        assertFalse(museum.wing("angler").markSetPaid("river"));
        museum.donation("angler", "Fish_Pike_Item").setStack("pike-stack");

        TownMuseum back = GSON.fromJson(GSON.toJson(museum), TownMuseum.class);
        assertEquals("abc", back.builtInteriorSignature());
        assertEquals(3, back.stage("core_fossil"));
        assertEquals(2, back.owedCount("p1"));
        assertTrue(back.wantedPaid("angler:Fish_Pike_Item"));
        assertTrue(back.peekWing("angler").paidSet("river"));
        assertEquals("pike-stack", back.donation("angler", "Fish_Pike_Item").stack());
        assertEquals(List.of("stack-a", "stack-b"), back.takeOwed("p1"));
        assertEquals(0, back.owedCount("p1"), "taking what is owed removes it");
    }

    @Test
    void aSnapshotIsADeepCopy() {
        TownMuseum museum = GSON.fromJson(LAYOUT_4, TownMuseum.class);
        museum.raiseStage("core_fossil", 2);
        TownMuseum copy = museum.snapshot();
        copy.raiseStage("core_fossil", 5);
        copy.wing("angler").donated().clear();
        copy.wing("bestiary");
        assertEquals(2, museum.stage("core_fossil"));
        assertEquals(2, museum.peekWing("angler").donated().size());
        assertNull(museum.peekWing("bestiary"));
        assertEquals(2, copy.builtInteriorBounds().size());
    }

    @Test
    void anOldWingFileLoadsAndAFractionStepIsCounted() {
        MuseumWing old = MuseumCatalog.parse(new StringReader("""
            {"id":"angler","order":90,"nameLangKey":"n","iconItemId":"Fish_Pike_Item",
             "exhibits":[{"itemId":"Fish_Pike_Item","hintLangKey":"h"}],
             "rewards":[{"atCount":4,"goldCoins":10},{"atCount":8,"goldCoins":20}]}
            """));
        assertNull(old.arm());
        assertEquals(MuseumWing.DEFAULT_ARM, old.armOrDefault());
        assertTrue(old.sets().isEmpty());
        MuseumWing.Exhibit pike = old.exhibit("Fish_Pike_Item");
        assertNotNull(pike);
        assertTrue(pike.alsoAccepts().isEmpty());
        assertNull(pike.fixture());
        assertEquals("h", pike.lineLangKey());
        assertEquals(4, old.rewards().get(0).paidStep(), "an old step keeps its number");
        assertTrue(old.rewards().get(0).due(4, 30));
        assertFalse(old.rewards().get(0).due(3, 30));

        MuseumWing.Reward whole = new MuseumWing.Reward(0, 0, 10, List.of(), 1.0);
        assertEquals(-1000, whole.paidStep());
        assertFalse(whole.due(29, 30));
        assertTrue(whole.due(30, 30));
        MuseumWing.Reward third = new MuseumWing.Reward(0, 5, 0, List.of(), 0.34);
        assertEquals(-340, third.paidStep());
        assertFalse(third.due(10, 30));
        assertTrue(third.due(11, 30));

        MuseumWing next = MuseumCatalog.parse(new StringReader("""
            {"schema":1,"id":"armoury","order":70,"arm":"arms","nameLangKey":"n","iconItemId":"Armor_Iron_Chest",
             "exhibits":[{"itemId":"Armor_Iron_Head","set":"iron","fixture":"figure_dais"},
                         {"itemId":"Weapon_Sword_Iron","set":"iron","fixture":"sword_hanger","alsoAccepts":["Weapon_Sword_Iron_Worn"]},
                         {"itemId":"Ingredient_Crystal_Red","fixture":"geode_cradle","pending":true}],
             "sets":[{"id":"iron","reward":{"goldCoins":10,"curatorReputation":5}}]}
            """));
        assertEquals("arms", next.armOrDefault());
        assertEquals(2, next.exhibits().size(), "a pending exhibit is never loaded");
        assertEquals(2, next.exhibitsOf("iron").size());
        assertNotNull(next.set("iron"));
        assertEquals(10, next.set("iron").reward().goldCoins());
        assertSame(next.exhibit("Weapon_Sword_Iron"), next.exhibitTaking("Weapon_Sword_Iron_Worn"));
    }
}
