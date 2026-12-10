package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.autonomy.VillagerAutonomyState;
import com.hexvane.aetherhaven.autonomy.VillagerAutonomySystem;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.joml.Vector3d;

final class TripGuard {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   static final double TELEPORT_BLOCKS = (double)8.0F;
   static final long DROP_WINDOW_MS = 180000L;
   static final int MAX_DROPS = 3;
   static final int HOLD_CEILING = 60;
   private static final int MAP_RADIUS = 5;
   private static final int DOOR_RADIUS = 12;
   private static final Map<Ref<EntityStore>, double[]> LAST = new ConcurrentHashMap<>();
   private static final Map<Ref<EntityStore>, Long> TELEPORTED = new ConcurrentHashMap<>();
   private static final Map<Ref<EntityStore>, long[]> DROPS = new ConcurrentHashMap<>();
   static final AtomicInteger TELEPORTS = new AtomicInteger();
   static final AtomicInteger DROPPED = new AtomicInteger();
   private static final AtomicInteger TELE_LOGGED = new AtomicInteger();
   private static final AtomicInteger DROP_LOGGED = new AtomicInteger();
   private static final AtomicInteger MAP_LOGGED = new AtomicInteger();
   private static final Map<Long, Long> MAP_SPOTS = new ConcurrentHashMap<>();
   private static final Map<Ref<EntityStore>, long[]> NO_ROUTE = new ConcurrentHashMap<>();
   private static final Map<Ref<EntityStore>, Long> TRAPPED = new ConcurrentHashMap<>();
   private static final Map<String, long[]> UNREACHABLE = new ConcurrentHashMap<>();
   private static final Map<Ref<EntityStore>, int[]> SKIPPED = new ConcurrentHashMap<>();
   private static volatile long unreachableLogged;
   private static final AtomicInteger DOOR_LOGGED = new AtomicInteger();
   private static int sweep;

   static boolean noRouteFound(Ref<EntityStore> var0) {
      long var1 = System.currentTimeMillis();
      long[] var3 = (long[])NO_ROUTE.computeIfAbsent(var0, (var0x) -> new long[2]);
      int var4 = var3[0] <= var3[1] ? 0 : 1;
      var3[var4] = var1;
      int var5 = 0;

      for(long var9 : var3) {
         if (var9 != 0L && var1 - var9 < 180000L) {
            ++var5;
         }
      }

      if (var5 >= 2) {
         TRAPPED.put(var0, var1);
         return true;
      } else {
         return false;
      }
   }

   static boolean trapped(Ref<EntityStore> var0) {
      Long var1 = (Long)TRAPPED.get(var0);
      if (var1 == null) {
         return false;
      } else if (System.currentTimeMillis() - var1 > 60000L) {
         TRAPPED.remove(var0);
         return false;
      } else {
         return true;
      }
   }

   static boolean passOver(Ref<EntityStore> var0, double var1, double var3, double var5) {
      var var10000 = UNREACHABLE;
      long var10001 = Math.round(var1);
      long[] var7 = (long[])var10000.get(var10001 + "," + Math.round(var3) + "," + Math.round(var5));
      if (var7 != null && var7[0] >= 2L && System.currentTimeMillis() - var7[1] <= 900000L) {
         int[] var8 = (int[])SKIPPED.computeIfAbsent(var0, (var0x) -> new int[1]);
         if (++var8[0] >= 3) {
            var8[0] = 0;
            TRAPPED.put(var0, System.currentTimeMillis());
            return false;
         } else {
            return true;
         }
      } else {
         SKIPPED.remove(var0);
         return false;
      }
   }

   static void skip(Ref<EntityStore> var0, VillagerAutonomyState var1, NPCComponent var2, CommandBuffer<EntityStore> var3, Vector3d var4) {
      long var5 = System.currentTimeMillis();
      var1.setPhase(0);
      var1.setTargetPoiUuid((UUID)null);
      var1.setPathFailureReason("WALK_unreachable");
      var1.setTravelStuckTicks(0);
      var1.clearTravelWaypoints();
      var1.clearPendingDoorClose();
      var1.resetAutonomyStallTracking();
      var1.setNextDecisionEpochMs(var5 + 15000L);
      var3.putComponent(var0, VillagerAutonomyState.getComponentType(), var1);
      var2.setLeashPoint(new Vector3d(var4.x, var4.y, var4.z));
      VillagerAutonomySystem.clearAutonomySeekState(var0, var2, var3);
   }

   private static void noteUnreachable(Vector3d var0, double var1, double var3, double var5) {
      long var10000 = Math.round(var1);
      String var7 = var10000 + "," + Math.round(var3) + "," + Math.round(var5);
      long[] var8 = (long[])UNREACHABLE.computeIfAbsent(var7, (var0x) -> new long[2]);
      var8[0]++;
      var8[1] = System.currentTimeMillis();
      long var9 = System.currentTimeMillis();
      if (var9 - unreachableLogged > 300000L) {
         unreachableLogged = var9;
         StringBuilder var11 = new StringBuilder("[Aetherfolk] places villagers could not walk to (passed over for 15 minutes; worth checking the build there): ");
         UNREACHABLE.entrySet().stream().sorted((var0x, var1x) -> Long.compare(((long[])var1x.getValue())[0], ((long[])var0x.getValue())[0])).limit(8L).forEach((var1x) -> var11.append((String)var1x.getKey()).append(" (").append(((long[])var1x.getValue())[0]).append("x) "));
         ((HytaleLogger.Api)LOG.atInfo()).log(var11.toString());
      }

   }

   static void markTrapped(Ref<EntityStore> var0) {
      TRAPPED.put(var0, System.currentTimeMillis());
   }

   static void freed(Ref<EntityStore> var0) {
      TRAPPED.remove(var0);
      NO_ROUTE.remove(var0);
   }

   private TripGuard() {
   }

   static void watch(Ref<EntityStore> var0, Vector3d var1, int var2, boolean var3) {
      long var4 = System.currentTimeMillis();
      double[] var6 = (double[])LAST.get(var0);
      double[] var7 = null;
      if (var6 == null) {
         LAST.put(var0, new double[]{var1.x, var1.y, var1.z, (double)var4});
      } else {
         var7 = (double[])var6.clone();
         var6[0] = var1.x;
         var6[1] = var1.y;
         var6[2] = var1.z;
         var6[3] = (double)var4;
      }

      if ((++sweep & 4095) == 0) {
         LAST.keySet().removeIf((var0x) -> var0x == null || !var0x.isValid());
         TELEPORTED.keySet().removeIf((var0x) -> var0x == null || !var0x.isValid());
         DROPS.keySet().removeIf((var0x) -> var0x == null || !var0x.isValid());
         NO_ROUTE.keySet().removeIf((var0x) -> var0x == null || !var0x.isValid());
         TRAPPED.keySet().removeIf((var0x) -> var0x == null || !var0x.isValid());
      }

      if (var7 != null && var4 - (long)var7[3] <= 2000L) {
         double var8 = Math.sqrt((var1.x - var7[0]) * (var1.x - var7[0]) + (var1.y - var7[1]) * (var1.y - var7[1]) + (var1.z - var7[2]) * (var1.z - var7[2]));
         if (!(var8 < (double)8.0F)) {
            TELEPORTED.put(var0, var4);
            TELEPORTS.incrementAndGet();
            if (var3 || TELE_LOGGED.incrementAndGet() <= 40) {
               HytaleLogger.Api var10000 = (HytaleLogger.Api)LOG.atInfo();
               long var10001 = Math.round(var8);
               var10000.log("[Aetherfolk] villager teleported " + var10001 + " blocks, from " + Math.round(var7[0]) + "," + Math.round(var7[1]) + "," + Math.round(var7[2]) + " to " + Math.round(var1.x) + "," + Math.round(var1.y) + "," + Math.round(var1.z) + " (autonomy phase " + var2 + (var2 == 1 ? ", walking to a place" : "") + "); " + TELEPORTS.get() + " teleports so far");
            }

         }
      }
   }

   static long secondsSinceTeleport(Ref<EntityStore> var0) {
      Long var1 = (Long)TELEPORTED.get(var0);
      return var1 == null ? -1L : (System.currentTimeMillis() - var1) / 1000L;
   }

   static int recentDrops(Ref<EntityStore> var0, long var1) {
      long[] var3 = (long[])DROPS.get(var0);
      if (var3 == null) {
         return 0;
      } else {
         int var4 = 0;

         for(long var8 : var3) {
            if (var8 != 0L && var1 - var8 < 180000L) {
               ++var4;
            }
         }

         return var4;
      }
   }

   static void drop(Ref<EntityStore> var0, VillagerAutonomyState var1, NPCComponent var2, CommandBuffer<EntityStore> var3, Vector3d var4, String var5, boolean var6) {
      drop(var0, var1, var2, var3, var4, var5, var6, (Terrain)null);
   }

   static Vector3d openSpot(Terrain var0, Vector3d var1) {
      if (var0 == null) {
         return null;
      } else {
         int var2 = (int)Math.floor(var1.x);
         int var3 = (int)Math.floor(var1.z);
         int var4 = (int)Math.floor(var1.y + 0.3);
         Vector3d var5 = null;
         double var6 = Double.MAX_VALUE;
         synchronized(var0) {
            for(int var9 = -3; var9 <= 3; ++var9) {
               for(int var10 = -3; var10 <= 3; ++var10) {
                  double var11 = Math.hypot((double)var9, (double)var10);
                  if (!(var11 > (double)3.0F) && !(var11 >= var6)) {
                     for(WalkGrid.Level var14 : var0.levels(var2 + var9, var3 + var10, var4 - 1, var4 + 1)) {
                        if (!var14.door && !(Math.abs(var14.elev - var1.y) > 0.6) && !var0.nearObstacle(var2 + var9, var14.feetY, var3 + var10) && !var0.nearWater(var2 + var9, var14.feetY, var3 + var10)) {
                           var6 = var11;
                           var5 = new Vector3d((double)(var2 + var9) + (double)0.5F, var14.elev + 0.02, (double)(var3 + var10) + (double)0.5F);
                           break;
                        }
                     }
                  }
               }
            }

            return var5;
         }
      }
   }

   static void drop(Ref<EntityStore> var0, VillagerAutonomyState var1, NPCComponent var2, CommandBuffer<EntityStore> var3, Vector3d var4, String var5, boolean var6, Terrain var7) {
      Vector3d var15;
      try {
         var15 = openSpot(var7, var4);
      } catch (RuntimeException var14) {
         var15 = null;
      }

      long var9 = System.currentTimeMillis();
      long[] var11 = (long[])DROPS.computeIfAbsent(var0, (var0x) -> new long[3]);
      int var12 = 0;

      for(int var13 = 1; var13 < var11.length; ++var13) {
         if (var11[var13] < var11[var12]) {
            var12 = var13;
         }
      }

      var11[var12] = var9;
      DROPPED.incrementAndGet();
      if (recentDrops(var0, var9) >= 2) {
         TRAPPED.put(var0, var9);
         if (var1.getTargetPoiUuid() != null) {
            noteUnreachable(var4, var1.getTargetX(), var1.getTargetY(), var1.getTargetZ());
         }
      }

      var1.setPhase(0);
      var1.setTargetPoiUuid((UUID)null);
      var1.setPathFailureReason("WALK_" + var5);
      var1.setTravelStuckTicks(0);
      var1.clearTravelWaypoints();
      var1.clearPendingDoorClose();
      var1.resetAutonomyStallTracking();
      var1.setNextDecisionEpochMs(var9 + 5000L);
      var3.putComponent(var0, VillagerAutonomyState.getComponentType(), var1);
      var2.setLeashPoint(var15 != null ? var15 : new Vector3d(var4.x, var4.y, var4.z));
      VillagerAutonomySystem.clearAutonomySeekState(var0, var2, var3);
      if (var6 || DROP_LOGGED.incrementAndGet() <= 30) {
         HytaleLogger.Api var10000 = (HytaleLogger.Api)LOG.atInfo();
         long var10001 = Math.round(var4.x);
         var10000.log("[Aetherfolk] villager at " + var10001 + "," + Math.round(var4.y) + "," + Math.round(var4.z) + " could not do its trip (" + var5 + "); dropped it so they pick another place instead of walking into a wall (" + recentDrops(var0, var9) + " in the last 3 minutes, " + DROPPED.get() + " in all)");
      }

   }

   static int[] findDoor(Terrain var0, double var1, double var3, double var5) {
      int var7 = (int)Math.floor(var1);
      int var8 = (int)Math.floor(var3);
      int var9 = (int)Math.floor(var5);
      int[] var10 = null;
      double var11 = Double.MAX_VALUE;

      for(int var13 = -12; var13 <= 12; ++var13) {
         for(int var14 = -12; var14 <= 12; ++var14) {
            double var15 = Math.hypot((double)var13, (double)var14);
            if (!(var15 > (double)12.0F)) {
               for(int var17 = -3; var17 <= 4; ++var17) {
                  if (isDoor(var0, var7 + var13, var8 + var17, var9 + var14) && !isDoor(var0, var7 + var13, var8 + var17 - 1, var9 + var14)) {
                     double var18 = var15 + (double)1.5F * (double)Math.abs(var17);
                     if (var18 < var11) {
                        var11 = var18;
                        var10 = new int[]{var7 + var13, var8 + var17, var9 + var14};
                     }
                  }
               }
            }
         }
      }

      return var10;
   }

   private static boolean isDoor(Terrain var0, int var1, int var2, int var3) {
      String var4 = var0.describe(var1, var2, var3);
      return var4 != null && var4.contains("[door");
   }

   static void doorLog(String var0, boolean var1) {
      if (var1 || DOOR_LOGGED.incrementAndGet() <= 25) {
         ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] " + var0);
      }

   }

   static void logMap(String var0, Ref<EntityStore> var1, Terrain var2, Vector3d var3, double var4, double var6, double var8, boolean var10) {
      if (var10 || MAP_LOGGED.incrementAndGet() <= 30) {
         long var11 = (long)Math.floor(var3.x / (double)4.0F) << 40 ^ (long)Math.floor(var3.z / (double)4.0F) << 16 ^ (long)Math.floor(var3.y / (double)4.0F);
         long var13 = System.currentTimeMillis();
         Long var15 = (Long)MAP_SPOTS.get(var11);
         if (var15 == null || var13 - var15 >= 300000L) {
            if (MAP_SPOTS.size() > 2000) {
               MAP_SPOTS.clear();
            }

            MAP_SPOTS.put(var11, var13);

            try {
               ((HytaleLogger.Api)LOG.atInfo()).log(mapText(var0, var1 == null ? -1L : secondsSinceTeleport(var1), var2, var3, var4, var6, var8));
            } catch (Throwable var17) {
               ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] map could not be drawn: " + String.valueOf(var17));
            }

         }
      }
   }

   static String mapText(String var0, long var1, Terrain var3, Vector3d var4, double var5, double var7, double var9) {
      int var11 = (int)Math.floor(var4.x);
      int var12 = (int)Math.floor(var4.y);
      int var13 = (int)Math.floor(var4.z);
      StringBuilder var14 = new StringBuilder();
      var14.append("[Aetherfolk] map around a villager at ").append(var11).append(',').append(var12).append(',').append(var13).append(" going to ").append(Math.round(var5)).append(',').append(Math.round(var7)).append(',').append(Math.round(var9)).append(" (").append(var0).append(")").append(var1 >= 0L && var1 < 120L ? "; was teleported " + var1 + " s ago" : "; no recent teleport").append(". Legend: @ villager  X destination  # blocked  ^ low ceiling  D door  g slab/stair  ~ water  . free. North (z-) is up, east (x+) is right.\n");

      for(int var15 = -5; var15 <= 5; ++var15) {
         for(int var16 = -5; var16 <= 5; ++var16) {
            int var17 = var11 + var16;
            int var18 = var13 + var15;
            char var19;
            if (var16 == 0 && var15 == 0) {
               var19 = '@';
            } else if (var17 == (int)Math.floor(var5) && var18 == (int)Math.floor(var9)) {
               var19 = 'X';
            } else {
               var19 = symbol(var3, var17, var12, var18);
            }

            var14.append(var19);
         }

         var14.append('\n');
      }

      var14.append("Next to the villager: N=").append(name(var3, var11, var12, var13 - 1)).append(" S=").append(name(var3, var11, var12, var13 + 1)).append(" E=").append(name(var3, var11 + 1, var12, var13)).append(" W=").append(name(var3, var11 - 1, var12, var13)).append(" ; underfoot=").append(name(var3, var11, var12 - 1, var13));
      return var14.toString();
   }

   private static char symbol(Terrain var0, int var1, int var2, int var3) {
      String var4 = var0.describe(var1, var2, var3);
      if (var4 == null) {
         return '?';
      } else if (var4.startsWith("unloaded")) {
         return '?';
      } else if (var4.contains("[door")) {
         return 'D';
      } else if (var4.contains("[obstacle")) {
         return '#';
      } else if (var4.contains("[water]")) {
         return '~';
      } else if (var4.contains("[ground")) {
         return 'g';
      } else {
         String var5 = var0.describe(var1, var2 + 1, var3);
         return (char)(var5 == null || !var5.contains("[obstacle") && !var5.contains("[ground") ? '.' : '^');
      }
   }

   private static String name(Terrain var0, int var1, int var2, int var3) {
      String var4 = var0.describe(var1, var2, var3);
      if (var4 == null) {
         return "?";
      } else {
         int var5 = var4.indexOf(91);
         return var5 > 0 ? var4.substring(0, var5) : var4;
      }
   }
}
