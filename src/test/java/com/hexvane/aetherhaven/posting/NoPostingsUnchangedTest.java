package com.hexvane.aetherhaven.posting;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hexvane.aetherhaven.entity.EntityPresenceUtil.EntityPresence;
import com.hexvane.aetherhaven.town.HiredGuardRecord;
import com.hexvane.aetherhaven.town.ResidentNpcRecord;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.town.TownWorldFile;
import com.hexvane.aetherhaven.townsfolk.TownsfolkAssignmentKinds;
import com.hexvane.aetherhaven.townsfolk.TownsfolkCharacterBinding;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The rule that matters most: a town saved before postings existed, with no {@code postings} field, loads and
 * behaves exactly as it did. Nothing is removed, nothing is made, nothing is skipped, and the save does not change.
 */
@Tag("town")
class NoPostingsUnchangedTest {
    @TempDir
    Path tempDir;

    /** An {@link PostingReconciler.Env} that fails the test if the reconciler asks it for anything at all. */
    private static final class UntouchableWorld implements PostingReconciler.Env {
        private static AssertionError touched(String what) {
            return new AssertionError("the reconciler touched the world (" + what + ") for a town with no postings");
        }

        @Override public long nowMs() { throw touched("nowMs"); }
        @Override public long gameTimeMs() { throw touched("gameTimeMs"); }
        @Override public PostingReconciler.PlaceStatus place(TownRecord t, NpcPosting p, PostingPlace place, double r) { throw touched("place"); }
        @Override public EntityPresence presence(UUID u) { throw touched("presence"); }
        @Override public double[] positionOf(UUID u) { throw touched("positionOf"); }
        @Override public boolean playerWithin(double x, double y, double z, double r) { throw touched("playerWithin"); }
        @Override public List<PostingReconciler.LiveCopy> liveCopies(TownRecord t, String k) { throw touched("liveCopies"); }
        @Override public UUID currentEntityUuid(TownRecord t, String k) { throw touched("currentEntityUuid"); }
        @Override public boolean canMake(TownRecord t, String k) { throw touched("canMake"); }
        @Override public boolean isConfirmedDead(TownRecord t, UUID u) { throw touched("isConfirmedDead"); }
        @Override public UUID spawn(TownRecord t, NpcPosting p, double x, double y, double z) { throw touched("spawn"); }
        @Override public void adopt(TownRecord t, NpcPosting p, UUID u) { throw touched("adopt"); }
        @Override public void remove(TownRecord t, String k, UUID u, String reason) { throw touched("remove"); }
        @Override public void burst(TownRecord t, double x, double y, double z) { throw touched("burst"); }
        @Override public void markSuperseded(TownRecord t, UUID u) { throw touched("markSuperseded"); }
        @Override public long saveSeq(TownRecord t) { throw touched("saveSeq"); }
        @Override public boolean saveLanded(TownRecord t, long seq) { throw touched("saveLanded"); }
        @Override public void requestImmediateSave(TownRecord t) { throw touched("requestImmediateSave"); }
        @Override public void changed(TownRecord t) { throw touched("changed"); }
    }

    private final UUID elder = UUID.randomUUID();
    private final UUID townsfolk = UUID.randomUUID();
    private final UUID guard = UUID.randomUUID();

    /** A town as an older build saved it: residents, a townsfolk, a guard, a superseded UUID; no postings. */
    private TownRecord oldSave() throws Exception {
        TownRecord town = new TownRecord(UUID.randomUUID(), UUID.randomUUID(), "default", 0, 64, 0, 1, 4, 1_700_000_000_000L);
        town.setDisplayName("Oldtown");
        town.setElderEntityUuid(elder);
        town.getResidentNpcRecords().add(new ResidentNpcRecord("Aetherhaven_Elder", TownVillagerBinding.KIND_ELDER, null, elder));
        ResidentNpcRecord folk =
            new ResidentNpcRecord("Aetherhaven_Townsfolk", TownVillagerBinding.KIND_TOWNSFOLK, null, townsfolk);
        folk.setTownsfolkIdentity(new TownsfolkCharacterBinding("bob", "", TownsfolkAssignmentKinds.TOURIST, "m", List.of()));
        town.getResidentNpcRecords().add(folk);
        town.getHiredGuardRecords().add(new HiredGuardRecord("gil", guard, "guard_knight", false));

        Path file = tempDir.resolve("towns.json");
        byte[] json = TownWorldFile.toJsonBytes(List.of(town));
        assertFalse(new String(json, StandardCharsets.UTF_8).contains("posting"), "an old save has no postings field");
        TownWorldFile.writeBytesAtomic(file, json);
        return TownWorldFile.readOrEmpty(file).getTowns().get(0);
    }

    @Test
    void anOldSaveLoadsWithNoPostingsAndAnEmptyIndex() throws Exception {
        TownRecord town = oldSave();
        assertNull(town.getPostingsOrNull());
        assertNull(town.findPosting("townsfolk:bob"));

        PostingLedger ledger = new PostingLedger();
        ledger.rebuild(List.of(town));
        assertTrue(ledger.isEmpty());
        assertFalse(ledger.anyTransit());
        assertTrue(ledger.entries().isEmpty());
    }

    @Test
    void everyGuardAnswersGoAheadAsBefore() throws Exception {
        TownRecord town = oldSave();
        PostingLedger ledger = new PostingLedger();
        ledger.rebuild(List.of(town));
        UUID townId = town.getTownId();

        for (UUID npc : List.of(elder, townsfolk, guard, UUID.randomUUID())) {
            assertTrue(ledger.mayActOn(npc), "nothing is skipped");
            assertTrue(ledger.townMayActOn(npc));
            assertTrue(ledger.mayTeleportTo(npc, 12345, -6789), "teleports are not restricted");
            assertNull(ledger.entryForCanonical(npc));
            assertNull(ledger.entryForTombstone(npc));
        }
        for (String key : List.of("villager:Aetherhaven_Elder", "townsfolk:bob", "guard:gil", "townsfolk:never_heard_of")) {
            assertTrue(ledger.belongsHere(townId, key, PostingPlace.TOWN), "everyone is in town");
            assertTrue(ledger.belongsHere(key, PostingPlace.TOWN));
            assertFalse(ledger.belongsHere(townId, key, PostingPlace.outpost("x")));
            assertNull(ledger.entry(townId, key));
            assertTrue(ledger.entries(key).isEmpty());
        }
    }

    @Test
    void theChunkLoadCheckRemovesNothing() throws Exception {
        TownRecord town = oldSave();
        PostingLedger ledger = new PostingLedger();
        ledger.rebuild(List.of(town));
        UUID townId = town.getTownId();

        // Inside town, outside town, with and without a key, known and unknown UUIDs: nothing is ever removed.
        for (boolean inside : new boolean[] {true, false}) {
            assertNull(ledger.sanitize(townId, "villager:Aetherhaven_Elder", elder, 3, 3, inside));
            assertNull(ledger.sanitize(townId, "townsfolk:bob", townsfolk, 3, 3, inside));
            assertNull(ledger.sanitize(townId, "townsfolk:bob", UUID.randomUUID(), 900, 900, inside), "even a duplicate");
            assertNull(ledger.sanitize(townId, "guard:gil", guard, 3, 3, inside));
            assertNull(ledger.sanitize(townId, null, UUID.randomUUID(), 3, 3, inside));
        }
    }

    @Test
    void theReconcilerNeverTouchesTheWorld() throws Exception {
        TownRecord town = oldSave();
        UntouchableWorld world = new UntouchableWorld();

        PostingReconciler.tick(world, List.of(town));
        PostingReconciler.tick(world, List.of(town));
        assertEquals(0, PostingReconciler.endAll(world, town));
        assertFalse(PostingReconciler.end(world, town, "townsfolk:bob"));
        assertFalse(PostingReconciler.onEntityUuidReplaced(town, townsfolk, UUID.randomUUID()));
        assertEquals(PostingReconciler.AssignResult.UNCHANGED,
            PostingReconciler.assign(world, town, "townsfolk:bob", PostingPlace.TOWN, PostingDuty.RESIDENT),
            "posting an unposted NPC to town is a no-op");

        assertNull(town.getPostingsOrNull(), "no postings map was created along the way");
    }

    @Test
    void theSaveDoesNotGainAPostingsField() throws Exception {
        TownRecord town = oldSave();
        byte[] before = TownWorldFile.toJsonBytes(List.of(town));

        PostingLedger ledger = new PostingLedger();
        ledger.rebuild(List.of(town));
        PostingReconciler.tick(new UntouchableWorld(), List.of(town));
        ledger.sanitize(town.getTownId(), "townsfolk:bob", townsfolk, 3, 3, true);
        PostingReconciler.onEntityUuidReplaced(town, UUID.randomUUID(), UUID.randomUUID());

        byte[] after = TownWorldFile.toJsonBytes(List.of(town));
        assertEquals(new String(before, StandardCharsets.UTF_8), new String(after, StandardCharsets.UTF_8));
        assertFalse(new String(after, StandardCharsets.UTF_8).contains("posting"));

        Path file = tempDir.resolve("again.json");
        Files.write(file, after);
        assertNull(TownWorldFile.readOrEmpty(file).getTowns().get(0).getPostingsOrNull());
    }

    @Test
    void aLiteralSaveWithNoPostingsFieldReadsTheSame() throws Exception {
        String townId = UUID.randomUUID().toString();
        String json = "{\"towns\":[{\"townId\":\"" + townId + "\",\"worldName\":\"default\",\"charterX\":1,\"charterY\":64,"
            + "\"charterZ\":2,\"residentNpcRecords\":[]}]}";
        Path file = tempDir.resolve("literal.json");
        Files.writeString(file, json, StandardCharsets.UTF_8);
        TownRecord town = TownWorldFile.readOrEmpty(file).getTowns().get(0);

        assertNull(town.getPostingsOrNull());
        PostingLedger ledger = new PostingLedger();
        ledger.rebuild(List.of(town));
        assertTrue(ledger.isEmpty());
        PostingReconciler.tick(new UntouchableWorld(), List.of(town));
    }
}
