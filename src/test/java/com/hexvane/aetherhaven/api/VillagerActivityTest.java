package com.hexvane.aetherhaven.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.hexvane.aetherhaven.api.VillagerActivity.Facts;
import com.hexvane.aetherhaven.api.VillagerActivity.Kind;
import com.hypixel.hytale.component.Ref;
import org.junit.jupiter.api.Test;

/** Hook H11: the read-only activity of a villager. */
class VillagerActivityTest {
    private static Facts facts(boolean villager, boolean dialogue, boolean conversation, boolean using, boolean travelling,
                               boolean sleep, boolean eat, boolean sit, boolean work, String beat, String anim,
                               boolean moveSleep, boolean moveSit, boolean moveWalk) {
        return new Facts(villager, dialogue, conversation, using, travelling, sleep, eat, sit, work, false, beat, anim,
            moveSleep, moveSit, moveWalk);
    }

    @Test
    void aPhysicalJobAwayFromAnySpotIsWorkingWhileStandingAndWalkingWhileMoving() {
        Facts atTheVein = new Facts(true, false, false, false, false, false, false, false, false, true, "MINE", "Mine", false, false, false);
        assertEquals(new VillagerActivity(Kind.WORKING, "MINE", "Mine"), VillagerActivity.classify(atTheVein));
        Facts toTheVein = new Facts(true, false, false, false, false, false, false, false, false, true, "MINE", "Mine", false, false, true);
        assertEquals(Kind.WALKING, VillagerActivity.classify(toTheVein).kind());
    }

    @Test
    void anInvalidReferenceOrANonVillagerIsIdle() {
        assertSame(VillagerActivity.IDLE, VillagerActivity.of(null));
        assertSame(VillagerActivity.IDLE, VillagerActivity.of(new Ref<>(null)));
        Facts stranger = facts(false, true, true, true, true, true, true, true, true, "MINE", "Mine", true, true, true);
        assertSame(VillagerActivity.IDLE, VillagerActivity.classify(stranger));
    }

    @Test
    void eachActivityIsReported() {
        assertEquals(Kind.IDLE, VillagerActivity.classify(facts(true, false, false, false, false, false, false, false, false, null, null, false, false, false)).kind());
        assertEquals(Kind.WALKING, VillagerActivity.classify(facts(true, false, false, false, true, false, false, false, false, null, null, false, false, false)).kind());
        assertEquals(Kind.WALKING, VillagerActivity.classify(facts(true, false, false, false, false, false, false, false, false, null, null, false, false, true)).kind());
        VillagerActivity mining = VillagerActivity.classify(facts(true, false, false, true, false, false, false, false, true, "MINE", "Mine", false, false, false));
        assertEquals(new VillagerActivity(Kind.WORKING, "MINE", "Mine"), mining);
        assertEquals(Kind.SITTING, VillagerActivity.classify(facts(true, false, false, true, false, false, false, true, false, null, null, false, false, false)).kind());
        assertEquals(Kind.SITTING, VillagerActivity.classify(facts(true, false, false, false, false, false, false, false, false, null, null, false, true, false)).kind());
        assertEquals(Kind.SLEEPING, VillagerActivity.classify(facts(true, false, false, true, false, true, false, false, false, null, null, false, false, false)).kind());
        assertEquals(Kind.EATING, VillagerActivity.classify(facts(true, false, false, true, false, false, true, false, false, null, null, false, true, false)).kind());
        assertEquals(Kind.TALKING, VillagerActivity.classify(facts(true, true, false, true, false, false, false, false, true, "MINE", "Mine", false, false, false)).kind());
        assertEquals(Kind.TALKING, VillagerActivity.classify(facts(true, false, true, false, false, false, false, false, false, null, null, false, false, true)).kind());
    }

    @Test
    void travellingToAWorkSpotIsWalkingNotWorking() {
        VillagerActivity going = VillagerActivity.classify(facts(true, false, false, false, true, false, false, false, true, "MINE", "Mine", false, false, true));
        assertEquals(new VillagerActivity(Kind.WALKING, null, null), going);
    }
}
