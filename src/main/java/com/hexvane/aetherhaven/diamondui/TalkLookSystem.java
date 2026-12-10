package com.hexvane.aetherhaven.diamondui;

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
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.system.TransformSystems;
import com.hypixel.hytale.server.core.modules.physics.util.PhysicsMath;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.npc.systems.RoleSystems;
import com.hypixel.hytale.server.npc.systems.SteeringSystem;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

final class TalkLookSystem extends EntityTickingSystem<EntityStore> {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   private static final long RETURN_MS = 700L;
   private final Set<Dependency<EntityStore>> deps;
   private final Map<Ref<EntityStore>, Head> heads;
   private boolean warned;

   TalkLookSystem() {
      this.deps = Set.of(new SystemDependency<>(Order.AFTER, RoleSystems.BehaviourTickSystem.class), new SystemDependency<>(Order.AFTER, SteeringSystem.class), new SystemDependency<>(Order.AFTER, RoleSystems.PostBehaviourSupportTickSystem.class), new SystemDependency<>(Order.AFTER, DialogueCamSystem.class), new SystemDependency<>(Order.BEFORE, TransformSystems.EntityTrackerUpdate.class));
      this.heads = new ConcurrentHashMap<>();
   }

   @Nonnull
   public Set<Dependency<EntityStore>> getDependencies() {
      return this.deps;
   }

   @Nonnull
   public Query<EntityStore> getQuery() {
      return Query.<EntityStore>and(NPCComponent.getComponentType(), TransformComponent.getComponentType(), HeadRotation.getComponentType());
   }

   public void tick(float var1, int var2, @Nonnull ArchetypeChunk<EntityStore> var3, @Nonnull Store<EntityStore> var4, @Nonnull CommandBuffer<EntityStore> var5) {
      Config var6 = AetherhavenWalkPlugin.config();
      if (var6.dialogueHeadLook) {
         if (!TalkLife.BY_NPC.isEmpty() || !this.heads.isEmpty()) {
            try {
               var var7 = var3.getReferenceTo(var2);
               TalkLife.Talk var8 = Switches.npcs() ? (TalkLife.Talk)TalkLife.BY_NPC.get(var7) : null;
               Head var9 = (Head)this.heads.get(var7);
               if (var8 == null && var9 == null) {
                  return;
               }

               TransformComponent var10 = (TransformComponent)var3.getComponent(var2, TransformComponent.getComponentType());
               HeadRotation var11 = (HeadRotation)var3.getComponent(var2, HeadRotation.getComponentType());
               if (var10 == null || var11 == null) {
                  return;
               }

               Rotation3f var12 = var11.getRotation();
               double var13 = (double)var10.getRotation().yaw();
               long var15 = System.currentTimeMillis();
               if (var9 == null) {
                  var9 = new Head();
                  this.heads.put(var7, var9);
               }

               if (!var9.init) {
                  var9.init = true;
                  var9.yaw = (double)var12.yaw();
                  var9.pitch = (double)var12.pitch();
               }

               double var17;
               double var19;
               double var21;
               if (var8 != null && System.currentTimeMillis() - var8.seen < 1500L) {
                  var9.releasedAt = -1L;
                  if (var15 - var9.eyesAt >= 500L) {
                     var9.eyesAt = var15;
                     VillagerLookSystem.releaseEyes(var7, (NPCComponent)var3.getComponent(var2, NPCComponent.getComponentType()), var5);
                  }

                  Vector3d var23 = var10.getPosition();
                  float var24 = 1.6F;
                  ModelComponent var25 = (ModelComponent)var3.getComponent(var2, ModelComponent.getComponentType());
                  if (var25 != null) {
                     try {
                        var24 = var25.getModel().getEyeHeight();
                     } catch (Throwable var42) {
                     }
                  }

                  double var26 = var8.px - var23.x;
                  double var28 = var8.py - (var23.y + (double)var24);
                  double var30 = var8.pz - var23.z;
                  double var32 = (double)PhysicsMath.headingFromDirection(var26, var30);
                  double var34 = Math.toRadians(var6.lookMaxTurn);
                  var17 = var13 + Math.max(-var34, Math.min(var34, GazeBrain.wrap(var32 - var13)));
                  double var36 = Math.toRadians(var6.lookMaxPitch);
                  var19 = Math.max(-var36, Math.min(var36, (double)PhysicsMath.pitchFromDirection(var26, var28, var30)));
                  var21 = Math.toRadians(var6.lookTurnSpeed);
                  if (var15 >= var8.glanceFrom && var15 < var8.glanceUntil) {
                     double var38 = (double)(var8.glanceUntil - var8.glanceFrom);
                     double var40 = Math.sin(Math.PI * (double)(var15 - var8.glanceFrom) / var38);
                     var17 = var13 + Math.max(-var34, Math.min(var34, GazeBrain.wrap(var32 - var13) + var8.glanceSign * Math.toRadians((double)28.0F) * var40));
                     var19 = Math.max(-var36, Math.min(var36, var19 - Math.toRadians((double)10.0F) * var40));
                  }
               } else {
                  if (var9.releasedAt < 0L) {
                     var9.releasedAt = var15;
                  }

                  if (var15 - var9.releasedAt > 700L) {
                     this.heads.remove(var7);
                     return;
                  }

                  var17 = var13;
                  var19 = (double)0.0F;
                  var21 = Math.toRadians(var6.lookReturnSpeed);
               }

               double var44 = GazeBrain.wrap(var17 - var9.yaw);
               double var45 = var19 - var9.pitch;
               double var27 = Math.min((double)1.0F, (double)9.0F * (double)var1);
               double var29 = var21 * (double)var1;
               var9.yaw = GazeBrain.wrap(var9.yaw + (Math.abs(var44) < 0.01 ? var44 : Math.max(-var29, Math.min(var29, var44 * var27))));
               var9.pitch += Math.abs(var45) < 0.01 ? var45 : Math.max(-var29, Math.min(var29, var45 * var27));
               var12.setYaw((float)var9.yaw);
               var12.setPitch((float)var9.pitch);
            } catch (Throwable var43) {
               if (!this.warned) {
                  this.warned = true;
                  ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] talking head-turn problem (first occurrence shown): " + String.valueOf(var43));
               }
            }

         }
      }
   }

   private static final class Head {
      double yaw;
      double pitch;
      boolean init;
      long releasedAt = -1L;
      long eyesAt;
   }
}
