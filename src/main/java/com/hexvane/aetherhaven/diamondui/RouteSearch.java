package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.server.core.universe.world.World;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Set;
import org.joml.Vector3d;

final class RouteSearch {
   private static final int[][] DIRS = new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
   private static final double GOAL_REACH = 1.3;
   private static final double OLD_WEIGHT = 0.7;
   private final Config cfg;
   private final Terrain grid;
   private final PathLookup paths;
   private final double offRoad;
   private Surface surface;
   private final double goalX;
   private final double goalY;
   private final double goalZ;
   private Set<Long> blocked;
   private List<int[]> foreign;
   private List<int[]> own;
   private Status status;
   private final RNode startNode;
   private Stage stage;
   private Core core;
   private Core lastCore;
   private int expandedDone;
   private double costDone;
   private List<RNode> head;
   private List<RNode> mid;
   private List<RNode> chain;
   private boolean roadTried;
   private boolean roadUsed;
   final double startX;
   final double startY;
   final double startZ;
   private static final int OPEN = 1;
   private static final int ROAD = 2;

   RouteSearch(World var1, Config var2, PathLookup var3, Vector3d var4, double var5, double var7, double var9) {
      this((Terrain)(new WalkGrid(var1, var2)), var2, var3, var4, var5, var7, var9);
      this.setWorld(var1);
   }

   void setWorld(World var1) {
      this.surface = Surface.of(var1);
   }

   private boolean ridge(int var1, int var2, int var3, double var4) {
      return this.lowSide(var1 + 1, var3, var2, var4) && this.lowSide(var1 - 1, var3, var2, var4) || this.lowSide(var1, var3 + 1, var2, var4) && this.lowSide(var1, var3 - 1, var2, var4);
   }

   private boolean edge(int var1, int var2, int var3, double var4) {
      return this.dropSide(var1 + 1, var3, var2, var4) || this.dropSide(var1 - 1, var3, var2, var4) || this.dropSide(var1, var3 + 1, var2, var4) || this.dropSide(var1, var3 - 1, var2, var4);
   }

   private boolean dropSide(int var1, int var2, int var3, double var4) {
      if (!this.grid.bodyFree(var1, var3, var2)) {
         return false;
      } else {
         for(WalkGrid.Level var7 : this.grid.levels(var1, var2, var3 - 4, var3 + 1)) {
            if (var7.elev > var4 - 1.05) {
               return false;
            }
         }

         return true;
      }
   }

   private boolean lowSide(int var1, int var2, int var3, double var4) {
      for(WalkGrid.Level var7 : this.grid.levels(var1, var2, var3 - 4, var3 + 1)) {
         if (var7.elev > var4 - 0.7) {
            return false;
         }
      }

      if (!this.grid.bodyFree(var1, var3, var2)) {
         return false;
      } else {
         return true;
      }
   }

   private boolean nearRoad(int var1, int var2, int var3) {
      for(int var4 = -1; var4 <= 1; ++var4) {
         for(int var5 = -1; var5 <= 1; ++var5) {
            if (var4 != 0 || var5 != 0) {
               if (this.paths != null && this.paths.tile(var1 + var4, var3 + var5) != null) {
                  return true;
               }

               for(int var6 = var2 - 1; var6 <= var2 + 1; ++var6) {
                  if (!Double.isNaN(this.grid.roadLateral(var1 + var4, var6, var3 + var5))) {
                     return true;
                  }
               }
            }
         }
      }

      return false;
   }

   RouteSearch(Terrain var1, Config var2, PathLookup var3, Vector3d var4, double var5, double var7, double var9) {
      this.blocked = Collections.emptySet();
      this.foreign = Collections.emptyList();
      this.own = Collections.emptyList();
      this.status = RouteSearch.Status.RUNNING;
      this.head = Collections.emptyList();
      this.mid = Collections.emptyList();
      this.chain = Collections.emptyList();
      this.cfg = var2;
      this.grid = var1;
      this.paths = var3;
      this.offRoad = Math.max((double)1.0F, var2.offRoadCost);
      this.startX = var4.x;
      this.startY = var4.y;
      this.startZ = var4.z;
      this.goalX = var5;
      this.goalY = var7;
      this.goalZ = var9;
      this.startNode = this.findStart();
      if (this.startNode == null) {
         this.status = RouteSearch.Status.FAILED;
      }

   }

   void setBlocked(Set<Long> var1) {
      this.blocked = var1 == null ? Collections.emptySet() : var1;
   }

   static long columnKey(int var0, int var1) {
      return (long)var0 << 32 ^ (long)var1 & 4294967295L;
   }

   void setZones(List<int[]> var1, List<int[]> var2) {
      this.foreign = var1 == null ? Collections.emptyList() : var1;
      this.own = var2 == null ? Collections.emptyList() : var2;
   }

   private static boolean inside(List<int[]> var0, int var1, int var2, int var3) {
      for(int[] var5 : var0) {
         if (var1 >= var5[0] && var1 <= var5[3] && var3 >= var5[2] && var3 <= var5[5] && var2 >= var5[1] - 1 && var2 <= var5[4] + 1) {
            return true;
         }
      }

      return false;
   }

   Status status() {
      return this.status;
   }

   int expanded() {
      return this.expandedDone + (this.core == null ? 0 : this.core.expanded);
   }

   double cost() {
      return this.status == RouteSearch.Status.FOUND ? this.costDone : Double.NaN;
   }

   boolean usedRoads() {
      return this.roadUsed;
   }

   private RNode findStart() {
      int var1 = (int)Math.floor(this.startX);
      int var2 = (int)Math.floor(this.startZ);
      int var3 = (int)Math.floor(this.startY + 0.3);
      RNode var4 = null;
      double var5 = Double.MAX_VALUE;

      for(int var7 = -1; var7 <= 1; ++var7) {
         for(int var8 = -1; var8 <= 1; ++var8) {
            int var9 = var1 + var7;
            int var10 = var2 + var8;

            for(WalkGrid.Level var12 : this.grid.levels(var9, var10, var3 - 3, var3 + 1)) {
               double var13 = Math.hypot((double)var9 + (double)0.5F - this.startX, (double)var10 + (double)0.5F - this.startZ);
               double var15 = Math.abs(var12.elev - this.startY) * (double)2.0F + var13;
               if (var15 < var5) {
                  var5 = var15;
                  var4 = new RNode(var9, var12.feetY, var10, var12.elev);
                  var4.door = var12.door;
               }
            }
         }
      }

      return var4;
   }

   Status step(long var1) {
      if (this.status != RouteSearch.Status.RUNNING) {
         return this.status;
      } else {
         Terrain var3 = this.grid;
         synchronized(var3) {
            if (this.stage == null) {
               this.begin();
            }

            Status var5;
            while(this.status == RouteSearch.Status.RUNNING && (var5 = this.core.step(var1)) != RouteSearch.Status.RUNNING) {
               if (var5 == RouteSearch.Status.FOUND) {
                  this.onFound();
               } else {
                  this.onFailed();
               }
            }
         }

         return this.status;
      }
   }

   private void begin() {
      double var1 = Math.hypot(this.goalX - this.startX, this.goalZ - this.startZ);
      if (PathOpts.roadFirst && this.paths != null && var1 >= PathOpts.roadMinTrip && this.paths.hasRoads()) {
         this.roadTried = true;
         RoadPlanner.Plan var3 = null;

         try {
            var3 = RoadPlanner.plan(this.grid, this.paths, this.cfg, this.startX, this.startY, this.startZ, this.goalX, this.goalY, this.goalZ, this.blocked, Math.max(4000, this.cfg.maxNodes / 2));
         } catch (RuntimeException var5) {
            var3 = null;
         }

         if (var3 != null) {
            this.expandedDone += var3.expanded;
            if (var3.cost <= 0.9 * var1 * RoadPlanner.legWeight(this.cfg) && !var3.nodes.isEmpty()) {
               this.mid = var3.nodes;
               this.stage = RouteSearch.Stage.HEAD;
               this.core = new Core(this.startNode, (RNode)this.mid.get(0), this.goalX, this.goalY, this.goalZ, (double)1.0F, Math.max(3000, this.cfg.maxNodes / 2));
               this.roadUsed = true;
               return;
            }

            this.startDirect((double)1.0F);
            return;
         }
      }

      this.startDirect(this.directWeight(var1));
   }

   private void startDirect(double var1) {
      this.stage = RouteSearch.Stage.DIRECT;
      this.roadUsed = false;
      double var3 = Math.hypot(this.goalX - this.startX, this.goalZ - this.startZ);
      int var5 = (int)Math.min((double)this.cfg.maxNodes, (double)4000.0F + (double)500.0F * var3);
      this.core = new Core(this.startNode, (RNode)null, this.goalX, this.goalY, this.goalZ, var1, var5);
   }

   private double directWeight(double var1) {
      if (this.paths != null && this.paths.hasRoads()) {
         int var3 = Math.max(1, (int)(var1 / (double)3.0F));

         for(int var4 = 0; var4 <= var3; ++var4) {
            double var5 = (double)var4 / (double)var3;
            int var7 = (int)Math.floor(this.startX + (this.goalX - this.startX) * var5);
            int var8 = (int)Math.floor(this.startZ + (this.goalZ - this.startZ) * var5);

            for(int var9 = -4; var9 <= 4; var9 += 2) {
               for(int var10 = -4; var10 <= 4; var10 += 2) {
                  if (this.paths.tile(var7 + var9, var8 + var10) != null) {
                     return this.roadTried ? 0.6 : 0.7 * Math.min((double)1.0F, this.cfg.pathCost + 0.2);
                  }
               }
            }
         }

         return (double)1.0F;
      } else {
         return Math.max((double)1.0F, 0.6 * this.offRoad);
      }
   }

   private void onFound() {
      RNode var2 = this.core.goal;
      this.expandedDone += this.core.expanded;
      this.costDone += var2.g;
      this.lastCore = this.core;
      var var3 = chainOf(var2);
      if (this.stage == RouteSearch.Stage.DIRECT) {
         this.chain = var3;
         this.finish();
      } else if (this.stage == RouteSearch.Stage.HEAD) {
         this.head = var3;
         RNode var6 = (RNode)this.mid.get(this.mid.size() - 1);
         this.costDone += this.pathCost(this.mid);
         this.stage = RouteSearch.Stage.TAIL;
         this.core = new Core(var6, (RNode)null, this.goalX, this.goalY, this.goalZ, (double)1.0F, Math.max(3000, this.cfg.maxNodes / 2));
      } else {
         ArrayList<RNode> var4 = new ArrayList<>(this.head);

         for(int var1 = 1; var1 < this.mid.size(); ++var1) {
            var4.add((RNode)this.mid.get(var1));
         }

         for(int var5 = 1; var5 < var3.size(); ++var5) {
            var4.add((RNode)var3.get(var5));
         }

         this.chain = var4;
         this.finish();
      }
   }

   private double pathCost(List<RNode> var1) {
      double var2 = (double)0.0F;

      for(int var4 = 1; var4 < var1.size(); ++var4) {
         var2 += Math.hypot((double)(((RNode)var1.get(var4)).x - ((RNode)var1.get(var4 - 1)).x), (double)(((RNode)var1.get(var4)).z - ((RNode)var1.get(var4 - 1)).z)) * (this.cfg.pathCost + 0.3);
      }

      return var2;
   }

   private void onFailed() {
      this.expandedDone += this.core.expanded;
      this.lastCore = this.core;
      if (this.stage != RouteSearch.Stage.DIRECT) {
         this.startDirect(this.directWeight(Math.hypot(this.goalX - this.startX, this.goalZ - this.startZ)));
      } else {
         this.status = RouteSearch.Status.FAILED;
      }
   }

   private void finish() {
      this.status = RouteSearch.Status.FOUND;
   }

   private static List<RNode> chainOf(RNode var0) {
      ArrayList<RNode> var1 = new ArrayList<>();

      for(RNode var2 = var0; var2 != null; var2 = var2.parent) {
         var1.add(var2);
      }

      Collections.reverse(var1);
      return var1;
   }

   static double stepCost(Config var0, double var1) {
      double var3 = Math.abs(var1);
      if (var3 <= 0.12) {
         return (double)0.0F;
      } else if (var3 <= 0.62) {
         return var0.slabStepCost * (var1 < (double)0.0F ? 0.6 : (double)1.0F);
      } else {
         double var5 = var0.fullStepCost * (var1 < (double)0.0F ? 0.8 : (double)1.0F);
         return var5 + Math.max((double)0.0F, var3 - (double)1.0F) * var0.fullStepCost * (double)1.5F;
      }
   }

   List<Vector3d> route() {
      return this.waypoints(this.chain);
   }

   List<Vector3d> bestEffortRoute() {
      Core var1 = this.lastCore;
      if (var1 == null) {
         return Collections.emptyList();
      } else {
         RNode var2 = null;
         double var3 = Double.MAX_VALUE;
         double var5 = Math.hypot(this.startX - this.goalX, this.startZ - this.goalZ);

         for(RNode var8 : var1.nodes.values()) {
            double var9;
            double var11;
            if (!(Math.abs(var8.elev - this.goalY) > (double)3.0F) && var8.closed && !(Math.hypot((double)var8.x + (double)0.5F - this.startX, (double)var8.z + (double)0.5F - this.startZ) < (double)3.0F) && (var11 = (var9 = Math.hypot(Math.hypot((double)var8.x + (double)0.5F - this.goalX, (double)var8.z + (double)0.5F - this.goalZ), (double)3.0F * (var8.elev - this.goalY))) + 0.6 * var8.rough + 0.05 * var8.g) < var3 && var9 < var5 + (double)2.0F) {
               var3 = var11;
               var2 = var8;
            }
         }

         return var2 == null ? Collections.emptyList() : this.waypoints(chainOf(var2));
      }
   }

   private List<Vector3d> waypoints(List<RNode> var1) {
      if (var1.isEmpty()) {
         return Collections.emptyList();
      } else {
         int var2 = var1.size() - 1;
         ArrayList<Vector3d> var3 = new ArrayList<>();

         int var5;
         for(int var4 = 0; var4 < var2; var4 = var5) {
            var5 = var4 + 1;
            if (PathOpts.smoothing) {
               for(int var7 = Math.min(var2, var4 + PathOpts.smoothSpan); var7 > var4 + 1; --var7) {
                  if (this.canSkip(var1, var4, var7)) {
                     var5 = var7;
                     break;
                  }
               }
            }

            if (var5 < var2) {
               var3.add(this.at((RNode)var1.get(var5)));
            }
         }

         if (var1.size() >= 2) {
            var3.add(this.at((RNode)var1.get(var2)));
         }

         if (PathOpts.lanes && var3.size() >= 3) {
            this.keepToOneSide(var3);
         }

         if (PathOpts.curves && var3.size() >= 3) {
            return this.curve(var3);
         } else {
            return var3;
         }
      }
   }

   private List<Vector3d> curve(List<Vector3d> var1) {
      ArrayList<Vector3d> var2 = new ArrayList<>(var1.size() * 2);
      var2.add((Vector3d)var1.get(0));

      for(int var3 = 1; var3 < var1.size() - 1; ++var3) {
         Vector3d var4 = (Vector3d)var2.get(var2.size() - 1);
         Vector3d var5 = (Vector3d)var1.get(var3);
         Vector3d var6 = (Vector3d)var1.get(var3 + 1);
         var var7 = this.bend(var4, var5, var6);
         if (var7 == null) {
            var2.add(var5);
         } else {
            var2.addAll(var7);
         }
      }

      var2.add((Vector3d)var1.get(var1.size() - 1));
      return var2;
   }

   private List<Vector3d> bend(Vector3d var1, Vector3d var2, Vector3d var3) {
      if (!(Math.abs(var1.y - var2.y) > 0.15) && !(Math.abs(var3.y - var2.y) > 0.15)) {
         double var4 = var2.x - var1.x;
         double var6 = var2.z - var1.z;
         double var8 = var3.x - var2.x;
         double var10 = var3.z - var2.z;
         double var12 = Math.hypot(var4, var6);
         double var14 = Math.hypot(var8, var10);
         if (!(var12 < 0.6) && !(var14 < 0.6)) {
            double var16 = (var4 * var8 + var6 * var10) / (var12 * var14);
            if (var16 > 0.97) {
               return null;
            } else {
               double var18 = Math.min(PathOpts.curveRadius, Math.min(0.45 * var12, 0.45 * var14));
               if (var18 < 0.4) {
                  return null;
               } else {
                  Vector3d var20 = new Vector3d(var2.x - var4 / var12 * var18, var2.y, var2.z - var6 / var12 * var18);
                  Vector3d var21 = new Vector3d(var2.x + var8 / var14 * var18, var2.y, var2.z + var10 / var14 * var18);
                  double var22 = (double)2.0F * var18;
                  int var24 = Math.max(2, (int)Math.ceil(var22 / 0.8));
                  ArrayList<Vector3d> var25 = new ArrayList<>(var24 + 1);

                  for(int var26 = 0; var26 <= var24; ++var26) {
                     double var27 = (double)var26 / (double)var24;
                     double var29 = (double)1.0F - var27;
                     var25.add(new Vector3d(var29 * var29 * var20.x + (double)2.0F * var29 * var27 * var2.x + var27 * var27 * var21.x, var2.y, var29 * var29 * var20.z + (double)2.0F * var29 * var27 * var2.z + var27 * var27 * var21.z));
                  }

                  Vector3d var31 = var1;

                  for(Vector3d var28 : var25) {
                     if (!clearWide(this.grid, this.cfg, var31, var28, 0.3)) {
                        return null;
                     }

                     var31 = var28;
                  }

                  if (!clearWide(this.grid, this.cfg, var31, var3, 0.3)) {
                     return null;
                  } else {
                     return var25;
                  }
               }
            }
         } else {
            return null;
         }
      } else {
         return null;
      }
   }

   private Vector3d at(RNode var1) {
      return new Vector3d((double)var1.x + (double)0.5F, var1.elev + 0.02, (double)var1.z + (double)0.5F);
   }

   private boolean isRoad(int var1, int var2, double var3, int var5) {
      if (this.paths != null && !Double.isNaN(this.paths.lateral(var1, var2, var3))) {
         return true;
      } else {
         return !Double.isNaN(this.grid.roadLateral(var1, var5, var2));
      }
   }

   private boolean canSkip(List<RNode> var1, int var2, int var3) {
      RNode var4 = (RNode)var1.get(var2);
      RNode var5 = (RNode)var1.get(var3);
      if (Math.abs(var5.elev - var4.elev) > 0.12) {
         return false;
      } else if (Math.hypot((double)(var5.x - var4.x), (double)(var5.z - var4.z)) > PathOpts.maxSegment) {
         return false;
      } else {
         boolean var6 = true;
         boolean var7 = true;

         for(int var8 = var2 + 1; var8 < var3; ++var8) {
            RNode var9 = (RNode)var1.get(var8 - 1);
            RNode var10 = (RNode)var1.get(var8);
            RNode var11 = (RNode)var1.get(var8 + 1);
            if (Math.abs(var11.elev - var10.elev) > 0.12 || Math.abs(var10.elev - var9.elev) > 0.12 || var10.door) {
               return false;
            }

            boolean var12 = this.isRoad(var10.x, var10.z, var10.elev, var10.y);
            if (var12 || this.grid.nearObstacle(var10.x, var10.y, var10.z) || this.grid.nearWater(var10.x, var10.y, var10.z)) {
               var6 = false;
            }

            if (!var12 || this.grid.nearWater(var10.x, var10.y, var10.z)) {
               var7 = false;
            }

            if (!var6 && !var7) {
               return false;
            }
         }

         if (!hugs(var1, var2, var3)) {
            return false;
         } else if (!var6 && var7 && !this.lineOnRoad(var4, var5)) {
            return false;
         } else {
            return this.lineWalkable(var4, var5, var6 ? 1 : 2);
         }
      }
   }

   private static boolean hugs(List<RNode> var0, int var1, int var2) {
      double var3 = (double)((RNode)var0.get(var2)).x + (double)0.5F;
      double var5 = (double)((RNode)var0.get(var1)).x + (double)0.5F;
      double var7 = (double)((RNode)var0.get(var2)).z + (double)0.5F;
      double var9 = (double)((RNode)var0.get(var1)).z + (double)0.5F;
      double var11 = Math.hypot(var3 - var5, var7 - var9);
      if (var11 < 1.0E-6) {
         return false;
      } else {
         for(int var13 = var1 + 1; var13 < var2; ++var13) {
            double var14 = (double)((RNode)var0.get(var13)).x + (double)0.5F - var5;
            double var16 = (double)((RNode)var0.get(var13)).z + (double)0.5F - var9;
            double var18 = (var14 * (var3 - var5) + var16 * (var7 - var9)) / var11;
            double var20 = Math.abs(var14 * (var7 - var9) - var16 * (var3 - var5)) / var11;
            if (var20 > 0.8 || var18 < -0.01 || var18 > var11 + 0.01) {
               return false;
            }
         }

         return true;
      }
   }

   private boolean lineOnRoad(RNode var1, RNode var2) {
      double var3 = (double)var1.x + (double)0.5F;
      double var5 = (double)var1.z + (double)0.5F;
      double var7 = (double)var2.x + (double)0.5F;
      double var9 = (double)var2.z + (double)0.5F;
      double var11 = Math.hypot(var7 - var3, var9 - var5);
      int var13 = Math.max(1, (int)Math.ceil(var11 / 0.4));

      for(int var14 = 1; var14 < var13; ++var14) {
         double var15 = (double)var14 / (double)var13;
         int var17 = (int)Math.floor(var3 + (var7 - var3) * var15);
         int var18 = (int)Math.floor(var5 + (var9 - var5) * var15);
         if (!this.isRoad(var17, var18, var1.elev, var1.y)) {
            return false;
         }
      }

      return true;
   }

   private boolean lineWalkable(RNode var1, RNode var2, int var3) {
      double var4 = (double)var1.x + (double)0.5F;
      double var6 = (double)var1.z + (double)0.5F;
      double var8 = (double)var2.x + (double)0.5F;
      double var10 = (double)var2.z + (double)0.5F;
      double var12 = Math.hypot(var8 - var4, var10 - var6);
      int var14 = Math.max(1, (int)Math.ceil(var12 / 0.15));
      double var15 = var12 > (double)0.0F ? -(var10 - var6) / var12 * 0.35 : (double)0.0F;
      double var17 = var12 > (double)0.0F ? (var8 - var4) / var12 * 0.35 : (double)0.0F;

      for(int var19 = 1; var19 < var14; ++var19) {
         double var20 = (double)var19 / (double)var14;
         double var22 = var4 + (var8 - var4) * var20;
         double var24 = var6 + (var10 - var6) * var20;
         if (!this.standable(var22, var24, var1, var3) || !this.standable(var22 + var15, var24 + var17, var1, var3) || !this.standable(var22 - var15, var24 - var17, var1, var3)) {
            return false;
         }
      }

      return true;
   }

   private boolean standable(double var1, double var3, RNode var5, int var6) {
      int var7 = (int)Math.floor(var1);
      int var8 = (int)Math.floor(var3);
      if (!this.blocked.isEmpty() && this.blocked.contains(columnKey(var7, var8))) {
         return false;
      } else if (StuckMemory.cost(var7, var8) > (double)0.0F) {
         return false;
      } else {
         var var9 = this.grid.levels(var7, var8, var5.y - 1, var5.y + 1).iterator();

         while(true) {
            if (!var9.hasNext()) {
               return false;
            }

            WalkGrid.Level var10 = (WalkGrid.Level)var9.next();
            if (!var10.door && Math.abs(var10.elev - var5.elev) <= 0.12 && !this.grid.nearWater(var7, var10.feetY, var8)) {
               if (var6 == 1) {
                  if (!this.grid.nearObstacle(var7, var10.feetY, var8) && (this.foreign.isEmpty() || !inside(this.foreign, var7, var10.feetY, var8))) {
                     break;
                  }
               } else {
                  if (!this.isRoad(var7, var8, var10.elev, var10.feetY)) {
                     continue;
                  }
                  break;
               }
            }
         }

         return true;
      }
   }

   private void keepToOneSide(List<Vector3d> var1) {
      if (this.paths != null) {
         double var4 = PathOpts.laneOffset;
         Vector3d var3;
         Vector3d var6 = var3 = new Vector3d(this.startX, this.startY, this.startZ);
         ArrayList<Vector3d> var7 = new ArrayList<>(var1.size());

         for(int var2 = 0; var2 < var1.size(); ++var2) {
            Vector3d var8;
            Vector3d var9 = var8 = (Vector3d)var1.get(var2);
            if (var2 < var1.size() - 1) {
               Vector3d var10 = (Vector3d)var1.get(var2 + 1);
               double var11 = var10.x - var3.x;
               double var13 = var10.z - var3.z;
               double var15 = Math.hypot(var11, var13);
               if (var15 > 1.0E-6) {
                  double var19 = -var13 / var15;
                  double var21 = var11 / var15;
                  int var23 = (int)Math.floor(var8.x);
                  float[] var24 = this.paths.tile(var23, (int)Math.floor(var8.z));
                  Vector3d var17;
                  if (var24 != null && var24[1] <= 0.6F && this.laneFree(var8, var19, var21, var4 + 0.4) && this.laneFree(var8, var19, var21, var4) && this.roadLine(var6, var17 = new Vector3d(var8.x + var19 * var4, var8.y, var8.z + var21 * var4)) && this.roadLine(var17, var10)) {
                     var9 = var17;
                  }
               }
            }

            var7.add(var9);
            var6 = var9;
            var3 = var8;
         }

         for(int var25 = 0; var25 < var1.size(); ++var25) {
            var1.set(var25, (Vector3d)var7.get(var25));
         }

      }
   }

   private boolean roadLine(Vector3d var1, Vector3d var2) {
      double var3 = Math.hypot(var2.x - var1.x, var2.z - var1.z);
      if (Math.abs(var2.y - var1.y) > 0.12) {
         return false;
      } else {
         int var5 = Math.max(1, (int)Math.ceil(var3 / 0.15));
         double var6 = var3 > (double)0.0F ? -(var2.z - var1.z) / var3 * 0.35 : (double)0.0F;
         double var8 = var3 > (double)0.0F ? (var2.x - var1.x) / var3 * 0.35 : (double)0.0F;

         for(int var10 = 0; var10 <= var5; ++var10) {
            double var11 = (double)var10 / (double)var5;
            double var13 = var1.x + (var2.x - var1.x) * var11;
            double var15 = var1.z + (var2.z - var1.z) * var11;
            if (!this.roadSpot(var13, var15, var1.y) || !this.roadSpot(var13 + var6, var15 + var8, var1.y) || !this.roadSpot(var13 - var6, var15 - var8, var1.y)) {
               return false;
            }
         }

         return true;
      }
   }

   private boolean roadSpot(double var1, double var3, double var5) {
      int var7 = (int)Math.floor(var1);
      int var8 = (int)Math.floor(var3);
      if (!this.blocked.isEmpty() && this.blocked.contains(columnKey(var7, var8))) {
         return false;
      } else {
         for(WalkGrid.Level var10 : this.grid.levels(var7, var8, (int)Math.floor(var5) - 1, (int)Math.floor(var5) + 1)) {
            if (!var10.door && Math.abs(var10.elev + 0.02 - var5) <= 0.12 && !this.grid.nearWater(var7, var10.feetY, var8) && this.isRoad(var7, var8, var10.elev, var10.feetY)) {
               return true;
            }
         }

         return false;
      }
   }

   private boolean laneFree(Vector3d var1, double var2, double var4, double var6) {
      int var9 = (int)Math.floor(var1.x + var2 * var6);
      int var8;
      if (this.paths.tile(var9, var8 = (int)Math.floor(var1.z + var4 * var6)) == null) {
         return false;
      } else {
         for(WalkGrid.Level var11 : this.grid.levels(var9, var8, (int)Math.floor(var1.y) - 1, (int)Math.floor(var1.y) + 1)) {
            if (!var11.door && Math.abs(var11.elev + 0.02 - var1.y) <= 0.12) {
               return true;
            }
         }

         return false;
      }
   }

   static boolean clearWide(Terrain var0, Config var1, Vector3d var2, Vector3d var3, double var4) {
      double var6 = Math.hypot(var3.x - var2.x, var3.z - var2.z);
      if (var6 < 1.0E-6) {
         return true;
      } else {
         double var8 = -(var3.z - var2.z) / var6 * var4;
         double var10 = (var3.x - var2.x) / var6 * var4;
         double var12 = Math.min(var1.maxClimb + 0.1, Math.max(0.35, Math.abs(var3.y - var2.y) + 0.35));
         int var14 = Math.max(1, (int)Math.ceil(var6 / (double)0.25F));

         for(int var15 = 1; var15 <= var14; ++var15) {
            double var16 = (double)var15 / (double)var14;
            double var18 = var2.x + (var3.x - var2.x) * var16;
            double var20 = var2.z + (var3.z - var2.z) * var16;
            double var22 = var2.y + (var3.y - var2.y) * var16;

            for(int var24 = -1; var24 <= 1; ++var24) {
               int var25 = (int)Math.floor(var18 + var8 * (double)var24);
               int var26 = (int)Math.floor(var20 + var10 * (double)var24);
               boolean var27 = false;

               for(WalkGrid.Level var29 : var0.levels(var25, var26, (int)Math.floor(var22) - 2, (int)Math.floor(var22) + 2)) {
                  if (Math.abs(var29.elev + 0.02 - var22) <= var12) {
                     var27 = true;
                     break;
                  }
               }

               if (!var27) {
                  return false;
               }
            }
         }

         return true;
      }
   }

   static int[] firstBlocked(Terrain var0, Config var1, Vector3d var2, Vector3d var3) {
      double var4 = Math.hypot(var3.x - var2.x, var3.z - var2.z);
      int var6 = Math.max(1, (int)Math.ceil(var4 / (double)0.5F));
      double var7 = Math.min(var1.maxClimb + 0.1, Math.max(0.35, Math.abs(var3.y - var2.y) + 0.35));
      long var9 = Long.MIN_VALUE;

      for(int var11 = 1; var11 <= var6; ++var11) {
         double var13 = (double)var11 / (double)var6;
         double var15 = var2.x + (var3.x - var2.x) * var13;
         double var17 = var2.z + (var3.z - var2.z) * var13;
         double var19 = var2.y + (var3.y - var2.y) * var13;
         int var21 = (int)Math.floor(var15);
         int var12;
         long var22 = columnKey(var21, var12 = (int)Math.floor(var17));
         if (var22 != var9) {
            var9 = var22;
            boolean var24 = false;

            for(WalkGrid.Level var26 : var0.levels(var21, var12, (int)Math.floor(var19) - 2, (int)Math.floor(var19) + 2)) {
               if (Math.abs(var26.elev + 0.02 - var19) <= var7) {
                  var24 = true;
                  break;
               }
            }

            if (!var24) {
               return new int[]{var21, var12};
            }
         }
      }

      return null;
   }

   String diagnosis() {
      Core var1 = this.lastCore != null ? this.lastCore : this.core;
      if (var1 == null) {
         return "no search was run";
      } else {
         HashMap<String, Integer> var3 = new HashMap<>();
         int var4 = Integer.MAX_VALUE;
         int var5 = Integer.MIN_VALUE;
         int var6 = Integer.MAX_VALUE;
         int var7 = Integer.MIN_VALUE;
         int var8 = Integer.MAX_VALUE;
         int var9 = Integer.MIN_VALUE;
         int[][] var10 = new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

         for(RNode var12 : var1.nodes.values()) {
            if (var12.closed) {
               var4 = Math.min(var4, var12.x);
               var5 = Math.max(var5, var12.x);
               var6 = Math.min(var6, var12.z);
               var7 = Math.max(var7, var12.z);
               var8 = Math.min(var8, var12.y);
               var9 = Math.max(var9, var12.y);

               for(int[] var16 : var10) {
                  int var17 = var12.x + var16[0];
                  int var18 = var12.z + var16[1];
                  boolean var19 = false;
                  double var20 = Double.NaN;

                  for(WalkGrid.Level var23 : this.grid.levels(var17, var18, var12.y - this.cfg.maxDrop - 1, var12.y + 2)) {
                     double var24 = var23.elev - var12.elev;
                     if (var24 <= this.cfg.maxClimb && var24 >= (double)(-this.cfg.maxDrop)) {
                        var19 = true;
                        break;
                     }

                     if (Double.isNaN(var20) || Math.abs(var24) < Math.abs(var20)) {
                        var20 = var24;
                     }
                  }

                  if (!var19) {
                     String var27 = Double.isNaN(var20) ? "blocked by " + this.grid.describe(var17, var12.y, var18) + " / " + this.grid.describe(var17, var12.y + 1, var18) + " / below " + this.grid.describe(var17, var12.y - 1, var18) : "step of " + String.format("%.2f", var20) + " blocks";
                     var3.merge(var27, 1, Integer::sum);
                  }
               }
            }
         }

         StringBuilder var26 = new StringBuilder("closed-in area of " + this.expanded() + " squares, x " + var4 + ".." + var5 + ", z " + var6 + ".." + var7 + ", feet y " + var8 + ".." + var9 + "; edges stopped by: ");
         var3.entrySet().stream().sorted((var0, var1x) -> (Integer)var1x.getValue() - (Integer)var0.getValue()).limit(8L).forEach((var1x) -> var26.append(var1x.getValue()).append("x ").append((String)var1x.getKey()).append("; "));
         return var26.toString();
      }
   }

   static enum Status {
      RUNNING,
      FOUND,
      FAILED;
   }

   private final class Core {
      final RNode from;
      final RNode exact;
      final double gx;
      final double gy;
      final double gz;
      final double weight;
      final int limit;
      final HashMap<Long, RNode> nodes = new HashMap<>();
      final PriorityQueue<RNode> open = new PriorityQueue<>();
      RNode goal;
      int expanded;
      Status st;

      Core(RNode var2, RNode var3, double var4, double var6, double var8, double var10, int var12) {
         this.st = RouteSearch.Status.RUNNING;
         this.from = new RNode(var2.x, var2.y, var2.z, var2.elev);
         this.from.door = var2.door;
         this.exact = var3;
         this.gx = var3 != null ? (double)var3.x + (double)0.5F : var4;
         this.gy = var3 != null ? var3.elev : var6;
         this.gz = var3 != null ? (double)var3.z + (double)0.5F : var8;
         this.weight = var10;
         this.limit = var12;
         this.from.g = (double)0.0F;
         this.from.f = this.h(this.from);
         this.nodes.put(WalkGrid.key(this.from.x, this.from.y, this.from.z), this.from);
         this.open.add(this.from);
      }

      double h(RNode var1) {
         double var2 = Math.abs((double)var1.x + (double)0.5F - this.gx);
         double var4 = Math.abs((double)var1.z + (double)0.5F - this.gz);
         return this.weight * (var2 + var4 - 0.5858 * Math.min(var2, var4));
      }

      boolean isGoal(RNode var1) {
         if (this.exact == null) {
            return !(Math.hypot((double)var1.x + (double)0.5F - this.gx, (double)var1.z + (double)0.5F - this.gz) > 1.3) && !(Math.abs(var1.elev - this.gy) > 1.7) ? this.clearWalk(var1) : false;
         } else {
            return var1.x == this.exact.x && var1.z == this.exact.z && Math.abs(var1.elev - this.exact.elev) <= 0.35;
         }
      }

      private boolean clearWalk(RNode var1) {
         double var4 = (double)var1.x + (double)0.5F;
         double var6 = this.gx - var4;
         double var8 = (double)var1.z + (double)0.5F;
         double var10 = this.gz - var8;
         double var12 = Math.hypot(var6, var10);
         if (var12 < 0.6) {
            return true;
         } else {
            double var14 = var6 / var12;
            double var16 = var10 / var12;
            double var18 = -var16;
            double var20 = var14;
            int var22 = (int)Math.ceil(var12 / 0.2);

            double var2;
            for(int var23 = 1; var23 <= var22 && !(var12 - (var2 = Math.min(var12, (double)var23 * 0.2)) < 0.55); ++var23) {
               for(double var27 : new double[]{(double)0.0F, -0.3, 0.3}) {
                  int var29 = (int)Math.floor(var4 + var14 * var2 + var18 * var27);
                  int var30 = (int)Math.floor(var8 + var16 * var2 + var20 * var27);
                  if ((var29 != var1.x || var30 != var1.z) && !RouteSearch.this.grid.bodyFree(var29, var1.y, var30) && !RouteSearch.this.grid.bodyFree(var29, var1.y + 1, var30) && !RouteSearch.this.grid.bodyFree(var29, var1.y - 1, var30)) {
                     return false;
                  }
               }
            }

            return true;
         }
      }

      Status step(long var1) {
         int var3 = 0;

         while(this.st == RouteSearch.Status.RUNNING) {
            RNode var4 = (RNode)this.open.poll();
            if (var4 == null) {
               this.st = RouteSearch.Status.FAILED;
               break;
            }

            if (!var4.closed) {
               var4.closed = true;
               if (this.isGoal(var4)) {
                  this.goal = var4;
                  this.st = RouteSearch.Status.FOUND;
                  break;
               }

               if (++this.expanded > this.limit) {
                  this.st = RouteSearch.Status.FAILED;
                  break;
               }

               this.expand(var4);
               ++var3;
               if (var3 >= 16) {
                  var3 = 0;
                  if (System.nanoTime() < var1) {
                     continue;
                  }
                  break;
               }
            }
         }

         return this.st;
      }

      private void expand(RNode var1) {
         Terrain var2 = RouteSearch.this.grid;
         Config var3 = RouteSearch.this.cfg;

         for(int[] var7 : RouteSearch.DIRS) {
            int var15 = var1.x + var7[0];
            int var16 = var1.z + var7[1];
            if (RouteSearch.this.blocked.isEmpty() || !RouteSearch.this.blocked.contains(RouteSearch.columnKey(var15, var16))) {
               boolean var17 = var7[0] != 0 && var7[1] != 0;
               WalkGrid.Level var18 = null;
               double var19 = Double.MAX_VALUE;

               for(WalkGrid.Level var22 : var2.levels(var15, var16, var1.y - var3.maxDrop - 1, var1.y + 2)) {
                  double var13 = var22.elev - var1.elev;
                  if (!(var13 > var3.maxClimb) && !(var13 < (double)(-var3.maxDrop)) && Math.abs(var13) < var19) {
                     var19 = Math.abs(var13);
                     var18 = var22;
                  }
               }

               int var12;
               if (var18 != null && (!var17 || var2.bodyFree(var1.x + var7[0], var12 = Math.max(var1.y, var18.feetY), var1.z) && var2.bodyFree(var1.x, var12, var1.z + var7[1]))) {
                  double var43 = var18.elev - var1.elev;
                  double var42 = var17 ? 1.4142 : (double)1.0F;
                  double var10 = RouteSearch.this.paths == null ? Double.NaN : RouteSearch.this.paths.lateral(var15, var16, var18.elev);
                  if (Double.isNaN(var10)) {
                     var10 = var2.roadLateral(var15, var18.feetY, var16);
                  }

                  double var25 = Double.NaN;
                  double var27 = (double)1.0F;
                  Surface var29 = RouteSearch.this.surface;
                  boolean var30 = !Double.isNaN(var10);
                  if (var29 != null) {
                     Surface.Info var31 = var29.under(var15, var18.feetY, var16);
                     if (!var30 && var43 > 0.62 && !var18.door && var31.shape != 2 && (var31.built || var29.roadMaterial(var31)) && (RouteSearch.this.own.isEmpty() || !RouteSearch.inside(RouteSearch.this.own, var15, var18.feetY, var16))) {
                        continue;
                     }

                     if (var43 < -0.62 && var1.parent != null && !var1.door) {
                        Surface.Info var32 = var29.under(var1.x, var1.y, var1.z);
                        if (var32.shape != 2 && (var32.built || var29.roadMaterial(var32)) && Double.isNaN(RouteSearch.this.paths == null ? Double.NaN : RouteSearch.this.paths.lateral(var1.x, var1.z, var1.elev))) {
                           continue;
                        }
                     }

                     if (var30) {
                        var29.learn(var15, var18.feetY, var16);
                     } else if (var31.natural) {
                        var25 = Math.max(RouteSearch.this.offRoad, var3.grassCost);
                     } else if (var29.roadMaterial(var31)) {
                        var10 = (double)0.5F;
                     } else if (var31.shape == 2) {
                        var10 = (double)0.5F;
                     } else if ((var31.built || var31.shape == 1) && var29.openBelow(var15, var18.feetY, var16)) {
                        var10 = (double)0.5F;
                     } else if (var31.built) {
                        var25 = var3.builtCost;
                     } else if (var31.shape != 0) {
                        var25 = Math.max((double)1.0F, 0.65 * RouteSearch.this.offRoad);
                     }

                     if (Math.abs(var43) <= 0.62 && (var31.shape != 0 || var29.under(var1.x, var1.y, var1.z).shape != 0)) {
                        var27 = 0.4;
                     }
                  }

                  double var44 = Double.isNaN(var10) ? (Double.isNaN(var25) ? RouteSearch.this.offRoad : var25) : Math.min((double)1.0F, var3.pathCost + var3.centerPenalty * var10);
                  double var33 = var42 * var44 + RouteSearch.stepCost(var3, var43) * var27;
                  boolean var9 = !Double.isNaN(var10);
                  if (!RouteSearch.this.own.isEmpty() && RouteSearch.inside(RouteSearch.this.own, var15, var18.feetY, var16)) {
                     var33 = var9 ? var42 * var44 * var3.ownRoadFactor + RouteSearch.stepCost(var3, var43) * var27 : var33 + var3.ownOffRoadCost * var42;
                  }

                  if (!var30 && RouteSearch.this.ridge(var15, var18.feetY, var16, var18.elev)) {
                     var33 += (double)12.0F * var42;
                  } else if (!var30 && RouteSearch.this.edge(var15, var18.feetY, var16, var18.elev)) {
                     var33 += (double)3.0F * var42;
                  }

                  boolean var8 = !RouteSearch.this.foreign.isEmpty() && RouteSearch.inside(RouteSearch.this.foreign, var15, var18.feetY, var16);
                  if (var8 && !var9) {
                     var33 += var3.foreignCost * var42;
                  }

                  if (var18.door) {
                     var33 += var3.doorCost;
                     boolean var37 = RouteSearch.inside(RouteSearch.this.own, var15, var18.feetY, var16) || !var8 && (Math.hypot((double)var15 + (double)0.5F - this.gx, (double)var16 + (double)0.5F - this.gz) <= var3.ownDoorRadius || Math.hypot((double)var15 + (double)0.5F - RouteSearch.this.startX, (double)var16 + (double)0.5F - RouteSearch.this.startZ) <= (double)6.0F);
                     if (!var37) {
                        var33 += var3.foreignDoorCost;
                     }
                  }

                  if (var3.obstaclePenalty > (double)0.0F && var2.nearObstacle(var15, var18.feetY, var16)) {
                     var33 += var3.obstaclePenalty * var42;
                  }

                  if (var2.nearWater(var15, var18.feetY, var16)) {
                     var33 += var3.bankPenalty * var42;
                  }

                  if (var3.turnCost > (double)0.0F && var1.parent != null) {
                     int var45 = var1.x - var1.parent.x;
                     int var38 = var1.z - var1.parent.z;
                     if (var45 != var7[0] || var38 != var7[1]) {
                        double var39 = (double)(var45 * var7[0] + var38 * var7[1]) / (Math.sqrt((double)(var45 * var45 + var38 * var38)) * Math.sqrt((double)(var7[0] * var7[0] + var7[1] * var7[1])) + 1.0E-9);
                        var33 += var3.turnCost * ((double)1.0F - var39);
                     }
                  }

                  double var46 = var1.g + var33 + StuckMemory.cost(var15, var16) * var42;
                  long var47 = WalkGrid.key(var15, var18.feetY, var16);
                  RNode var41 = (RNode)this.nodes.get(var47);
                  if (var41 == null) {
                     var41 = new RNode(var15, var18.feetY, var16, var18.elev);
                     var41.door = var18.door;
                     this.nodes.put(var47, var41);
                  } else if (var41.closed || var46 >= var41.g) {
                     continue;
                  }

                  var41.g = var46;
                  var41.parent = var1;
                  var41.rough = var1.rough + (Math.abs(var43) > 0.12 ? (double)1.0F : (double)0.0F);
                  var41.f = var46 + this.h(var41);
                  this.open.add(var41);
               }
            }
         }

      }
   }

   private static enum Stage {
      HEAD,
      TAIL,
      DIRECT;
   }
}
