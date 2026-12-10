package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.server.core.universe.world.World;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

final class SharedTerrain implements Terrain {
   private static final Map<World, SharedTerrain> LONG = new ConcurrentHashMap<>();
   private static final Map<World, SharedTerrain> SHORT = new ConcurrentHashMap<>();
   private static final int MAX_CALLS = 3000000;
   private final WalkGrid grid;
   private final Config cfg;
   private final long born;
   private int calls;

   private SharedTerrain(World var1, Config var2) {
      this.grid = new WalkGrid(var1, var2);
      this.cfg = var2;
      this.born = System.currentTimeMillis();
   }

   static Terrain get(World var0, Config var1, boolean var2) {
      long var3 = var2 ? 1000L : (long)(PathOpts.terrainSeconds * (double)1000.0F);
      var var5 = var2 ? SHORT : LONG;
      long var6 = System.currentTimeMillis();
      SharedTerrain var8 = (SharedTerrain)var5.get(var0);
      if (var8 == null || var8.cfg != var1 || var6 - var8.born > var3 || var8.calls > 3000000) {
         var8 = new SharedTerrain(var0, var1);
         var5.put(var0, var8);
      }

      return var8;
   }

   static void clear() {
      LONG.clear();
      SHORT.clear();
   }

   public synchronized List<WalkGrid.Level> levels(int var1, int var2, int var3, int var4) {
      ++this.calls;
      return this.grid.levels(var1, var2, var3, var4);
   }

   public synchronized boolean bodyFree(int var1, int var2, int var3) {
      ++this.calls;
      return this.grid.bodyFree(var1, var2, var3);
   }

   public synchronized boolean nearObstacle(int var1, int var2, int var3) {
      ++this.calls;
      return this.grid.nearObstacle(var1, var2, var3);
   }

   public synchronized boolean nearWater(int var1, int var2, int var3) {
      ++this.calls;
      return this.grid.nearWater(var1, var2, var3);
   }

   public synchronized String describe(int var1, int var2, int var3) {
      return this.grid.describe(var1, var2, var3);
   }

   public synchronized double roadLateral(int var1, int var2, int var3) {
      ++this.calls;
      return this.grid.roadLateral(var1, var2, var3);
   }
}
