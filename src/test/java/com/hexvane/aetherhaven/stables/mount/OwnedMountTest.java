package com.hexvane.aetherhaven.stables.mount;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@Tag("curiosities")
class OwnedMountTest {
    private static final Path RESOURCES = Path.of("src/main/resources");

    @AfterEach
    void forgetTestFile() {
        OwnedMountRegistry.useFileForTest(null);
    }

    @Test
    void onlyTheCurrentGenerationSurvivesAndAStaleCopyIsNotADeath() {
        OwnedMountRecord record = new OwnedMountRecord(UUID.randomUUID(), "horse");
        assertEquals(OwnedMountRules.Verdict.KEEP, OwnedMountRules.verdict(record, 1, 100));
        // The whistle could not find the horse and spawned a new one: the copy left behind is now stale.
        record.nextGeneration();
        assertEquals(OwnedMountRules.Verdict.REMOVE_STALE, OwnedMountRules.verdict(record, 1, 100));
        assertEquals(OwnedMountRules.Verdict.KEEP, OwnedMountRules.verdict(record, 2, 100));
        assertNull(record.restUntilMinute(), "removing a stale copy starts no rest");
        // A horse whose owner has no record at all is not anyone's.
        assertEquals(OwnedMountRules.Verdict.REMOVE_STALE, OwnedMountRules.verdict(null, 1, 100));
        // A horse found while it should be resting is sent back to rest.
        record.setRestUntilMinute(500);
        assertEquals(OwnedMountRules.Verdict.REMOVE_RESTING, OwnedMountRules.verdict(record, 2, 499));
        assertEquals(OwnedMountRules.Verdict.KEEP, OwnedMountRules.verdict(record, 2, 500));
    }

    @Test
    void aHorseThatDiesRestsUntilTheNextMorning() {
        long day = OwnedMountRules.DAY_MINUTES;
        long fiveAm = 10 * day + 5 * 60;
        long sixAm = 10 * day + 6 * 60;
        long sevenAm = 10 * day + 7 * 60;
        assertEquals(sixAm, OwnedMountRules.nextMorningMinute(fiveAm, 6));
        assertEquals(sixAm + day, OwnedMountRules.nextMorningMinute(sixAm, 6), "dying at dawn waits for tomorrow's");
        assertEquals(sixAm + day, OwnedMountRules.nextMorningMinute(sevenAm, 6));
        OwnedMountRecord record = new OwnedMountRecord(UUID.randomUUID(), "horse");
        record.setRestUntilMinute(sixAm);
        assertTrue(record.isResting(fiveAm));
        assertTrue(!record.isResting(sixAm));
        // The game calendar starts before 1970, so real game minutes are negative: a rest must still hold.
        long negative = -1_000_000L * day + 5 * 60;
        record.setRestUntilMinute(OwnedMountRules.nextMorningMinute(negative, 6));
        assertTrue(record.isResting(negative));
        assertTrue(!record.isResting(negative + 60));
        record.clearRest();
        assertTrue(!record.isResting(negative));
    }

    @Test
    void recordsAndLevelsSurviveARestartAndOneRiderHasOneHorsePerType(@TempDir Path dir) {
        Path file = dir.resolve("owned_mounts.json");
        OwnedMountRegistry.useFileForTest(file);
        UUID rider = UUID.randomUUID();
        OwnedMountRecord created = OwnedMountRegistry.create(rider, "horse");
        assertSame(created, OwnedMountRegistry.create(rider, "horse"), "a second create returns the same horse");
        created.setLevel(MountStat.SPEED, 3);
        created.nextGeneration();
        UUID entity = UUID.randomUUID();
        created.setSpawned(entity, "default");
        OwnedMountRegistry.save();
        assertTrue(Files.isRegularFile(file));

        OwnedMountRegistry.useFileForTest(file); // as after a restart
        OwnedMountRecord loaded = OwnedMountRegistry.get(rider, "horse");
        assertNotNull(loaded);
        assertEquals(3, loaded.level(MountStat.SPEED));
        assertEquals(0, loaded.level(MountStat.JUMP));
        assertEquals(2L, loaded.generation());
        assertEquals(entity, loaded.entityUuid());
        assertEquals("default", loaded.world());
        assertNull(OwnedMountRegistry.get(UUID.randomUUID(), "horse"));
        assertNull(OwnedMountRegistry.get(rider, "griffin"), "another mount type is a separate slot");

        OwnedMountRegistry.remove(rider, "horse");
        OwnedMountRegistry.useFileForTest(file);
        assertNull(OwnedMountRegistry.get(rider, "horse"));
    }

    @Test
    void theShippedHorseNamesARoleAWhistleAndPricesForEveryLevel() throws Exception {
        MountType horse = MountTypeCatalog.parse(new StringReader(Files.readString(RESOURCES.resolve("Server/Aetherhaven/Mounts/horse.json"))));
        assertNotNull(horse);
        assertTrue(horse.isComplete());
        assertTrue(Files.isRegularFile(RESOURCES.resolve("Server/NPC/Roles/Aetherhaven/" + horse.role() + ".json")));
        assertTrue(Files.isRegularFile(RESOURCES.resolve("Server/Item/Items/Aetherhaven/" + horse.whistleItem() + ".json")));
        for (MountStat stat : MountStat.values()) {
            MountType.StatTrack track = horse.stat(stat);
            assertNotNull(track, stat + " has no training track");
            assertTrue(track.maxLevel() > 0);
            for (int level = 0; level < track.maxLevel(); level++) {
                long gold = track.trainingGold(level);
                assertTrue(gold > 0 && gold % 5 == 0, stat + " level " + level + " costs " + gold);
            }
            assertEquals(-1L, track.trainingGold(track.maxLevel()), "no session past the top level");
        }
        MountType.StatTrack speed = horse.stat(MountStat.SPEED);
        assertEquals(1.0, OwnedMountRules.multiplier(speed, 0), 1e-9);
        assertEquals(1.0 + speed.perLevel() * speed.maxLevel(), OwnedMountRules.multiplier(speed, 99), 1e-9, "levels clamp at the top");
        assertEquals(0.0, OwnedMountRules.healthBonus(horse.stat(MountStat.HEALTH), 0), 1e-9);
    }

    @Test
    void everyChatLineTheHorseCodeSendsHasEnglishText() throws Exception {
        String lang = Files.readString(RESOURCES.resolve("Server/Languages/en-US/aetherhaven_stables.lang"));
        Pattern key = Pattern.compile("\"aetherhaven_stables\\.([A-Za-z_.]+)\"");
        for (String source : new String[] {"OwnedMountService.java", "OwnedMountSystems.java"}) {
            Matcher m = key.matcher(Files.readString(Path.of("src/main/java/com/hexvane/aetherhaven/stables/mount", source)));
            while (m.find()) {
                String k = m.group(1);
                assertTrue(lang.lines().anyMatch(line -> line.startsWith(k + "=")), source + " uses missing line " + k);
            }
        }
        String item = Files.readString(RESOURCES.resolve("Server/Item/Items/Aetherhaven/Aetherhaven_Horse_Whistle.json"));
        assertTrue(item.contains("aetherhaven_tool_keys.aetherhaven.toolKeys.horseWhistle.secondary"));
        assertTrue(lang.contains("items.Aetherhaven_Horse_Whistle.name="));
    }
}
