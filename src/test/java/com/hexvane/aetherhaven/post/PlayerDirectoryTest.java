package com.hexvane.aetherhaven.post;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Name to UUID for offline players (design 1.2): ambiguous names, renames, the file. */
final class PlayerDirectoryTest {
    private static final Executor DIRECT = Runnable::run;
    private static final UUID A = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID B = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    private static final UUID C = UUID.fromString("00000000-0000-0000-0000-00000000000c");
    private static final long DAY = 86_400_000L;

    @TempDir
    Path dir;

    private final AtomicLong clock = new AtomicLong(10 * DAY);

    private PlayerDirectory open() throws IOException {
        return PlayerDirectory.open(dir.resolve("players.json"), DIRECT, clock::get);
    }

    @Test
    void aNewPlayerIsFoundByNameInAnyCase() throws IOException {
        PlayerDirectory d = open();
        d.seen(A, "Pip", List.of("town-1")).join();
        PlayerDirectory.Lookup l = d.find("pIP");
        assertNotNull(l);
        assertEquals(A, l.best().uuid());
        assertFalse(l.ambiguous());
        assertFalse(l.former());
        assertEquals("Pip", d.nameOf(A));
        assertEquals(List.of("town-1"), d.byUuid(A).townIds());
        assertNull(d.find("Odo"));
        assertNull(d.find("  "));
        assertNull(d.find(null));
    }

    @Test
    void twoPlayersWithOneNameTheMostRecentlySeenWins() throws IOException {
        PlayerDirectory d = open();
        d.seen(A, "Pip", List.of()).join();
        clock.addAndGet(3 * DAY);
        d.seen(B, "PIP", List.of()).join();
        PlayerDirectory.Lookup l = d.find("pip");
        assertEquals(B, l.best().uuid());
        assertTrue(l.ambiguous());
        assertEquals(List.of(A), l.others().stream().map(PlayerDirectory.Entry::uuid).toList());
        assertEquals(3, d.daysSinceSeen(A));
        assertEquals(0, d.daysSinceSeen(B));
        assertEquals(-1, d.daysSinceSeen(C));

        clock.addAndGet(DAY);
        d.seen(A, "Pip", List.of()).join();
        assertEquals(A, d.find("Pip").best().uuid(), "the one seen last wins again");
    }

    @Test
    void aRenameKeepsTheOldNameAsFormerAndANewHolderTakesIt() throws IOException {
        PlayerDirectory d = open();
        d.seen(A, "Pip", List.of()).join();
        clock.addAndGet(DAY);
        d.seen(A, "Pod", List.of()).join();
        assertEquals("Pod", d.byUuid(A).name());
        assertEquals(List.of("pip"), d.byUuid(A).formerNames());
        assertEquals(10 * DAY, d.byUuid(A).firstSeen(), "first seen survives a rename");

        PlayerDirectory.Lookup old = d.find("Pip");
        assertNotNull(old, "nobody holds Pip now: the former holder is found");
        assertEquals(A, old.best().uuid());
        assertTrue(old.former());

        clock.addAndGet(DAY);
        d.seen(B, "Pip", List.of()).join();
        PlayerDirectory.Lookup now = d.find("Pip");
        assertEquals(B, now.best().uuid(), "a current holder beats a former one");
        assertFalse(now.ambiguous());
        assertFalse(now.former());

        clock.addAndGet(DAY);
        d.seen(A, "Pip", List.of()).join();
        assertEquals(List.of("pod"), d.byUuid(A).formerNames(), "renaming back moves names, never duplicates them");
        assertTrue(d.find("Pip").ambiguous());
    }

    @Test
    void suggestionsNeedThreeLettersAndPutTheMostRecentFirst() throws IOException {
        PlayerDirectory d = open();
        d.seen(A, "Pipkin", List.of()).join();
        clock.addAndGet(DAY);
        d.seen(B, "Pippa", List.of()).join();
        d.seen(C, "Odo", List.of()).join();
        assertTrue(d.suggest("pi", 10).isEmpty());
        assertEquals(List.of(B, A), d.suggest("PIP", 10).stream().map(PlayerDirectory.Entry::uuid).toList());
        assertEquals(1, d.suggest("pip", 1).size());
        assertTrue(d.suggest("pip", 0).isEmpty());
    }

    @Test
    void blockListsAreMirroredForOfflineChecks() throws IOException {
        PlayerDirectory d = open();
        d.seen(A, "Pip", List.of()).join();
        d.seen(B, "Odo", List.of()).join();
        d.setBlocked(A, Set.of(B)).join();
        assertTrue(d.blocks(A, B));
        assertFalse(d.blocks(B, A));
        assertFalse(d.blocks(C, A));
        assertTrue(open().blocks(A, B), "saved");
        d.setBlocked(A, Set.of()).join();
        assertFalse(d.blocks(A, B));
        CompletionException e = assertThrows(CompletionException.class, () -> d.setBlocked(C, Set.of(A)).join());
        assertTrue(e.getCause() instanceof IllegalStateException);
    }

    @Test
    void countersAddUp() throws IOException {
        PlayerDirectory d = open();
        d.seen(A, "Pip", List.of()).join();
        d.addToCounter(A, "tenancy.paidOnTime", 1).join();
        d.addToCounter(A, "tenancy.paidOnTime", 2).join();
        assertEquals(3, open().byUuid(A).counter("tenancy.paidOnTime"));
        assertEquals(0, d.byUuid(A).counter("tenancy.late"));
    }

    @Test
    void saveAndLoadRoundTripAndBackupFallback() throws IOException {
        PlayerDirectory d = open();
        d.seen(A, "Pip", List.of("t-1", "t-2")).join();
        d.seen(B, "Odo", List.of()).join();
        assertEquals(d.all(), open().all());
        assertFalse(open().all().isEmpty());

        Path main = dir.resolve("players.json");
        Files.writeString(main, "{\"players\":[", StandardCharsets.UTF_8);
        PlayerDirectory fromBak = open();
        assertNotNull(fromBak.byUuid(A), "the backup holds the version before the last write");
        assertNull(fromBak.byUuid(B));

        assertNull(open().byUuid(B), "the backup was put back as the real file");
        Files.writeString(main, "{\"players\":[", StandardCharsets.UTF_8);
        Files.writeString(CustodyFile.backupOf(main), "", StandardCharsets.UTF_8);
        assertThrows(IOException.class, this::open);
    }

    @Test
    void anUnchangedRecordWritesNothing() throws IOException {
        PlayerDirectory d = open();
        d.seen(A, "Pip", List.of()).join();
        Path main = dir.resolve("players.json");
        long size = Files.size(main);
        d.setBlocked(A, Set.of()).join();
        assertEquals(size, Files.size(main));
        assertFalse(Files.exists(dir.resolve("players.json.tmp")), "the temp file was moved into place");
    }
}
