package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.autonomy.AutonomyStuckTeleportRecovery;
import com.hexvane.aetherhaven.autonomy.SafeBlockMount;
import com.hexvane.aetherhaven.autonomy.VillagerAutonomyState;
import com.hexvane.aetherhaven.autonomy.VillagerAutonomySystem;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.player.movement.MovementManager;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.npc.movement.controllers.MotionController;
import com.hypixel.hytale.server.npc.movement.controllers.MotionControllerBase;
import com.hypixel.hytale.server.npc.movement.controllers.MotionControllerWalk;
import com.hypixel.hytale.server.npc.role.Role;
import com.hypixel.hytale.server.npc.role.support.StateSupport;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

final class VillagerWalkSystem extends EntityTickingSystem<EntityStore> {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   private static final double MIN_TOWNSFOLK_SPEED = (double)2.5F;
   private static final double MAX_TOWNSFOLK_SPEED = 4.8;
   private static final long SAMPLE_EVERY_NANOS = 1000000000L;
   private final Set<Dependency<EntityStore>> deps;
   private final Map<MotionController, Original> originals;
   private final Map<Store<EntityStore>, Sample> samples;
   private final Map<Store<EntityStore>, GridHolder> grids;
   private static final double MIN_CLIMB = 0.15;
   private Field fMax;
   private Field fThreshold;
   private Field fRange;
   private Field fClimb;
   private Field fJump;
   private boolean reflectionTried;
   private boolean reflectionOk;
   private boolean warned;
   private boolean loggedSpeed;
   private static final double STAIR_PACE = 0.85;

   VillagerWalkSystem() {
      this.deps = Set.of(new SystemDependency<>(Order.AFTER, VillagerAutonomySystem.class));
      this.originals = new WeakHashMap<>();
      this.samples = new ConcurrentHashMap<>();
      this.grids = new ConcurrentHashMap<>();
   }

   @Nonnull
   public Set<Dependency<EntityStore>> getDependencies() {
      return this.deps;
   }

   @Nonnull
   public Query<EntityStore> getQuery() {
      return Query.<EntityStore>and(TownVillagerBinding.getComponentType(), NPCComponent.getComponentType());
   }

   public void tick(float var1, int var2, @Nonnull ArchetypeChunk<EntityStore> var3, @Nonnull Store<EntityStore> var4, @Nonnull CommandBuffer<EntityStore> var5) {
      Config var6 = AetherhavenWalkPlugin.config();
      if (var6.walking) {
         try {
            this.run(var6, var2, var3, var4, var5);
         } catch (Throwable var8) {
            if (!this.warned) {
               this.warned = true;
               ((HytaleLogger.Api)((HytaleLogger.Api)LOG.atWarning()).withCause(var8)).log("[Aetherfolk] walking problem (first occurrence shown, villagers keep their normal pace meanwhile): " + String.valueOf(var8));
            }
         }
      }

   }

   private boolean prepareReflection() {
      if (!this.reflectionTried) {
         this.reflectionTried = true;

         try {
            this.fMax = MotionControllerBase.class.getDeclaredField("maxHorizontalSpeed");
            this.fThreshold = MotionControllerBase.class.getDeclaredField("fastMotionThreshold");
            this.fRange = MotionControllerBase.class.getDeclaredField("fastMotionThresholdRange");
            this.fMax.setAccessible(true);
            this.fThreshold.setAccessible(true);
            this.fRange.setAccessible(true);
            this.reflectionOk = true;

            try {
               this.fClimb = MotionControllerWalk.class.getDeclaredField("maxClimbHeight");
               this.fJump = MotionControllerWalk.class.getDeclaredField("jumpHeight");
               this.fClimb.setAccessible(true);
               this.fJump.setAccessible(true);
            } catch (Throwable var2) {
               this.fClimb = null;
               this.fJump = null;
               ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] cannot reach the climb and jump settings; villagers keep the game's climbing: " + String.valueOf(var2));
            }
         } catch (Throwable var3) {
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] cannot reach the movement controller's speed settings; villagers keep their normal pace: " + String.valueOf(var3));
         }
      }

      return this.reflectionOk;
   }

   private void run(Config var1, int var2, ArchetypeChunk<EntityStore> var3, Store<EntityStore> var4, CommandBuffer<EntityStore> var5) throws Exception {
      if (this.prepareReflection()) {
         NPCComponent var6 = (NPCComponent)var3.getComponent(var2, NPCComponent.getComponentType());
         Role var7 = var6 == null ? null : var6.getRole();
         if (var7 != null) {
            MotionController var8 = var7.getActiveMotionController();
            if (var8 instanceof MotionControllerBase) {
               var var9 = this.originals;
               Original var10;
               synchronized(var9) {
                  var10 = (Original)this.originals.get(var8);
                  if (var10 == null) {
                     boolean var12 = this.fClimb != null && var8 instanceof MotionControllerWalk;
                     var10 = new Original(this.fMax.getDouble(var8), this.fThreshold.getDouble(var8), this.fRange.getDouble(var8), var12 ? this.fClimb.getDouble(var8) : Double.NaN, var12 ? this.fJump.getDouble(var8) : Double.NaN);
                     this.originals.put(var8, var10);
                  }
               }

               if (!(var10.maxSpeed < (double)2.5F)) {
                  String var11 = this.stateOf(var3, var2, var4);
                  boolean var29 = var11 != null && var11.regionMatches(true, 0, "flee", 0, 4) || !Switches.npcs();
                  if (var10.maxSpeed > 4.8) {
                     var29 = var29 || var11 == null || !var11.equalsIgnoreCase("Patrol");
                  }

                  double var13 = this.walkingPace(var1, var4);
                  if (var29) {
                     if (var10.applied) {
                        this.fMax.setDouble(var8, var10.maxSpeed);
                        this.fThreshold.setDouble(var8, var10.threshold);
                        this.fRange.setDouble(var8, var10.range);
                        if (!Double.isNaN(var10.climb)) {
                           this.fClimb.setDouble(var8, var10.climb);
                           this.fJump.setDouble(var8, var10.jump);
                        }

                        var10.applied = false;
                        var10.appliedSpeed = Double.NaN;
                        var10.appliedClimb = Double.NaN;
                     }
                  } else {
                     var13 = Math.min(var13 * this.paceFactor(var1, var3, var2, var6), var10.maxSpeed);
                     double var15 = Double.NaN;
                     boolean var17 = false;
                     if (!Double.isNaN(var10.climb) && (var1.calmClimbing || var1.keepOffFurniture)) {
                        boolean var18 = this.plannedStepAhead(var3, var2, var6) || this.onStairs(var3, var2, var4);
                        var17 = var18;
                        if (var1.calmClimbing) {
                           var15 = Math.min(var10.climb, var18 ? var1.maxStepUp : Math.min(var1.maxStepUp, var1.freeClimb));
                        }

                        TransformComponent var19;
                        if (var1.keepOffFurniture && (var19 = (TransformComponent)var3.getComponent(var2, TransformComponent.getComponentType())) != null) {
                           WalkGrid var20 = this.grid(var4, var1);
                           Vector3d var21 = var19.getPosition();
                           double var22 = Double.isNaN(var15) ? Math.min(var10.climb, var1.maxStepUp) : var15;
                           boolean var24;
                           synchronized(var20) {
                              var24 = !var18 && lowObstacleNear(var20, var10, var21.x, var21.y, var21.z, var22);
                           }

                           if (var24) {
                              var15 = Math.min(Double.isNaN(var15) ? var10.climb : var15, 0.15);
                           }

                           this.putBackIfOnFurniture(var1, var20, var10, var3, var2, var4, var5, var6, var21);
                        }
                     }

                     if (!Double.isNaN(var10.climb) && (!Double.isNaN(var15) || !Double.isNaN(var10.appliedClimb)) && var15 != var10.appliedClimb) {
                        double var31 = Double.isNaN(var10.appliedClimb) ? var10.climb : var10.appliedClimb;
                        double var32 = Double.isNaN(var15) ? var10.climb : var15;
                        long var33 = System.currentTimeMillis();
                        boolean var34 = var32 > var31 && !var17 && PathOpts.climbHoldSeconds > (double)0.0F && var33 - var10.climbLoweredAt < (long)(PathOpts.climbHoldSeconds * (double)1000.0F);
                        if (!var34) {
                           if (var32 < var31) {
                              var10.climbLoweredAt = var33;
                           }

                           if (Double.isNaN(var15)) {
                              this.fClimb.setDouble(var8, var10.climb);
                              this.fJump.setDouble(var8, var10.jump);
                           } else {
                              this.fClimb.setDouble(var8, var15);
                              this.fJump.setDouble(var8, (double)0.0F);
                           }

                           var10.appliedClimb = var15;
                        }
                     }

                     if (!var10.applied || Math.abs(var10.appliedSpeed - var13) > 1.0E-6) {
                        this.fMax.setDouble(var8, var13);
                        this.fThreshold.setDouble(var8, (double)4.0F);
                        this.fRange.setDouble(var8, (double)0.0F);
                        var10.applied = true;
                        var10.appliedSpeed = var13;
                     }
                  }
               }
            }
         }
      }

   }

   private double paceFactor(Config var1, ArchetypeChunk<EntityStore> var2, int var3, NPCComponent var4) {
      double var5 = (double)1.0F;

      try {
         if (var1.alarm && Alarm.running(var2.getReferenceTo(var3))) {
            return 1.6;
         } else {
            if (var1.walkVariety) {
               UUIDComponent var7 = (UUIDComponent)var2.getComponent(var3, UUIDComponent.getComponentType());
               if (var7 != null) {
                  var5 = personalPace(var7.getUuid().hashCode(), var4 == null ? null : var4.getRoleName());
               }
            }

            TransformComponent var8 = (TransformComponent)var2.getComponent(var3, TransformComponent.getComponentType());

            World var13;
            try {
               var13 = var4 == null ? null : ((EntityStore)var2.getReferenceTo(var3).getStore().getExternalData()).getWorld();
            } catch (Throwable var10) {
               var13 = null;
            }

            Surface var9 = Surface.of(var13);
            if (var9 != null && var8 != null && var9.under((int)Math.floor(var8.getPosition().x), (int)Math.floor(var8.getPosition().y + 0.3), (int)Math.floor(var8.getPosition().z)).shape == 2) {
               var5 *= 0.85;
            }

            if (var1.walkArrivalEase) {
               VillagerAutonomyState var14 = (VillagerAutonomyState)var2.getComponent(var3, VillagerAutonomyState.getComponentType());
               var8 = (TransformComponent)var2.getComponent(var3, TransformComponent.getComponentType());
               if (var14 != null && var8 != null && var14.getPhase() == 1 && var14.getTargetPoiUuid() != null) {
                  var5 *= arrivalEase(Math.hypot(var14.getTargetX() - var8.getPosition().x, var14.getTargetZ() - var8.getPosition().z));
               }
            }

            return var5;
         }
      } catch (Throwable var11) {
         return (double)1.0F;
      }
   }

   static double personalPace(int var0, String var1) {
      int var2 = var0 * -1640531535;
      var2 ^= var2 >>> 15;
      double var3 = (double)(var2 & 1023) / (double)1023.0F;
      double var5 = 0.92 + 0.14 * var3;
      if (var1 != null && var1.toLowerCase(Locale.ROOT).contains("elder")) {
         var5 *= 0.85;
      }

      return var5;
   }

   static double arrivalEase(double var0) {
      return var0 < (double)1.5F ? 0.6 : (var0 < (double)3.0F ? 0.8 : (double)1.0F);
   }

   private WalkGrid grid(Store<EntityStore> var1, Config var2) {
      GridHolder var3 = (GridHolder)this.grids.computeIfAbsent(var1, (var0) -> new GridHolder());
      long var4 = System.nanoTime();
      synchronized(var3) {
         if (var3.grid == null || var4 - var3.at > 3000000000L) {
            var3.grid = new WalkGrid(((EntityStore)var1.getExternalData()).getWorld(), var2);
            var3.at = var4;
         }

         return var3.grid;
      }
   }

   private static boolean lowObstacleNear(WalkGrid var0, Original var1, double var2, double var4, double var6, double var8) {
      long var10 = System.nanoTime();
      double var12;
      double var14;
      double var16;
      if (!Double.isNaN(var1.lastX) && (var16 = Math.hypot(var14 = var2 - var1.lastX, var12 = var6 - var1.lastZ)) > 0.004) {
         var1.dirX = var14 / var16;
         var1.dirZ = var12 / var16;
         var1.dirAt = var10;
      }

      var1.lastX = var2;
      var1.lastZ = var6;
      boolean var18 = var1.dirAt != 0L && var10 - var1.dirAt < 1500000000L;
      int var19 = (int)Math.floor(var4 + 0.01);
      int var20 = (int)Math.floor(var2);
      int var21 = (int)Math.floor(var6);

      for(int var22 = 0; var22 < 16; ++var22) {
         double var23 = (double)var22 * (Math.PI / 4D);
         double var25 = var22 < 8 ? (double)0.5F : 0.85;
         double var27 = Math.cos(var23);
         double var29 = Math.sin(var23);
         if (!var18 || !(var27 * var1.dirX + var29 * var1.dirZ < -0.2)) {
            int var31 = (int)Math.floor(var2 + var27 * var25);
            int var32 = (int)Math.floor(var6 + var29 * var25);
            if (var31 != var20 || var32 != var21) {
               for(int var33 = var19; var33 <= var19 + 1; ++var33) {
                  double[] var34 = var0.obstacleSpan(var31, var33, var32);
                  double var35;
                  if (var34 != null && !(var34[0] > 0.05) && (var35 = (double)var33 + var34[1] - var4) > 0.04 && var35 <= var8 + 0.05) {
                     return true;
                  }
               }
            }
         }
      }

      return false;
   }

   private void putBackIfOnFurniture(Config var1, WalkGrid var2, Original var3, ArchetypeChunk<EntityStore> var4, int var5, Store<EntityStore> var6, CommandBuffer<EntityStore> var7, NPCComponent var8, Vector3d var9) {
      int var10 = (int)Math.floor(var9.x);
      int var11 = (int)Math.floor(var9.z);
      int var12 = (int)Math.floor(var9.y - 0.03);
      double[] var13;
      synchronized(var2) {
         var13 = var2.obstacleSpan(var10, var12, var11);
      }

      boolean var14 = var13 != null && var13[1] > 0.13 && Math.abs((double)var12 + var13[1] - var9.y) < 0.1;
      long var15 = System.nanoTime();
      if (!var14) {
         var3.onFurnitureSince = 0L;
      } else if (var3.onFurnitureSince == 0L) {
         var3.onFurnitureSince = var15;
      } else if (var15 - var3.onFurnitureSince >= (long)(var1.offFurnitureSeconds * (double)1.0E9F)) {
         var var17 = var4.getReferenceTo(var5);

         try {
            if (SafeBlockMount.isMountedOrPending(var6, var7, var17)) {
               var3.onFurnitureSince = 0L;
               return;
            }
         } catch (Throwable var30) {
            return;
         }

         Vector3d var18 = null;
         synchronized(var2) {
            for(int var20 = 1; var20 <= 4; ++var20) {
               double var21 = Double.MAX_VALUE;

               for(int var23 = -var20; var23 <= var20; ++var23) {
                  for(int var24 = -var20; var24 <= var20; ++var24) {
                     if (Math.max(Math.abs(var23), Math.abs(var24)) == var20) {
                        for(WalkGrid.Level var26 : var2.levels(var10 + var23, var11 + var24, var12 - 3, var12 + 1)) {
                           if (var26.elev < var21 && var9.y - var26.elev <= 2.6 && var26.elev <= var9.y + 0.3 && !var26.door) {
                              var21 = var26.elev;
                              var18 = new Vector3d((double)(var10 + var23) + (double)0.5F, var26.elev + 0.02, (double)(var11 + var24) + (double)0.5F);
                           }
                        }
                     }
                  }
               }

               if (var18 != null) {
                  break;
               }
            }
         }

         var3.onFurnitureSince = 0L;
         if (var18 != null) {
            if (var1.debug) {
               HytaleLogger.Api var10000 = (HytaleLogger.Api)LOG.atInfo();
               long var10001 = Math.round(var9.x);
               var10000.log("[Aetherfolk] villager found on furniture at " + var10001 + "," + Math.round(var9.y) + "," + Math.round(var9.z) + ": put back on the ground at " + Math.round(var18.x) + "," + Math.round(var18.y) + "," + Math.round(var18.z));
            }

            if (var1.noTeleport) {
               VillagerAutonomyState var19 = (VillagerAutonomyState)var4.getComponent(var5, VillagerAutonomyState.getComponentType());
               if (var19 == null || var19.getPhase() != 1) {
                  var8.setLeashPoint(var18);
                  var7.putComponent(var17, NPCComponent.getComponentType(), var8);
               }
            } else {
               AutonomyStuckTeleportRecovery.teleportNpc(var17, var7, var6, var18, var8);
            }
         }
      }

   }

   private boolean onStairs(ArchetypeChunk<EntityStore> var1, int var2, Store<EntityStore> var3) {
      try {
         TransformComponent var4 = (TransformComponent)var1.getComponent(var2, TransformComponent.getComponentType());
         if (var4 == null) {
            return false;
         } else {
            Surface var5 = Surface.of(((EntityStore)var3.getExternalData()).getWorld());
            if (var5 == null) {
               return false;
            } else {
               Vector3d var6 = var4.getPosition();
               return var5.stairsAt((int)Math.floor(var6.x), (int)Math.floor(var6.y + 0.3), (int)Math.floor(var6.z));
            }
         }
      } catch (Throwable var7) {
         return false;
      }
   }

   private boolean plannedStepAhead(ArchetypeChunk<EntityStore> var1, int var2, NPCComponent var3) {
      try {
         TransformComponent var4 = (TransformComponent)var1.getComponent(var2, TransformComponent.getComponentType());
         if (var4 == null) {
            return false;
         } else {
            Vector3d var5 = null;
            VillagerAutonomyState var6 = (VillagerAutonomyState)var1.getComponent(var2, VillagerAutonomyState.getComponentType());
            if (var6 != null && var6.getPhase() == 1) {
               var5 = var6.getCurrentTravelWaypoint();
            }

            if (var5 == null) {
               var5 = var3.getLeashPoint();
            }

            return var5 != null && Math.hypot(var5.x - var4.getPosition().x, var5.z - var4.getPosition().z) < (double)6.0F && var5.y - var4.getPosition().y > 0.45;
         }
      } catch (Throwable var7) {
         return true;
      }
   }

   private String stateOf(ArchetypeChunk<EntityStore> var1, int var2, Store<EntityStore> var3) {
      try {
         StateSupport var4 = StateSupport.get(var1.getReferenceTo(var2), var3);
         return var4 == null ? null : var4.getStateName();
      } catch (Throwable var5) {
         return null;
      }
   }

   private boolean isFleeing(ArchetypeChunk<EntityStore> var1, int var2, Store<EntityStore> var3, Role var4) {
      try {
         StateSupport var5 = StateSupport.get(var1.getReferenceTo(var2), var3);
         String var6 = var5 == null ? null : var5.getStateName();
         return var6 != null && var6.regionMatches(true, 0, "flee", 0, 4);
      } catch (Throwable var7) {
         return false;
      }
   }

   private double walkingPace(Config var1, Store<EntityStore> var2) {
      double var3 = var1.walkSpeed;
      if (var1.walkSpeedFromPlayers) {
         long var5 = System.nanoTime();
         Sample var7 = (Sample)this.samples.computeIfAbsent(var2, (var0) -> new Sample());
         if (var7.at == 0L || var5 - var7.at > 1000000000L) {
            var7.at = var5 == 0L ? 1L : var5;
            var7.value = var7.add(readPlayerPace(var2));
            if (!this.loggedSpeed && var1.debug && !Double.isNaN(var7.value)) {
               this.loggedSpeed = true;
               HytaleLogger.Api var10000 = (HytaleLogger.Api)LOG.atInfo();
               Object[] var10002 = new Object[]{var7.value};
               var10000.log("[Aetherfolk] walking pace taken from players: " + String.format("%.2f", var10002) + " blocks/s");
            }
         }

         if (!Double.isNaN(var7.value)) {
            var3 = var7.value;
         }
      }

      return Math.max(0.3, var3 * var1.walkSpeedScale);
   }

   private static double readPlayerPace(Store<EntityStore> var0) {
      try {
         for(PlayerRef var2 : Universe.get().getPlayers()) {
            var var3 = var2.getReference();
            double var4;
            MovementManager var6;
            if (var3 != null && var3.isValid() && var3.getStore() == var0 && (var6 = (MovementManager)var0.getComponent(var3, MovementManager.getComponentType())) != null && var6.getSettings() != null && (var4 = (double)var6.getSettings().baseSpeed * (double)var6.getSettings().forwardWalkSpeedMultiplier) > 0.2 && var4 < (double)30.0F) {
               return var4;
            }
         }
      } catch (Throwable var7) {
      }

      return Double.NaN;
   }

   private static final class GridHolder {
      WalkGrid grid;
      long at;
   }

   private static final class Original {
      final double maxSpeed;
      final double threshold;
      final double range;
      final double climb;
      final double jump;
      double appliedSpeed = Double.NaN;
      double appliedClimb = Double.NaN;
      boolean applied;
      double lastX = Double.NaN;
      double lastZ = Double.NaN;
      double dirX;
      double dirZ;
      long dirAt;
      long onFurnitureSince;
      long climbLoweredAt;

      Original(double var1, double var3, double var5, double var7, double var9) {
         this.maxSpeed = var1;
         this.threshold = var3;
         this.range = var5;
         this.climb = var7;
         this.jump = var9;
      }
   }

   private static final class Sample {
      long at;
      double value = Double.NaN;
      final double[] history = new double[30];
      int count;

      double add(double var1) {
         if (Double.isNaN(var1)) {
            return this.value;
         } else {
            this.history[this.count % this.history.length] = var1;
            ++this.count;
            int var3 = Math.min(this.count, this.history.length);
            double[] var4 = Arrays.copyOf(this.history, var3);
            Arrays.sort(var4);
            return var4[var3 / 2];
         }
      }
   }
}
