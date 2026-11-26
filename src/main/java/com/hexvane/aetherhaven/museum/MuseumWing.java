package com.hexvane.aetherhaven.museum;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * One wing of the Museum, read from {@code Server/Aetherhaven/Museum/Wings/<id>.json}. Any pack may add a wing. Every
 * optional part of the file may be missing: the constructors below turn a missing list into an empty one.
 */
public record MuseumWing(
    String id,
    int order,
    String nameLangKey,
    String descriptionLangKey,
    String iconItemId,
    List<Exhibit> exhibits,
    List<Reward> rewards,
    @Nullable String arm,
    List<ExhibitSet> sets,
    @Nullable String emblemBlock
) {
    /**
     * Museum 2's shape before hkmuseum's {@code emblemBlock} (the block set either side of the wing's hall sign; null:
     * {@code Aetherhaven_Museum_Wing_Emblem_<Wing>}, the core's own name).
     */
    public MuseumWing(
        String id, int order, String nameLangKey, String descriptionLangKey, String iconItemId, List<Exhibit> exhibits, List<Reward> rewards,
        @Nullable String arm, List<ExhibitSet> sets
    ) {
        this(id, order, nameLangKey, descriptionLangKey, iconItemId, exhibits, rewards, arm, sets, null);
    }

    /** The arm a wing or room goes to on the hub when its file names none (DESIGN 2.2). */
    public static final String DEFAULT_ARM = "town";

    /** A wing as files wrote it before Museum 2: no arm, no sets. */
    public MuseumWing(
        String id, int order, String nameLangKey, String descriptionLangKey, String iconItemId, List<Exhibit> exhibits, List<Reward> rewards
    ) {
        this(id, order, nameLangKey, descriptionLangKey, iconItemId, exhibits, rewards, null, null);
    }

    /**
     * One thing the wing wants on show. The hint is shown while the exhibit is still missing. Everything after the
     * hint is Museum 2 (DESIGN 4.1) and may be missing from a file.
     *
     * @param set           the set (a bay, a people, a tank) it completes together with, or null
     * @param fixture       the fixture kind it wants when no room binds it to a seat; {@code habitat} for a living thing
     * @param habitat       the habitat tag it lives in ({@code river}, {@code pond}, ...), or null
     * @param creature      the caged NPC role id that is spawned for it, or null
     * @param alsoAccepts   other item ids that fill the same seat
     * @param noteLangKey   the Curator's line at the placing; null means the hint
     * @param specimenModel the ModelAsset id of its still model, or null
     * @param scale         the scale it is shown at; 0 means the fixture kind's
     * @param showBlock     the block that is set for it when its kind shows blocks and the item is not the block; or null
     * @param pending       no source was checked yet: a pending exhibit is never loaded
     * @param wantedWeight  how often the Wanted line picks it; 0 means the default of 1
     * @param seatOffset    {right, up, front} in blocks added to its seat point, or null
     * @param yawOffset     degrees added to its yaw
     */
    public record Exhibit(
        String itemId,
        @Nullable String hintLangKey,
        @Nullable String set,
        @Nullable String fixture,
        @Nullable String habitat,
        @Nullable String creature,
        List<String> alsoAccepts,
        @Nullable String noteLangKey,
        @Nullable String specimenModel,
        double scale,
        @Nullable String showBlock,
        boolean pending,
        double wantedWeight,
        @Nullable double[] seatOffset,
        double yawOffset
    ) {
        /** An exhibit as the records before the offsets were added wrote it. */
        public Exhibit(String itemId, @Nullable String hintLangKey, @Nullable String set, @Nullable String fixture, @Nullable String habitat,
            @Nullable String creature, List<String> alsoAccepts, @Nullable String noteLangKey, @Nullable String specimenModel, double scale,
            @Nullable String showBlock, boolean pending, double wantedWeight) {
            this(itemId, hintLangKey, set, fixture, habitat, creature, alsoAccepts, noteLangKey, specimenModel, scale, showBlock, pending, wantedWeight, null, 0);
        }

        public Exhibit {
            // m2-glue: {right, up, front} in blocks added to the seat point for this one exhibit, and degrees added to
            // its yaw (a model authored off its origin, a staff that would sink into its socket). Folded into the
            // plan's seat by the generator; the shows read only the seat.
            seatOffset = seatOffset == null || seatOffset.length != 3 ? null : seatOffset.clone();
            itemId = itemId == null ? "" : itemId.trim();
            hintLangKey = blankToNull(hintLangKey);
            set = blankToNull(set);
            fixture = blankToNull(fixture);
            habitat = blankToNull(habitat);
            creature = blankToNull(creature);
            alsoAccepts = alsoAccepts == null ? List.of() : List.copyOf(alsoAccepts);
            noteLangKey = blankToNull(noteLangKey);
            specimenModel = blankToNull(specimenModel);
            showBlock = blankToNull(showBlock);
        }

        /** An exhibit as files wrote it before Museum 2. */
        public Exhibit(String itemId, @Nullable String hintLangKey) {
            this(itemId, hintLangKey, null, null, null, null, null, null, null, 0, null, false, 0);
        }

        /** Whether a held item id is this exhibit: its own id or one of its aliases. */
        public boolean takes(@Nonnull String heldItemId) {
            return itemId.equals(heldItemId) || alsoAccepts.contains(heldItemId);
        }

        /** The Curator's line at the placing: the note, else the hint, else null. */
        @Nullable
        public String lineLangKey() {
            return noteLangKey != null ? noteLangKey : hintLangKey;
        }
    }

    /** What a finished set pays once ({@code TownMuseum.WingState.paidSets}). In a file: {@code "reward": {...}}. */
    public record SetReward(int goldCoins, int curatorReputation, List<RewardItem> items) {
        public SetReward {
            goldCoins = Math.max(0, goldCoins);
            curatorReputation = Math.max(0, curatorReputation);
            items = items == null ? List.of() : List.copyOf(items);
        }
    }

    /** Exhibits of one wing that complete together: a bay, a people's trophy, a tank, a season's table. */
    public record ExhibitSet(String id, @Nullable String nameLangKey, @Nullable SetReward reward) {
        public ExhibitSet {
            id = id == null ? "" : id.trim();
            nameLangKey = blankToNull(nameLangKey);
        }
    }

    @Nullable
    private static String blankToNull(@Nullable String text) {
        return text == null || text.isBlank() ? null : text.trim();
    }

    public record RewardItem(String itemId, int count) {
        public RewardItem {
            itemId = itemId == null ? "" : itemId.trim();
            count = Math.max(1, count);
        }
    }

    /**
     * Paid once to the donor whose gift brings the wing to {@code atCount} exhibits. {@code atFraction} (Museum 2,
     * DESIGN 4.4) is the other way to name a step: a fraction of the wing, stored in {@code paidSteps} as minus its
     * per-mille ({@link #paidStepOf}). B0 only carries the number; m2-plan makes a fraction-only step count.
     */
    public record Reward(int atCount, int goldCoins, int curatorReputation, List<RewardItem> items, double atFraction, int dueAt) {
        /** A step as files wrote it before Museum 2. */
        public Reward(int atCount, int goldCoins, int curatorReputation, List<RewardItem> items) {
            this(atCount, goldCoins, curatorReputation, items, 0, 0);
        }

        /** A step as a file writes it: by count or by fraction. */
        public Reward(int atCount, int goldCoins, int curatorReputation, List<RewardItem> items, double atFraction) {
            this(atCount, goldCoins, curatorReputation, items, atFraction, 0);
        }

        /**
         * How many exhibits an {@code atCount} step is reached at on THIS server (0 for a fraction step). It is
         * {@code atCount} unless the step is the wing's finish and the wing resolved to another size here (exhibits
         * added by an Exhibits file, or left out because their item does not exist): then the catalogue sets
         * {@code dueAt}, and the step keeps its number in {@code paidSteps} for ever ({@link #paidStep}).
         */
        public int dueCount() {
            return atCount > 0 ? (dueAt > 0 ? dueAt : atCount) : 0;
        }

        /** The same step, reached at {@code count} exhibits on this server. Its number in {@code paidSteps} does not change. */
        @Nonnull
        Reward withDueAt(int count) {
            return new Reward(atCount, goldCoins, curatorReputation, items, atFraction, count == atCount ? 0 : Math.max(0, count));
        }

        /** The int a fraction step is stored as in {@code paidSteps}: minus its per-mille, so 1.0 is -1000. */
        public static int paidStepOf(double atFraction) {
            return -(int) Math.round(atFraction * 1000.0);
        }

        /**
         * The int this step is stored as in {@code WingState.paidSteps}: its {@code atCount} when it has one (old steps
         * keep their numbers for ever), else {@link #paidStepOf} of its {@code atFraction}. Frozen with the B0 seams:
         * the payer (m2-mounts) marks and checks steps only through this.
         */
        public int paidStep() {
            return atCount > 0 ? atCount : paidStepOf(atFraction);
        }

        /**
         * Whether a wing showing {@code shown} of its {@code total} exhibits has reached this step: by {@code atCount}
         * when it has one, else by {@code atFraction} (exact, in per-mille). Frozen with the B0 seams.
         */
        public boolean due(int shown, int total) {
            if (atCount > 0) {
                return shown >= dueCount();
            }
            long perMille = Math.round(atFraction * 1000.0);
            return perMille > 0 && total > 0 && shown * 1000L >= perMille * total;
        }

        public Reward {
            goldCoins = Math.max(0, goldCoins);
            curatorReputation = Math.max(0, curatorReputation);
            List<RewardItem> kept = new ArrayList<>();
            if (items != null) {
                for (RewardItem item : items) {
                    if (item != null && !item.itemId().isEmpty()) {
                        kept.add(item);
                    }
                }
            }
            items = List.copyOf(kept);
        }
    }

    public MuseumWing {
        id = id == null ? "" : id.trim();
        nameLangKey = nameLangKey == null ? "" : nameLangKey.trim();
        descriptionLangKey = descriptionLangKey == null ? "" : descriptionLangKey.trim();
        iconItemId = iconItemId == null ? "" : iconItemId.trim();
        Map<String, Exhibit> byItem = new LinkedHashMap<>();
        if (exhibits != null) {
            for (Exhibit exhibit : exhibits) {
                // A pending exhibit has no checked source: it is never loaded (DESIGN 2.2).
                if (exhibit != null && !exhibit.itemId().isEmpty() && !exhibit.pending()) {
                    byItem.putIfAbsent(exhibit.itemId(), exhibit);
                }
            }
        }
        exhibits = List.copyOf(byItem.values());
        arm = blankToNull(arm);
        emblemBlock = blankToNull(emblemBlock);
        Map<String, ExhibitSet> bySet = new LinkedHashMap<>();
        if (sets != null) {
            for (ExhibitSet set : sets) {
                if (set != null && !set.id().isEmpty()) {
                    bySet.putIfAbsent(set.id(), set);
                }
            }
        }
        sets = List.copyOf(bySet.values());
        Map<Integer, Reward> byStep = new LinkedHashMap<>();
        if (rewards != null) {
            for (Reward reward : rewards) {
                // A step counts when it has a count or a fraction (a step with both is an atCount step). It is kept
                // under the int it is stored as in paidSteps, which never changes.
                if (reward != null && reward.paidStep() != 0) {
                    byStep.putIfAbsent(reward.paidStep(), reward);
                }
            }
        }
        List<Reward> sorted = new ArrayList<>(byStep.values());
        // Count steps first, by count; then fraction steps, by fraction.
        sorted.sort(java.util.Comparator.comparing((Reward reward) -> reward.atCount() <= 0)
            .thenComparingInt(Reward::atCount).thenComparingDouble(Reward::atFraction));
        rewards = List.copyOf(sorted);
    }

    /**
     * This wing with the exhibits it really has on this server. A count step that was the finish of {@code before}
     * exhibits is reached at the new size instead (it keeps its number in {@code paidSteps}): the finish reward is
     * paid on the count that resolved here.
     */
    @Nonnull
    MuseumWing resized(@Nonnull List<Exhibit> now) {
        int before = exhibits.size();
        List<Reward> steps = new ArrayList<>();
        for (Reward reward : rewards) {
            steps.add(reward.atCount() > 0 && reward.dueCount() == before && now.size() != before ? reward.withDueAt(now.size()) : reward);
        }
        return new MuseumWing(id, order, nameLangKey, descriptionLangKey, iconItemId, now, steps, arm, sets, emblemBlock);
    }

    /** A wing file that names no exhibit of its own: in the catalogue only if an Exhibits file gives it some. */
    public boolean shell() {
        return !id.isEmpty() && exhibits.isEmpty();
    }

    public boolean valid() {
        return !id.isEmpty() && !exhibits.isEmpty();
    }

    public boolean has(@Nonnull String itemId) {
        for (Exhibit exhibit : exhibits) {
            if (exhibit.itemId().equals(itemId)) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    public Exhibit exhibit(@Nonnull String itemId) {
        for (Exhibit exhibit : exhibits) {
            if (exhibit.itemId().equals(itemId)) {
                return exhibit;
            }
        }
        return null;
    }

    /** The same wing showing only the given exhibits. */
    @Nonnull
    MuseumWing withExhibits(@Nonnull List<Exhibit> kept) {
        return new MuseumWing(id, order, nameLangKey, descriptionLangKey, iconItemId, kept, rewards, arm, sets, emblemBlock);
    }

    /** The core's emblem block name for a wing id: {@code Aetherhaven_Museum_Wing_Emblem_<Wing>}, first letter upper case. */
    @Nonnull
    public static String coreEmblemBlock(@Nonnull String wingId) {
        return wingId.isEmpty() ? "Aetherhaven_Museum_Wing_Emblem_" : "Aetherhaven_Museum_Wing_Emblem_" + Character.toUpperCase(wingId.charAt(0)) + wingId.substring(1);
    }

    /** hkmuseum: the block set either side of this wing's hall sign: the file's {@code emblemBlock}, else the core's name. */
    @Nonnull
    public String emblemBlockOrDefault() {
        return emblemBlock != null ? emblemBlock : coreEmblemBlock(id);
    }

    /** The arm this wing goes to on the hub: its own, else {@link #DEFAULT_ARM}. */
    @Nonnull
    public String armOrDefault() {
        return arm == null ? DEFAULT_ARM : arm;
    }

    /** The set with this id, or null. */
    @Nullable
    public ExhibitSet set(@Nullable String setId) {
        if (setId != null) {
            for (ExhibitSet set : sets) {
                if (set.id().equals(setId)) {
                    return set;
                }
            }
        }
        return null;
    }

    /** Every exhibit of a set, in the wing's order. */
    @Nonnull
    public List<Exhibit> exhibitsOf(@Nonnull String setId) {
        List<Exhibit> members = new ArrayList<>();
        for (Exhibit exhibit : exhibits) {
            if (setId.equals(exhibit.set())) {
                members.add(exhibit);
            }
        }
        return members;
    }

    /** The exhibit a held item id fills: by its own id first, then by alias. Null when this wing does not show it. */
    @Nullable
    public Exhibit exhibitTaking(@Nonnull String heldItemId) {
        Exhibit own = exhibit(heldItemId);
        if (own != null) {
            return own;
        }
        for (Exhibit exhibit : exhibits) {
            if (exhibit.alsoAccepts().contains(heldItemId)) {
                return exhibit;
            }
        }
        return null;
    }
}
