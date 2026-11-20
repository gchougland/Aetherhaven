package com.hexvane.aetherhaven.shears;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.Reader;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.random.RandomGenerator;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Engine-free rules of the Sapling Shears: which leaf blocks give which saplings, how often, and how much a snip
 * wears the shears. Built from {@code Server/Aetherhaven/Shears/*.json}.
 */
public final class SaplingShearsRules {
    public static final String DEFAULT_SHEARS_ITEM_ID = "Aetherhaven_Sapling_Shears";

    private final String shearsItemId;
    private final double dropChance;
    private final int wearPerLeaf;
    @Nullable
    private final String snipSoundEventId;
    @Nullable
    private final String snipParticleSystemId;
    private final Map<String, List<String>> leaves;

    public SaplingShearsRules(
        @Nullable String shearsItemId,
        double dropChance,
        int wearPerLeaf,
        @Nullable String snipSoundEventId,
        @Nullable String snipParticleSystemId,
        @Nullable Map<String, List<String>> leaves
    ) {
        this.shearsItemId = blank(shearsItemId) ? DEFAULT_SHEARS_ITEM_ID : shearsItemId.trim();
        this.dropChance = Double.isFinite(dropChance) ? Math.max(0.0, Math.min(1.0, dropChance)) : 0.0;
        this.wearPerLeaf = Math.max(0, wearPerLeaf);
        this.snipSoundEventId = blank(snipSoundEventId) ? null : snipSoundEventId.trim();
        this.snipParticleSystemId = blank(snipParticleSystemId) ? null : snipParticleSystemId.trim();
        Map<String, List<String>> clean = new LinkedHashMap<>();
        if (leaves != null) {
            for (Map.Entry<String, List<String>> e : leaves.entrySet()) {
                if (blank(e.getKey()) || e.getValue() == null) {
                    continue;
                }
                Set<String> saplings = new LinkedHashSet<>();
                for (String s : e.getValue()) {
                    if (!blank(s)) {
                        saplings.add(s.trim());
                    }
                }
                if (!saplings.isEmpty()) {
                    clean.put(e.getKey().trim(), List.copyOf(saplings));
                }
            }
        }
        this.leaves = Map.copyOf(clean);
    }

    @Nonnull
    public static SaplingShearsRules empty() {
        return new SaplingShearsRules(null, 0.0, 0, null, null, Map.of());
    }

    /** Raw file shape; every field optional. */
    static final class FileData {
        String shearsItemId;
        Double dropChance;
        Integer wearPerLeaf;
        String snipSoundEventId;
        String snipParticleSystemId;
        Map<String, List<String>> leaves;
    }

    @Nonnull
    static FileData parse(@Nonnull Reader reader) {
        JsonObject json = JsonParser.parseReader(reader).getAsJsonObject();
        FileData data = new Gson().fromJson(json, FileData.class);
        return data == null ? new FileData() : data;
    }

    /**
     * Merges files in load order: the first file that sets a tuning field wins (the mod's own file loads first), and
     * every file may add leaf mappings. A later file's mapping for the same leaf adds its saplings to the list.
     */
    @Nonnull
    static SaplingShearsRules merge(@Nonnull Collection<FileData> files) {
        String item = null;
        Double chance = null;
        Integer wear = null;
        String sound = null;
        String particle = null;
        Map<String, List<String>> leaves = new LinkedHashMap<>();
        for (FileData f : files) {
            if (f == null) {
                continue;
            }
            if (item == null && !blank(f.shearsItemId)) item = f.shearsItemId;
            if (chance == null && f.dropChance != null) chance = f.dropChance;
            if (wear == null && f.wearPerLeaf != null) wear = f.wearPerLeaf;
            if (sound == null && !blank(f.snipSoundEventId)) sound = f.snipSoundEventId;
            if (particle == null && !blank(f.snipParticleSystemId)) particle = f.snipParticleSystemId;
            if (f.leaves != null) {
                for (Map.Entry<String, List<String>> e : f.leaves.entrySet()) {
                    if (e.getKey() == null || e.getValue() == null) continue;
                    leaves.computeIfAbsent(e.getKey().trim(), k -> new ArrayList<>()).addAll(e.getValue());
                }
            }
        }
        return new SaplingShearsRules(item, chance == null ? 0.0 : chance, wear == null ? 1 : wear, sound, particle, leaves);
    }

    @Nonnull
    public String shearsItemId() {
        return shearsItemId;
    }

    public double dropChance() {
        return dropChance;
    }

    public int wearPerLeaf() {
        return wearPerLeaf;
    }

    @Nullable
    public String snipSoundEventId() {
        return snipSoundEventId;
    }

    @Nullable
    public String snipParticleSystemId() {
        return snipParticleSystemId;
    }

    /** Leaf block id to the saplings it can give, in file order. */
    @Nonnull
    public Map<String, List<String>> leaves() {
        return leaves;
    }

    public boolean isShears(@Nullable String itemId) {
        return itemId != null && shearsItemId.equals(itemId);
    }

    public boolean isMappedLeaf(@Nullable String blockId) {
        return blockId != null && leaves.containsKey(blockId);
    }

    @Nonnull
    public List<String> saplingsFor(@Nullable String blockId) {
        if (blockId == null) return List.of();
        List<String> s = leaves.get(blockId);
        return s == null ? List.of() : s;
    }

    /** Every distinct sapling item id the shears can give. */
    @Nonnull
    public Set<String> allSaplings() {
        Set<String> out = new LinkedHashSet<>();
        for (List<String> s : leaves.values()) out.addAll(s);
        return out;
    }

    /**
     * One snip of a leaf block: the sapling it drops, or null when the leaf is not mapped or the roll misses. The roll
     * comes first, then a sapling is picked evenly when a leaf belongs to several trees.
     */
    @Nullable
    public String rollSapling(@Nullable String blockId, @Nonnull RandomGenerator random) {
        List<String> saplings = saplingsFor(blockId);
        if (saplings.isEmpty() || dropChance <= 0.0) return null;
        if (random.nextDouble() >= dropChance) return null;
        return saplings.size() == 1 ? saplings.getFirst() : saplings.get(random.nextInt(saplings.size()));
    }

    private static boolean blank(@Nullable String s) {
        return s == null || s.isBlank();
    }
}
