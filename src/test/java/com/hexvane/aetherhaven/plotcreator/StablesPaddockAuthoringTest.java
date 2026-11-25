package com.hexvane.aetherhaven.plotcreator;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hexvane.aetherhaven.construction.ConstructionDefinition;
import com.hexvane.aetherhaven.construction.PrefabLocalOffset;
import com.hexvane.aetherhaven.construction.PrefabYaw;
import com.hexvane.aetherhaven.stables.StablesPaddock;
import com.hexvane.aetherhaven.stables.StablesPolicy;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.joml.Vector3i;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The Stables' horse spot is authored, required, saved, previewed and used the same way as barn pens. */
@Tag("crossmod")
class StablesPaddockAuthoringTest {
    private static final Path RESOURCES = Path.of("src/main/resources");
    @TempDir Path dir;
    private final Gson gson = new Gson();

    private PlotCreatorDraft stables(String id) {
        var d = new PlotCreatorDraft();
        d.setConstructionId(id);
        d.setDisplayName("Stables");
        d.setPrefabPath("Stables.prefab.json");
        d.setPrefabFileName("Stables.prefab.json");
        d.setRotationYaw("None");
        d.setKinds(List.of(PlotBuildingKind.WORK));
        d.setPlotAnchor(new Vector3i(0, 100, 0));
        d.setCornerFirst(new Vector3i(-8, 99, -6));
        d.setCornerSecond(new Vector3i(8, 108, 6));
        d.setPlotAnchorOffset(new int[] {0, 1, 0});
        d.setSelfBuildGameDays(1);
        return d;
    }

    private PlotInstance placed(int x, int y, int z, Rotation yaw) {
        return gson.fromJson("{\"plotId\":\"" + UUID.randomUUID() + "\",\"constructionId\":\"plot_stables\",\"state\":\"COMPLETE\","
            + "\"prefabAnchorX\":" + x + ",\"prefabAnchorY\":" + y + ",\"prefabAnchorZ\":" + z + ",\"prefabYaw\":\"" + yaw.name() + "\"}",
            PlotInstance.class);
    }

    @Test
    void theStablesAndEveryVariantMustMarkOneHorseSpotInBothWriters() throws Exception {
        var d = stables("plot_stables");
        assertTrue(PlotCreatorStablesPaddock.required(d, null));
        var steps = PlotBuildingKindRequirements.forDraft(d, null);
        assertTrue(steps.stream().anyMatch(r -> r.type() == PlotCreatorSubstepType.HORSE_PADDOCK && r.minCount() == 1));
        assertEquals("horsePaddockRequired", PlotCreatorProductionRules.validationError(d, null));
        assertThrows(java.io.IOException.class, () -> PlotCreatorJsonWriter.writeBuilding(dir.resolve("new.json"), d));
        assertThrows(java.io.IOException.class, () -> BuildingEditorJsonWriter.writeMerged(dir.resolve("edit.json"), d, Map.of()));

        assertFalse(PlotCreatorStablesPaddock.place(d, new int[] {2, 0, 3}, 0f));
        assertNull(PlotCreatorProductionRules.validationError(d, null));
        assertTrue(PlotCreatorStablesPaddock.place(d, new int[] {-2, 0, 2}, 90f), "Marking again moves the spot");
        assertEquals(1, d.getPois().size());

        // The three by three must fit inside the bounds, and a second spot is not allowed.
        PlotCreatorStablesPaddock.place(d, new int[] {8, 0, 3}, 0f);
        assertEquals("horsePaddockRequired", PlotCreatorProductionRules.validationError(d, null));
        PlotCreatorStablesPaddock.place(d, new int[] {2, 0, 3}, 0f);
        var extra = new PlotCreatorPoiDraft();
        extra.setLocal(-3, 0, 3);
        extra.setTags(List.of(StablesPaddock.TAG));
        d.getPois().add(extra);
        assertEquals("horsePaddockRequired", PlotCreatorProductionRules.validationError(d, null));
        d.getPois().remove(extra);

        // Required equipment cannot be unticked in the important-spot chooser.
        d.setImportantSpotsConfirmed(true);
        d.getSelectedSpots().clear();
        PlotCreatorProductionRules.enforceSelectedSpots(d);
        assertTrue(d.getSelectedSpots().contains(PlotCreatorSpotEntry.of(PlotCreatorSubstepType.HORSE_PADDOCK, 1)));

        var variant = stables("plot_community_stables");
        variant.setCountsAsConstructionIds(List.of(StablesPolicy.CONSTRUCTION_ID));
        assertTrue(PlotCreatorStablesPaddock.required(variant, null));
        assertEquals("horsePaddockRequired", PlotCreatorProductionRules.validationError(variant, null));

        var barn = stables("plot_barn");
        assertFalse(PlotCreatorStablesPaddock.required(barn, null));
        var decoration = stables("plot_stables");
        decoration.setKinds(List.of(PlotBuildingKind.DECORATION));
        assertFalse(PlotCreatorStablesPaddock.required(decoration, null));
    }

    @Test
    void theSpotReadsAsItsOwnMarkerAndNothingElse() {
        var d = stables("plot_stables");
        PlotCreatorStablesPaddock.place(d, new int[] {2, 0, 3}, 0f);
        var spot = d.getPois().getFirst();
        assertEquals(PlotCreatorSubstepType.HORSE_PADDOCK, PlotCreatorSpotMarkerCollector.resolvePoiTypePublic(spot));
        assertEquals(1, PlotCreatorValidator.countForRequirement(d,
            new PlotBuildingKindRequirements.SubstepRequirement(PlotCreatorSubstepType.HORSE_PADDOCK, 1)));
        for (var other : new PlotCreatorSubstepType[] {PlotCreatorSubstepType.WORK_POI, PlotCreatorSubstepType.BARN_PEN,
                PlotCreatorSubstepType.CLERK_STAND, PlotCreatorSubstepType.FUN_POI, PlotCreatorSubstepType.TOURIST_VISIT_POI})
            assertFalse(PlotCreatorValidator.matchesPoiRequirement(spot,
                new PlotBuildingKindRequirements.SubstepRequirement(other, 1)), other.name());
        assertEquals("Horse appears here", PlotCreatorSpotMarkerVisuals.nameplateText(PlotCreatorSubstepType.HORSE_PADDOCK, null));
        assertEquals(PlotCreatorSpotMarkerVisuals.textureFor(PlotCreatorSubstepType.BARN_PEN),
            PlotCreatorSpotMarkerVisuals.textureFor(PlotCreatorSubstepType.HORSE_PADDOCK));
        // Adjust or remove takes off exactly this marker.
        var cell = PlotCreatorLocalCoords.toWorldBlock(d, new int[] {2, 0, 3});
        assertTrue(PlotCreatorSpotRemoval.remove(d, new PlotCreatorSpotRemoval.Spot(PlotCreatorSubstepType.HORSE_PADDOCK, null, cell)));
        assertTrue(d.getPois().isEmpty());
    }

    @Test
    void theSpaceRuleIsTheSalesThreeByThreeFourHigh() {
        var at = new Vector3i(10, 64, 10);
        PlotCreatorStablesPaddock.Cells open = new PlotCreatorStablesPaddock.Cells() {
            public boolean inside(int x, int y, int z) { return true; }
            public boolean floor(int x, int y, int z) { return true; }
            public boolean empty(int x, int y, int z) { return true; }
        };
        assertNull(PlotCreatorStablesPaddock.spaceError(at, open));
        // A post in the corner of the three by three, at the top of the four-high space.
        assertEquals("horsePaddockBlocked", PlotCreatorStablesPaddock.spaceError(at, new PlotCreatorStablesPaddock.Cells() {
            public boolean inside(int x, int y, int z) { return true; }
            public boolean floor(int x, int y, int z) { return true; }
            public boolean empty(int x, int y, int z) { return !(x == 11 && z == 9 && y == 67); }
        }));
        // A cell above the space is no concern.
        assertNull(PlotCreatorStablesPaddock.spaceError(at, new PlotCreatorStablesPaddock.Cells() {
            public boolean inside(int x, int y, int z) { return true; }
            public boolean floor(int x, int y, int z) { return true; }
            public boolean empty(int x, int y, int z) { return y != 68; }
        }));
        assertEquals("horsePaddockBlocked", PlotCreatorStablesPaddock.spaceError(at, new PlotCreatorStablesPaddock.Cells() {
            public boolean inside(int x, int y, int z) { return x < 11; }
            public boolean floor(int x, int y, int z) { return true; }
            public boolean empty(int x, int y, int z) { return true; }
        }));
        assertEquals("horsePaddockBlocked", PlotCreatorStablesPaddock.spaceError(at, new PlotCreatorStablesPaddock.Cells() {
            public boolean inside(int x, int y, int z) { return true; }
            public boolean floor(int x, int y, int z) { return !(x == 9 && z == 11); }
            public boolean empty(int x, int y, int z) { return true; }
        }));
    }

    @Test
    void saveLoadAndEditKeepTheSpotAndItsFacing() throws Exception {
        var d = stables("plot_stables");
        PlotCreatorStablesPaddock.place(d, new int[] {2, 0, 3}, 90f);
        Path file = dir.resolve("plot_stables.json");
        PlotCreatorJsonWriter.writeBuilding(file, d);
        var def = gson.fromJson(Files.readString(file), ConstructionDefinition.class);
        var spot = StablesPaddock.spot(def);
        assertTrue(spot.authored());
        assertEquals(List.of(2, 0, 3, 90), List.of(spot.x(), spot.y(), spot.z(), (int) spot.yawDegrees()));

        // Building Editor: load, save merged, and the spot is still there exactly once.
        var edited = stables("plot_stables");
        PlotCreatorDraftLoader.loadIntoDraft(edited, def);
        assertTrue(edited.getSelectedSpots().contains(PlotCreatorSpotEntry.of(PlotCreatorSubstepType.HORSE_PADDOCK, 1)));
        assertNull(PlotCreatorProductionRules.validationError(edited, null));
        BuildingEditorJsonWriter.writeMerged(file, edited, new LinkedHashMap<>(BuildingEditorJsonWriter.loadSnapshot(file)));
        var again = gson.fromJson(Files.readString(file), ConstructionDefinition.class);
        assertEquals(spot, StablesPaddock.spot(again));
        long count = JsonParser.parseString(Files.readString(file)).getAsJsonObject().getAsJsonArray("pois").asList().stream()
            .filter(p -> p.getAsJsonObject().getAsJsonArray("tags").toString().contains(StablesPaddock.TAG)).count();
        assertEquals(1, count);
    }

    @Test
    void thePreviewStandsAndFacesWhereTheSoldHorseWillAtEveryRotation() {
        var d = stables("plot_stables");
        PlotCreatorStablesPaddock.place(d, new int[] {2, 0, 3}, 37f);
        var def = gson.fromJson("{\"id\":\"plot_stables\",\"pois\":[{\"localX\":2,\"localY\":0,\"localZ\":3,"
            + "\"tags\":[\"HORSE_PADDOCK\"],\"interactionTargetYawDegrees\":37.0}]}", ConstructionDefinition.class);
        var spot = StablesPaddock.spot(def);
        for (Rotation yaw : List.of(Rotation.None, Rotation.Ninety, Rotation.OneEighty, Rotation.TwoSeventy)) {
            d.setRotationYaw(yaw.name());
            var marker = PlotCreatorSpotMarkerCollector.collect(d, null, null).stream()
                .filter(m -> m.type() == PlotCreatorSubstepType.HORSE_PADDOCK).findFirst().orElseThrow();
            assertEquals(PlotCreatorLocalCoords.toWorldBlock(d, new int[] {2, 0, 3}), new Vector3i(marker.x(), marker.y(), marker.z()));
            var plot = placed(100, 64, 200, yaw);
            assertEquals(StablesPaddock.worldYawRadians(spot, plot), marker.facingYawWorldRadians(), 1e-6, yaw.name());
            assertEquals(PrefabYaw.worldFromPrefabLocal(yaw, (float) Math.toRadians(37)), StablesPaddock.worldYawRadians(spot, plot), 1e-6);
            // The sold horse stands on the authored cell turned with the building, exactly as its blocks are.
            assertEquals(new Vector3i(100, 64, 200).add(PrefabLocalOffset.rotate(yaw, 2, 0, 3)), StablesPaddock.worldCell(spot, plot));
        }
    }

    @Test
    void aStablesSavedBeforeTheSpotExistedKeepsTheOldPaddockSpot() {
        var old = gson.fromJson("{\"id\":\"plot_community_stables\",\"pois\":[{\"localX\":-5,\"localY\":0,\"localZ\":-2,"
            + "\"tags\":[\"WORK\"]}]}", ConstructionDefinition.class);
        var spot = StablesPaddock.spot(old);
        assertFalse(spot.authored());
        assertEquals(List.of(StablesPolicy.PADDOCK_LOCAL_X, StablesPolicy.PADDOCK_LOCAL_Y, StablesPolicy.PADDOCK_LOCAL_Z),
            List.of(spot.x(), spot.y(), spot.z()));
        assertFalse(StablesPaddock.spot(null).authored());
        var unbuilt = gson.fromJson("{\"plotId\":\"" + UUID.randomUUID() + "\",\"constructionId\":\"plot_stables\",\"state\":\"BLUEPRINTING\"}",
            PlotInstance.class);
        assertNull(StablesPaddock.worldCell(spot, unbuilt));
    }

    @Test
    void theShippedStablesMarksItsSpotOnClearOpenGroundThatWrenCanWalkTo() throws Exception {
        JsonObject building = JsonParser.parseString(
            Files.readString(RESOURCES.resolve("Server/Aetherhaven/Buildings/plot_stables.json"))).getAsJsonObject();
        var def = gson.fromJson(building, ConstructionDefinition.class);
        var spot = StablesPaddock.spot(def);
        assertTrue(spot.authored(), "The shipped Stables must author its horse spot");
        assertEquals(List.of(StablesPolicy.PADDOCK_LOCAL_X, StablesPolicy.PADDOCK_LOCAL_Y, StablesPolicy.PADDOCK_LOCAL_Z),
            List.of(spot.x(), spot.y(), spot.z()), "The authored spot keeps the old default");
        var min = building.getAsJsonObject("boundsLocal").getAsJsonArray("min");
        var max = building.getAsJsonObject("boundsLocal").getAsJsonArray("max");

        var cells = new HashMap<String, String>();
        JsonObject prefab = JsonParser.parseString(Files.readString(RESOURCES.resolve("Server/Prefabs/" + def.getPrefabPath()),
            StandardCharsets.UTF_8)).getAsJsonObject();
        for (var e : prefab.getAsJsonArray("blocks")) {
            JsonObject b = e.getAsJsonObject();
            cells.put(b.get("x").getAsInt() + "," + b.get("y").getAsInt() + "," + b.get("z").getAsInt(), b.get("name").getAsString());
        }
        var fluids = new java.util.HashSet<String>();
        if (prefab.has("fluids")) for (var e : prefab.getAsJsonArray("fluids")) {
            JsonObject f = e.getAsJsonObject();
            fluids.add(f.get("x").getAsInt() + "," + f.get("y").getAsInt() + "," + f.get("z").getAsInt());
        }
        var at = new Vector3i(spot.x(), spot.y(), spot.z());
        String err = PlotCreatorStablesPaddock.spaceError(at, new PlotCreatorStablesPaddock.Cells() {
            public boolean inside(int x, int y, int z) {
                return x >= min.get(0).getAsInt() && x <= max.get(0).getAsInt() && y >= min.get(1).getAsInt()
                    && y <= max.get(1).getAsInt() && z >= min.get(2).getAsInt() && z <= max.get(2).getAsInt();
            }
            public boolean floor(int x, int y, int z) {
                String below = cells.get(x + "," + (y - 1) + "," + z);
                return below != null && !"Empty".equals(below) && !fluids.contains(x + "," + (y - 1) + "," + z);
            }
            public boolean empty(int x, int y, int z) {
                return "Empty".equals(cells.get(x + "," + y + "," + z)) && !fluids.contains(x + "," + y + "," + z);
            }
        });
        assertNull(err, "The shipped horse spot must have the sale's clear three by three");

        // Walk the ground floor from outside the paddock gate: the horse spot, the tack room door, Wren's work spot
        // and every stall must be reachable on foot (doors and gates open; nothing stacked in a doorway).
        var reach = new java.util.HashSet<String>();
        var queue = new java.util.ArrayDeque<int[]>();
        queue.add(new int[] {0, 7});
        reach.add("0,7");
        while (!queue.isEmpty()) {
            int[] c = queue.poll();
            for (int[] step : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                int x = c[0] + step[0], z = c[1] + step[1];
                if (x < -9 || x > 9 || z < -7 || z > 7 || reach.contains(x + "," + z)) continue;
                if (!walkable(cells, fluids, x, z)) continue;
                reach.add(x + "," + z);
                queue.add(new int[] {x, z});
            }
        }
        var work = def.getPois().stream().filter(p -> p.getTags().contains("WORK")).findFirst().orElseThrow();
        assertTrue(reach.contains(work.getLocalX() + "," + work.getLocalZ()), "Wren's work spot must be reachable on foot");
        assertTrue(reach.contains(spot.x() + "," + spot.z()), "The horse spot must be reachable");
        for (String stall : List.of("-1,-2", "2,-2", "5,-2")) assertTrue(reach.contains(stall), "stall " + stall);
        int[] shelf = def.getManagementBlockLocalPos();
        assertTrue(List.of(new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}).stream()
            .anyMatch(s -> reach.contains((shelf[0] + s[0]) + "," + (shelf[2] + s[1]))), "The records shelf must be reachable");
    }

    private static boolean walkable(Map<String, String> cells, java.util.Set<String> fluids, int x, int z) {
        String floor = cells.get(x + ",-1," + z);
        if (floor != null && ("Empty".equals(floor) || fluids.contains(x + ",-1," + z))) return false;
        for (int y = 0; y <= 1; y++) {
            String key = x + "," + y + "," + z;
            String n = cells.get(key);
            if (fluids.contains(key)) return false;
            if (n == null || "Empty".equals(n) || n.contains("Door") || n.contains("Fence_Gate") || n.startsWith("Plant_Flower")) continue;
            return false;
        }
        return true;
    }
}
