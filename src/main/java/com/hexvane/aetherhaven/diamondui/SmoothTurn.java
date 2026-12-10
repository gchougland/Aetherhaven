package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.townsfolk.TownsfolkCharacterBinding;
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
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.physics.util.PhysicsMath;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.npc.movement.Steering;
import com.hypixel.hytale.server.npc.movement.controllers.MotionController;
import com.hypixel.hytale.server.npc.movement.controllers.MotionControllerBase;
import com.hypixel.hytale.server.npc.movement.controllers.MotionControllerWalk;
import com.hypixel.hytale.server.npc.role.Role;
import com.hypixel.hytale.server.npc.systems.AvoidanceSystem;
import com.hypixel.hytale.server.npc.systems.SteeringSystem;
import com.hypixel.hytale.server.npc.util.NPCPhysicsMath;
import java.lang.reflect.Field;
import java.util.Set;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

final class SmoothTurn extends EntityTickingSystem<EntityStore> {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   private final Set<Dependency<EntityStore>> deps;
   private final Query<EntityStore> query;
   private static Field fBlending;
   private static Field fBlendHeading;
   private static Field fHaveBlendPos;
   private static Field fMaxSpeed;
   private static boolean tried;
   private static boolean ok;
   private boolean warned;

   SmoothTurn() {
      this.deps = Set.of(new SystemDependency<>(Order.AFTER, AvoidanceSystem.class), new SystemDependency<>(Order.BEFORE, SteeringSystem.class));
      this.query = Query.<EntityStore>and(NPCComponent.getComponentType(), TransformComponent.getComponentType(), Query.or(TownVillagerBinding.getComponentType(), TownsfolkCharacterBinding.getComponentType()));
   }

   public Set<Dependency<EntityStore>> getDependencies() {
      return this.deps;
   }

   public Query<EntityStore> getQuery() {
      return this.query;
   }

   public boolean isParallel(int var1, int var2) {
      return false;
   }

   private static boolean prepare() {
      if (!tried) {
         tried = true;

         try {
            fBlending = MotionControllerBase.class.getDeclaredField("isBlendingHeading");
            fBlendHeading = MotionControllerBase.class.getDeclaredField("blendHeading");
            fHaveBlendPos = MotionControllerBase.class.getDeclaredField("haveBlendHeadingPosition");
            fBlending.setAccessible(true);
            fBlendHeading.setAccessible(true);
            fHaveBlendPos.setAccessible(true);
            fMaxSpeed = MotionControllerBase.class.getDeclaredField("maxHorizontalSpeed");
            fMaxSpeed.setAccessible(true);
            ok = true;
         } catch (Throwable var1) {
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] smooth turning is off: cannot reach the walking controller's heading settings: " + String.valueOf(var1));
         }
      }

      return ok;
   }

   private double targetDistance(ArchetypeChunk<EntityStore> var1, int var2, NPCComponent var3, Vector3d var4, float var5) {
      try {
         TransformComponent var6 = (TransformComponent)var1.getComponent(var2, TransformComponent.getComponentType());
         Vector3d var7 = var3.getLeashPoint();
         if (var6 != null && var7 != null) {
            Vector3d var8 = var6.getPosition();
            double var9 = var7.x - var8.x;
            double var11 = var7.z - var8.z;
            double var13 = Math.hypot(var9, var11);
            if (var13 > 0.05) {
               float var15 = NPCPhysicsMath.headingFromDirection(var9, var11, var5);
               float var16 = NPCPhysicsMath.headingFromDirection(var4.x, var4.z, var5);
               if ((double)Math.abs(NPCPhysicsMath.turnAngle(var16, var15)) < Math.toRadians((double)25.0F)) {
                  return Math.max(0.3, var13);
               }
            }
         }
      } catch (Throwable var17) {
      }

      return (double)1.5F;
   }

   public void tick(float var1, int var2, @Nonnull ArchetypeChunk<EntityStore> var3, @Nonnull Store<EntityStore> var4, @Nonnull CommandBuffer<EntityStore> var5) {
      Config var6 = AetherhavenWalkPlugin.config();
      if (Switches.npcs()) {
         var var7 = var3.getReferenceTo(var2);
         if (Pause.active(var7, System.currentTimeMillis())) {
            if (!var6.alarm || !Alarm.running(var7)) {
               try {
                  NPCComponent var41 = (NPCComponent)var3.getComponent(var2, NPCComponent.getComponentType());
                  Role var42 = var41 == null ? null : var41.getRole();
                  if (var42 != null && var42.getBodySteering() != null) {
                     var42.getBodySteering().clearTranslation();
                  }
               } catch (Throwable var39) {
               }

               return;
            }

            Pause.cancel(var7);
         }

         if (var6.smoothTurn && var6.walking && prepare()) {
            try {
               NPCComponent var8 = (NPCComponent)var3.getComponent(var2, NPCComponent.getComponentType());
               Role var9 = var8 == null ? null : var8.getRole();
               if (var9 == null) {
                  return;
               }

               MotionController var10 = var9.getActiveMotionController();
               if (!(var10 instanceof MotionControllerWalk)) {
                  return;
               }

               MotionControllerWalk var11 = (MotionControllerWalk)var10;
               Steering var12 = var9.getBodySteering();
               if (var12 == null || !var12.hasTranslation()) {
                  return;
               }

               Vector3d var13 = var12.getTranslation();
               double var14 = Math.hypot(var13.x, var13.z);
               if (var14 < 0.05) {
                  return;
               }

               float var16 = var11.getYaw();
               float var17 = NPCPhysicsMath.headingFromDirection(var13.x, var13.z, var16);
               float var18 = NPCPhysicsMath.turnAngle(var16, var17);
               double var19 = Math.toRadians(var6.walkTurnSpeed);
               if (var6.alarm && Alarm.running(var3.getReferenceTo(var2))) {
                  var19 *= 2.2;
               }

               double var21 = var19 * Math.max((double)0.0F, Math.min((double)var1, 0.1));
               float var23 = (float)Math.max(-var21, Math.min(var21, (double)var18));
               float var24 = PhysicsMath.normalizeTurnAngle(var16 + var23);
               double var25 = Math.toDegrees((double)Math.abs(var18 - var23));
               double var27 = var25 <= (double)35.0F ? (double)1.0F : Math.max(0.08, (double)1.0F - (var25 - (double)35.0F) / (double)110.0F);
               double var29 = this.targetDistance(var3, var2, var8, var13, var16);
               double var31 = (double)Math.abs(var18);
               double var33 = var31 >= (Math.PI / 2D) ? (double)1.0F : Math.max(0.05, Math.sin(var31));
               double var35 = fMaxSpeed.getDouble(var10);
               if (var35 > 0.01) {
                  double var37 = var19 * var29 * 0.8 / ((double)2.0F * var33) / var35;
                  var27 = Math.min(var27, Math.max(0.08, var37 / var14));
               }

               double var43 = var14 * Math.min((double)1.0F, var27);
               var12.setTranslation((double)PhysicsMath.headingX(var24) * var43, var13.y, (double)PhysicsMath.headingZ(var24) * var43);
               fBlending.setBoolean(var10, true);
               fBlendHeading.setDouble(var10, Double.NaN);
               fHaveBlendPos.setBoolean(var10, false);
            } catch (Throwable var40) {
               if (!this.warned) {
                  this.warned = true;
                  ((HytaleLogger.Api)((HytaleLogger.Api)LOG.atWarning()).withCause(var40)).log("[Aetherfolk] smooth turning problem (first one shown; villagers turn the game's way meanwhile): " + String.valueOf(var40));
               }
            }

         }
      }
   }
}
