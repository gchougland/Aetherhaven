package com.hexvane.aetherhaven.communitycenter;

import com.hexvane.aetherhaven.projects.ProjectDefinition;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** One room of the Community Center, read from {@code Server/Aetherhaven/CommunityCenter/Rooms/*.json} by Gson. */
public final class CommunityRoom {
    /** Unlock a room may grant instead of (or beside) a perk. */
    public static final String UNLOCK_GEODE_CHOICE = "geode_choice";

    public String id;
    public int order;
    public String nameLangKey;
    public String descriptionLangKey;
    public String perkLangKey;
    public String iconItemId;
    public int minimumTownLevel = 1;
    /** Bundle ids in station order: station {@code i} of this room collects bundle {@code i}. */
    public List<String> bundles;
    /** Old Town Projects whose perk this room takes over. A town that finished them keeps theirs and the room adds the rest. */
    public List<String> legacyProjects;
    @Nullable
    public ProjectDefinition.Perk perk;
    /** Reputation every member gains with every core villager, once, when the room is repaired. */
    public int reputationOnce;
    @Nullable
    public String unlock;

    public CommunityRoom() {}

    @Nonnull
    public List<String> bundles() {
        if (bundles == null) bundles = new ArrayList<>();
        return bundles;
    }

    @Nonnull
    public List<String> legacyProjects() {
        if (legacyProjects == null) legacyProjects = new ArrayList<>();
        return legacyProjects;
    }

    /** Key under which the town records this room as repaired, beside the bundles in the town's project progress. */
    @Nonnull
    public String progressId() {
        return CommunityCenterRules.ROOM_PREFIX + id;
    }

    @Nullable
    public String problem() {
        if (id == null || id.isBlank() || !id.matches("[a-z0-9_]+")) return "id must be lower case letters, digits and _";
        if (nameLangKey == null || nameLangKey.isBlank()) return "no nameLangKey";
        if (bundles().isEmpty()) return "no bundles";
        if (perk != null && (perk.parsed() == null || perk.amount <= 0)) return "bad perk";
        if (perk != null && perk.parsed() == ProjectDefinition.PerkType.REPUTATION) return "use reputationOnce for reputation";
        if (reputationOnce < 0) return "reputationOnce must not be negative";
        if (unlock != null && !UNLOCK_GEODE_CHOICE.equals(unlock)) return "unknown unlock " + unlock;
        return null;
    }
}
