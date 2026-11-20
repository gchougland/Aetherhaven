package com.hexvane.aetherhaven.trophies;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The rules of Festival Trophies, with no game engine in sight so they can be tested on their own: who counts as
 * having attended, what happens when a festival ends, and how a trophy that could not be handed over waits.
 */
public final class TrophyRules {
    /** Festival id to the keepsake it gives. A festival that is not listed here gives no trophy. */
    private static final Map<String, String> TROPHY_BY_FESTIVAL = new LinkedHashMap<>();

    static {
        TROPHY_BY_FESTIVAL.put("carnival", "Aetherhaven_Trophy_Carnival");
        TROPHY_BY_FESTIVAL.put("hallows_eve", "Aetherhaven_Trophy_Hallows_Eve");
        TROPHY_BY_FESTIVAL.put("market", "Aetherhaven_Trophy_Market");
        TROPHY_BY_FESTIVAL.put("new_life", "Aetherhaven_Trophy_New_Life");
        TROPHY_BY_FESTIVAL.put("pig_race", "Aetherhaven_Trophy_Pig_Race");
        TROPHY_BY_FESTIVAL.put("snowball", "Aetherhaven_Trophy_Snowball");
        TROPHY_BY_FESTIVAL.put("tree_climbing", "Aetherhaven_Trophy_Tree_Climbing");
        TROPHY_BY_FESTIVAL.put("wintertide", "Aetherhaven_Trophy_Wintertide");
    }

    private TrophyRules() {}

    /** The festivals that give a trophy, in a fixed order. */
    @Nonnull
    public static List<String> festivalIds() {
        return List.copyOf(TROPHY_BY_FESTIVAL.keySet());
    }

    /** Every trophy item, in the same order as {@link #festivalIds()}. */
    @Nonnull
    public static List<String> trophyItemIds() {
        return List.copyOf(TROPHY_BY_FESTIVAL.values());
    }

    /** The trophy for a festival, or null when that festival gives none. */
    @Nullable
    public static String trophyItemId(@Nullable String festivalId) {
        return festivalId == null ? null : TROPHY_BY_FESTIVAL.get(festivalId.trim());
    }

    /** The lang key of a festival's display name, as the festival files spell it. */
    @Nonnull
    public static String festivalNameKey(@Nonnull String festivalId) {
        return "aetherhaven_festivals.aetherhaven.festival." + festivalId + ".name";
    }

    /**
     * One look at a town. Call it every game minute and after every jump in time.
     *
     * <p>When the festival that was running is no longer the active one (or a new year's edition has begun), it has
     * ended: every attendee who is still a member and has no award for that festival and year gets one, which is put
     * on the waiting list. Then, if a festival with a trophy is active, the members present are added to its
     * attendance.
     *
     * @param activeFestivalId the town's active festival, or null
     * @param year the current game year
     * @param membersPresent player UUIDs (as text) of members inside the territory right now
     * @param stillMember whether a player UUID (as text) belongs to the town
     * @return the awards made by this look (already on the waiting list); empty most of the time
     */
    @Nonnull
    public static Outcome observe(
        @Nonnull TownTrophies state,
        @Nullable String activeFestivalId,
        long year,
        @Nonnull Collection<String> membersPresent,
        @Nonnull Predicate<String> stillMember
    ) {
        String active = trophyItemId(activeFestivalId) == null || activeFestivalId == null ? null : activeFestivalId.trim();
        boolean changed = false;
        List<TownTrophies.Waiting> awarded = new ArrayList<>();
        String running = state.getRunningFestivalId();
        if (running != null && (!running.equals(active) || state.getRunningYear() != year)) {
            long ranInYear = state.getRunningYear();
            String itemId = trophyItemId(running);
            if (itemId != null) {
                for (String player : state.getAttendees()) {
                    if (player == null || player.isBlank() || !stillMember.test(player)) {
                        continue;
                    }
                    if (state.hasAward(player, running, ranInYear)) {
                        continue;
                    }
                    state.recordAward(player, running, ranInYear);
                    TownTrophies.Waiting entry = new TownTrophies.Waiting(player, running, itemId, ranInYear);
                    state.addWaiting(entry);
                    awarded.add(entry);
                }
            }
            state.setRunning(null, year);
            changed = true;
        }
        if (active != null) {
            if (state.getRunningFestivalId() == null) {
                state.setRunning(active, year);
                changed = true;
            }
            for (String player : membersPresent) {
                // Someone who already holds this year's trophy is not listed again (a festival started twice).
                if (player != null && !player.isBlank() && !state.hasAward(player, active, year)
                    && state.addAttendee(player)) {
                    changed = true;
                }
            }
        }
        return new Outcome(changed, awarded);
    }

    /**
     * Tries to hand over everything waiting for one player. {@code give} puts one trophy in the pack and says whether
     * it fitted; what did not fit stays on the list for the next try.
     *
     * @return the trophies that were handed over
     */
    @Nonnull
    public static List<TownTrophies.Waiting> handOver(
        @Nonnull TownTrophies state, @Nonnull String playerUuid, @Nonnull Predicate<TownTrophies.Waiting> give
    ) {
        List<TownTrophies.Waiting> given = new ArrayList<>();
        for (TownTrophies.Waiting entry : state.getWaiting()) {
            if (!playerUuid.equals(entry.getPlayerUuid())) {
                continue;
            }
            if (entry.getItemId().isBlank()) {
                // A broken entry from a damaged save can never be handed over: drop it.
                state.removeWaiting(entry);
                continue;
            }
            if (give.test(entry)) {
                state.removeWaiting(entry);
                given.add(entry);
            }
        }
        return given;
    }

    /** What {@link #observe} did: whether the state must be saved, and the awards it made. */
    public record Outcome(boolean changed, @Nonnull List<TownTrophies.Waiting> awarded) {}
}
