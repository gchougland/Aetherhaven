package com.hexvane.aetherhaven.communitycenter;

import com.hexvane.aetherhaven.projects.ProjectDefinition;
import com.hexvane.aetherhaven.projects.TownProjects;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** The Community Center's rules, free of the world: when a room is repaired and what it gives. */
public final class CommunityCenterRules {
    /** Progress id prefix of a repaired room. */
    public static final String ROOM_PREFIX = "cc_room:";

    private CommunityCenterRules() {}

    public static boolean isRepaired(@Nullable TownProjects state, @Nonnull CommunityRoom room) {
        return state != null && state.isCompleted(room.progressId());
    }

    /** True when every bundle of the room is finished. */
    public static boolean allBundlesDone(@Nullable TownProjects state, @Nonnull CommunityRoom room) {
        if (state == null) return false;
        for (String b : room.bundles()) if (!state.isCompleted(b)) return false;
        return !room.bundles().isEmpty();
    }

    /** Why a room cannot be worked on yet, or null. */
    @Nullable
    public static String lockedReason(@Nonnull CommunityRoom room, int townLevel) {
        return townLevel < room.minimumTownLevel ? "This room opens at town level " + room.minimumTownLevel : null;
    }

    /**
     * What the room's perk adds in this town: its amount less what the old projects it replaces already give with the
     * same kind of perk, so a town that finished those is never paid twice. Never negative.
     */
    public static int perkToAdd(@Nullable TownProjects state, @Nonnull CommunityRoom room) {
        if (room.perk == null || room.perk.parsed() == null) return 0;
        String type = room.perk.parsed().name();
        int already = 0;
        if (state != null) {
            for (String legacy : room.legacyProjects()) {
                TownProjects.Progress p = state.peek(legacy);
                if (p != null && p.isCompleted() && type.equals(p.getPerkType())) already += Math.max(0, p.getPerkAmount());
            }
        }
        return Math.max(0, room.perk.amount - already);
    }

    /** Reputation the room still gives: none when an old project it replaces already gave reputation. */
    public static int reputationToGive(@Nullable TownProjects state, @Nonnull CommunityRoom room) {
        if (room.reputationOnce <= 0) return 0;
        if (state != null) {
            for (String legacy : room.legacyProjects()) {
                TownProjects.Progress p = state.peek(legacy);
                if (p != null && p.isCompleted() && ProjectDefinition.PerkType.REPUTATION.name().equals(p.getPerkType())) return 0;
            }
        }
        return room.reputationOnce;
    }

    /**
     * Records the room as repaired once its last bundle is done. Returns true only on the call that repaired it. The
     * stored perk is fixed now, so later data changes never take it away.
     */
    public static boolean repairIfReady(@Nonnull TownProjects state, @Nonnull CommunityRoom room) {
        if (isRepaired(state, room) || !allBundlesDone(state, room)) return false;
        int amount = perkToAdd(state, room);
        state.progress(room.progressId()).completeWith(amount > 0 ? room.perk.parsed().name() : null, amount);
        return true;
    }

    /** Rooms decided repaired whose interior the world does not hold yet. */
    public static boolean needsSwap(@Nullable TownProjects state, @Nonnull CommunityRoom room) {
        return isRepaired(state, room) && !state.appliedRooms().contains(room.id);
    }

    /** True once a town has repaired a room that unlocks the geode choice. */
    public static boolean geodeChoiceUnlocked(@Nullable TownProjects state, @Nonnull Iterable<CommunityRoom> rooms) {
        for (CommunityRoom r : rooms) {
            if (CommunityRoom.UNLOCK_GEODE_CHOICE.equals(r.unlock) && isRepaired(state, r)) return true;
        }
        return false;
    }
}
