package com.hexvane.aetherhaven.museum.show;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hexvane.aetherhaven.museum.MuseumHabitat;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;

/** The pure rules of m2-habitats: roles, water, the walk and leash refusals (DESIGN 4.1). */
class ShowHabitatTest {
    private static MuseumHabitat habitat(String mode, int fillAt, Map<String, double[]> homes, int[]... boxes) {
        return new MuseumHabitat("room", "h", "angler", "river", mode, 8, List.of(boxes), fillAt, null, null, homes, List.of());
    }

    @Test
    void rolesFollowTheModelAndTheMode() {
        assertEquals("Aetherhaven_Museum_Swim_Pike", ShowHabitat.roleFor("Fish_Pike_Item", null, "swim", null));
        assertEquals("Aetherhaven_Museum_Habitat_Lobster", ShowHabitat.roleFor("Fish_Lobster_Item", null, "swim", null));
        assertEquals("Aetherhaven_Museum_Habitat_Crab", ShowHabitat.roleFor("Fish_Crab_Item", null, "swim", null));
        assertEquals("Aetherhaven_Museum_Habitat_Frog_Blue", ShowHabitat.roleFor("Aetherhaven_Critter_Frog_Blue", "Frog_Blue", "swim", null));
        assertEquals("Aetherhaven_Museum_Habitat_Mouse", ShowHabitat.roleFor("Aetherhaven_Critter_Mouse", "Mouse", "walk", null));
        assertEquals("Aetherhaven_Museum_Leashed_Sparrow", ShowHabitat.roleFor("Aetherhaven_Critter_Sparrow", "Sparrow", "leash", null));
        assertEquals("Machinaria_Museum_Swim_Clockfin", ShowHabitat.roleFor("Machinaria_Clockfin", null, "swim", "Machinaria_Museum_Swim_Clockfin"));
        assertNull(ShowHabitat.roleFor("Ingredient_Bone_Fragment", null, "swim", null));
    }

    @Test
    void modelOfRoleReadsCoreAndPackRoles() {
        assertEquals("Tang_Lemon_Peel", ShowHabitat.modelOfRole("Aetherhaven_Museum_Swim_Tang_Lemon_Peel"));
        assertEquals("Clockfin", ShowHabitat.modelOfRole("Machinaria_Museum_Swim_Clockfin"));
        assertTrue(ShowHabitat.isHabitatRole("Machinaria_Museum_Leashed_Cog"));
        assertFalse(ShowHabitat.isHabitatRole("Aetherhaven_Museum_Caged_Mouse"));
        assertNull(ShowHabitat.modelOfRole("Pike"));
    }

    @Test
    void waterFollowsFillAt() {
        MuseumHabitat swim = habitat("swim", 0, Map.of(), new int[] {0, 0, 0, 3, 1, 1});
        assertTrue(ShowHabitat.wantsWater(swim, 0));
        MuseumHabitat swimLate = habitat("swim", 2, Map.of(), new int[] {0, 0, 0, 3, 1, 1});
        assertFalse(ShowHabitat.wantsWater(swimLate, 1));
        assertTrue(ShowHabitat.wantsWater(swimLate, 2));
        MuseumHabitat pond = habitat("walk", 1, Map.of(), new int[] {0, 5, 0, 3, 6, 3});
        assertFalse(ShowHabitat.wantsWater(pond, 0));
        assertTrue(ShowHabitat.wantsWater(pond, 1));
        assertTrue(ShowHabitat.waterLayer(pond, pond.boxes().get(0), 5));
        assertFalse(ShowHabitat.waterLayer(pond, pond.boxes().get(0), 6));
        assertFalse(ShowHabitat.wantsWater(habitat("walk", 0, Map.of(), new int[] {0, 0, 0, 1, 1, 1}), 3));
    }

    /** A pen 4 x 2 x 4 at the origin with a stone ring {@code height} high round it. */
    private static Predicate<int[]> ring(int height) {
        return cell -> {
            boolean outside = cell[0] < 0 || cell[0] > 3 || cell[2] < 0 || cell[2] > 3;
            boolean ringCell = cell[0] >= -1 && cell[0] <= 4 && cell[2] >= -1 && cell[2] <= 4;
            return outside && ringCell && cell[1] >= 0 && cell[1] < height;
        };
    }

    @Test
    void walkNeedsAWallTwoHigh() {
        MuseumHabitat pen = habitat("walk", 0, Map.of(), new int[] {0, 0, 0, 3, 1, 3});
        assertNull(ShowHabitat.refusal(pen, ring(2)));
        String reason = ShowHabitat.refusal(pen, ring(1));
        assertNotNull(reason);
        assertTrue(reason.contains("wall 2 high"), reason);
        // A swim tank is never refused for its walls.
        assertNull(ShowHabitat.refusal(habitat("swim", 0, Map.of(), new int[] {0, 0, 0, 3, 1, 3}), cell -> false));
    }

    @Test
    void walkUnionNeedsNoWallBetweenItsBoxes() {
        // Two boxes side by side make one pen; the shared side is open and must not be refused.
        MuseumHabitat pen = habitat("walk", 0, Map.of(), new int[] {0, 0, 0, 1, 1, 3}, new int[] {2, 0, 0, 3, 1, 3});
        assertNull(ShowHabitat.refusal(pen, ring(2)));
    }

    @Test
    void leashHomesStayOneAndAHalfInside() {
        int[] lawn = {0, 0, 0, 5, 1, 4};
        assertNull(ShowHabitat.refusal(habitat("leash", 0, Map.of("a", new double[] {1.5, 0, 2.5}, "b", new double[] {4.5, 0, 2.5}), lawn), c -> false));
        String reason = ShowHabitat.refusal(habitat("leash", 0, Map.of("a", new double[] {0.5, 0, 2.5}), lawn), c -> false);
        assertNotNull(reason);
        assertTrue(reason.contains("0.50 from the edge"), reason);
        assertNotNull(ShowHabitat.refusal(habitat("leash", 0, Map.of("a", new double[] {9, 0, 9}), lawn), c -> false));
        assertEquals(1.5, ShowHabitat.edgeDistance(habitat("leash", 0, Map.of(), lawn), 1.5, 0, 2.5), 1e-9);
    }
}
