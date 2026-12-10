package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.server.core.universe.world.World;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import org.joml.Vector3d;

final class RouteCache {
   private static final long FAIL_MS = 45000L;
   private static final int MAX = 3000;
   private static final Map<World, RouteCache> BY_WORLD = new WeakHashMap<>();
   private final LinkedHashMap<Long, RouteCache.Entry> routes = new LinkedHashMap<Long, RouteCache.Entry>(256, 0.75F, true) {
      protected boolean removeEldestEntry(Map.Entry<Long, RouteCache.Entry> var1) {
         return this.size() > 3000;
      }
   };
   private final LinkedHashMap<Long, Long> failed = new LinkedHashMap<Long, Long>(64, 0.75F, true) {
      protected boolean removeEldestEntry(Map.Entry<Long, Long> var1) {
         return this.size() > 3000;
      }
   };
   static int hits;
   static int misses;
   static int failHits;

   static synchronized RouteCache of(World var0) {
      return var0 == null ? null : (RouteCache)BY_WORLD.computeIfAbsent(var0, (var0x) -> new RouteCache());
   }

   static long key(double var0, double var2, double var4, double var6, double var8, double var10) {
      long var12 = 1469598103934665603L;
      long[] var14 = new long[]{Math.floorDiv((long)Math.floor(var0), 3L), (long)Math.floor(var2 + 0.3), Math.floorDiv((long)Math.floor(var4), 3L), (long)Math.floor(var6), (long)Math.floor(var8 + 0.3), (long)Math.floor(var10)};

      for(long var18 : var14) {
         var12 ^= var18;
         var12 *= 1099511628211L;
      }

      return var12;
   }

   synchronized List<Vector3d> get(long var1, double var3) {
      Entry var5 = (Entry)this.routes.get(var1);
      if (var5 == null) {
         ++misses;
         return null;
      } else if (System.currentTimeMillis() - var5.at > (long)(var3 * (double)60000.0F)) {
         this.routes.remove(var1);
         ++misses;
         return null;
      } else {
         ++hits;
         ArrayList<Vector3d> var6 = new ArrayList<>(var5.route.size());

         for(Vector3d var8 : var5.route) {
            var6.add(new Vector3d(var8));
         }

         return var6;
      }
   }

   synchronized void put(long var1, List<Vector3d> var3) {
      if (var3 != null && var3.size() >= 2) {
         ArrayList<Vector3d> var4 = new ArrayList<>(var3.size());

         for(Vector3d var6 : var3) {
            var4.add(new Vector3d(var6));
         }

         this.routes.put(var1, new Entry(var4, System.currentTimeMillis()));
         this.failed.remove(var1);
      }
   }

   synchronized void forget(long var1) {
      this.routes.remove(var1);
   }

   synchronized void fail(long var1) {
      this.failed.put(var1, System.currentTimeMillis());
   }

   synchronized boolean failedRecently(long var1) {
      Long var3 = (Long)this.failed.get(var1);
      if (var3 == null) {
         return false;
      } else if (System.currentTimeMillis() - var3 > 45000L) {
         this.failed.remove(var1);
         return false;
      } else {
         ++failHits;
         return true;
      }
   }

   synchronized int size() {
      return this.routes.size();
   }

   private static final class Entry {
      final List<Vector3d> route;
      final long at;

      Entry(List<Vector3d> var1, long var2) {
         this.route = var1;
         this.at = var2;
      }
   }
}
