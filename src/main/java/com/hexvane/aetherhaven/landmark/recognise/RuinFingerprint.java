package com.hexvane.aetherhaven.landmark.recognise;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.hexvane.aetherhaven.landmark.LandmarkRotation;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import javax.annotation.Nonnull;

/**
 * The block fingerprint of one vanilla ruin: the cells that make it that ruin and no other, in the prefab's local
 * frame (cell minus prefab anchor), so they turn with {@link LandmarkRotation} exactly as the generator turns the
 * prefab. Loaded from {@code Server/Aetherhaven/LandmarkFingerprints/*.json}. The mod overrides no vanilla prefab; it
 * recognises the ruin the generator made from these cells.
 *
 * <p>A fingerprint holds only worked blocks (brick, cobble, halves, stairs, beams, planks). Plain rock is left out
 * because it is most of a ruin's mass and matches at any shift; plants, soil, furniture and spawner blocks are left out
 * because the world changes them; every column the ruin's dirt path child prefab can pave is left out because that
 * child follows the terrain and overwrites cells (Stage 0 spikes S7 and S11).
 *
 * <p>The palette is split three ways, because of how the game's generator writes a ruin. It pastes the outposts with
 * the block mask {@code Replace_All_For_Plants_And_Quartzite_Rocks}: full blocks replace whatever the terrain held, but
 * halves, stairs and beams are written only into air, so where a ruin is dug into a hillside they are simply absent
 * and the hill's own stone or soil is still there (seen on the test server at the first ruin visited: 76 of its 129
 * such cells held Rock_Stone, Soil_Dirt or a plant).
 * <ul>
 *   <li>{@code keys}: the full blocks, always written. Their cells vote for where a ruin could be.</li>
 *   <li>{@code soft}: the blocks written only into air. A soft cell that holds its block counts for the ruin; one
 *       that is empty, or holds another piece of a ruin, counts against it; one filled by anything else is the
 *       hillside and is left out of the score.</li>
 *   <li>{@code mass}: what the rest of a ruin is made of (plain quartzite), so that it is not mistaken for hillside
 *       on a soft cell.</li>
 * </ul>
 * Immutable.
 */
public final class RuinFingerprint {
    public static final int SCHEMA = 1;

    private final String typeId;
    private final String source;
    private final String[] palette;
    private final boolean[] keyPalette;
    private final boolean[] softPalette;
    private final boolean[] requiredPalette;
    private final List<String> mass;
    private final int[] x;
    private final int[] y;
    private final int[] z;
    private final int[] p;
    /** {@code rx[r][i]}, {@code rz[r][i]}: cell i turned by r quarter turns. */
    private final int[][] rx = new int[4][];
    private final int[][] rz = new int[4][];
    /** Per palette entry, the indexes of its cells when the entry is a key; empty otherwise. */
    private final int[][] keyCells;
    private final int keyCount;
    private final double minScore;
    private final double margin;
    private final double minKeyShare;
    private final Set<Long> avoidColumns;

    /** A file that cannot be used; the message says why. */
    public static final class BadFingerprint extends Exception {
        BadFingerprint(@Nonnull String why) {
            super(why, null, false, false);
        }
    }

    RuinFingerprint(
        @Nonnull String typeId, @Nonnull String source, @Nonnull String[] palette, @Nonnull Set<String> keys,
        @Nonnull Set<String> soft, @Nonnull List<String> mass, @Nonnull int[] flatCells, @Nonnull int[] flatAvoidColumns, double minScore, double margin, double minKeyShare,
        int voters, String... required
    ) throws BadFingerprint {
        if (flatCells.length == 0 || flatCells.length % 4 != 0) {
            throw new BadFingerprint("cells must be a list of x, y, z, palette index");
        }
        if (flatAvoidColumns.length % 2 != 0) {
            throw new BadFingerprint("avoidColumns must be a list of x, z");
        }
        if (!(minScore > 0 && minScore <= 1) || !(margin > 0 && margin < 1) || !(minKeyShare > 0 && minKeyShare <= 1)) {
            throw new BadFingerprint("minScore, margin and minKeyShare must be above 0 and at most 1");
        }
        this.typeId = typeId;
        this.source = source;
        this.palette = palette.clone();
        this.keyPalette = new boolean[palette.length];
        this.softPalette = new boolean[palette.length];
        Set<String> requiredNames = Set.copyOf(List.of(required));
        this.requiredPalette = new boolean[palette.length];
        if (!List.of(palette).containsAll(requiredNames)) {
            throw new BadFingerprint("required block missing from palette");
        }
        for (int i = 0; i < palette.length; i++) {
            keyPalette[i] = keys.contains(palette[i]);
            softPalette[i] = soft.contains(palette[i]);
            requiredPalette[i] = requiredNames.contains(palette[i]);
            if (requiredPalette[i] && softPalette[i]) {
                throw new BadFingerprint(palette[i] + " cannot be required and soft");
            }
            if (keyPalette[i] && softPalette[i]) {
                throw new BadFingerprint(palette[i] + " is both a key and soft: a block the generator may leave out cannot vote");
            }
        }
        this.mass = List.copyOf(mass);
        int n = flatCells.length / 4;
        x = new int[n];
        y = new int[n];
        z = new int[n];
        p = new int[n];
        int[] perPalette = new int[palette.length];
        Set<Long> seen = new HashSet<>();
        for (int i = 0; i < n; i++) {
            x[i] = flatCells[i * 4];
            y[i] = flatCells[i * 4 + 1];
            z[i] = flatCells[i * 4 + 2];
            p[i] = flatCells[i * 4 + 3];
            if (p[i] < 0 || p[i] >= palette.length) {
                throw new BadFingerprint("cell " + i + " names palette entry " + p[i]);
            }
            if (Math.abs(x[i]) > 255 || Math.abs(y[i]) > 255 || Math.abs(z[i]) > 255) {
                throw new BadFingerprint("cell " + i + " is too far from the anchor");
            }
            if (!seen.add(((long) (x[i] + 512) << 40) | ((long) (y[i] + 512) << 20) | (z[i] + 512))) {
                throw new BadFingerprint("cell " + x[i] + ", " + y[i] + ", " + z[i] + " is listed twice");
            }
            if (keyPalette[p[i]]) {
                perPalette[p[i]]++;
            }
        }
        for (int r = 0; r < 4; r++) {
            rx[r] = new int[n];
            rz[r] = new int[n];
            for (int i = 0; i < n; i++) {
                int[] t = LandmarkRotation.rotate(x[i], y[i], z[i], r);
                rx[r][i] = t[0];
                rz[r][i] = t[2];
            }
        }
        // The voters: every key cell, or an even spread of `voters` of them. A few dozen cells that all agree on one
        // origin find a ruin as surely as a few hundred do, at a tenth of the votes; the score still reads every cell.
        List<Integer> keyList = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            if (keyPalette[p[i]]) {
                keyList.add(i);
            }
        }
        if (voters > 0 && keyList.size() > voters) {
            java.util.Collections.shuffle(keyList, new java.util.Random(0x5eedL));
            keyList = new ArrayList<>(keyList.subList(0, voters));
            java.util.Collections.sort(keyList);
        }
        java.util.Arrays.fill(perPalette, 0);
        for (int i : keyList) {
            perPalette[p[i]]++;
        }
        keyCells = new int[palette.length][];
        int keyTotal = keyList.size();
        for (int k = 0; k < palette.length; k++) {
            keyCells[k] = new int[perPalette[k]];
        }
        int[] fill = new int[palette.length];
        for (int i : keyList) {
            keyCells[p[i]][fill[p[i]]++] = i;
        }
        if (keyTotal < 16) {
            throw new BadFingerprint("fewer than 16 key cells");
        }
        keyCount = keyTotal;
        this.minScore = minScore;
        this.margin = margin;
        this.minKeyShare = minKeyShare;
        Set<Long> avoid = new HashSet<>();
        for (int i = 0; i < flatAvoidColumns.length; i += 2) {
            avoid.add(column(flatAvoidColumns[i], flatAvoidColumns[i + 1]));
        }
        avoidColumns = Set.copyOf(avoid);
    }

    /** Reads one fingerprint file. */
    @Nonnull
    public static RuinFingerprint parse(@Nonnull JsonObject o, @Nonnull String source) throws BadFingerprint {
        int schema = o.has("schema") ? intOf(o.get("schema"), "schema") : SCHEMA;
        if (schema > SCHEMA) {
            throw new BadFingerprint("schema " + schema + " is newer than this build reads (" + SCHEMA + ")");
        }
        if (!o.has("type") || !o.get("type").isJsonPrimitive()) {
            throw new BadFingerprint("no \"type\"");
        }
        String type = o.get("type").getAsString().trim().toLowerCase(Locale.ROOT);
        if (type.isEmpty()) {
            throw new BadFingerprint("empty \"type\"");
        }
        List<String> palette = strings(o, "palette");
        if (palette.isEmpty()) {
            throw new BadFingerprint("no \"palette\"");
        }
        Set<String> keys = new HashSet<>(strings(o, "keys"));
        Set<String> soft = new HashSet<>(strings(o, "soft"));
        return new RuinFingerprint(
            type, source, palette.toArray(String[]::new), keys, soft, strings(o, "mass"), ints(o, "cells"),
            ints(o, "avoidColumns"), doubleOr(o, "minScore", 0.75), doubleOr(o, "margin", 0.25), doubleOr(o, "minKeyShare", 0.4),
            o.has("voters") ? intOf(o.get("voters"), "voters") : 0, strings(o, "required").toArray(String[]::new));
    }

    @Nonnull
    private static List<String> strings(@Nonnull JsonObject o, @Nonnull String key) throws BadFingerprint {
        List<String> out = new ArrayList<>();
        if (!o.has(key)) {
            return out;
        }
        if (!o.get(key).isJsonArray()) {
            throw new BadFingerprint("\"" + key + "\" is not a list");
        }
        for (JsonElement e : o.getAsJsonArray(key)) {
            if (e == null || !e.isJsonPrimitive()) {
                throw new BadFingerprint("\"" + key + "\" holds something that is not text");
            }
            out.add(e.getAsString());
        }
        return out;
    }

    @Nonnull
    private static int[] ints(@Nonnull JsonObject o, @Nonnull String key) throws BadFingerprint {
        if (!o.has(key)) {
            return new int[0];
        }
        if (!o.get(key).isJsonArray()) {
            throw new BadFingerprint("\"" + key + "\" is not a list");
        }
        JsonArray a = o.getAsJsonArray(key);
        int[] out = new int[a.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = intOf(a.get(i), key);
        }
        return out;
    }

    private static int intOf(JsonElement e, @Nonnull String key) throws BadFingerprint {
        try {
            return e.getAsInt();
        } catch (RuntimeException ex) {
            throw new BadFingerprint("\"" + key + "\" holds something that is not a whole number");
        }
    }

    private static double doubleOr(@Nonnull JsonObject o, @Nonnull String key, double fallback) throws BadFingerprint {
        if (!o.has(key)) {
            return fallback;
        }
        try {
            return o.get(key).getAsDouble();
        } catch (RuntimeException ex) {
            throw new BadFingerprint("\"" + key + "\" is not a number");
        }
    }

    private static long column(int lx, int lz) {
        return ((long) lx << 32) ^ (lz & 0xFFFFFFFFL);
    }

    /** The {@code LandmarkType} id this fingerprint recognises. */
    @Nonnull
    public String typeId() {
        return typeId;
    }

    @Nonnull
    public String source() {
        return source;
    }

    public int size() {
        return x.length;
    }

    public int paletteSize() {
        return palette.length;
    }

    @Nonnull
    public String paletteName(int index) {
        return palette[index];
    }

    public boolean isKey(int paletteIndex) {
        return keyPalette[paletteIndex];
    }

    /** Whether the generator writes this block only into air, so that a buried cell of it is no evidence either way. */
    public boolean isSoft(int paletteIndex) {
        return softPalette[paletteIndex];
    }

    /** Block names the rest of a ruin is made of, beyond the palette. */
    @Nonnull
    public List<String> mass() {
        return mass;
    }

    public int localX(int cell) {
        return x[cell];
    }

    public int localY(int cell) {
        return y[cell];
    }

    public int localZ(int cell) {
        return z[cell];
    }

    public int paletteOf(int cell) {
        return p[cell];
    }

    /** Cell {@code cell}'s x offset from the origin when the ruin is turned by {@code rotation} quarter turns. */
    int turnedX(int rotation, int cell) {
        return rx[rotation][cell];
    }

    int turnedZ(int rotation, int cell) {
        return rz[rotation][cell];
    }

    /** The key cells of one palette entry; empty for an entry that is not a key. */
    @Nonnull
    int[] keyCells(int paletteIndex) {
        return keyCells[paletteIndex];
    }

    /** The number of cells that vote. */
    public int keyCount() {
        return keyCount;
    }

    /** A loaded cell of this kind must match, even when the rest of the structure is intact. */
    boolean isRequired(int paletteIndex) {
        return requiredPalette[paletteIndex];
    }

    /** The share of the cells that count which must match before the ruin is recognised (0.75 for the shipped ruins). */
    public double minScore() {
        return minScore;
    }

    /** How far the best reading must stand above every other reading of the same place. */
    public double margin() {
        return margin;
    }

    /** Key cells that must agree on one origin before that origin is looked at any further. */
    public int minVotes() {
        return Math.max(8, (int) Math.ceil(minKeyShare * keyCount));
    }

    /** Whether the prefab-local column can be paved by the ruin's dirt path: no socket may stand there. */
    public boolean avoidsColumn(int localX, int localZ) {
        return avoidColumns.contains(column(localX, localZ));
    }

    public int avoidColumnCount() {
        return avoidColumns.size();
    }
}
