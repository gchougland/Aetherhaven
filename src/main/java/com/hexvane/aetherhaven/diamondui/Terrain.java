package com.hexvane.aetherhaven.diamondui;

import java.util.List;

interface Terrain {
   List<WalkGrid.Level> levels(int var1, int var2, int var3, int var4);

   boolean bodyFree(int var1, int var2, int var3);

   boolean nearObstacle(int var1, int var2, int var3);

   default String describe(int var1, int var2, int var3) {
      return "?";
   }

   default double roadLateral(int var1, int var2, int var3) {
      return Double.NaN;
   }

   boolean nearWater(int var1, int var2, int var3);
}
