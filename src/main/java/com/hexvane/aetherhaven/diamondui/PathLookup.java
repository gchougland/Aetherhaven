package com.hexvane.aetherhaven.diamondui;

interface PathLookup {
   double lateral(int var1, int var2, double var3);

   default float[] tile(int var1, int var2) {
      return null;
   }

   default boolean hasRoads() {
      return false;
   }
}
