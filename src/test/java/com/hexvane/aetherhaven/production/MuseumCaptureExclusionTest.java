package com.hexvane.aetherhaven.production;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.hypixel.hytale.builtin.tagset.TagSet;
import com.hypixel.hytale.builtin.tagset.TagSetPlugin;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * m2-fix-guard (hunt2 worlds 2, decision D9): the vanilla Capture Crate group matches {@code *Rabbit}, which took the
 * museum's rabbits out of their burrow without end. The crate view leaves out every museum creature role, the core
 * {@code Aetherhaven_Museum_*} ones and a pack's {@code <Pack>_Museum_*}, and keeps taking the wild ones.
 */
class MuseumCaptureExclusionTest {
    private record Group(String id, String[] includedTagSets, String[] excludedTagSets, String[] includedTags, String[] excludedTags)
        implements TagSet {
        public String getId() { return id; }
        public String[] getIncludedTagSets() { return includedTagSets; }
        public String[] getExcludedTagSets() { return excludedTagSets; }
        public String[] getIncludedTags() { return includedTags; }
        public String[] getExcludedTags() { return excludedTags; }
    }

    @Test
    void museumCreaturesAreNeverCratedAndWildOnesStillAre() {
        List<String> roles = List.of("Rabbit", "Bunny", "Mouse", "Aetherhaven_Museum_Habitat_Rabbit", "Aetherhaven_Museum_Leashed_Rabbit",
            "Aetherhaven_Museum_Caged_Rabbit", "Aetherhaven_Museum_Swim_Minnow", "Machinaria_Museum_Habitat_Rabbit", "Machinaria_Museum_Caged_Bunny");
        Map<String, TagSet> groups = new LinkedHashMap<>();
        // The shape of the vanilla group: wildcard and exact names.
        groups.put(RanchCaptureCompatibility.CAPTURE_GROUP, new Group(RanchCaptureCompatibility.CAPTURE_GROUP, null, null,
            new String[] {"*Rabbit", "*Bunny", "Mouse", "*Minnow"}, null));
        Map<String, TagSet> view = RanchCaptureCompatibility.captureView(groups, List.of());
        var roleIndexes = new Object2IntOpenHashMap<String>();
        for (int n = 0; n < roles.size(); n++) {
            roleIndexes.put(roles.get(n), n);
        }
        var groupIndexes = new Object2IntOpenHashMap<String>();
        for (String name : view.keySet()) {
            groupIndexes.put(name, groupIndexes.size());
        }
        var lookup = new TagSetPlugin.TagSetLookup();
        lookup.putAssetSets(view, groupIndexes, roleIndexes);
        Set<String> captured = new HashSet<>();
        for (String role : roles) {
            if (lookup.tagInSet(groupIndexes.getInt(RanchCaptureCompatibility.CAPTURE_GROUP), roleIndexes.getInt(role))) {
                captured.add(role);
            }
        }
        assertEquals(Set.of("Rabbit", "Bunny", "Mouse"), captured);
    }
}
