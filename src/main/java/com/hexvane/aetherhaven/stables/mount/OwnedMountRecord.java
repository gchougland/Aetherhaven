package com.hexvane.aetherhaven.stables.mount;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * A player's mount of one type. Saved by Gson in {@link OwnedMountRegistry}: plain fields, a no-argument constructor,
 * getters that tolerate fields missing from older saves.
 *
 * <p>{@link #generation} is how duplicates are prevented. Every horse entity carries the generation it was spawned
 * with ({@link OwnedMountComponent}); a whistle that cannot find the horse loaded raises the generation and spawns a
 * new one, and any older copy, wherever it was left, removes itself the moment its chunk loads.
 */
public final class OwnedMountRecord {
    /** The id of the one mount a rider owned before several were allowed; its entities carry no mount id. */
    public static final String LEGACY_ID = "first";

    /** Which of the rider's mounts of this type this is. Null in older saves, where it is {@link #LEGACY_ID}. */
    private String id;
    /** True for the mount the whistle calls; a rider's other mounts of the type wait at the Stables. */
    private Boolean active;
    /** Which stable name it was given (aetherhaven_stables.name.N); negative or missing when it has none. */
    private Integer nameIndex;
    private String owner;
    private String type;
    private long generation;
    /** The entity of the current generation, when it has been spawned. */
    private String entityUuid;
    /** The world it was last spawned or seen in. */
    private String world;
    private Map<String, Integer> levels;
    /**
     * The game minute ({@code GameTimeEpochs.gameEpochMinute}) until which it rests after dying; null when not resting.
     * Game minutes can be negative (the game calendar starts before 1970), so no number can mean "not resting".
     */
    private Long restUntilMinute;

    /** A training lesson paid for and not yet passed (stat id), so the next try at it is free. */
    private String creditStat;
    private int creditLevel;

    /**
     * The look chosen in the designer ({@link MountDesignPlan} picks). Every copy spawned or loaded wears it. Null for a
     * mount bought before the designer existed: it keeps the look it already has.
     */
    private Map<String, String> design;

    public OwnedMountRecord() {}

    /** The chosen look, or null when none was chosen. */
    @Nullable
    public Map<String, String> design() {
        return design == null || design.isEmpty() ? null : design;
    }

    public void setDesign(@Nullable Map<String, String> picks) {
        this.design = picks == null || picks.isEmpty() ? null : new LinkedHashMap<>(picks);
    }

    /** True when the lesson raising {@code stat} to {@code level} is already paid for. */
    public boolean hasCredit(@Nonnull MountStat stat, int level) {
        return stat.id().equals(creditStat) && creditLevel == level;
    }

    public void setCredit(@Nonnull MountStat stat, int level) {
        creditStat = stat.id();
        creditLevel = level;
    }

    public void clearCredit() {
        creditStat = null;
        creditLevel = 0;
    }

    public OwnedMountRecord(@Nonnull UUID owner, @Nonnull String type) {
        this(owner, type, LEGACY_ID);
    }

    public OwnedMountRecord(@Nonnull UUID owner, @Nonnull String type, @Nonnull String id) {
        this.id = id;
        this.owner = owner.toString();
        this.type = type;
        this.generation = 1L;
        this.levels = new LinkedHashMap<>();
    }

    @Nullable
    public UUID owner() {
        return parse(owner);
    }

    @Nonnull
    public String id() {
        return id == null || id.isBlank() ? LEGACY_ID : id;
    }

    public boolean active() {
        return Boolean.TRUE.equals(active);
    }

    public void setActive(boolean value) {
        active = value;
    }

    /** The stable name's number, or -1 when it was given none. */
    public int nameIndex() {
        return nameIndex == null ? -1 : nameIndex;
    }

    public void setNameIndex(int index) {
        nameIndex = index;
    }

    /** Every stat's trained level, by stat id. */
    @Nonnull
    public Map<String, Integer> levels() {
        return levels == null ? Map.of() : Map.copyOf(levels);
    }

    @Nonnull
    public String type() {
        return type == null ? "" : type;
    }

    public long generation() {
        return generation;
    }

    /** Starts a new generation: every horse spawned before this call is now a stale copy. */
    public long nextGeneration() {
        generation = Math.max(1L, generation + 1L);
        entityUuid = null;
        return generation;
    }

    /** Puts back a generation after a spawn that failed, so the copy that still exists stays the real one. */
    public void forceGeneration(long value) {
        generation = Math.max(1L, value);
    }

    @Nullable
    public UUID entityUuid() {
        return parse(entityUuid);
    }

    @Nullable
    public String world() {
        return world;
    }

    public void setSpawned(@Nullable UUID entity, @Nullable String worldName) {
        this.entityUuid = entity == null ? null : entity.toString();
        this.world = worldName;
    }

    public int level(@Nonnull MountStat stat) {
        if (levels == null) {
            return 0;
        }
        Integer value = levels.get(stat.id());
        return value == null ? 0 : Math.max(0, value);
    }

    public void setLevel(@Nonnull MountStat stat, int level) {
        if (levels == null) {
            levels = new LinkedHashMap<>();
        }
        levels.put(stat.id(), Math.max(0, level));
    }

    /** The minute its rest ends, or null when it is not resting. */
    @Nullable
    public Long restUntilMinute() {
        return restUntilMinute;
    }

    public void setRestUntilMinute(long minute) {
        this.restUntilMinute = minute;
    }

    public void clearRest() {
        this.restUntilMinute = null;
    }

    public boolean isResting(long nowMinute) {
        return restUntilMinute != null && nowMinute < restUntilMinute;
    }

    @Nullable
    private static UUID parse(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(raw.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
