package com.hexvane.aetherhaven.diamondui;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Set;

final class RoadPlanner {
   private static final int[][] DIRS = new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
   private static final int REACH = 26;
   private static final int KEEP = 48;
   private static final long MAX_NANOS = 4000000L;
   static int timedOut;

   private RoadPlanner() {
   }

   static double legWeight(Config var0) {
      return Math.max(Math.max((double)1.0F, var0.offRoadCost), 0.6 * var0.grassCost);
   }

   static Plan plan(Terrain var0, PathLookup var1, Config var2, double var3, double var5, double var7, double var9, double var11, double var13, Set<Long> var15, int var16) {
      double var17 = legWeight(var2);
      long var19 = System.nanoTime() + 4000000L;
      double var21 = Math.max(0.18, Math.min((double)1.0F, var2.pathCost));
      int var23 = (int)Math.floor(var3);
      int var24 = (int)Math.floor(var7);
      ArrayList<double[]> var25 = new ArrayList<>();

      for(int var26 = -26; var26 <= 26; ++var26) {
         for(int var27 = -26; var27 <= 26; ++var27) {
            int var28 = var23 + var26;
            int var29 = var24 + var27;
            float[] var30 = var1.tile(var28, var29);
            if (var30 != null && !(Math.abs((double)var30[0] - var5) > (double)6.0F) && (var15.isEmpty() || !var15.contains(RouteSearch.columnKey(var28, var29)))) {
               double var31 = Math.hypot((double)var28 + (double)0.5F - var3, (double)var29 + (double)0.5F - var7);
               if (!(var31 > (double)26.0F)) {
                  var25.add(new double[]{var31, (double)var28, (double)var29, (double)var30[0], (double)var30[1]});
               }
            }
         }
      }

      if (var25.isEmpty()) {
         return null;
      } else {
         var25.sort((var0x, var1x) -> Double.compare(var0x[0], var1x[0]));
         HashMap<Long, RNode> var56 = new HashMap<>();
         PriorityQueue<RNode> var57 = new PriorityQueue<>();
         int var58 = 0;

         for(double[] var61 : var25) {
            if (var58 >= 48) {
               break;
            }

            RNode var63 = level(var0, (int)var61[1], (int)var61[2], var61[3], Double.NaN, var2);
            if (var63 != null) {
               ++var58;
               var63.g = var61[0] * var17 + 0.4 * Math.abs(var63.elev - var5);
               var63.f = var63.g + h(var63, var9, var13, var21);
               var56.put(RouteSearch.columnKey(var63.x, var63.z), var63);
               var57.add(var63);
            }
         }

         RNode var60 = null;
         double var62 = Double.MAX_VALUE;
         int var32 = 0;

         while(!var57.isEmpty()) {
            RNode var33 = (RNode)var57.poll();
            if (!var33.closed) {
               if (var33.f >= var62) {
                  break;
               }

               var33.closed = true;
               ++var32;
               if (var32 > var16) {
                  break;
               }

               if ((var32 & 63) == 0 && System.nanoTime() > var19) {
                  ++timedOut;
                  break;
               }

               double var34 = Math.hypot((double)var33.x + (double)0.5F - var9, (double)var33.z + (double)0.5F - var13);
               if (var34 <= (double)26.0F && Math.abs(var33.elev - var11) <= (double)6.0F) {
                  double var36 = var33.g + var34 * var17 + 0.4 * Math.abs(var33.elev - var11);
                  if (var36 < var62) {
                     var62 = var36;
                     var60 = var33;
                  }
               }

               for(int[] var39 : DIRS) {
                  int var40 = var33.x + var39[0];
                  int var41 = var33.z + var39[1];
                  float[] var42 = var1.tile(var40, var41);
                  if (var42 != null) {
                     long var43 = RouteSearch.columnKey(var40, var41);
                     if (var15.isEmpty() || !var15.contains(var43)) {
                        boolean var45 = var39[0] != 0 && var39[1] != 0;
                        RNode var46 = level(var0, var40, var41, (double)var42[0], var33.elev, var2);
                        if (var46 != null) {
                           double var47 = var46.elev - var33.elev;
                           if (!(var47 > var2.maxClimb) && !(var47 < (double)(-var2.maxDrop)) && (!var45 || var0.bodyFree(var33.x + var39[0], Math.max(var33.y, var46.y), var33.z) && var0.bodyFree(var33.x, Math.max(var33.y, var46.y), var33.z + var39[1]))) {
                              double var49 = var45 ? 1.4142 : (double)1.0F;
                              double var51 = var49 * Math.min((double)1.0F, var2.pathCost + var2.centerPenalty * (double)var42[1]) + RouteSearch.stepCost(var2, var47);
                              if (var2.obstaclePenalty > (double)0.0F && var0.nearObstacle(var40, var46.y, var41)) {
                                 var51 += var2.obstaclePenalty * var49;
                              }

                              var51 += StuckMemory.cost(var40, var41) * var49;
                              double var53 = var33.g + var51;
                              RNode var55 = (RNode)var56.get(var43);
                              if (var55 == null) {
                                 var46.g = var53;
                                 var46.parent = var33;
                                 var46.f = var53 + h(var46, var9, var13, var21);
                                 var56.put(var43, var46);
                                 var57.add(var46);
                              } else if (!var55.closed && var53 < var55.g && Math.abs(var55.elev - var46.elev) < 0.01) {
                                 var55.g = var53;
                                 var55.parent = var33;
                                 var55.f = var53 + h(var55, var9, var13, var21);
                                 var57.add(var55);
                              }
                           }
                        }
                     }
                  }
               }
            }
         }

         if (var60 == null) {
            return null;
         } else {
            ArrayList<RNode> var64 = new ArrayList<>();

            for(RNode var65 = var60; var65 != null; var65 = var65.parent) {
               var64.add(var65);
            }

            Collections.reverse(var64);
            Plan var66 = new Plan();
            var66.nodes = var64;
            var66.cost = var62;
            var66.expanded = var32;
            return var66;
         }
      }
   }

   private static double h(RNode var0, double var1, double var3, double var5) {
      return Math.max((double)0.0F, Math.hypot((double)var0.x + (double)0.5F - var1, (double)var0.z + (double)0.5F - var3) - (double)26.0F) * var5;
   }

   private static RNode level(Terrain var0, int var1, int var2, double var3, double var5, Config var7) {
      int var8 = (int)Math.floor(Double.isNaN(var5) ? var3 : var5);
      RNode var9 = null;
      double var10 = Double.MAX_VALUE;

      for(WalkGrid.Level var13 : var0.levels(var1, var2, var8 - var7.maxDrop - 1, var8 + 2)) {
         if (!var13.door) {
            double var14 = Math.abs(var13.elev - (Double.isNaN(var5) ? var3 : var5));
            if (!Double.isNaN(var5)) {
               if (var14 > Math.max((double)var7.maxDrop, var7.maxClimb)) {
                  continue;
               }
            } else if (var14 > 0.9) {
               continue;
            }

            if (var14 < var10) {
               var10 = var14;
               var9 = new RNode(var1, var13.feetY, var2, var13.elev);
            }
         }
      }

      return var9;
   }

   static final class Plan {
      List<RNode> nodes = Collections.emptyList();
      double cost;
      int expanded;
   }
}
