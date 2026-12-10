package com.hexvane.aetherhaven.stables.mount;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hexvane.aetherhaven.stables.mount.MountDesignPlan.Asset;
import com.hexvane.aetherhaven.stables.mount.MountDesignPlan.Attachment;
import com.hexvane.aetherhaven.stables.mount.MountDesignPlan.Group;
import com.hexvane.aetherhaven.stables.mount.MountDesignPlan.Resolved;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

class MountDesignPlanTest {
    private static final String MODEL = "NPC/Livestock/Horse/Models/Model.blockymodel";
    private static final String COAT = "NPC/Livestock/Horse/Models/Texture.png";
    private static final Attachment SADDLE = new Attachment("NPC/Livestock/Horse/Attachments/Saddle.blockymodel", "NPC/Livestock/Horse/Attachments/Saddle_Texture.png", null, null);
    private static final Attachment GREY = mane("Grey");
    private static final Attachment BLACK = mane("Black");

    private static Attachment mane(String colour) {
        return new Attachment("NPC/Livestock/Horse/Attachments/Mane.blockymodel", "NPC/Livestock/Horse/Attachments/Mane_" + colour + ".png", null, null);
    }

    private static Map<String, Map<String, Attachment>> hair(Map<String, Attachment> options) {
        return Map.of("Hair", options);
    }

    /** The two vanilla horse assets: the same coat, one with a saddle by default. */
    private static List<Asset> vanilla() {
        Map<String, Attachment> manes = new LinkedHashMap<>();
        manes.put("Grey", GREY);
        manes.put("Black", BLACK);
        List<Asset> assets = new ArrayList<>();
        assets.add(new Asset("Horse_Tamed", MODEL, COAT, null, null, List.of(SADDLE), hair(manes)));
        assets.add(new Asset("Cow", "NPC/Livestock/Cow/Models/Model.blockymodel", "Cow.png", null, null, List.of(), Map.of()));
        assets.add(new Asset("Horse", MODEL, COAT, null, null, List.of(), hair(manes)));
        return assets;
    }

    private static MountDesignPlan plan(List<Asset> assets) {
        MountDesignPlan plan = MountDesignPlan.detect("Horse", assets, set -> "Fur".equals(set) ? List.of("Bay", "Dun", "Grey") : List.of());
        assertNotNull(plan);
        return plan;
    }

    private static Group group(List<Group> groups, String id) {
        return groups.stream().filter(g -> g.id().equals(id)).findFirst().orElseThrow(() -> new AssertionError("no group " + id));
    }

    @Test
    void vanillaHorseOffersOneCoatTwoManesAndASaddle() {
        List<Group> groups = plan(vanilla()).groups(Map.of());
        assertEquals(List.of("coat", "set:Hair", "add:Saddle"), groups.stream().map(Group::id).toList());
        assertEquals(List.of("Horse"), group(groups, "coat").options().stream().map(o -> o.id()).toList());
        assertEquals(List.of("Black", "Grey"), group(groups, "set:Hair").options().stream().map(o -> o.id()).toList());
        assertEquals(List.of("on", "off"), group(groups, "add:Saddle").options().stream().map(o -> o.id()).toList());
        assertTrue(group(groups, "add:Saddle").options().get(1).none());
    }

    @Test
    void saddledDesignUsesTheSaddledAssetSoTheSavedReferenceMatches() {
        Resolved resolved = plan(vanilla()).resolve(Map.of("set:Hair", "Grey", "add:Saddle", "on"));
        assertEquals("Horse_Tamed", resolved.assetId());
        assertEquals(Map.of("Hair", "Grey"), resolved.randomIds());
        assertTrue(MountDesignPlan.sameAttachments(resolved.attachments(), List.of(GREY, SADDLE)));

        Resolved bare = plan(vanilla()).resolve(Map.of("set:Hair", "Black", "add:Saddle", "off"));
        assertEquals("Horse", bare.assetId());
        assertTrue(MountDesignPlan.sameAttachments(bare.attachments(), List.of(BLACK)));
    }

    @Test
    void anotherPacksCoatAndManeAppearByThemselves() {
        List<Asset> assets = vanilla();
        Attachment cream = mane("Cream");
        assets.add(new Asset("Horse_Palomino", MODEL, "Mods/Palomino.png", null, null, List.of(), hair(Map.of("Cream", cream))));
        MountDesignPlan plan = plan(assets);
        List<Group> groups = plan.groups(Map.of());
        assertEquals(List.of("Horse", "Horse_Palomino"), group(groups, "coat").options().stream().map(o -> o.id()).toList());
        assertEquals(List.of("Black", "Cream", "Grey"), group(groups, "set:Hair").options().stream().map(o -> o.id()).toList());

        // A mane from the other pack on the vanilla coat: worn, though the vanilla asset cannot save it as a random pick.
        Resolved mixed = plan.resolve(Map.of("coat", "Horse", "set:Hair", "Cream", "add:Saddle", "off"));
        assertEquals("Horse", mixed.assetId());
        assertTrue(mixed.randomIds().isEmpty());
        assertTrue(MountDesignPlan.sameAttachments(mixed.attachments(), List.of(cream)));
    }

    @Test
    void picksANoLongerLoadedPackOfferedFallBackPartByPart() {
        Resolved resolved = plan(vanilla()).resolve(Map.of("coat", "Horse_Unicorn", "set:Hair", "Rainbow", "add:Saddle", "off"));
        assertEquals("Horse", resolved.picks().get("coat"));
        assertEquals("Black", resolved.picks().get("set:Hair"));
        assertEquals("off", resolved.picks().get("add:Saddle"));
    }

    @Test
    void gradientCoatsGetAColourRowAndKeepTheChosenGradient() {
        List<Asset> assets = new ArrayList<>(vanilla());
        assets.removeIf(a -> a.id().equals("Horse"));
        assets.add(new Asset("Horse", MODEL, "Greyscale.png", "Fur", "Bay", List.of(), Map.of()));
        MountDesignPlan plan = plan(assets);
        Group colours = group(plan.groups(Map.of()), "tint:coat");
        assertEquals(List.of("Bay", "Dun", "Grey"), colours.options().stream().map(o -> o.id()).toList());
        assertEquals("Bay", plan.resolve(Map.of()).coatGradientId());
        assertEquals("Dun", plan.resolve(Map.of("tint:coat", "Dun")).coatGradientId());
        assertEquals("Bay", plan.resolve(Map.of("tint:coat", "Purple")).coatGradientId());
    }

    @Test
    void surpriseMeAlwaysGivesAWholeValidDesign() {
        MountDesignPlan plan = plan(vanilla());
        for (int seed = 0; seed < 20; seed++) {
            Map<String, String> picks = plan.random(new Random(seed));
            assertEquals(picks, plan.resolve(picks).picks());
            assertTrue(picks.keySet().containsAll(List.of("coat", "set:Hair", "add:Saddle")));
        }
    }

    @Test
    void missingAppearanceMeansNoDesigner() {
        assertNull(MountDesignPlan.detect("Camel", vanilla(), set -> List.of()));
    }

    @Test
    void attachmentsCompareInAnyOrder() {
        assertTrue(MountDesignPlan.sameAttachments(List.of(SADDLE, GREY), List.of(GREY, SADDLE)));
        assertFalse(MountDesignPlan.sameAttachments(List.of(SADDLE, GREY), List.of(BLACK, SADDLE)));
        assertFalse(MountDesignPlan.sameAttachments(List.of(SADDLE), List.of(SADDLE, GREY)));
        assertEquals("Saddle", SADDLE.name());
    }
}
