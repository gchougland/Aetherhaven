package com.hexvane.aetherhaven.museum;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * What a town remembers about Museum. Saved inside the town record by Gson: plain fields, a no-argument
 * constructor, string keys in maps, and getters that tolerate fields missing from older saves.
 *
 * <p>Nothing here is ever pruned. An exhibit whose item is missing today (its pack was removed) keeps its record,
 * and is shown again when the item comes back.
 */
public final class TownMuseum {
    /**
     * Exhibit item ids the game has renamed: a donation saved under the old id counts for the new one. Hytale 0.8.2
     * renamed the scrap spyglass.
     */
    static final Map<String, String> RENAMED_ITEMS = Map.of("Tool_Spyglass_Scrap", "Tool_Spyglass");

    /** Wing id to what that wing holds. */
    private Map<String, WingState> wings;

    /** The layout version the town's walk-in interior was last built from. Null on saves from before the interior. */
    private Integer interiorLayout;

    public TownMuseum() {}

    /** The layout version of the interior as it stands, or -1 when it was never built. */
    public int builtInteriorLayout() {
        return interiorLayout == null ? -1 : interiorLayout;
    }

    public void markInteriorBuilt(int layoutVersion) {
        interiorLayout = layoutVersion;
    }

    /**
     * What the interior's last build put down, each box as {minX, minY, minZ, maxX, maxY, maxZ} in the interior
     * world. Null on saves from before bounds were recorded (layout version 1 and the stand-in).
     */
    private List<int[]> interiorBounds;

    /** The boxes the last build covered; empty when they were never recorded. */
    @Nonnull
    public List<int[]> builtInteriorBounds() {
        List<int[]> boxes = new ArrayList<>();
        if (interiorBounds != null) {
            for (int[] box : interiorBounds) {
                if (box != null && box.length == 6) {
                    boxes.add(box.clone());
                }
            }
        }
        return boxes;
    }

    /** Records a build: its layout version and the boxes it covered, so a later layout can clear them first. */
    public void markInteriorBuilt(int layoutVersion, @Nonnull List<int[]> bounds) {
        interiorLayout = layoutVersion;
        interiorBounds = new ArrayList<>();
        for (int[] box : bounds) {
            if (box != null && box.length == 6) {
                interiorBounds.add(box.clone());
            }
        }
    }

    // ------------------------------------------------------------------ Museum 2 (DESIGN 4.4), all null on old saves

    /** SHA-256 over the modules and prefab cells the interior was last built from. Null before Museum 2. */
    private String interiorSignature;
    /** Sticky set piece id to the highest stage the town ever reached. A stage never goes down. */
    private Map<String, Integer> stages;
    /** Player uuid to the stacks (as MuseumStacks.encode writes them) the museum still owes that player. */
    private Map<String, List<String>> owed;
    /** Slot keys ({@code wing:itemId}) whose Wanted bonus was paid. Once per piece, for ever. */
    private List<String> wantedPaid;
    /** Boss memory ids (as {@code bossDefeated} names them) a member of the town has helped defeat. Never removed. */
    private List<String> bossesDefeated;

    /**
     * A deep copy for another thread. The record itself is read and written on the HOME world's thread only; the
     * shows run on the interior's thread and get this (MuseumShow.Context.record).
     */
    @Nonnull
    public TownMuseum snapshot() {
        com.google.gson.Gson gson = new com.google.gson.Gson();
        TownMuseum copy = gson.fromJson(gson.toJson(this), TownMuseum.class);
        return copy == null ? new TownMuseum() : copy;
    }

    /** The signature of the plan the interior was last built from; empty when it never was. */
    @Nonnull
    public String builtInteriorSignature() {
        return interiorSignature == null ? "" : interiorSignature;
    }

    public void markInteriorSignature(@Nonnull String signature) {
        interiorSignature = signature;
    }

    /** The highest stage a sticky set piece ever reached in this town; 0 when it never changed. */
    public int stage(@Nonnull String setPieceId) {
        Integer stage = stages == null ? null : stages.get(setPieceId);
        return stage == null ? 0 : Math.max(0, stage);
    }

    /** Whether any stage was ever stored for this set piece (the fossil's high-water on an old save is set once). */
    public boolean hasStage(@Nonnull String setPieceId) {
        return stages != null && stages.containsKey(setPieceId);
    }

    /** Raises a sticky set piece's stage. Never lowers it. Returns true when the stored stage changed. */
    public boolean raiseStage(@Nonnull String setPieceId, int stage) {
        if (stage < 0 || (hasStage(setPieceId) && stage <= stage(setPieceId))) {
            return false;
        }
        if (stages == null) {
            stages = new LinkedHashMap<>();
        }
        stages.put(setPieceId, stage);
        return true;
    }

    /** Whether a member of the town has helped defeat this boss (its memory id, e.g. {@code Goblin_Gobliterator}). */
    public boolean bossDefeated(@Nonnull String bossId) {
        return bossesDefeated != null && bossesDefeated.contains(bossId);
    }

    /** Records a boss defeat for good. Returns true when it was not recorded before. */
    public boolean markBossDefeated(@Nonnull String bossId) {
        if (bossId.isBlank() || bossDefeated(bossId)) {
            return false;
        }
        if (bossesDefeated == null) {
            bossesDefeated = new java.util.ArrayList<>();
        }
        bossesDefeated.add(bossId);
        return true;
    }

    /** Remembers a stack the museum owes a player who is not here to take it. */
    public void owe(@Nonnull String playerUuid, @Nonnull String encodedStack) {
        if (owed == null) {
            owed = new LinkedHashMap<>();
        }
        owed.computeIfAbsent(playerUuid, key -> new ArrayList<>()).add(encodedStack);
    }

    /** Takes everything owed to a player out of the record: the caller must hand it over or owe it again. */
    @Nonnull
    public List<String> takeOwed(@Nonnull String playerUuid) {
        List<String> stacks = owed == null ? null : owed.remove(playerUuid);
        return stacks == null ? new ArrayList<>() : new ArrayList<>(stacks);
    }

    /** How many stacks are owed to a player. */
    public int owedCount(@Nonnull String playerUuid) {
        List<String> stacks = owed == null ? null : owed.get(playerUuid);
        return stacks == null ? 0 : stacks.size();
    }

    public boolean wantedPaid(@Nonnull String slotKey) {
        return wantedPaid != null && wantedPaid.contains(slotKey);
    }

    /**
     * m2-fix-give (D5): slot key to the Wanted week in which its bounty was CLAIMED by a placing (not a take-back's
     * mark). The claimed piece stays the week's pick even when it is taken back, so a take-back never causes a second
     * pick in the same week. Null on older saves.
     */
    private Map<String, Long> wantedWeeks;

    /** The Wanted week in which this piece's bounty was claimed, or null. */
    @Nullable
    public Long wantedClaimWeek(@Nonnull String slotKey) {
        return wantedWeeks == null ? null : wantedWeeks.get(slotKey);
    }

    /** The piece whose bounty a placing claimed in this Wanted week, or null (review of m2-fix-give, D5). */
    @Nullable
    public String wantedClaimedIn(long week) {
        if (wantedWeeks == null) {
            return null;
        }
        for (Map.Entry<String, Long> entry : wantedWeeks.entrySet()) {
            if (entry.getValue() != null && entry.getValue() == week) {
                return entry.getKey();
            }
        }
        return null;
    }

    /** Every piece whose Wanted bounty a placing claimed, in claim order (m2-box6, for the checks). */
    @Nonnull
    public List<String> wantedClaimKeys() {
        return wantedWeeks == null ? new ArrayList<>() : new ArrayList<>(wantedWeeks.keySet());
    }

    /** Remembers the week a placing claimed this piece's bounty. */
    public void noteWantedClaim(@Nonnull String slotKey, long week) {
        if (wantedWeeks == null) {
            wantedWeeks = new LinkedHashMap<>();
        }
        wantedWeeks.put(slotKey, week);
    }

    /** Marks a piece's Wanted bonus as paid. Returns false when it already was. */
    public boolean markWantedPaid(@Nonnull String slotKey) {
        if (wantedPaid(slotKey)) {
            return false;
        }
        if (wantedPaid == null) {
            wantedPaid = new ArrayList<>();
        }
        wantedPaid.add(slotKey);
        return true;
    }

    // ------------------------------------------------------------------ the Patrons' Box (m2-box6), null on older saves

    /** Gold coins the patrons left in the box and nobody has collected yet. */
    private Integer patronsCoins;
    /** The last HOME world day the box was brought up to date; null until the box is first read (no back pay). */
    private Long patronsDay;

    /** Coins waiting in the Patrons' Box. */
    public int patronsCoins() {
        return patronsCoins == null ? 0 : Math.max(0, patronsCoins);
    }

    public void setPatronsCoins(int coins) {
        patronsCoins = Math.max(0, coins);
    }

    /** The last home day the box was brought up to date, or null when it never was. */
    @Nullable
    public Long patronsDay() {
        return patronsDay;
    }

    public void setPatronsDay(long day) {
        patronsDay = day;
    }

    /** Who gave an exhibit and when. The day is a game epoch day, which is negative in year one. */
    public static final class Donation {
        private String donor;
        private String donorUuid;
        private Long day;
        /** The given stack as MuseumStacks.encode wrote it. Null on records older than Museum 2: "given for good". */
        private String stack;

        public Donation() {}

        /** A record that keeps the given stack, so it can be taken back exactly (DESIGN 5.4). */
        public Donation(@Nullable String donor, @Nullable String donorUuid, @Nullable Long day, @Nullable String stack) {
            this(donor, donorUuid, day);
            this.stack = stack;
        }

        /** The given stack as saved text, or null when none was kept. Read it with MuseumStacks.decode. */
        @Nullable
        public String stack() {
            return stack;
        }

        public void setStack(@Nullable String encodedStack) {
            stack = encodedStack;
        }

        public Donation(@Nullable String donor, @Nullable String donorUuid, @Nullable Long day) {
            this.donor = donor;
            this.donorUuid = donorUuid;
            this.day = day;
        }
        @Nonnull
        public String donor() {
            return donor == null ? "" : donor;
        }

        @Nullable
        public String donorUuid() {
            return donorUuid;
        }

        /** Null when the day was never recorded. */
        @Nullable
        public Long day() {
            return day;
        }
    }

    public static final class WingState {
        /** Item id to its donation. */
        private Map<String, Donation> donated;
        /** The {@code atCount} of every reward step already paid. */
        private List<Integer> paidSteps;
        /** Set when the wing was first filled, so the town log line and the event happen once. */
        private boolean completed;

        /** Set once {@link #RENAMED_ITEMS} has been applied to this wing's donations since it was loaded. */
        private transient boolean renamesApplied;

        public WingState() {}

        @Nonnull
        public Map<String, Donation> donated() {
            if (donated == null) {
                donated = new LinkedHashMap<>();
            }
            applyRenames();
            return donated;
        }

        /** The donations as saved, or null when nothing was ever donated. Never creates the map. */
        @Nullable
        Map<String, Donation> donatedOrNull() {
            applyRenames();
            return donated;
        }

        /** Moves a donation saved under an item id the game has since renamed onto the new id. */
        private void applyRenames() {
            if (renamesApplied || donated == null) {
                return;
            }
            renamesApplied = true;
            for (Map.Entry<String, String> rename : RENAMED_ITEMS.entrySet()) {
                Donation old = donated.remove(rename.getKey());
                if (old != null) {
                    donated.putIfAbsent(rename.getValue(), old);
                }
            }
        }

        @Nonnull
        public List<Integer> paidSteps() {
            if (paidSteps == null) {
                paidSteps = new ArrayList<>();
            }
            return paidSteps;
        }

        public boolean paid(int atCount) {
            return paidSteps != null && paidSteps.contains(atCount);
        }

        public void markPaid(int atCount) {
            if (!paid(atCount)) {
                paidSteps().add(atCount);
            }
        }

        /** Set ids of this wing whose reward was paid (DESIGN 4.4). Null on old saves. */
        private List<String> paidSets;

        public boolean paidSet(@Nonnull String setId) {
            return paidSets != null && paidSets.contains(setId);
        }

        /** Marks a set's reward as paid. Returns false when it already was. */
        public boolean markSetPaid(@Nonnull String setId) {
            if (paidSet(setId)) {
                return false;
            }
            if (paidSets == null) {
                paidSets = new ArrayList<>();
            }
            paidSets.add(setId);
            return true;
        }

        public boolean completed() {
            return completed;
        }

        public void markCompleted() {
            completed = true;
        }
    }

    @Nonnull
    public Map<String, WingState> wings() {
        if (wings == null) {
            wings = new LinkedHashMap<>();
        }
        return wings;
    }

    /** The wing's state, made when missing. */
    @Nonnull
    public WingState wing(@Nonnull String wingId) {
        WingState state = wings().get(wingId);
        if (state == null) {
            state = new WingState();
            wings.put(wingId, state);
        }
        return state;
    }

    /** The wing's state, or null when nothing was ever donated to it. Never creates anything. */
    @Nullable
    public WingState peekWing(@Nonnull String wingId) {
        return wings == null ? null : wings.get(wingId);
    }

    @Nullable
    public Donation donation(@Nonnull String wingId, @Nonnull String itemId) {
        WingState state = peekWing(wingId);
        Map<String, Donation> donated = state == null ? null : state.donatedOrNull();
        return donated == null ? null : donated.get(itemId);
    }
}
