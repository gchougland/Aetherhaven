package com.hexvane.aetherhaven.diamondui;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

final class StuckMemory {
   private static final int CAP = 4096;
   private static final Map<Long, long[]> SPOTS = new ConcurrentHashMap<>();

   private StuckMemory() {
   }

   static void mark(int var0, int var1) {
      if (PathOpts.stuckMemory) {
         long var2 = System.currentTimeMillis();
         if (SPOTS.size() > 4096) {
            SPOTS.values().removeIf((var2x) -> var2x[0] < var2);
            if (SPOTS.size() > 4096) {
               SPOTS.clear();
            }
         }

         long var4 = RouteSearch.columnKey(var0, var1);
         long[] var6 = (long[])SPOTS.get(var4);
         long var7 = var2 + (long)(PathOpts.stuckMemorySeconds * (double)1000.0F);
         if (var6 != null && var6[0] >= var2) {
            var6[0] = var7;
            var6[1] = Math.min(4L, var6[1] + 1L);
         } else {
            SPOTS.put(var4, new long[]{var7, 1L});
         }

      }
   }

   static double cost(int var0, int var1) {
      if (SPOTS.isEmpty()) {
         return (double)0.0F;
      } else {
         long[] var2 = (long[])SPOTS.get(RouteSearch.columnKey(var0, var1));
         return var2 != null && var2[0] >= System.currentTimeMillis() ? (double)5.0F * (double)var2[1] : (double)0.0F;
      }
   }

   static int size() {
      return SPOTS.size();
   }

   static void clear() {
      SPOTS.clear();
   }
}
