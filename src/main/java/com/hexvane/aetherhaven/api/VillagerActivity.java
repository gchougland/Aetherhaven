package com.hexvane.aetherhaven.api;

import com.hexvane.aetherhaven.autonomy.VillagerActivityReader;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.Objects;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Hook H11: what an Aetherhaven villager is doing right now, read only. The base's villager life and autonomy
 * systems decide it; this only reports it.
 *
 * <p><b>An addon may</b> call {@link #of(Ref)} on the villager's world thread (from a system, a command run through
 * {@code world.execute}, or an interaction) as often as it likes; it reads components and never creates or writes
 * any. <b>It must not</b> call it from another thread or rely on it between ticks: the answer is a snapshot. A
 * reference that is not a villager, or not valid, reads as {@link Kind#IDLE}.
 *
 * @param kind what the villager is doing
 * @param workActivity while {@link Kind#WORKING}, the base's name for the job beat (for example {@code MINE},
 *     {@code CHOP}, {@code READ}, {@code SWEEP}); otherwise null
 * @param workAnimationId while {@link Kind#WORKING}, the item animation id the villager plays (for example
 *     {@code Mine}, {@code Chop}), or null for quiet desk work with no tool swing
 */
public record VillagerActivity(@Nonnull Kind kind, @Nullable String workActivity, @Nullable String workAnimationId) {
    public enum Kind {
        IDLE,
        WALKING,
        WORKING,
        SITTING,
        TALKING,
        SLEEPING,
        EATING
    }

    public static final VillagerActivity IDLE = new VillagerActivity(Kind.IDLE, null, null);

    public VillagerActivity {
        Objects.requireNonNull(kind, "kind");
    }

    /** What the villager is doing. World thread only. */
    @Nonnull
    public static VillagerActivity of(@Nullable Ref<EntityStore> villager) {
        if (villager == null || !villager.isValid()) {
            return IDLE;
        }
        Facts facts = VillagerActivityReader.read(villager, villager.getStore());
        return facts == null ? IDLE : classify(facts);
    }

    /**
     * What the base knows, gathered from its components. Base use; public so the reader in the autonomy package can
     * build it.
     *
     * @param villager the reference is an Aetherhaven villager
     * @param inPlayerDialogue a player is talking to this villager (dialogue page open, or a service pause)
     * @param inVillagerConversation two villagers are in the talking part of a conversation (not walking to it)
     * @param usingPoi the autonomy phase is using a spot (not travelling or idle)
     * @param travelling the autonomy phase is walking to a spot
     * @param poiSleep the spot in use is a bed or rest spot
     * @param poiEat the spot in use is a meal spot
     * @param poiSit the spot in use is a seat
     * @param poiWork the spot in use is a work spot
     * @param fieldWork a physical job away from any spot is under way (mining veins, felling, field or garden work)
     * @param workActivity the base's job beat for that spot or job, or null
     * @param workAnimationId the item animation of that beat, or null
     * @param moveSleeping the movement states say sleeping (lying in a bed mount)
     * @param moveSitting the movement states say sitting (on a seat mount)
     * @param moveWalking the movement states say walking or running
     */
    public record Facts(
        boolean villager,
        boolean inPlayerDialogue,
        boolean inVillagerConversation,
        boolean usingPoi,
        boolean travelling,
        boolean poiSleep,
        boolean poiEat,
        boolean poiSit,
        boolean poiWork,
        boolean fieldWork,
        @Nullable String workActivity,
        @Nullable String workAnimationId,
        boolean moveSleeping,
        boolean moveSitting,
        boolean moveWalking
    ) {}

    /** The rules, free of the engine. Talking beats everything; a meal beats the seat it is eaten on. */
    @Nonnull
    public static VillagerActivity classify(@Nonnull Facts f) {
        if (!f.villager()) {
            return IDLE;
        }
        if (f.inPlayerDialogue() || f.inVillagerConversation()) {
            return new VillagerActivity(Kind.TALKING, null, null);
        }
        if (f.moveSleeping() || (f.usingPoi() && f.poiSleep())) {
            return new VillagerActivity(Kind.SLEEPING, null, null);
        }
        if (f.usingPoi() && f.poiEat()) {
            return new VillagerActivity(Kind.EATING, null, null);
        }
        if (f.moveSitting() || (f.usingPoi() && f.poiSit())) {
            return new VillagerActivity(Kind.SITTING, null, null);
        }
        if ((f.usingPoi() && f.poiWork()) || (f.fieldWork() && !f.moveWalking())) {
            return new VillagerActivity(Kind.WORKING, f.workActivity(), f.workAnimationId());
        }
        if (f.travelling() || f.moveWalking()) {
            return new VillagerActivity(Kind.WALKING, null, null);
        }
        return IDLE;
    }
}
