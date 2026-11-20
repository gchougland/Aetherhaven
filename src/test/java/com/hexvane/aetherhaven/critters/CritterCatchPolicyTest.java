package com.hexvane.aetherhaven.critters;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hexvane.aetherhaven.ui.ToolKeyPrompts;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("curiosities")
class CritterCatchPolicyTest {
    private static final Path RES = Path.of("src/main/resources");
    private static final Path DATA = RES.resolve("Server/Aetherhaven/Critters/critters.json");
    private static final Path ITEMS = RES.resolve("Server/Item/Items/Aetherhaven");
    private static final Path LANG = RES.resolve("Server/Languages/en-US/aetherhaven_critters.lang");
    private static final Path WING = RES.resolve("Server/Aetherhaven/Museum/Wings/vivarium.json");
    private static final Path ROLES = Path.of("../_notes/v5/vanilla_npc_roles_0.7.7.txt");

    private static CritterCatalog shipped() throws IOException {
        List<CritterCatalog.Entry> entries = new ArrayList<>();
        CritterCatalog.read(Files.newBufferedReader(DATA, StandardCharsets.UTF_8), entries, DATA.toString());
        return new CritterCatalog(entries);
    }

    private static CritterCatchPolicy.Target wild(String role) {
        return new CritterCatchPolicy.Target(role, false, false, false, false, false, false, false);
    }

    @Test
    void theShippedListHasTheSevenCrittersAndTenToFourteenInAll() throws IOException {
        CritterCatalog catalog = shipped();
        assertTrue(catalog.all().size() >= 10 && catalog.all().size() <= 14, "count " + catalog.all().size());
        for (String role : List.of("Frog_Blue", "Frog_Green", "Frog_Orange", "Gecko", "Meerkat", "Mouse", "Squirrel")) {
            assertNotNull(catalog.byRole(role), role);
        }
        Set<String> items = new HashSet<>();
        for (CritterCatalog.Entry e : catalog.all()) {
            assertTrue(e.itemId().startsWith("Aetherhaven_Critter_"), e.itemId());
            assertTrue(items.add(e.itemId()), "duplicate item " + e.itemId());
            assertTrue(e.catchChance() > 0 && e.catchChance() <= 1, e.roleId());
        }
    }

    @Test
    void aSeededSwingCatchesOrEscapesByTheListedChance() throws IOException {
        CritterCatalog catalog = shipped();
        Random random = new Random(42L);
        int caught = 0;
        int escaped = 0;
        for (int i = 0; i < 2000; i++) {
            CritterCatchPolicy.Outcome o = CritterCatchPolicy.swing(catalog, wild("Squirrel"), random);
            if (o == CritterCatchPolicy.Outcome.CAUGHT) {
                caught++;
            } else {
                assertEquals(CritterCatchPolicy.Outcome.ESCAPED, o);
                escaped++;
            }
        }
        double rate = caught / 2000.0;
        assertEquals(catalog.byRole("Squirrel").catchChance(), rate, 0.05);
        assertTrue(escaped > 0);
        // The same seed gives the same result every time.
        assertEquals(
            CritterCatchPolicy.swing(catalog, wild("Frog_Green"), new Random(7L)),
            CritterCatchPolicy.swing(catalog, wild("Frog_Green"), new Random(7L)));
    }

    @Test
    void anUnlistedCreatureIsNotACritter() throws IOException {
        CritterCatalog catalog = shipped();
        assertEquals(CritterCatchPolicy.Outcome.NOT_A_CRITTER, CritterCatchPolicy.swing(catalog, wild("Bear_Grizzly"), new Random(1)));
        assertEquals(CritterCatchPolicy.Outcome.NOT_A_CRITTER, CritterCatchPolicy.swing(catalog, wild("Pig"), new Random(1)));
    }

    @Test
    void nothingTiedToATownABarnOrAPlayerIsEverCaught() throws IOException {
        CritterCatalog catalog = shipped();
        Random alwaysCatch = new Random(0) {
            @Override
            public double nextDouble() {
                return 0.0;
            }
        };
        List<CritterCatchPolicy.Target> protectedTargets = List.of(
            new CritterCatchPolicy.Target("Rabbit", true, false, false, false, false, false, false),
            new CritterCatchPolicy.Target("Rabbit", false, true, false, false, false, false, false),
            new CritterCatchPolicy.Target("Rabbit", false, false, true, false, false, false, false),
            new CritterCatchPolicy.Target("Rabbit", false, false, false, true, false, false, false),
            new CritterCatchPolicy.Target("Rabbit", false, false, false, false, true, false, false),
            new CritterCatchPolicy.Target("Rabbit", false, false, false, false, false, true, false),
            wild("Aetherhaven_Barn_Rabbit"),
            wild("Aetherhaven_Ranch_Bluebird"),
            wild("Tamed_Rabbit"),
            wild("Temple_Frog_Green"),
            wild("Aetherhaven_Villager_Test"),
            wild(null));
        for (CritterCatchPolicy.Target t : protectedTargets) {
            assertEquals(CritterCatchPolicy.Outcome.PROTECTED, CritterCatchPolicy.swing(catalog, t, alwaysCatch), t.toString());
        }
        assertEquals(CritterCatchPolicy.Outcome.CAUGHT, CritterCatchPolicy.swing(catalog, wild("Rabbit"), alwaysCatch));
    }

    @Test
    void aCreatureThatWasJustKilledCannotBeNetted() throws IOException {
        CritterCatalog catalog = shipped();
        Random alwaysCatch = new Random(0) {
            @Override
            public double nextDouble() {
                return 0.0;
            }
        };
        CritterCatchPolicy.Target corpse = new CritterCatchPolicy.Target("Rabbit", false, false, false, false, false, false, true);
        assertTrue(CritterCatchPolicy.isProtected(corpse));
        assertEquals(CritterCatchPolicy.Outcome.PROTECTED, CritterCatchPolicy.swing(catalog, corpse, alwaysCatch));
    }

    @Test
    void onlyTownMembersCatchInsideATown() {
        assertTrue(CritterCatchPolicy.townAllowsCatch(false, false));
        assertTrue(CritterCatchPolicy.townAllowsCatch(true, true));
        assertFalse(CritterCatchPolicy.townAllowsCatch(true, false));
    }

    @Test
    void aDataFileCannotListAProtectedCreature() {
        String json = "{\"critters\":[{\"roleId\":\"Tamed_Rabbit\",\"itemId\":\"Aetherhaven_Critter_X\",\"catchChance\":1},"
            + "{\"roleId\":\"Aetherhaven_Guard\",\"itemId\":\"Aetherhaven_Critter_Y\"},"
            + "{\"roleId\":\"Mouse\",\"itemId\":\"Aetherhaven_Critter_Mouse\",\"catchChance\":7}]}";
        List<CritterCatalog.Entry> entries = new ArrayList<>();
        CritterCatalog.read(new StringReader(json), entries, "test");
        assertEquals(1, entries.size());
        assertEquals("Mouse", entries.getFirst().roleId());
        assertEquals(1.0, entries.getFirst().catchChance());
        CritterCatalog catalog = new CritterCatalog(entries);
        assertNotNull(CritterCatchPolicy.releasable(catalog, "Aetherhaven_Critter_Mouse"));
        assertNull(CritterCatchPolicy.releasable(catalog, "Aetherhaven_Critter_X"));
        assertNull(CritterCatchPolicy.releasable(catalog, null));
    }

    @Test
    void everyCritterHasAnItemNameDescriptionKeyPromptAndVivariumExhibit() throws IOException {
        CritterCatalog catalog = shipped();
        String lang = Files.readString(LANG, StandardCharsets.UTF_8);
        JsonObject wing = JsonParser.parseString(Files.readString(WING, StandardCharsets.UTF_8)).getAsJsonObject();
        assertEquals("vivarium", wing.get("id").getAsString());
        assertEquals(50, wing.get("order").getAsInt());
        Set<String> exhibits = new HashSet<>();
        for (JsonElement e : wing.getAsJsonArray("exhibits")) {
            JsonObject exhibit = e.getAsJsonObject();
            exhibits.add(exhibit.get("itemId").getAsString());
            String hint = exhibit.get("hintLangKey").getAsString();
            assertTrue(lang.contains("\n" + hint.substring("aetherhaven_critters.".length()) + " = "), hint);
        }
        assertEquals(catalog.all().size(), ToolKeyPrompts.CRITTER_ITEMS.size());
        for (CritterCatalog.Entry e : catalog.all()) {
            Path item = ITEMS.resolve(e.itemId() + ".json");
            assertTrue(Files.isRegularFile(item), e.itemId());
            JsonObject json = JsonParser.parseString(Files.readString(item, StandardCharsets.UTF_8)).getAsJsonObject();
            assertEquals("AetherhavenCrittersRelease", json.getAsJsonObject("Interactions").getAsJsonObject("Secondary")
                .getAsJsonArray("Interactions").get(0).getAsJsonObject().get("Type").getAsString());
            assertTrue(lang.contains("items." + e.itemId() + ".name = "), e.itemId());
            assertTrue(lang.contains("items." + e.itemId() + ".description = "), e.itemId());
            assertTrue(ToolKeyPrompts.CRITTER_ITEMS.contains(e.itemId()), e.itemId());
            assertTrue(exhibits.contains(e.itemId()), e.itemId() + " has no Vivarium exhibit");
        }
        assertTrue(Files.isRegularFile(ITEMS.resolve(CritterNetInteraction.NET_ITEM_ID + ".json")));
    }

    @Test
    void everyListedRoleIsAVanillaRole() throws IOException {
        if (!Files.isRegularFile(ROLES)) {
            return; // The 0.7.7 role list only exists on the build machine; /ah test critters checks a live server.
        }
        Set<String> roles = new HashSet<>();
        for (String line : Files.readAllLines(ROLES, StandardCharsets.UTF_8)) {
            String name = line.substring(line.lastIndexOf('/') + 1);
            roles.add(name.endsWith(".json") ? name.substring(0, name.length() - 5) : name);
        }
        for (CritterCatalog.Entry e : shipped().all()) {
            assertTrue(roles.contains(e.roleId()), e.roleId() + " is not a 0.7.7 role");
            assertFalse(CritterCatchPolicy.isProtectedRole(e.roleId()), e.roleId());
        }
    }
}
