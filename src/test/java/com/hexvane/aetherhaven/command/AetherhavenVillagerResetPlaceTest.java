package com.hexvane.aetherhaven.command;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.hexvane.aetherhaven.outpost.OutpostRecord;
import com.hexvane.aetherhaven.town.TownRecord;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** {@code /ah villager reset} resets an outpost's residents inside its land and the town's villagers anywhere else. */
class AetherhavenVillagerResetPlaceTest {
    private static TownRecord town() {
        return new TownRecord(UUID.randomUUID(), UUID.randomUUID(), "default", 0, 64, 0, 1, 4, 1_700_000_000_000L);
    }

    private static OutpostRecord outpost(TownRecord town, int cx, int cz, int radius) {
        OutpostRecord o = new OutpostRecord(UUID.randomUUID(), UUID.randomUUID(), cx, cz, radius, 64);
        town.addOutpost(o);
        return o;
    }

    @Test
    void insideAnOutpostRingTheOutpostIsReset() {
        TownRecord town = town();
        OutpostRecord fort = outpost(town, 500, 500, 20);
        AetherhavenVillagerCommand.ResetPlace at = AetherhavenVillagerCommand.resetPlaceAt(town, List.of(town), 510, 495);
        assertSame(town, at.town());
        assertSame(fort, at.outpost());
        // The ring edge counts as inside.
        assertSame(fort, AetherhavenVillagerCommand.resetPlaceAt(town, List.of(town), 520, 500).outpost());
    }

    @Test
    void outsideEveryRingTheTownIsReset() {
        TownRecord town = town();
        outpost(town, 500, 500, 20);
        AetherhavenVillagerCommand.ResetPlace at = AetherhavenVillagerCommand.resetPlaceAt(town, List.of(town), 521, 500);
        assertSame(town, at.town());
        assertNull(at.outpost());
        assertNull(AetherhavenVillagerCommand.resetPlaceAt(town(), List.of(), 0, 0).outpost(), "a town with no outposts");
    }

    @Test
    void negativeCoordinatesAndAnotherTownOfThePlayer() {
        TownRecord target = town();
        TownRecord other = town();
        OutpostRecord far = outpost(other, -300, -300, 10);
        AetherhavenVillagerCommand.ResetPlace at =
            AetherhavenVillagerCommand.resetPlaceAt(target, List.of(target, other), -305, -298);
        assertSame(other, at.town(), "the outpost's own town is the one reset");
        assertSame(far, at.outpost());
    }
}
