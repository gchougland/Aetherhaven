package com.hexvane.aetherhaven.outpost;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hexvane.aetherhaven.landmark.LandmarkBox;
import com.hexvane.aetherhaven.landmark.LandmarkState;
import com.hexvane.aetherhaven.outpost.OutpostClaimRules.Decision;
import com.hexvane.aetherhaven.outpost.OutpostClaimRules.Refusal;
import com.hexvane.aetherhaven.outpost.OutpostClaimRules.Request;
import com.hexvane.aetherhaven.territory.TownTerritoryGuard;
import com.hexvane.aetherhaven.town.TownMemberRole;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.town.TownTerritoryClaims;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Claiming (design 8): every condition of 8.2 with its plain refusal, the other cases of 8.3, and the load time
 * reconcile of 8.4.
 */
@Tag("curiosities")
class OutpostClaimTest {
    @Test
    void previouslyFinishedTempleRechecksItsArmsOnceAndResumesAfterReload() {
        var gson = new com.google.gson.Gson();
        var saved = gson.fromJson("""
            {"stage":"CAMP","templePieces":[],"templeAttachmentCursor":42,"templeAttachmentsDone":true}
            """, OutpostRecord.class);
        assertTrue(saved.needsTempleAttachmentPlan());
        var pieces = List.of(new TempleAttachments.Piece("Bridge_001", 0, 100, 0, 0, 0, 0));
        saved.installTempleAttachmentPlan(pieces);
        assertFalse(saved.templeAttachmentsDone);
        assertEquals(0, saved.templeAttachmentCursor);
        saved.templeAttachmentCursor = 32;

        var resumed = gson.fromJson(gson.toJson(saved), OutpostRecord.class);
        assertFalse(resumed.needsTempleAttachmentPlan());
        assertEquals(pieces, resumed.templePieces);
        assertEquals(32, resumed.templeAttachmentCursor);
        assertTrue(resumed.isRepaired());
    }

    private static final String WORLD = "default";
    /** A ruin 600 blocks from the town: a 30 by 24 footprint, so a Camp ring of 24 blocks around 600, 600. */
    private static final int CX = 600;
    private static final int CZ = 600;
    private static final int RADIUS = 24;

    private final UUID owner = UUID.randomUUID();
    private final TownRecord town = town("Alder", owner, 0, 0);
    private final List<TownRecord> towns = new ArrayList<>(List.of(town));

    private static TownRecord town(String name, UUID owner, int charterX, int charterZ) {
        TownRecord town = new TownRecord(UUID.randomUUID(), owner, WORLD, charterX, 64, charterZ, 1, 2, 1_700_000_000_000L);
        town.setDisplayName(name);
        TownTerritoryClaims.initializeStarterClaims(town);
        return town;
    }

    /** A claim that passes every check: a cleared, claimable landmark, the owner of a level 2 town, far from all. */
    private Request good() {
        return new Request(true, LandmarkState.CLEARED, true, false, null, town, owner, 2, CX, CZ, RADIUS, true, towns,
            OutpostClaimRules.DEFAULT_MARGIN);
    }

    @Test
    void peacefulSettlementsKeepOwnershipAndCapacityChecks() {
        Request wild = with(good(), LandmarkState.WILD, true, false, null);
        assertTrue(OutpostClaimRules.decide(wild, false).ok());
        assertEquals(Refusal.NO_PERMISSION,
            OutpostClaimRules.decide(by(wild, town, UUID.randomUUID(), 2), false).refusal());
        assertEquals(Refusal.ALREADY_CLAIMED,
            OutpostClaimRules.decide(with(wild, LandmarkState.CLAIMED, true, false, town.getTownId()), false).refusal());
        assertEquals(Refusal.LEVEL_TOO_LOW, OutpostClaimRules.decide(by(wild, town, owner, 1), false).refusal());
    }

    @Test
    void purchaseConfirmationIsForOneBuyerTownSiteAndQuotedPrice() {
        UUID site = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        UUID townId = town.getTownId();
        assertFalse(OutpostClaimService.confirmPurchase(owner, townId, site, 600, 2, 0));
        assertFalse(OutpostClaimService.confirmPurchase(owner, townId, other, 600, 2, 1));
        assertFalse(OutpostClaimService.confirmPurchase(owner, townId, other, 700, 2, 2));
        assertFalse(OutpostClaimService.confirmPurchase(owner, townId, other, 700, 2, 10_002));
        assertFalse(OutpostClaimService.confirmPurchase(UUID.randomUUID(), townId, other, 700, 2, 10_003));
        assertTrue(OutpostClaimService.confirmPurchase(owner, townId, other, 700, 2, 10_004));
        assertFalse(OutpostClaimService.confirmPurchase(owner, townId, other, 700, 2, 10_005));
        assertFalse(OutpostClaimService.confirmPurchase(owner, townId, other, 700, 0, 10_006));
        assertTrue(OutpostClaimService.confirmPurchase(owner, townId, other, 700, 0, 10_007));
    }

    private static Request with(Request r, LandmarkState state, boolean claimable, boolean insideTown, UUID claimedBy) {
        return new Request(r.featureOn(), state, claimable, insideTown, claimedBy, r.town(), r.player(), r.townLevel(),
            r.centreX(), r.centreZ(), r.radius(), r.ringLoaded(), r.townsInWorld(), r.margin());
    }

    private static Request by(Request r, TownRecord town, UUID player, int level) {
        return new Request(r.featureOn(), r.state(), r.claimable(), r.insideTown(), r.claimedBy(), town, player, level,
            r.centreX(), r.centreZ(), r.radius(), r.ringLoaded(), r.townsInWorld(), r.margin());
    }

    private static Request at(Request r, int cx, int cz) {
        return new Request(r.featureOn(), r.state(), r.claimable(), r.insideTown(), r.claimedBy(), r.town(), r.player(),
            r.townLevel(), cx, cz, r.radius(), r.ringLoaded(), r.townsInWorld(), r.margin());
    }

    private static Refusal why(Request r) {
        return OutpostClaimRules.decide(r).refusal();
    }

    // ---- 8.2 ----

    @Test
    void aClearedLandmarkFarFromEverythingIsClaimedByTheOwner() {
        Decision d = OutpostClaimRules.decide(good());
        assertTrue(d.ok());
        assertNull(d.refusal());
        assertEquals(1, d.cap());
    }

    @Test
    void theFeatureMustBeOn() {
        Request r = good();
        Request off = new Request(false, r.state(), r.claimable(), r.insideTown(), r.claimedBy(), r.town(), r.player(),
            r.townLevel(), r.centreX(), r.centreZ(), r.radius(), r.ringLoaded(), r.townsInWorld(), r.margin());
        assertEquals(Refusal.FEATURE_OFF, why(off));
    }

    @Test
    void theLandmarkMustBeCleared() {
        assertEquals(Refusal.NOT_CLEARED, why(with(good(), LandmarkState.WILD, true, false, null)));
        assertNull(why(with(good(), LandmarkState.CLEARED, true, false, null)));
        assertNull(why(with(good(), LandmarkState.ABANDONED, true, false, null)), "an abandoned outpost can be claimed again");
    }

    @Test
    void theTypeMustBeClaimable() {
        assertEquals(Refusal.NOT_CLAIMABLE, why(with(good(), LandmarkState.CLEARED, false, false, null)));
    }

    @Test
    void thePlayerNeedsATown() {
        assertEquals(Refusal.NO_TOWN, why(by(good(), null, UUID.randomUUID(), 1)));
    }

    @Test
    void aMemberNeedsLeaveToPlacePlots() {
        UUID builder = UUID.randomUUID();
        UUID quester = UUID.randomUUID();
        UUID stranger = UUID.randomUUID();
        town.putMember(builder, TownMemberRole.BUILD);
        town.putMember(quester, TownMemberRole.QUEST);
        assertNull(why(by(good(), town, builder, 2)), "a member with placePlots may claim");
        assertEquals(Refusal.NO_PERMISSION, why(by(good(), town, quester, 2)));
        assertEquals(Refusal.NO_PERMISSION, why(by(good(), town, stranger, 2)), "someone who is no member of that town");
    }

    @Test
    void theRingAndItsMarginMustNotTouchAnyTown() {
        // The town's land ends at block 63. A ring of 24 with a 16 block margin reaches 40 blocks from its centre.
        assertEquals(Refusal.TOO_CLOSE_TOWN, why(at(good(), 103, 0)), "40 blocks from the edge: touches");
        assertNull(why(at(good(), 104, 0)), "41 blocks from the edge: clear");
        Decision d = OutpostClaimRules.decide(at(good(), 80, 0));
        assertEquals(Refusal.TOO_CLOSE_TOWN, d.refusal());
        assertSame(town, d.other(), "the message names the town, the player's own included");

        TownRecord other = town("Birch", UUID.randomUUID(), 900, 600);
        towns.add(other);
        d = OutpostClaimRules.decide(at(good(), 800, 600));
        assertEquals(Refusal.TOO_CLOSE_TOWN, d.refusal());
        assertSame(other, d.other());
        // Overlapping another town's land outright is the same refusal.
        assertEquals(Refusal.TOO_CLOSE_TOWN, why(at(good(), 900, 600)));
    }

    @Test
    void theRingAndItsMarginMustNotTouchAnotherOutpostsWidestRing() {
        TownRecord other = town("Birch", UUID.randomUUID(), 3000, 3000);
        towns.add(other);
        // Their outpost is a Camp of 24 now but may grow to 64: the new ring keeps clear of the 64.
        other.addOutpost(new OutpostRecord(UUID.randomUUID(), UUID.randomUUID(), 800, 600, 24, 64));
        Decision d = OutpostClaimRules.decide(at(good(), 800 - 64 - 40, 600));
        assertEquals(Refusal.TOO_CLOSE_OUTPOST, d.refusal(), "24 + 16 + 64 apart: touches");
        assertSame(other, d.other());
        assertNull(why(at(good(), 800 - 64 - 41, 600)), "one block farther: clear");
        // A second outpost of the same town keeps the same distance from the first.
        town.addOutpost(new OutpostRecord(UUID.randomUUID(), UUID.randomUUID(), -700, -700, 24, 64));
        Request second = by(at(good(), -700 + 100, -700), town, owner, 4);
        d = OutpostClaimRules.decide(second);
        assertEquals(Refusal.TOO_CLOSE_OUTPOST, d.refusal());
        assertSame(town, d.other());
    }

    @Test
    void aLandmarkInsideATownCannotBeClaimed() {
        assertEquals(Refusal.INSIDE_TOWN, why(with(good(), LandmarkState.CLEARED, true, true, null)));
    }

    @Test
    void outpostsAreCappedByTownLevel() {
        assertEquals(List.of(0, 1, 1, 2, 2, 3), List.of(OutpostClaimRules.capFor(1), OutpostClaimRules.capFor(2),
            OutpostClaimRules.capFor(3), OutpostClaimRules.capFor(4), OutpostClaimRules.capFor(5), OutpostClaimRules.capFor(6)));
        assertEquals(2, OutpostClaimRules.firstOutpostLevel());

        assertEquals(Refusal.LEVEL_TOO_LOW, why(by(good(), town, owner, 1)), "a level 1 town holds none");
        assertNull(why(by(good(), town, owner, 2)));

        town.addOutpost(new OutpostRecord(UUID.randomUUID(), UUID.randomUUID(), -2000, 0, 24, 64));
        for (int level : new int[] {2, 3}) {
            Decision d = OutpostClaimRules.decide(by(good(), town, owner, level));
            assertEquals(Refusal.CAP_REACHED, d.refusal(), "one outpost at level " + level);
            assertEquals(1, d.cap());
            assertEquals(level, d.level());
        }
        assertNull(why(by(good(), town, owner, 4)), "two at level 4");
        town.addOutpost(new OutpostRecord(UUID.randomUUID(), UUID.randomUUID(), 2000, 0, 24, 64));
        assertEquals(Refusal.CAP_REACHED, why(by(good(), town, owner, 5)));
        assertNull(why(by(good(), town, owner, 6)), "three at level 6");
        town.addOutpost(new OutpostRecord(UUID.randomUUID(), UUID.randomUUID(), 0, 2000, 24, 64));
        assertEquals(Refusal.CAP_REACHED, why(by(good(), town, owner, 6)), "never more than three");
    }

    @Test
    void theWholeRingMustBeLoaded() {
        Request r = good();
        Request unloaded = new Request(true, r.state(), r.claimable(), r.insideTown(), r.claimedBy(), r.town(), r.player(),
            r.townLevel(), r.centreX(), r.centreZ(), r.radius(), false, r.townsInWorld(), r.margin());
        assertEquals(Refusal.NOT_LOADED, why(unloaded));
    }

    @Test
    void ofTwoTownsRaisingAtOnceTheSecondIsToldWhoHoldsIt() {
        UUID rivalOwner = UUID.randomUUID();
        TownRecord rival = town("Birch", rivalOwner, 3000, 3000);
        towns.add(rival);
        UUID landmark = UUID.randomUUID();
        // The first claim is one check and one write on the world thread.
        assertTrue(OutpostClaimRules.decide(good()).ok());
        town.addOutpost(new OutpostRecord(UUID.randomUUID(), landmark, CX, CZ, RADIUS, 64));
        // The second player's check runs after it and sees the landmark claimed.
        Request second = by(with(good(), LandmarkState.CLAIMED, true, false, town.getTownId()), rival, rivalOwner, 2);
        Decision d = OutpostClaimRules.decide(second);
        assertEquals(Refusal.ALREADY_CLAIMED, d.refusal());
        assertSame(town, d.other(), "the message names the town that holds it");
        assertNull(rival.peekOutposts(), "and nothing was written for the second town");
        // Even with the mirror not yet written (the town's row is the authority), the first ring refuses the second.
        Request racing = by(with(good(), LandmarkState.CLEARED, true, false, null), rival, rivalOwner, 2);
        assertEquals(Refusal.TOO_CLOSE_OUTPOST, why(racing));
    }

    @Test
    void everyRefusalHasItsOwnPlainLine() throws Exception {
        Path lang = Path.of("src/main/resources/Server/Languages/en-US/aetherhaven_outposts.lang");
        Set<String> keys = new HashSet<>();
        for (String line : Files.readAllLines(lang, StandardCharsets.UTF_8)) {
            int eq = line.indexOf('=');
            if (eq > 0 && !line.startsWith("#")) {
                String key = line.substring(0, eq).trim();
                String value = line.substring(eq + 1).trim();
                keys.add(key);
                assertFalse(value.isEmpty(), key);
                assertFalse(value.contains(" - ") || value.contains("—") || value.contains("–"), "no dashes: " + key);
                if (key.endsWith("hint")) {
                    assertTrue(value.contains("{key}"), "a hint names the player's own key: " + key);
                }
            }
        }
        for (Refusal refusal : EnumSet.allOf(Refusal.class)) {
            assertTrue(keys.contains("refuse." + refusal.name().toLowerCase(java.util.Locale.ROOT)), "no line for " + refusal);
        }
        for (String key : List.of("refuse.not_a_socket", "refuse.no_landmark", "refuse.already_claimed_unknown", "claimed",
            "lower.confirm", "lower.not_owner", "lower.done", "standard.hint", "toolKeys.standard.raise")) {
            assertTrue(keys.contains(key), key);
        }
    }

    // ---- 8.3 ----

    @Test
    void aMemberWithoutPlotLeaveStillUsesTheOutpostAsTheyDoTheTown() {
        UUID quester = UUID.randomUUID();
        UUID builder = UUID.randomUUID();
        UUID stranger = UUID.randomUUID();
        town.putMember(quester, TownMemberRole.QUEST);
        town.putMember(builder, TownMemberRole.BUILD);
        OutpostRecord o = new OutpostRecord(UUID.randomUUID(), UUID.randomUUID(), CX, CZ, RADIUS, 64);
        town.addOutpost(o);

        // The guards find the same town for a block in the ring as for a block in town, so the same flags decide.
        assertSame(town, TownTerritoryClaims.findTownContainingBlock(towns, WORLD, CX + 10, CZ - 10));
        assertSame(town, TownTerritoryClaims.findTownContainingBlock(towns, WORLD, 10, 10));
        assertTrue(TownTerritoryGuard.playerMayPlace(town, owner));
        assertTrue(TownTerritoryGuard.playerMayPlace(town, builder));
        assertFalse(TownTerritoryGuard.playerMayPlace(town, quester));
        assertFalse(TownTerritoryGuard.playerMayPlace(town, stranger));
        assertFalse(TownTerritoryGuard.playerMayUse(town, stranger, TownTerritoryGuard.UseKind.DOOR));
        assertEquals(town.playerCanUseDoors(quester), TownTerritoryGuard.playerMayUse(town, quester, TownTerritoryGuard.UseKind.DOOR));
        assertEquals(town.playerCanOpenContainers(builder),
            TownTerritoryGuard.playerMayUse(town, builder, TownTerritoryGuard.UseKind.CONTAINER));
        // Outside the ring nobody is stopped: no town is found there.
        assertNull(TownTerritoryClaims.findTownContainingBlock(towns, WORLD, CX + RADIUS + 1, CZ));
    }

    @Test
    void theStandardAndThePostsAreFixturesNobodyBreaks() {
        OutpostRecord o = new OutpostRecord(UUID.randomUUID(), UUID.randomUUID(), CX, CZ, RADIUS, 64);
        o.setStandard(CX + 2, 70, CZ + 1, OutpostClaimService.SOCKET_BLOCK, 0);
        o.posts().add(new int[] {CX + 24, 68, CZ});
        o.posts().add(new int[] {CX, 69, CZ - 24});
        assertFalse(OutpostClaimService.isFixtureCell(town, CX + 2, 70, CZ + 1), "no outposts, no fixtures");
        town.addOutpost(o);
        assertTrue(OutpostClaimService.isFixtureCell(town, CX + 2, 70, CZ + 1), "the standard");
        assertTrue(OutpostClaimService.isFixtureCell(town, CX + 24, 68, CZ), "a post");
        assertTrue(OutpostClaimService.isFixtureCell(town, CX, 69, CZ - 24));
        assertFalse(OutpostClaimService.isFixtureCell(town, CX + 2, 71, CZ + 1), "the block above the standard is ordinary land");
        assertFalse(OutpostClaimService.isFixtureCell(town, CX, 70, CZ));
    }

    @Test
    void theRingCoversTheBuilding() {
        // Encounter_Zone1_Tier1_001: 30 by 24 blocks, half diagonal about 19.2, so the 24 block Camp covers it.
        LandmarkBox footprint = new LandmarkBox(-16, 60, -15, 13, 77, 8);
        assertEquals(24, OutpostTerritory.radiusFor(24, footprint));
        int[] centre = OutpostTerritory.centreOf(footprint);
        assertEquals(List.of(-2, -4), List.of(centre[0], centre[1]), "the footprint's centre, not the socket");
        for (int x = footprint.minX(); x <= footprint.maxX(); x++) {
            for (int z = footprint.minZ(); z <= footprint.maxZ(); z++) {
                assertTrue(OutpostTerritory.inRing(centre[0], centre[1], 24, x, z));
            }
        }
        // A wider ruin widens the ring: half diagonal plus four.
        LandmarkBox wide = new LandmarkBox(0, 0, 0, 59, 10, 39);
        assertEquals(41, OutpostTerritory.radiusFor(24, wide));
        int[] wideCentre = OutpostTerritory.centreOf(wide);
        assertTrue(OutpostTerritory.inRing(wideCentre[0], wideCentre[1], 41, 0, 0));
        assertTrue(OutpostTerritory.inRing(wideCentre[0], wideCentre[1], 41, 59, 39));
    }

    @Test
    void aLandmarkUnderNewLandCountsAsInsideATown() {
        // The five points the registry tests at registration: the four corners and the middle of the footprint.
        LandmarkBox far = new LandmarkBox(585, 60, 588, 614, 77, 611);
        LandmarkBox corner = new LandmarkBox(60, 60, 60, 89, 77, 83);
        assertFalse(OutpostClaimService.insideAnyTown(towns, far), "wild land");
        assertTrue(OutpostClaimService.insideAnyTown(towns, corner), "one corner in the town's claimed chunks");
        // The town buys the land over the far ruin: it now counts as town land.
        town.getClaimedTerritoryChunks().add(com.hexvane.aetherhaven.town.ClaimedTerritoryChunkRecord.of(18, 18));
        assertTrue(OutpostClaimService.insideAnyTown(towns, far));
        town.getClaimedTerritoryChunks().removeIf(c -> c.getChunkX() == 18);
        assertFalse(OutpostClaimService.insideAnyTown(towns, far));
        // An outpost ring over a second ruin does the same (design 5: "inside an outpost ring").
        town.addOutpost(new OutpostRecord(UUID.randomUUID(), UUID.randomUUID(), 620, 620, 24, 64));
        assertTrue(OutpostClaimService.insideAnyTown(towns, far));
        assertFalse(OutpostClaimService.insideAnyTown(towns, new LandmarkBox(700, 60, 700, 729, 77, 723)));
        assertFalse(OutpostClaimService.insideAnyTown(List.of(), far));
    }

    // ---- 8.4 ----

    @Test
    void theReconcileMendsTheMirrorFromTheTownsRows() {
        UUID townA = UUID.randomUUID();
        UUID townB = UUID.randomUUID();
        UUID gone = UUID.randomUUID();
        UUID inStep = UUID.randomUUID();
        UUID notMarked = UUID.randomUUID();
        UUID wrongTown = UUID.randomUUID();
        UUID orphanOfDeadTown = UUID.randomUUID();
        UUID orphanOfLiveTown = UUID.randomUUID();
        UUID repairedOrphan = UUID.randomUUID();
        UUID wild = UUID.randomUUID();
        UUID missingLandmark = UUID.randomUUID();

        List<OutpostReconcile.Row> rows = List.of(
            new OutpostReconcile.Row(townA, "a1", inStep),
            new OutpostReconcile.Row(townA, "a2", notMarked),
            new OutpostReconcile.Row(townB, "b1", wrongTown),
            new OutpostReconcile.Row(townB, "b2", missingLandmark),
            new OutpostReconcile.Row(townB, "b3", null));
        List<OutpostReconcile.LandmarkView> landmarks = List.of(
            new OutpostReconcile.LandmarkView(inStep, LandmarkState.CLAIMED, townA),
            new OutpostReconcile.LandmarkView(notMarked, LandmarkState.CLEARED, null),
            new OutpostReconcile.LandmarkView(wrongTown, LandmarkState.CLAIMED, townA),
            new OutpostReconcile.LandmarkView(orphanOfDeadTown, LandmarkState.CLAIMED, gone),
            new OutpostReconcile.LandmarkView(orphanOfLiveTown, LandmarkState.CLAIMED, townA),
            new OutpostReconcile.LandmarkView(repairedOrphan, LandmarkState.CLAIMED, gone),
            new OutpostReconcile.LandmarkView(wild, LandmarkState.WILD, null));

        List<OutpostReconcile.Action> actions = OutpostReconcile.plan(rows, landmarks, repairedOrphan::equals);
        assertEquals(5, actions.size());

        // The town has a row, the landmark is not claimed: set it claimed (a crash between the two saves).
        assertEquals(new OutpostReconcile.Action(OutpostReconcile.Kind.MARK_CLAIMED, notMarked, townA, LandmarkState.CLAIMED),
            find(actions, notMarked));
        // The landmark names another town than the row: the row is the authority.
        assertEquals(new OutpostReconcile.Action(OutpostReconcile.Kind.MARK_CLAIMED, wrongTown, townB, LandmarkState.CLAIMED),
            find(actions, wrongTown));
        // Claimed by a town that no longer exists, or by a town with no row for it: back to cleared.
        assertEquals(new OutpostReconcile.Action(OutpostReconcile.Kind.RELEASE, orphanOfDeadTown, null, LandmarkState.CLEARED),
            find(actions, orphanOfDeadTown));
        assertEquals(new OutpostReconcile.Action(OutpostReconcile.Kind.RELEASE, orphanOfLiveTown, null, LandmarkState.CLEARED),
            find(actions, orphanOfLiveTown));
        // ...or abandoned if any repair happened there.
        assertEquals(new OutpostReconcile.Action(OutpostReconcile.Kind.RELEASE, repairedOrphan, null, LandmarkState.ABANDONED),
            find(actions, repairedOrphan));
        // What agrees is left alone, and so are a wild landmark and a row whose landmark is unknown.
        assertNull(find(actions, inStep));
        assertNull(find(actions, wild));
        assertNull(find(actions, missingLandmark));

        // Applying the plan and planning again finds nothing left to do.
        List<OutpostReconcile.LandmarkView> mended = new ArrayList<>();
        for (OutpostReconcile.LandmarkView l : landmarks) {
            OutpostReconcile.Action a = find(actions, l.id());
            mended.add(a == null ? l : new OutpostReconcile.LandmarkView(l.id(), a.state(), a.townId()));
        }
        assertTrue(OutpostReconcile.plan(rows, mended, repairedOrphan::equals).isEmpty());
        // No rows and no claimed landmarks: nothing at all.
        assertTrue(OutpostReconcile.plan(List.of(), List.of(new OutpostReconcile.LandmarkView(wild, LandmarkState.WILD, null)),
            id -> false).isEmpty());
    }

    @Test
    void aDissolvedTownsLandmarksAreReleasedAndTheLandIsFree() {
        UUID landmark = UUID.randomUUID();
        OutpostRecord o = new OutpostRecord(UUID.randomUUID(), landmark, CX, CZ, RADIUS, 64);
        town.addOutpost(o);
        assertNotNull(TownTerritoryClaims.findTownContainingBlock(towns, WORLD, CX, CZ));
        // Dissolution removes the town; lowering removes the row. Either way no row is left for the landmark.
        towns.remove(town);
        assertNull(TownTerritoryClaims.findTownContainingBlock(towns, WORLD, CX, CZ), "protection ends with the town");
        List<OutpostReconcile.Action> actions = OutpostReconcile.plan(
            List.of(), List.of(new OutpostReconcile.LandmarkView(landmark, LandmarkState.CLAIMED, town.getTownId())), id -> false);
        assertEquals(1, actions.size());
        assertEquals(OutpostReconcile.Kind.RELEASE, actions.get(0).kind());
        // And a town may be founded there again.
        assertNull(OutpostTerritory.findRingTouching(towns, WORLD, TownTerritoryClaims.buildStarterChunkIndexSet(CX, CZ, 2)));
    }

    private static OutpostReconcile.Action find(List<OutpostReconcile.Action> actions, UUID landmarkId) {
        for (OutpostReconcile.Action a : actions) {
            if (a.landmarkId().equals(landmarkId)) {
                return a;
            }
        }
        return null;
    }
}
