package com.hexvane.aetherhaven.archaeology.excavation;

import com.hexvane.aetherhaven.archaeology.excavation.core.PitWorld;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nonnull;

/** A world in a map, for the pit tests. Unwritten cells are air; columns can be unloaded. */
final class FakePitWorld implements PitWorld {
    final Map<String, String> blocks = new HashMap<>();
    final Map<String, Integer> rotations = new HashMap<>();
    final Set<String> fluids = new HashSet<>();
    final Set<String> entities = new HashSet<>();
    final Set<String> fillers = new HashSet<>();
    boolean loaded = true;
    /** Heights whose section is missing while the column is in memory. */
    final Set<Integer> missingY = new HashSet<>();
    int[] player;
    int writes;

    static String k(int x, int y, int z) {
        return x + "," + y + "," + z;
    }

    /** Natural ground: grass on top of dirt from y to y-6, over the given columns. */
    FakePitWorld ground(int minX, int minZ, int maxX, int maxZ, int topY) {
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int y = topY - 6; y <= topY; y++) {
                    blocks.put(k(x, y, z), y == topY ? "Soil_Grass" : (y < topY - 3 ? "Rock_Stone" : "Soil_Dirt"));
                }
            }
        }
        return this;
    }

    @Override
    public boolean loaded(int x, int z) {
        return loaded;
    }

    @Override
    public boolean loaded(int x, int y, int z) {
        return loaded && !missingY.contains(y);
    }

    @Nonnull
    @Override
    public String blockKey(int x, int y, int z) {
        return blocks.getOrDefault(k(x, y, z), EMPTY);
    }

    @Override
    public int rotation(int x, int y, int z) {
        return rotations.getOrDefault(k(x, y, z), 0);
    }

    @Override
    public boolean isFiller(int x, int y, int z) {
        return fillers.contains(k(x, y, z));
    }

    @Override
    public boolean hasFluid(int x, int y, int z) {
        return fluids.contains(k(x, y, z));
    }

    @Override
    public boolean hasBlockEntity(int x, int y, int z) {
        return entities.contains(k(x, y, z));
    }

    @Override
    public boolean set(int x, int y, int z, @Nonnull String key, int rotation) {
        if (!loaded(x, y, z)) {
            return false;
        }
        writes++;
        if (EMPTY.equals(key)) {
            blocks.remove(k(x, y, z));
            rotations.remove(k(x, y, z));
        } else {
            blocks.put(k(x, y, z), key);
            if (rotation == 0) {
                rotations.remove(k(x, y, z));
            } else {
                rotations.put(k(x, y, z), rotation);
            }
        }
        return true;
    }

    @Override
    public void clearFluid(int x, int y, int z) {
        fluids.remove(k(x, y, z));
    }

    @Override
    public boolean playerInside(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        return player != null && player[0] >= minX && player[0] <= maxX && player[1] >= minY && player[1] <= maxY
            && player[2] >= minZ && player[2] <= maxZ;
    }

    int[] movedTo;

    @Override
    public void movePlayersOut(int minX, int minY, int minZ, int maxX, int maxY, int maxZ, int toX, int toY, int toZ) {
        if (playerInside(minX, minY, minZ, maxX, maxY, maxZ)) {
            player = new int[] {toX, toY, toZ};
            movedTo = player;
        }
    }

    Map<String, String> snapshot() {
        return new HashMap<>(blocks);
    }
}
