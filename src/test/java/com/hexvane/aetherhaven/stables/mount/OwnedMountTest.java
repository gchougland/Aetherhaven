package com.hexvane.aetherhaven.stables.mount;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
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
        record.setActive(true);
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
    void aRiderKeepsSeveralHorsesAndTheWhistleCallsTheChosenOne(@TempDir Path dir) {
        Path file = dir.resolve("owned_mounts.json");
        OwnedMountRegistry.useFileForTest(file);
        UUID rider = UUID.randomUUID();
        OwnedMountRecord[] previous = new OwnedMountRecord[1];
        OwnedMountRecord first = OwnedMountRegistry.create(rider, "horse", previous);
        assertNull(previous[0]);
        OwnedMountRecord second = OwnedMountRegistry.create(rider, "horse", previous);
        assertSame(first, previous[0], "buying another hands back the horse ridden until now");
        assertNotEquals(first.id(), second.id());
        assertSame(second, OwnedMountRegistry.get(rider, "horse"), "the new horse is the riding horse");
        assertTrue(!first.active());
        first.setLevel(MountStat.SPEED, 3);
        first.nextGeneration();
        UUID entity = UUID.randomUUID();
        first.setSpawned(entity, "default");
        OwnedMountRegistry.save();
        assertTrue(Files.isRegularFile(file));

        OwnedMountRegistry.useFileForTest(file); // as after a restart
        assertEquals(2, OwnedMountRegistry.list(rider, "horse").size());
        assertEquals(second.id(), OwnedMountRegistry.get(rider, "horse").id());
        OwnedMountRecord loaded = OwnedMountRegistry.byId(rider, "horse", first.id());
        assertNotNull(loaded);
        assertEquals(3, loaded.level(MountStat.SPEED));
        assertEquals(2L, loaded.generation());
        assertEquals(entity, loaded.entityUuid());
        assertNull(OwnedMountRegistry.get(UUID.randomUUID(), "horse"));
        assertNull(OwnedMountRegistry.get(rider, "griffin"), "another mount type is a separate herd");

        assertSame(OwnedMountRegistry.get(rider, "horse"), OwnedMountRegistry.setActive(rider, "horse", first.id()));
        assertEquals(first.id(), OwnedMountRegistry.get(rider, "horse").id());
        assertEquals(OwnedMountRules.Verdict.REMOVE_STALE,
            OwnedMountRules.verdict(OwnedMountRegistry.byId(rider, "horse", second.id()), 1L, 0L), "a stabled horse's copy goes away");

        OwnedMountRegistry.remove(rider, "horse", first.id());
        OwnedMountRegistry.useFileForTest(file);
        assertEquals(1, OwnedMountRegistry.list(rider, "horse").size());
        assertEquals(second.id(), OwnedMountRegistry.get(rider, "horse").id(), "selling the riding horse picks another");
    }

    @Test
    void aSaveFromBeforeSeveralHorsesKeepsItsHorse(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("owned_mounts.json");
        UUID rider = UUID.randomUUID();
        Files.writeString(file, "{\"mounts\":[{\"owner\":\"" + rider + "\",\"type\":\"horse\",\"generation\":4,"
            + "\"levels\":{\"speed\":2},\"design\":{\"coat\":\"black\"}}]}");
        OwnedMountRegistry.useFileForTest(file);
        OwnedMountRecord old = OwnedMountRegistry.get(rider, "horse");
        assertNotNull(old, "the old horse is the riding horse");
        assertEquals(OwnedMountRecord.LEGACY_ID, old.id());
        assertEquals(2, old.level(MountStat.SPEED));
        assertEquals("black", old.design().get("coat"));
        assertTrue(old.nameIndex() >= 0, "the old horse is given a name");
        OwnedMountComponent oldCopy = new OwnedMountComponent(); // an entity spawned before mounts had ids
        assertEquals(OwnedMountRecord.LEGACY_ID, oldCopy.mountId());
        assertEquals(OwnedMountRules.Verdict.KEEP, OwnedMountRules.verdict(old, 4L, 0L));

        OwnedMountRegistry.create(rider, "horse", null);
        OwnedMountRegistry.remove(rider, "horse", OwnedMountRecord.LEGACY_ID);
        assertNull(OwnedMountRegistry.byId(rider, "horse", OwnedMountRecord.LEGACY_ID));
        assertEquals(OwnedMountRules.Verdict.REMOVE_STALE, OwnedMountRules.verdict(null, 4L, 0L), "a sold old horse's copy goes away");
    }

    @Test
    void wrenPaysHalfThePriceAndHalfOfTheLessons() throws Exception {
        var horse = MountTypeCatalog.parse(new java.io.StringReader(java.nio.file.Files.readString(
            java.nio.file.Path.of("src/main/resources/Server/Aetherhaven/Mounts/horse.json"))));
        assertEquals(30L, com.hexvane.aetherhaven.stables.StablesPolicy.sellPrice(horse, java.util.Map.of()));
        // Speed 2 cost 40 + 70; Jump 1 cost 40.
        assertEquals((60L + 40L + 70L + 40L) / 2, com.hexvane.aetherhaven.stables.StablesPolicy.sellPrice(horse, java.util.Map.of("speed", 2, "jump", 1)));
        assertEquals(6, horse.maxOwned());
    }

    @Test
    void whistledHorseIsMountableThroughMidnightAndCannotNap() throws Exception {
        var horse = MountTypeCatalog.parse(new StringReader(Files.readString(RESOURCES.resolve("Server/Aetherhaven/Mounts/horse.json"))));
        var role = RESOURCES.resolve("Server/NPC/Roles/Aetherhaven/" + horse.role() + ".json");
        var settings = JsonParser.parseString(Files.readString(role)).getAsJsonObject().getAsJsonObject("Modify");
        var hours = settings.getAsJsonArray("DayTimePeriod");
        assertEquals(0, hours.get(0).getAsDouble());
        assertEquals(24, hours.get(1).getAsDouble());
        assertEquals(0, settings.get("DayTimeNapWeight").getAsInt());
        assertTrue(settings.get("IsMountable").getAsBoolean());
    }

    @Test
    void riddenJumpProgressesToThreeBlocksAtFullTraining() throws Exception {
        var horse = MountTypeCatalog.parse(new StringReader(Files.readString(RESOURCES.resolve("Server/Aetherhaven/Mounts/horse.json"))));
        var jump = horse.stat(MountStat.JUMP);
        assertEquals(5, jump.maxLevel());
        float previous = 0f;
        for (int level = 0; level <= jump.maxLevel(); level++) {
            float force = OwnedMountRules.jumpForce(14f, jump, level);
            assertTrue(force > previous);
            previous = force;
        }
        assertEquals(3.0, previous * previous / (2 * com.hypixel.hytale.server.core.modules.physics.util.PhysicsConstants.GRAVITY_ACCELERATION), 0.001);
        assertEquals(previous, OwnedMountRules.jumpForce(14f, jump, 99));
        assertEquals(14f, OwnedMountRules.jumpForce(14f, null, 0));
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
