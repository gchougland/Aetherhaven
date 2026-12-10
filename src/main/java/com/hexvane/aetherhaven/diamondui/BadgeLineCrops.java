package com.hexvane.aetherhaven.diamondui;

final class BadgeLineCrops {
   static final int[][] CROP = new int[][]{{0, 0, 1, 1, 1}, {29, 11, 7, 7, 2}, {29, 11, 10, 10, 3}, {29, 11, 13, 13, 4}, {29, 11, 16, 16, 5}, {29, 11, 17, 16, 6}, {29, 11, 17, 16, 7}, {29, 11, 17, 24, 8}, {29, 11, 17, 27, 9}, {29, 11, 17, 30, 10}, {29, 11, 17, 33, 11}, {29, 11, 17, 35, 12}, {29, 11, 17, 35, 12}, {21, 11, 25, 35, 14}, {19, 11, 27, 35, 15}, {16, 11, 30, 35, 16}, {13, 11, 33, 35, 17}, {11, 11, 35, 35, 18}, {11, 11, 35, 35, 19}, {11, 11, 35, 35, 20}, {11, 11, 35, 35, 21}, {11, 11, 35, 35, 22}, {11, 11, 35, 35, 23}, {11, 10, 35, 36, 24}, {11, 11, 35, 35, 25}};

   private BadgeLineCrops() {
   }

   static int[] of(int var0) {
      return CROP[Math.max(1, Math.min(25, var0)) - 1];
   }

   static String file(int var0) {
      return String.format("Aetherhaven/AetherWalk/BadgeLine_%02d.png", of(var0)[4]);
   }
}
