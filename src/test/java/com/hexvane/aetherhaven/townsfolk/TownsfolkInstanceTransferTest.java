package com.hexvane.aetherhaven.townsfolk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The ledger change behind {@code transferInstanceOnHire}. It used to write {@code guard} on every call, and
 * {@code TownsfolkSpawnService.respawnPoolCharacterAtPosition} calls it for townsfolk who are not guards. A guard
 * hire must behave exactly as before; a respawned townsfolk must stay what they were.
 */
@Tag("town")
class TownsfolkInstanceTransferTest {
    private static TownsfolkPoolState poolWith(UUID townId, String characterId, UUID entityUuid, String kind) {
        TownsfolkPoolState pool = new TownsfolkPoolState();
        pool.checkout(new TownsfolkPoolCheckoutRecord(characterId, townId.toString(), entityUuid.toString(), kind, "cheerful"));
        return pool;
    }

    @Test
    void aGuardHireStillMarksTheRowGuardAndMovesItToTheNewEntity() {
        UUID town = UUID.randomUUID();
        UUID adventurer = UUID.randomUUID();
        UUID guard = UUID.randomUUID();
        TownsfolkPoolState pool = poolWith(town, "gil", adventurer, TownsfolkAssignmentKinds.GUILD_ADVENTURER);

        // What transferInstanceOnHire passes: the kind is always "guard".
        assertTrue(TownsfolkExistenceService.applyInstanceTransfer(pool, "gil", guard, town, TownsfolkAssignmentKinds.GUARD));

        TownsfolkPoolCheckoutRecord row = pool.checkoutForCharacter(town, "gil");
        assertEquals(TownsfolkAssignmentKinds.GUARD, row.getAssignmentKind());
        assertEquals(guard.toString(), row.getEntityUuid());
        assertEquals(2, row.getInstanceGeneration());
        assertEquals(town.toString(), row.getTownId());
        assertEquals("cheerful", row.getActivePersonalityId());
        assertEquals("gil", row.getCharacterId());
    }

    @Test
    void aRespawnedGuardStaysAGuard() {
        UUID town = UUID.randomUUID();
        UUID next = UUID.randomUUID();
        TownsfolkPoolState pool = poolWith(town, "gil", UUID.randomUUID(), TownsfolkAssignmentKinds.GUARD);

        assertTrue(TownsfolkExistenceService.applyInstanceTransfer(pool, "gil", next, town, TownsfolkAssignmentKinds.GUARD));

        assertEquals(TownsfolkAssignmentKinds.GUARD, pool.checkoutForCharacter(town, "gil").getAssignmentKind());
        assertEquals(next.toString(), pool.checkoutForCharacter(town, "gil").getEntityUuid());
    }

    @Test
    void aRespawnedTownsfolkIsNotTurnedIntoAGuard() {
        UUID town = UUID.randomUUID();
        UUID next = UUID.randomUUID();
        for (String kind : new String[] {TownsfolkAssignmentKinds.TOURIST, TownsfolkAssignmentKinds.IDLE}) {
            TownsfolkPoolState pool = poolWith(town, "bob", UUID.randomUUID(), kind);

            // What respawnPoolCharacterAtPosition passes now: the character's own assignment.
            assertTrue(TownsfolkExistenceService.applyInstanceTransfer(pool, "bob", next, town, kind));

            TownsfolkPoolCheckoutRecord row = pool.checkoutForCharacter(town, "bob");
            assertEquals(kind, row.getAssignmentKind(), "a respawn is not a hire");
            assertEquals(next.toString(), row.getEntityUuid());
            assertEquals(2, row.getInstanceGeneration());
        }
    }

    @Test
    void noRowMeansNoTransferAndNothingWritten() {
        UUID town = UUID.randomUUID();
        TownsfolkPoolState pool = poolWith(town, "bob", UUID.randomUUID(), TownsfolkAssignmentKinds.TOURIST);

        assertFalse(TownsfolkExistenceService.applyInstanceTransfer(pool, "nobody", UUID.randomUUID(), town, "tourist"));
        assertFalse(TownsfolkExistenceService.applyInstanceTransfer(pool, "bob", UUID.randomUUID(), UUID.randomUUID(), "tourist"));
        assertEquals(1, pool.checkoutForCharacter(town, "bob").getInstanceGeneration());
    }

    /** The two callers pass what the tests above assume. Guards against the fix being undone by a later edit. */
    @Test
    void theHireEntryPointPassesGuardAndTheRespawnPassesItsOwnKind() throws IOException {
        Path dir = Path.of("src", "main", "java", "com", "hexvane", "aetherhaven");
        String existence = Files.readString(dir.resolve("townsfolk/TownsfolkExistenceService.java"), StandardCharsets.UTF_8);
        assertTrue(existence.contains(
            "return transferInstance(world, plugin, characterId, newEntityUuid, townId, TownsfolkAssignmentKinds.GUARD);"));
        String spawn = Files.readString(dir.resolve("townsfolk/TownsfolkSpawnService.java"), StandardCharsets.UTF_8);
        assertTrue(spawn.contains("TownsfolkExistenceService.transferInstance(world, plugin, cid, newUuid, town.getTownId(), kind)"));
        assertFalse(spawn.contains("transferInstanceOnHire"), "the townsfolk respawn must not use the guard hire entry point");
        String hire = Files.readString(dir.resolve("guild/GuardHireService.java"), StandardCharsets.UTF_8);
        assertEquals(2, hire.split("TownsfolkExistenceService\\.transferInstanceOnHire\\(", -1).length - 1,
            "the guard hire and the guard respawn still go through transferInstanceOnHire");
    }
}
