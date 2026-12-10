package com.hexvane.aetherhaven.visitor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.hexvane.aetherhaven.hud.AetherhavenCalendar.Season;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

public final class VisitingMerchantServiceTest {
    private static final UUID TOWN = UUID.fromString("6f1c2a5e-3b7d-4c11-9a0e-2d4f8b6c1e77");

    private static VisitingMerchantDefinition merchant(String id, int chance, Season... seasons) {
        return new VisitingMerchantDefinition(id, "Role_" + id, EnumSet.copyOf(List.of(seasons)), chance, 9, 18, null);
    }

    @Test
    void aDaysRollNeverChangesAndComesUpAboutAsOftenAsItsChance() {
        int hits = 0;
        for (long day = 0; day < 4000; day++) {
            int r = VisitingMerchantService.roll(TOWN, day, "santa");
            assertEquals(r, VisitingMerchantService.roll(TOWN, day, "santa"));
            assertTrue(r >= 0 && r < 100);
            if (r < 30) {
                hits++;
            }
        }
        assertTrue(hits > 1000 && hits < 1400, "30% chance came up " + hits + " times in 4000 days");
    }

    @Test
    void onlyMerchantsOfTheSeasonComeAndNeverTwoAtOnce() {
        VisitingMerchantDefinition always = merchant("santa", 100, Season.WINTER);
        assertNull(VisitingMerchantService.pickForDay(TOWN, 10, Season.SUMMER, List.of(always)));
        assertEquals(always, VisitingMerchantService.pickForDay(TOWN, 10, Season.WINTER, List.of(always)));
        VisitingMerchantDefinition other = merchant("another", 100, Season.WINTER);
        // Both would come: the first by id arrives and the other stays away.
        assertEquals(other, VisitingMerchantService.pickForDay(TOWN, 10, Season.WINTER, List.of(always, other)));
        assertNull(VisitingMerchantService.pickForDay(TOWN, 10, Season.WINTER, List.of(merchant("never", 0, Season.WINTER))));
    }

    @Test
    void filesWithoutARoleOrWithBackwardsHoursAreLeftOut() {
        Gson gson = new Gson();
        VisitingMerchantCatalog.replace(List.of(
            gson.fromJson("{\"id\":\"Santa\",\"npcRoleId\":\"R\",\"seasons\":[\"winter\"],\"chancePercent\":40}", VisitingMerchantCatalog.FileShape.class),
            gson.fromJson("{\"id\":\"noRole\"}", VisitingMerchantCatalog.FileShape.class),
            gson.fromJson("{\"id\":\"late\",\"npcRoleId\":\"R\",\"startHour\":20,\"endHour\":8}", VisitingMerchantCatalog.FileShape.class),
            gson.fromJson("{\"id\":\"any\",\"npcRoleId\":\"R\"}", VisitingMerchantCatalog.FileShape.class)));
        assertEquals(2, VisitingMerchantCatalog.all().size());
        VisitingMerchantDefinition santa = VisitingMerchantCatalog.get("santa");
        assertNotNull(santa);
        assertEquals(EnumSet.of(Season.WINTER), santa.seasons());
        assertEquals(40, santa.chancePercent());
        assertEquals(EnumSet.allOf(Season.class), VisitingMerchantCatalog.get("any").seasons());
        VisitingMerchantCatalog.replace(List.of());
    }

    @Test
    void theGingerbreadPacksSantaReadsAsAWinterVisitor() throws IOException {
        Path file = Path.of("addons", "Gingerbread", "Server", "Aetherhaven", "VisitingMerchants", "santa.json");
        VisitingMerchantDefinition santa =
            new Gson().fromJson(Files.readString(file), VisitingMerchantCatalog.FileShape.class).toDefinition();
        assertNotNull(santa);
        assertEquals(EnumSet.of(Season.WINTER), santa.seasons());
        Path role = Path.of("addons", "Gingerbread", "Server", "NPC", "Roles", "Aetherhaven_Gingerbread", santa.npcRoleId() + ".json");
        assertTrue(Files.exists(role), "role file " + role);
    }
}
