package com.hexvane.aetherhaven.posting;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hexvane.aetherhaven.town.ResidentNpcRecord;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.townsfolk.TownsfolkAssignmentKinds;
import com.hexvane.aetherhaven.townsfolk.TownsfolkCharacterBinding;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Every system in the table of design 11.3 asks one of these questions before it moves, respawns or removes an
 * NPC. Each test names the rows it stands for and shows the answer that makes the system leave a posted NPC alone,
 * and the answer that lets it carry on exactly as before for one that is not posted.
 *
 * <p>The systems themselves need a running store and cannot be built here, so what is tested is the question each
 * guard calls, with the same arguments. {@link #everySystemInTheTableAsksThePosting()} checks the call is there.
 */
@Tag("town")
class PostingGuardsTest {
    private static final PostingPlace FAR = PostingPlace.point(1000, 64, 1000);

    private TownRecord town;
    private UUID townId;
    private PostingLedger ledger;

    /** Posted away and settled there. */
    private final UUID bobAway = UUID.randomUUID();
    private final UUID bobOld = UUID.randomUUID();
    /** A guard away on an expedition: no entity anywhere. */
    private final UUID gilOld = UUID.randomUUID();
    /** On the way back to town: tombstoned at the far place, not arrived yet. */
    private final UUID tiaOld = UUID.randomUUID();
    /** Came back and settled: the posting only keeps her tombstones. */
    private final UUID nedOld = UUID.randomUUID();
    private final UUID nedNow = UUID.randomUUID();
    /** Never posted. */
    private final UUID unposted = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        town = new TownRecord(UUID.randomUUID(), UUID.randomUUID(), "default", 0, 64, 0, 1, 4, 1_700_000_000_000L);
        townId = town.getTownId();

        NpcPosting bob = new NpcPosting("townsfolk:bob", FAR, PostingDuty.RESIDENT, 1L);
        bob.setEntityUuid(bobAway);
        bob.addTombstone(bobOld);
        NpcPosting gil = new NpcPosting("guard:gil", PostingPlace.away("expedition"), PostingDuty.EXPEDITION, 1L);
        gil.addTombstone(gilOld);
        NpcPosting tia = new NpcPosting("townsfolk:tia", PostingPlace.TOWN, PostingDuty.RESIDENT, 1L);
        tia.addTombstone(tiaOld);
        tia.setTransit(new NpcPosting.Transit(FAR.encode(), "TOWN", NpcPosting.STEP_ARRIVING));
        NpcPosting ned = new NpcPosting("townsfolk:ned", PostingPlace.TOWN, PostingDuty.RESIDENT, 1L);
        ned.addTombstone(nedOld);
        NpcPosting chef = new NpcPosting("villager:Aetherhaven_Chef", PostingPlace.away("story"), PostingDuty.RESIDENT, 1L);
        for (NpcPosting p : List.of(bob, gil, tia, ned, chef)) {
            town.getOrCreatePostings().put(p.getNpcKey(), p);
        }
        ledger = new PostingLedger();
        ledger.rebuild(List.of(town));
        ledger.setAnchor(townId, "townsfolk:bob", 1000, 64, 1000);
    }

    // autonomy/VillagerAutonomySystem, VillagerLifeContext.needsHouse, ApprenticeWorkService.tick,
    // tourist/TouristAutonomySystem (tick and beginReturnToPortalOnStore), schedule/VillagerScheduleService,
    // placement/PlotBuildingRelocation, guild/GuardDutyService, rts/RtsGuardDirectory (battle horn and RTS)
    @Test
    void townSystemsLeaveAPostedNpcAlone() {
        assertFalse(ledger.townMayActOn(bobAway), "settled away from town");
        assertFalse(ledger.townMayActOn(bobOld), "a superseded copy waiting to be removed");
        assertFalse(ledger.townMayActOn(gilOld));
        assertFalse(ledger.townMayActOn(tiaOld));
        assertFalse(ledger.townMayActOn(nedOld));

        assertTrue(ledger.townMayActOn(nedNow), "back in town she is the town's again");
        assertTrue(ledger.townMayActOn(unposted));
        assertTrue(ledger.townMayActOn(UUID.randomUUID()), "anything no posting mentions");
    }

    // autonomy/AutonomyStuckTeleportRecovery.teleportNpc, autonomy/FollowPlayerTeleportRecovery.tryRecover
    @Test
    void aPostedNpcIsOnlyTeleportedWithinItsPlace() {
        assertTrue(ledger.mayTeleportTo(bobAway, 1010, 990), "a target at its place");
        assertFalse(ledger.mayTeleportTo(bobAway, 0, 0), "never back to town");
        assertFalse(ledger.mayTeleportTo(bobAway, 1000 + PostingLedger.PLACE_RADIUS + 1, 1000));
        assertFalse(ledger.mayTeleportTo(bobOld, 1000, 1000), "a superseded copy is not moved at all");

        assertTrue(ledger.mayTeleportTo(unposted, 5000, -5000), "an unposted NPC: as before, anywhere");
        assertTrue(ledger.mayTeleportTo(nedNow, 5000, -5000));

        PostingLedger noAnchor = new PostingLedger();
        noAnchor.rebuild(List.of(town));
        assertFalse(noAnchor.mayTeleportTo(bobAway, 1000, 1000), "place not resolved yet: stay put");
    }

    // tourist/TouristPortalTickService.purgeOrphanTownsfolkShells
    @Test
    void aSupersededShellIsNotTreatedAsAnOrphan() {
        assertFalse(ledger.mayActOn(bobOld));
        assertFalse(ledger.mayActOn(tiaOld));
        assertTrue(ledger.mayActOn(bobAway), "the canonical copy, where its posting says");
        assertTrue(ledger.mayActOn(unposted));
    }

    // town/VillagerRevivalService.validateCanRevive, ResidentRegistryService.altarCandidates,
    // town/CitizenDawnRevivalService, town/TownResidentReconcileService, town/BuildingQuestResidentReconcileService,
    // guild/GuardHireService.pruneDeadHiredGuards, inn/InnPoolService, townsfolk/TownsfolkSpawnService.trySpawn,
    // townsfolk/TownsfolkExistenceService (reconcile after load, reclaim of absent checkouts)
    @Test
    void townSystemsThatSpawnOrReconcileByNameSkipAPostedNpc() {
        assertFalse(ledger.belongsHere(townId, "townsfolk:bob", PostingPlace.TOWN));
        assertFalse(ledger.belongsHere(townId, "guard:gil", PostingPlace.TOWN), "a guard who is away is not dead or gone");
        assertFalse(ledger.belongsHere(townId, "villager:Aetherhaven_Chef", PostingPlace.TOWN));
        assertFalse(ledger.belongsHere(townId, "townsfolk:tia", PostingPlace.TOWN),
            "mid move she belongs nowhere, so the town cannot make a second copy while the reconciler makes one");

        assertTrue(ledger.belongsHere(townId, "townsfolk:ned", PostingPlace.TOWN));
        assertTrue(ledger.belongsHere(townId, "townsfolk:nobody_posted", PostingPlace.TOWN));
        assertTrue(ledger.belongsHere(townId, "TOWNSFOLK:Bob", FAR), "keys compare without regard to case");

        assertTrue(ledger.belongsHere(UUID.randomUUID(), "townsfolk:bob", PostingPlace.TOWN),
            "another town's bob is a different person");
    }

    @Test
    void savedResidentRowsMapToKeys() {
        ResidentNpcRecord chef = new ResidentNpcRecord("Aetherhaven_Chef", TownVillagerBinding.KIND_CHEF, null, UUID.randomUUID());
        assertEquals("villager:Aetherhaven_Chef", Postings.keyOf(chef));

        ResidentNpcRecord folk =
            new ResidentNpcRecord("Aetherhaven_Townsfolk", TownVillagerBinding.KIND_TOWNSFOLK, null, UUID.randomUUID());
        folk.setTownsfolkIdentity(new TownsfolkCharacterBinding("bob", "", TownsfolkAssignmentKinds.TOURIST, "m", List.of()));
        assertEquals("townsfolk:bob", Postings.keyOf(folk));

        ResidentNpcRecord guard =
            new ResidentNpcRecord("Aetherhaven_Guard_Knight", TownVillagerBinding.KIND_GUARD, null, UUID.randomUUID());
        guard.setTownsfolkIdentity(new TownsfolkCharacterBinding("gil", "", TownsfolkAssignmentKinds.GUARD, "m", List.of()));
        assertEquals("guard:gil", Postings.keyOf(guard));

        assertEquals("townsfolk", Postings.kindOf("Townsfolk:bob"));
        assertNull(Postings.kindOf("bob"));
        assertNull(Postings.kindOf("pet:rex"));
        assertEquals("bob", Postings.idOf("townsfolk: bob "));
    }

    // townsfolk/TownsfolkExistenceService.purgeDuplicateEntities
    @Test
    void thePostingsEntityIsNeverPurgedAsADuplicate() {
        assertNotNull(ledger.entryForCanonical(bobAway));
        assertNull(ledger.entryForCanonical(bobOld));
        assertNull(ledger.entryForCanonical(unposted));
    }

    // town/TownDissolutionService (through TownManager.removeTown)
    @Test
    void aDissolvedTownsPostingsLeaveTheIndex() {
        ledger.rebuild(List.of());
        assertTrue(ledger.isEmpty());
        assertTrue(ledger.mayActOn(bobOld), "its NPCs are then removed as orphans of a dissolved town, as before");
        assertNull(ledger.anchor(townId, "townsfolk:bob"));
    }

    // town/VillagerTownResetService, /ah villager reset and respawn, /ah townsfolk release and clear,
    // ui/TownJournalAdminService (through the reset), TownsfolkExistenceService.releaseCharacter
    @Test
    void adminRemovalEndsThePostingFirst() {
        FakePostingWorld w = new FakePostingWorld();
        w.addNpc("townsfolk:bob", 5, 5);
        w.addNpc("townsfolk:tia", 6, 6);
        w.load(0, 0);
        w.load(1000, 1000);
        w.playerAt(1000, 1000);
        PostingReconciler.assign(w, w.town, "townsfolk:bob", FAR, PostingDuty.RESIDENT);
        PostingReconciler.assign(w, w.town, "townsfolk:tia", FAR, PostingDuty.REPAIR_CREW);
        w.landSave();
        w.tick();
        UUID bobThere = w.town.findPosting("townsfolk:bob").getEntityUuid();

        assertEquals(2, PostingReconciler.endAll(w, w.town));
        assertTrue(w.ledger.belongsHere(w.town.getTownId(), "townsfolk:bob", PostingPlace.TOWN));
        assertTrue(w.ledger.belongsHere(w.town.getTownId(), "townsfolk:tia", PostingPlace.TOWN));
        assertFalse(w.ledger.mayActOn(bobThere), "the copy left behind is tombstoned");
        assertEquals(0, PostingReconciler.endAll(w, w.town));
    }

    /** The fixed three questions answer the same as the forms with a town when one town posts the key. */
    @Test
    void worldWideFormsAgreeWhenOneTownPostsTheKey() {
        assertFalse(ledger.belongsHere("townsfolk:bob", PostingPlace.TOWN));
        assertTrue(ledger.belongsHere("townsfolk:bob", FAR));
        assertTrue(ledger.belongsHere("townsfolk:nobody_posted", PostingPlace.TOWN));
        assertEquals(1, ledger.entries("townsfolk:bob").size());
        assertEquals(bobAway, ledger.entries("townsfolk:bob").get(0).posting().getEntityUuid());
    }

    @Test
    void readersGetCopiesNeverTheLivePosting() {
        NpcPosting copy = ledger.entry(townId, "townsfolk:bob").posting();
        copy.setEntityUuid(null);
        copy.addTombstone(unposted);
        assertEquals(bobAway, town.findPosting("townsfolk:bob").getEntityUuid());
        assertTrue(ledger.mayActOn(unposted));

        // A change to the live posting is not seen until the world thread rebuilds the index.
        town.findPosting("townsfolk:bob").addTombstone(unposted);
        assertTrue(ledger.mayActOn(unposted));
        ledger.rebuild(List.of(town));
        assertFalse(ledger.mayActOn(unposted));
    }

    @Test
    void theStaticFacadeTracksWhetherAnyWorldHasPostings() {
        String worldName = "posting-guards-test-" + UUID.randomUUID();
        try {
            Postings.rebuild(worldName, List.of(town));
            assertTrue(Postings.any());
            assertFalse(Postings.ledger(worldName).isEmpty());
        } finally {
            Postings.unloadWorld(worldName);
        }
        assertNull(Postings.ledgerIfPresent(worldName));
    }

    /** A tripwire: each class in the 11.3 table still asks. Reading the guard itself is the review's job. */
    @Test
    void everySystemInTheTableAsksThePosting() throws IOException {
        String[] sources = {
            "autonomy/VillagerAutonomySystem",
            "autonomy/AutonomyStuckTeleportRecovery",
            "autonomy/FollowPlayerTeleportRecovery",
            "autonomy/VillagerLifeContext",
            "autonomy/ApprenticeWorkService",
            "tourist/TouristAutonomySystem",
            "tourist/TouristPortalTickService",
            "tourist/TouristReconcileService",
            "town/VillagerRevivalService",
            "town/ResidentRegistryService",
            "town/CitizenDawnRevivalService",
            "town/TownResidentReconcileService",
            "town/BuildingQuestResidentReconcileService",
            "town/VillagerTownResetService",
            "town/TownManager",
            "townsfolk/TownsfolkExistenceService",
            "townsfolk/TownsfolkSpawnService",
            "villager/TownVillagerNpcWorldSpawnSanitizeSystems",
            "schedule/VillagerScheduleService",
            "placement/PlotBuildingRelocation",
            "guild/GuardHireService",
            "guild/GuardDutyService",
            "rts/RtsGuardDirectory",
            "inn/InnPoolService",
        };
        Path root = Path.of("src", "main", "java", "com", "hexvane", "aetherhaven");
        for (String source : sources) {
            Path file = root.resolve(source + ".java");
            assertTrue(Files.isRegularFile(file), "missing " + file);
            String text = Files.readString(file, StandardCharsets.UTF_8);
            assertTrue(text.contains("aetherhaven.posting.Posting"), source + " no longer asks the posting");
        }
    }
}
