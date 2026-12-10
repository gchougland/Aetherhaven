package com.hexvane.aetherhaven.landmark.roster;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hexvane.aetherhaven.landmark.LandmarkBox;
import com.hexvane.aetherhaven.landmark.LandmarkState;
import com.hexvane.aetherhaven.landmark.LandmarkType;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Design 7.1 to 7.4 without a server: the roster, the mod's counts, the cleared decision and each respawn policy. */
@Tag("curiosities")
class LandmarkRosterTest {
    /** A footprint inside one chunk column (0..31), and one spanning two (0..40). */
    private static final LandmarkBox ONE_COLUMN = new LandmarkBox(2, 60, 2, 28, 80, 28);
    private static final LandmarkBox TWO_COLUMNS = new LandmarkBox(2, 60, 2, 40, 80, 28);
    private static final long DAY = RosterRules.SECONDS_PER_GAME_DAY;

    @AfterEach
    void tearDown() {
        LandmarkRosterSettings.setOverride(null, 0);
        LandmarkRosterSettings.setSource(null);
    }

    // ---- helpers ----

    private static LandmarkRoster.MarkerFact marker(UUID id, String type, double x, double z, int spawnCount, boolean stored, UUID... npcRefs) {
        return new LandmarkRoster.MarkerFact(id, type, x, 70, z, 0f, 1.5f, 0f, spawnCount, stored, false, List.of(npcRefs));
    }

    private static void survey(LandmarkRoster r, LandmarkBox bounds) {
        Set<Long> all = Set.copyOf(LandmarkRoster.columns(bounds));
        r.noteColumns(all);
        r.noteColumns(all);
    }

    private static RosterRules.Decision decide(LandmarkRoster r, LandmarkState state, LandmarkBox bounds, LandmarkRespawnPolicy p,
                                               int days, Long now, Long clearedAt, boolean inside, boolean canRecreate) {
        return RosterRules.decide(r, new RosterRules.Facts(state, r.complete(bounds), p, days, now, clearedAt, inside, canRecreate));
    }

    private static RosterRules.Decision wild(LandmarkRoster r, LandmarkBox bounds) {
        return decide(r, LandmarkState.WILD, bounds, LandmarkRespawnPolicy.NEVER, 30, 1000L, null, true, true);
    }

    /** A complete roster of two markers, each with one live guardian. */
    private static UUID[] twoGuardians(LandmarkRoster r) {
        UUID m1 = UUID.randomUUID();
        UUID m2 = UUID.randomUUID();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        r.observeMarker(marker(m1, "Skeleton_Scout", 10, 10, 1, false));
        r.observeMarker(marker(m2, "Skeleton_Fighter", 20, 20, 1, false));
        r.attachMember(m1, a);
        r.attachMember(m2, b);
        survey(r, ONE_COLUMN);
        return new UUID[] {m1, m2, a, b};
    }

    @Test
    void eachNativeTowerGuardianMustDieEvenAfterUnloadsAndSaveReloads() throws Exception {
        var catalog = com.hexvane.aetherhaven.landmark.LandmarkTestAccess.shippedCatalog();
        for (var type : catalog.all()) {
            if (!type.hasTag("mage_tower")) continue;
            var record = com.hexvane.aetherhaven.landmark.LandmarkTestAccess.record(type.id(), 14, 23, LandmarkState.WILD);
            var roster = new LandmarkRoster();
            var guardians = type.guardians();
            assertFalse(guardians.isEmpty());
            for (var g : guardians) {
                var point = new org.joml.Vector3d(14 + g.x(), 64 + g.y(), 23 + g.z());
                assertFalse(AuthoredGuardians.accepts(type, record, "Kweebec", point));
                assertFalse(AuthoredGuardians.accepts(type, record, "Eel_Moray", point));
                assertTrue(AuthoredGuardians.accepts(type, record, g.marker(), point));
                assertFalse(AuthoredGuardians.defeated(type, record, roster), "unseen guardian " + g);
                UUID key = UUID.randomUUID();
                UUID npc = UUID.randomUUID();
                roster.observeMarker(new LandmarkRoster.MarkerFact(key, g.marker(), point.x, point.y, point.z,
                    0, 0, 0, 1, true, false, List.of(npc)));
                roster.retainLoaded(Set.of());
                assertFalse(AuthoredGuardians.defeated(type, record, roster), "unloaded " + g);
                roster.recordKill(npc, key, null);
                roster.markRemoved(key);
            }
            assertTrue(AuthoredGuardians.defeated(type, record,
                LandmarkRoster.fromJson(roster.slotsJson(), roster.metaJson())), type.id());
        }
    }

    @Test
    void onlyAnExplicitlyFailedEmptyPostCanBeExcused() {
        UUID key = UUID.randomUUID();
        UUID npc = UUID.randomUUID();
        var roster = new LandmarkRoster();
        roster.observeMarker(marker(key, "Skeleton_Archmage", 10, 10, 0, false));
        var slot = roster.slot(key);
        roster.retainLoaded(Set.of());
        assertFalse(slot.isClear());
        assertFalse(roster.allClear());
        roster.observeMarker(marker(key, "Skeleton_Archmage", 10, 10, 1, true, npc));
        slot.noteValidationFailure();
        assertFalse(slot.terminallyEmpty());
        roster.observeMarker(marker(key, "Skeleton_Archmage", 10, 10, 0, false));
        assertFalse(roster.allClear(), "despawning alone cannot clear a post");
        slot.noteValidationFailure();
        roster.markRemoved(key);
        var restored = LandmarkRoster.fromJson(roster.slotsJson(), roster.metaJson());
        assertTrue(restored.slot(key).terminallyEmpty());
        assertTrue(restored.allClear());
        assertEquals(0, restored.totalKills());
        restored.observeMarker(marker(key, "Skeleton_Archmage", 10, 10, 1, false, UUID.randomUUID()));
        assertFalse(restored.slot(key).terminallyEmpty());
        assertFalse(restored.allClear());
    }

    // ---- 7.4 cases ----

    @Test
    void killOneOfTwoAndLeaveStaysWildAndARespawnJoinsTheSlot() {
        LandmarkRoster r = new LandmarkRoster();
        UUID[] g = twoGuardians(r);
        assertTrue(r.recordKill(g[2], g[0], UUID.randomUUID()));
        r.observeMarker(marker(g[0], "Skeleton_Scout", 10, 10, 0, false));
        assertFalse(wild(r, ONE_COLUMN).markCleared());
        // The vanilla marker refills on its own timer: the new UUID joins spawned and the slot is guarded again.
        UUID again = UUID.randomUUID();
        r.observeMarker(marker(g[0], "Skeleton_Scout", 10, 10, 1, false, again));
        assertTrue(r.slot(g[0]).hasSpawned(again));
        assertFalse(r.slot(g[0]).isClear());
        assertEquals(1, r.totalKills());
    }

    @Test
    void aGuardianStoredByDeactivationIsNotDead() {
        LandmarkRoster r = new LandmarkRoster();
        UUID[] g = twoGuardians(r);
        r.recordKill(g[2], g[0], null);
        r.observeMarker(marker(g[0], "Skeleton_Scout", 10, 10, 0, false));
        // The second walks off into its marker's storage: spawn count stays 1 and the flock holds it.
        r.observeMarker(marker(g[1], "Skeleton_Fighter", 20, 20, 1, true));
        assertTrue(r.slot(g[1]).holding());
        assertFalse(wild(r, ONE_COLUMN).markCleared());
        assertEquals(0, r.slot(g[1]).gone().size(), "a stored NPC is not counted as gone");
    }

    @Test
    void anyDeathCountsFallDamageOrAnotherMob() {
        LandmarkRoster r = new LandmarkRoster();
        UUID[] g = twoGuardians(r);
        assertTrue(r.recordKill(g[2], g[0], null));
        assertTrue(r.recordKill(g[3], g[1], null));
        r.observeMarker(marker(g[0], "Skeleton_Scout", 10, 10, 0, false));
        r.observeMarker(marker(g[1], "Skeleton_Fighter", 20, 20, 0, false));
        assertTrue(wild(r, ONE_COLUMN).markCleared());
        assertNull(r.lastKiller(), "no player dealt the blows");
    }

    @Test
    void anUnloadedSecondColumnKeepsItWildUntilSeen() {
        LandmarkRoster r = new LandmarkRoster();
        UUID m1 = UUID.randomUUID();
        UUID a = UUID.randomUUID();
        r.observeMarker(marker(m1, "Skeleton_Scout", 10, 10, 1, false));
        r.attachMember(m1, a);
        Set<Long> firstOnly = Set.of(LandmarkRoster.column(0, 0));
        r.noteColumns(firstOnly);
        r.noteColumns(firstOnly);
        r.recordKill(a, m1, null);
        r.observeMarker(marker(m1, "Skeleton_Scout", 10, 10, 0, false));
        assertFalse(r.complete(TWO_COLUMNS));
        assertFalse(wild(r, TWO_COLUMNS).markCleared(), "the slot in the second column has not been seen");
        // Late and partial: the second column loads, and it holds a marker that has not spawned yet.
        UUID m2 = UUID.randomUUID();
        r.observeMarker(marker(m2, "Skeleton_Fighter", 36, 10, 0, false));
        survey(r, TWO_COLUMNS);
        assertTrue(r.complete(TWO_COLUMNS));
        assertFalse(wild(r, TWO_COLUMNS).markCleared(), "a slot that never spawned holds a guardian to come");
        UUID b = UUID.randomUUID();
        r.observeMarker(marker(m2, "Skeleton_Fighter", 36, 10, 1, false, b));
        r.recordKill(b, m2, null);
        r.observeMarker(marker(m2, "Skeleton_Fighter", 36, 10, 0, false));
        assertTrue(wild(r, TWO_COLUMNS).markCleared());
    }

    @Test
    void aColumnSeenOnOnePassOnlyIsNotScanned() {
        LandmarkRoster r = new LandmarkRoster();
        Set<Long> all = Set.copyOf(LandmarkRoster.columns(ONE_COLUMN));
        r.noteColumns(all);
        assertFalse(r.complete(ONE_COLUMN));
        r.noteColumns(Set.of());
        r.noteColumns(all);
        assertFalse(r.complete(ONE_COLUMN));
        r.noteColumns(all);
        assertTrue(r.complete(ONE_COLUMN));
    }

    @Test
    void twoPlayersShareOneStateAndTheClearIsDecidedOnce() {
        LandmarkRoster r = new LandmarkRoster();
        UUID[] g = twoGuardians(r);
        UUID p1 = UUID.randomUUID();
        UUID p2 = UUID.randomUUID();
        r.recordKill(g[2], g[0], p1);
        r.recordKill(g[3], g[1], p2);
        assertFalse(r.recordKill(g[3], g[1], p1), "one death is counted once");
        r.observeMarker(marker(g[0], "Skeleton_Scout", 10, 10, 0, false));
        r.observeMarker(marker(g[1], "Skeleton_Fighter", 20, 20, 0, false));
        assertTrue(wild(r, ONE_COLUMN).markCleared());
        assertEquals(p2, r.lastKiller());
        // Once the record is CLEARED the decision never asks to clear again.
        RosterRules.Decision after = decide(r, LandmarkState.CLEARED, ONE_COLUMN, LandmarkRespawnPolicy.NEVER, 30, 1000L, 1000L, true, true);
        assertFalse(after.markCleared());
    }

    @Test
    void anAmbientMobIsNeverPartOfTheRoster() {
        LandmarkRoster r = new LandmarkRoster();
        twoGuardians(r);
        UUID ambient = UUID.randomUUID();
        assertFalse(r.recordKill(ambient, null, null));
        assertFalse(r.recordKill(ambient, UUID.randomUUID(), null), "a marker outside the roster");
        assertFalse(r.recordLeave(ambient));
        assertEquals(0, r.totalKills());
        assertEquals(2, r.slots().size());
    }

    @Test
    void anAdminClearRemovesTheMarkersUnderNeverEvenWithGuardiansAlive() {
        LandmarkRoster r = new LandmarkRoster();
        twoGuardians(r);
        RosterRules.Decision d = decide(r, LandmarkState.CLEARED, ONE_COLUMN, LandmarkRespawnPolicy.NEVER, 30, 1000L, 1000L, false, true);
        assertTrue(d.removeMarkers());
        assertFalse(d.backToWild());
        assertFalse(d.recreate());
    }

    @Test
    void theRosterSurvivesSavingAsAfterTheModIsRemovedAndReAdded() {
        LandmarkRoster r = new LandmarkRoster();
        UUID[] g = twoGuardians(r);
        r.recordKill(g[2], g[0], null);
        r.markRemoved(g[1]);
        r.setClearedSeenAt(5L);
        LandmarkRoster back = LandmarkRoster.fromJson(r.slotsJson(), r.metaJson());
        assertEquals(r.slotsJson(), back.slotsJson());
        assertEquals(r.metaJson(), back.metaJson());
        assertTrue(back.complete(ONE_COLUMN));
        assertTrue(back.slot(g[0]).killed().contains(g[2]));
        assertTrue(back.slot(g[1]).removed());
        assertEquals(1.5f, back.slot(g[0]).yaw());
    }

    @Test
    void brokenRowsAreSkipped() {
        com.google.gson.JsonArray rows = new com.google.gson.JsonArray();
        rows.add("nonsense");
        com.google.gson.JsonObject noKey = new com.google.gson.JsonObject();
        noKey.addProperty("marker", "Skeleton_Scout");
        rows.add(noKey);
        LandmarkRoster r = new LandmarkRoster();
        twoGuardians(r);
        rows.addAll(r.slotsJson());
        assertEquals(2, LandmarkRoster.fromJson(rows, null).slots().size());
        assertEquals(0, LandmarkRoster.fromJson(null, null).slots().size());
    }

    // ---- roster building ----

    @Test
    void stackedMarkersAtOneSpotAreSeparateSlots() {
        LandmarkRoster r = new LandmarkRoster();
        UUID[] markers = {UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()};
        UUID[] npcs = {UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()};
        for (int i = 0; i < 3; i++) {
            r.observeMarker(marker(markers[i], "Goblin_Lobber", 12.2, 9.3, 1, false, npcs[i]));
        }
        survey(r, ONE_COLUMN);
        assertEquals(3, r.slots().size());
        r.recordKill(npcs[0], markers[0], null);
        r.recordKill(npcs[1], markers[1], null);
        r.observeMarker(marker(markers[0], "Goblin_Lobber", 12.2, 9.3, 0, false));
        r.observeMarker(marker(markers[1], "Goblin_Lobber", 12.2, 9.3, 0, false));
        assertFalse(wild(r, ONE_COLUMN).markCleared(), "the third goblin on the same spot still stands");
        r.recordKill(npcs[2], markers[2], null);
        r.observeMarker(marker(markers[2], "Goblin_Lobber", 12.2, 9.3, 0, false));
        assertTrue(wild(r, ONE_COLUMN).markCleared());
    }

    @Test
    void aMarkerBackWithANewUuidAfterARestartKeepsItsSlot() {
        LandmarkRoster r = new LandmarkRoster();
        UUID m = UUID.randomUUID();
        UUID oldNpc = UUID.randomUUID();
        r.observeMarkers(List.of(marker(m, "Skeleton_Scout", 10, 10, 1, false, oldNpc)));
        survey(r, ONE_COLUMN);
        // Next boot: the server hands the same world generated marker a new UUID, and its guardian too.
        UUID again = UUID.randomUUID();
        UUID newNpc = UUID.randomUUID();
        assertTrue(r.observeMarkers(List.of(marker(again, "Skeleton_Scout", 10.2, 10, 1, false, newNpc))));
        assertEquals(1, r.slots().size(), "the same post, not a new one");
        RosterSlot s = r.slot(again);
        assertEquals(List.of(m), s.formerKeys());
        assertTrue(s.gone().contains(oldNpc), "the old instance's guardian no longer exists");
        assertTrue(s.hasSpawned(newNpc));
        assertEquals(1, r.takeAdoptions().size());
        r.recordKill(newNpc, again, null);
        r.observeMarkers(List.of(marker(again, "Skeleton_Scout", 10.2, 10, 0, false)));
        assertTrue(wild(r, ONE_COLUMN).markCleared());
    }

    @Test
    void stackedMarkersLoadedTogetherAreNeverMergedButAReturningOneIs() {
        LandmarkRoster r = new LandmarkRoster();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        r.observeMarkers(List.of(marker(a, "Goblin_Thief", 5, 5, 1, false), marker(b, "Goblin_Thief", 5, 5, 1, false)));
        assertEquals(2, r.slots().size());
        UUID c = UUID.randomUUID();
        // a and b are both loaded in this pass: c is a third goblin on the spot.
        r.observeMarkers(List.of(marker(a, "Goblin_Thief", 5, 5, 1, false), marker(b, "Goblin_Thief", 5, 5, 1, false),
            marker(c, "Goblin_Thief", 5, 5, 1, false)));
        assertEquals(3, r.slots().size());
        // After a restart all three come back with new UUIDs: each takes one old slot.
        r.observeMarkers(List.of(marker(UUID.randomUUID(), "Goblin_Thief", 5, 5, 1, false),
            marker(UUID.randomUUID(), "Goblin_Thief", 5, 5, 1, false), marker(UUID.randomUUID(), "Goblin_Thief", 5, 5, 1, false)));
        assertEquals(3, r.slots().size());
        // A different marker type at the spot is a different post.
        r.observeMarkers(List.of(marker(UUID.randomUUID(), "Goblin_Lobber", 5, 5, 1, false)));
        assertEquals(4, r.slots().size());
    }

    @Test
    void aRemovedMarkerThatReturnsAfterARestartIsAdoptedAndRemovedAgain() {
        LandmarkRoster r = new LandmarkRoster();
        UUID[] g = twoGuardians(r);
        r.recordKill(g[2], g[0], null);
        r.recordKill(g[3], g[1], null);
        r.markRemoved(g[0]);
        r.markRemoved(g[1]);
        UUID back = UUID.randomUUID();
        r.observeMarkers(List.of(marker(back, "Skeleton_Scout", 10, 10, 0, false)));
        assertEquals(2, r.slots().size());
        assertFalse(r.slot(back).removed());
        assertTrue(r.slot(back).killed().contains(g[2]), "the kill count stays");
        assertTrue(decide(r, LandmarkState.CLEARED, ONE_COLUMN, LandmarkRespawnPolicy.NEVER, 30, 1L, 1L, false, true).removeMarkers());
    }

    @Test
    void manualTriggerMarkersAreNeverInARoster() {
        LandmarkRoster r = new LandmarkRoster();
        assertFalse(r.observeMarker(new LandmarkRoster.MarkerFact(UUID.randomUUID(), "Skeleton_Knight_Manual", 1, 2, 3, 0, 0, 0, 0, false, true, List.of())));
        assertTrue(r.slots().isEmpty());
    }

    @Test
    void anEmptyRosterNeverClearsEvenWhenComplete() {
        LandmarkRoster r = new LandmarkRoster();
        survey(r, ONE_COLUMN);
        assertTrue(r.complete(ONE_COLUMN));
        assertFalse(wild(r, ONE_COLUMN).markCleared());
    }

    @Test
    void aRuinKilledBeforeTheModSawItWaitsForItsGuardiansToReturn() {
        LandmarkRoster r = new LandmarkRoster();
        UUID m = UUID.randomUUID();
        // Spawn count 0, nothing stored, nothing alive: the guardian died before the mod was there.
        r.observeMarker(marker(m, "Skeleton_Scout", 10, 10, 0, false));
        survey(r, ONE_COLUMN);
        assertFalse(r.slot(m).spawnedOnce());
        assertFalse(wild(r, ONE_COLUMN).markCleared(), "it counts as not yet spawned");
        UUID back = UUID.randomUUID();
        r.observeMarker(marker(m, "Skeleton_Scout", 10, 10, 1, false, back));
        r.recordKill(back, m, null);
        r.observeMarker(marker(m, "Skeleton_Scout", 10, 10, 0, false));
        assertTrue(wild(r, ONE_COLUMN).markCleared());
    }

    @Test
    void aLiveGuardianTheModHasNotTaggedYetBlocksTheClear() {
        LandmarkRoster r = new LandmarkRoster();
        UUID m = UUID.randomUUID();
        r.observeMarker(marker(m, "Skeleton_Scout", 10, 10, 1, false));
        survey(r, ONE_COLUMN);
        assertTrue(r.slot(m).spawnedOnce());
        assertTrue(r.slot(m).spawned().isEmpty());
        assertFalse(wild(r, ONE_COLUMN).markCleared(), "spawn count 1 means someone is alive");
    }

    @Test
    void aDespawnIsNotAKillAndADeathLaterStillCounts() {
        LandmarkRoster r = new LandmarkRoster();
        UUID[] g = twoGuardians(r);
        assertTrue(r.recordLeave(g[2]));
        r.recordLeave(g[3]);
        r.observeMarker(marker(g[0], "Skeleton_Scout", 10, 10, 0, false));
        r.observeMarker(marker(g[1], "Skeleton_Fighter", 20, 20, 0, false));
        assertFalse(wild(r, ONE_COLUMN).markCleared(), "nobody was killed: the place was not cleared");
        // The death report arrives after the marker already showed nobody (task order): it becomes a kill.
        assertTrue(r.recordKill(g[2], g[0], null));
        assertTrue(r.slot(g[0]).gone().isEmpty());
        assertTrue(wild(r, ONE_COLUMN).markCleared());
    }

    @Test
    void aDeathMissedWhileNotListeningIsAccountedForByTheMarker() {
        LandmarkRoster r = new LandmarkRoster();
        UUID[] g = twoGuardians(r);
        r.recordKill(g[2], g[0], null);
        // g[3] died while the server was starting: the marker shows nobody, so it is no longer waited for.
        r.observeMarker(marker(g[0], "Skeleton_Scout", 10, 10, 0, false));
        r.observeMarker(marker(g[1], "Skeleton_Fighter", 20, 20, 0, false));
        assertTrue(r.slot(g[1]).gone().contains(g[3]));
        assertTrue(wild(r, ONE_COLUMN).markCleared());
    }

    @Test
    void npcReferencesOfAMarkerFillALateRoster() {
        LandmarkRoster r = new LandmarkRoster();
        UUID m = UUID.randomUUID();
        UUID a = UUID.randomUUID();
        r.observeMarker(marker(m, "Skeleton_Scout", 10, 10, 1, false, a));
        assertTrue(r.slot(m).hasSpawned(a));
        assertTrue(r.attachMember(m, UUID.randomUUID()));
        assertFalse(r.attachMember(UUID.randomUUID(), UUID.randomUUID()), "a marker outside the roster");
    }

    // ---- 7.3 policies ----

    @Test
    void neverRemovesTheMarkersAndStaysCleared() {
        LandmarkRoster r = new LandmarkRoster();
        UUID[] g = twoGuardians(r);
        RosterRules.Decision d = decide(r, LandmarkState.CLEARED, ONE_COLUMN, LandmarkRespawnPolicy.NEVER, 30, 1000L, 1000L, false, true);
        assertTrue(d.removeMarkers());
        r.markRemoved(g[0]);
        r.markRemoved(g[1]);
        RosterRules.Decision later = decide(r, LandmarkState.CLEARED, ONE_COLUMN, LandmarkRespawnPolicy.NEVER, 30, 1000L + 400 * DAY, 1000L, false, true);
        assertFalse(later.removeMarkers());
        assertFalse(later.recreate());
        assertFalse(later.backToWild());
    }

    @Test
    void aMarkerThatTurnsUpAfterItsRemovalStandsAgainAndIsRemovedAgain() {
        LandmarkRoster r = new LandmarkRoster();
        UUID[] g = twoGuardians(r);
        r.markRemoved(g[0]);
        r.markRemoved(g[1]);
        // A restart came before the removal was saved to the chunk: the marker loads again.
        r.observeMarker(marker(g[0], "Skeleton_Scout", 10, 10, 0, false));
        assertFalse(r.slot(g[0]).removed());
        assertTrue(decide(r, LandmarkState.CLEARED, ONE_COLUMN, LandmarkRespawnPolicy.NEVER, 30, 1L, 1L, false, true).removeMarkers());
    }

    @Test
    void afterGameDaysRefillsAfterTheDaysWithNobodyInside() {
        LandmarkRoster r = new LandmarkRoster();
        UUID[] g = twoGuardians(r);
        long cleared = 10 * DAY;
        RosterRules.Decision d = decide(r, LandmarkState.CLEARED, ONE_COLUMN, LandmarkRespawnPolicy.AFTER_GAME_DAYS, 30, cleared, cleared, true, true);
        assertTrue(d.removeMarkers());
        r.markRemoved(g[0]);
        r.markRemoved(g[1]);
        // 29 days on: not yet.
        assertFalse(decide(r, LandmarkState.CLEARED, ONE_COLUMN, LandmarkRespawnPolicy.AFTER_GAME_DAYS, 30, cleared + 29 * DAY, cleared, false, true).recreate());
        // 30 days on, but the area is not loaded with a player near: wait.
        assertFalse(decide(r, LandmarkState.CLEARED, ONE_COLUMN, LandmarkRespawnPolicy.AFTER_GAME_DAYS, 30, cleared + 30 * DAY, cleared, false, false).recreate());
        RosterRules.Decision due = decide(r, LandmarkState.CLEARED, ONE_COLUMN, LandmarkRespawnPolicy.AFTER_GAME_DAYS, 30, cleared + 30 * DAY, cleared, false, true);
        assertTrue(due.recreate());
        assertFalse(due.removeMarkers());
    }

    @Test
    void enteringBeforeTheTimerRunsOutRestartsIt() {
        LandmarkRoster r = new LandmarkRoster();
        UUID[] g = twoGuardians(r);
        r.markRemoved(g[0]);
        r.markRemoved(g[1]);
        long cleared = 0;
        decide(r, LandmarkState.CLEARED, ONE_COLUMN, LandmarkRespawnPolicy.AFTER_GAME_DAYS, 30, 20 * DAY, cleared, true, true);
        assertEquals(20 * DAY, r.lastInsideAt());
        assertFalse(decide(r, LandmarkState.CLEARED, ONE_COLUMN, LandmarkRespawnPolicy.AFTER_GAME_DAYS, 30, 31 * DAY, cleared, false, true).recreate());
        assertTrue(decide(r, LandmarkState.CLEARED, ONE_COLUMN, LandmarkRespawnPolicy.AFTER_GAME_DAYS, 30, 50 * DAY, cleared, false, true).recreate());
        assertEquals(50 * DAY, RosterRules.respawnDueAt(r, cleared, 30));
        // Standing inside on the due day does not refill under the player's feet.
        assertFalse(decide(r, LandmarkState.CLEARED, ONE_COLUMN, LandmarkRespawnPolicy.AFTER_GAME_DAYS, 30, 80 * DAY, cleared, true, true).recreate());
    }

    @Test
    void anAdminClearWithoutAClockTimeUsesTheTimeTheRosterFirstSawIt() {
        LandmarkRoster r = new LandmarkRoster();
        UUID[] g = twoGuardians(r);
        r.markRemoved(g[0]);
        r.markRemoved(g[1]);
        decide(r, LandmarkState.CLEARED, ONE_COLUMN, LandmarkRespawnPolicy.AFTER_GAME_DAYS, 2, 7 * DAY, null, false, true);
        assertEquals(7 * DAY, r.clearedSeenAt());
        assertFalse(decide(r, LandmarkState.CLEARED, ONE_COLUMN, LandmarkRespawnPolicy.AFTER_GAME_DAYS, 2, 8 * DAY, null, false, true).recreate());
        assertTrue(decide(r, LandmarkState.CLEARED, ONE_COLUMN, LandmarkRespawnPolicy.AFTER_GAME_DAYS, 2, 9 * DAY, null, false, true).recreate());
    }

    @Test
    void aRecreatedMarkerGetsItsNewKeyAndANewCycleCanClearAgain() {
        LandmarkRoster r = new LandmarkRoster();
        UUID[] g = twoGuardians(r);
        r.recordKill(g[2], g[0], null);
        r.recordKill(g[3], g[1], null);
        r.markRemoved(g[0]);
        r.markRemoved(g[1]);
        UUID n0 = UUID.randomUUID();
        UUID n1 = UUID.randomUUID();
        assertTrue(r.rewriteKey(g[0], n0));
        assertTrue(r.rewriteKey(g[1], n1));
        r.resetCycle(false);
        assertNull(r.slot(g[0]));
        assertEquals(List.of(g[0]), r.slot(n0).formerKeys());
        assertFalse(r.slot(n0).removed());
        assertTrue(r.slot(n0).spawned().isEmpty());
        assertEquals(2, r.totalKills(), "lifetime kills survive a refill");
        assertEquals(1, r.cycle());
        assertFalse(wild(r, ONE_COLUMN).markCleared(), "the new markers have not spawned yet");
        // The old marker's UUID is gone from the world; its NPCs no longer match anything.
        assertFalse(r.attachMember(g[0], UUID.randomUUID()));
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        r.observeMarker(marker(n0, "Skeleton_Scout", 10, 10, 1, false, a));
        r.observeMarker(marker(n1, "Skeleton_Fighter", 20, 20, 1, false, b));
        r.recordKill(a, n0, null);
        r.recordKill(b, n1, null);
        r.observeMarker(marker(n0, "Skeleton_Scout", 10, 10, 0, false));
        r.observeMarker(marker(n1, "Skeleton_Fighter", 20, 20, 0, false));
        assertTrue(wild(r, ONE_COLUMN).markCleared());
    }

    @Test
    void alwaysLeavesTheMarkersAndGoesWildOnTheFirstNewSpawn() {
        LandmarkRoster r = new LandmarkRoster();
        UUID[] g = twoGuardians(r);
        r.recordKill(g[2], g[0], null);
        r.recordKill(g[3], g[1], null);
        r.observeMarker(marker(g[0], "Skeleton_Scout", 10, 10, 0, false));
        r.observeMarker(marker(g[1], "Skeleton_Fighter", 20, 20, 0, false));
        RosterRules.Decision first = decide(r, LandmarkState.CLEARED, ONE_COLUMN, LandmarkRespawnPolicy.ALWAYS, 30, 100L, 100L, false, true);
        assertFalse(first.removeMarkers());
        assertFalse(first.backToWild());
        UUID fresh = UUID.randomUUID();
        r.observeMarker(marker(g[0], "Skeleton_Scout", 10, 10, 1, false));
        assertTrue(r.attachMember(g[0], fresh));
        RosterRules.Decision refill = decide(r, LandmarkState.CLEARED, ONE_COLUMN, LandmarkRespawnPolicy.ALWAYS, 30, 200L, 100L, false, true);
        assertTrue(refill.backToWild());
        r.resetCycle(true);
        assertTrue(r.slot(g[0]).hasSpawned(fresh), "the new guardian is this cycle's");
        assertFalse(r.refillSeen());
        assertFalse(wild(r, ONE_COLUMN).markCleared());
    }

    @Test
    void alwaysDoesNotRefillAnAdminClearOnGuardiansThatWereAlreadyThere() {
        LandmarkRoster r = new LandmarkRoster();
        twoGuardians(r);
        decide(r, LandmarkState.CLEARED, ONE_COLUMN, LandmarkRespawnPolicy.ALWAYS, 30, 100L, 100L, false, true);
        assertFalse(decide(r, LandmarkState.CLEARED, ONE_COLUMN, LandmarkRespawnPolicy.ALWAYS, 30, 101L, 100L, false, true).backToWild());
    }

    @Test
    void claimedLandmarksNeverRefillWhateverTheSetting() {
        LandmarkRoster r = new LandmarkRoster();
        UUID[] g = twoGuardians(r);
        for (LandmarkRespawnPolicy p : LandmarkRespawnPolicy.values()) {
            RosterRules.Decision d = decide(r, LandmarkState.CLAIMED, ONE_COLUMN, p, 1, 1000 * DAY, 0L, false, true);
            assertTrue(d.removeMarkers());
            assertFalse(d.recreate());
            assertFalse(d.backToWild());
        }
        r.markRemoved(g[0]);
        r.markRemoved(g[1]);
        assertFalse(decide(r, LandmarkState.CLAIMED, ONE_COLUMN, LandmarkRespawnPolicy.AFTER_GAME_DAYS, 1, 1000 * DAY, 0L, false, true).recreate());
    }

    // ---- settings ----

    @Test
    void policyNamesParse() {
        assertEquals(LandmarkRespawnPolicy.NEVER, LandmarkRespawnPolicy.parse("never"));
        assertEquals(LandmarkRespawnPolicy.AFTER_GAME_DAYS, LandmarkRespawnPolicy.parse("AfterGameDays"));
        assertEquals(LandmarkRespawnPolicy.AFTER_GAME_DAYS, LandmarkRespawnPolicy.parse("AFTER_GAME_DAYS"));
        assertEquals(LandmarkRespawnPolicy.ALWAYS, LandmarkRespawnPolicy.parse(" Always "));
        assertNull(LandmarkRespawnPolicy.parse("sometimes"));
        assertNull(LandmarkRespawnPolicy.parse(null));
    }

    @Test
    void settingsDefaultToNeverAnd30DaysAndHonourTheSourceTheOverrideAndTheType() {
        assertEquals(LandmarkRespawnPolicy.NEVER, LandmarkRosterSettings.serverPolicy());
        assertEquals(30, LandmarkRosterSettings.respawnDays());
        LandmarkRosterSettings.setSource(new LandmarkRosterSettings.Source() {
            @Override
            public String respawnPolicy() {
                return "AfterGameDays";
            }

            @Override
            public int respawnDays() {
                return 0;
            }
        });
        assertEquals(LandmarkRespawnPolicy.AFTER_GAME_DAYS, LandmarkRosterSettings.serverPolicy());
        assertEquals(30, LandmarkRosterSettings.respawnDays(), "a day count below 1 means the default");
        LandmarkRosterSettings.setOverride(LandmarkRespawnPolicy.ALWAYS, 2);
        assertEquals(LandmarkRespawnPolicy.ALWAYS, LandmarkRosterSettings.serverPolicy());
        assertEquals(2, LandmarkRosterSettings.respawnDays());
        assertEquals(LandmarkRespawnPolicy.NEVER, LandmarkRosterSettings.policyFor(type("Never")));
        assertEquals(LandmarkRespawnPolicy.ALWAYS, LandmarkRosterSettings.policyFor(type(null)));
        assertEquals(LandmarkRespawnPolicy.ALWAYS, LandmarkRosterSettings.policyFor(type("unknown words")));
        LandmarkRosterSettings.setOverride(null, 0);
        assertNotEquals(LandmarkRespawnPolicy.ALWAYS, LandmarkRosterSettings.serverPolicy());
    }

    private static LandmarkType type(String respawn) {
        LandmarkBox box = new LandmarkBox(-1, 0, -1, 1, 1, 1);
        return new LandmarkType("aetherhaven:test", "k", null, Set.of(), null, null, List.of(), List.of(), box, box, null,
            true, respawn, null, false, null, false, "test");
    }

    @Test
    void columnsCoverTheBoxAcrossNegativeCoordinates() {
        List<Long> cols = LandmarkRoster.columns(new LandmarkBox(-40, 0, -1, 5, 1, 1));
        assertEquals(6, cols.size());
        assertTrue(cols.contains(LandmarkRoster.column(-2, -1)));
        assertTrue(cols.contains(LandmarkRoster.column(0, 0)));
        assertEquals(-2, LandmarkRoster.columnX(LandmarkRoster.column(-2, -1)));
        assertEquals(-1, LandmarkRoster.columnZ(LandmarkRoster.column(-2, -1)));
    }
}
