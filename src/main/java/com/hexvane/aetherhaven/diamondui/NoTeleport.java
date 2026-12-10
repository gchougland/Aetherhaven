package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.AetherhavenConstants;
import com.hexvane.aetherhaven.autonomy.VillagerAutonomyState;
import com.hexvane.aetherhaven.tourist.TouristAutonomyState;
import com.hexvane.aetherhaven.villager.AetherhavenAllowedTeleport;
import com.hexvane.aetherhaven.villager.AetherhavenNpcTeleportGuardSystem;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefChangeSystem;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.modules.entity.teleport.TeleportSystems;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.joml.Vector3d;

final class NoTeleport extends RefChangeSystem<EntityStore, Teleport> {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   private static final double NEAR = (double)2.0F;
   private static final double FAR = (double)96.0F;
   static final AtomicInteger BLOCKED = new AtomicInteger();
   private static final Map<Ref<EntityStore>, long[]> TOURIST_REFUSALS = new ConcurrentHashMap<>();
   static final Set<Ref<EntityStore>> PENDING = ConcurrentHashMap.newKeySet();
   private static final AtomicInteger LOGGED = new AtomicInteger();
   private final Set<Dependency<EntityStore>> deps;
   private final Query<EntityStore> query;

   NoTeleport() {
      this.deps = Set.of(new SystemDependency<>(Order.BEFORE, AetherhavenNpcTeleportGuardSystem.class), new SystemDependency<>(Order.BEFORE, TeleportSystems.MoveSystem.class));
      this.query = Query.<EntityStore>and(NPCComponent.getComponentType(), TownVillagerBinding.getComponentType());
   }

   public Set<Dependency<EntityStore>> getDependencies() {
      return this.deps;
   }

   public Query<EntityStore> getQuery() {
      return this.query;
   }

   public ComponentType<EntityStore, Teleport> componentType() {
      return Teleport.getComponentType();
   }

   public void onComponentAdded(Ref<EntityStore> var1, Teleport var2, Store<EntityStore> var3, CommandBuffer<EntityStore> var4) {
      this.check(var1, var2, var4);
   }

   public void onComponentSet(Ref<EntityStore> var1, Teleport var2, Teleport var3, Store<EntityStore> var4, CommandBuffer<EntityStore> var5) {
      this.check(var1, var3, var5);
   }

   public void onComponentRemoved(Ref<EntityStore> var1, Teleport var2, Store<EntityStore> var3, CommandBuffer<EntityStore> var4) {
   }

   private void check(Ref<EntityStore> var1, Teleport var2, CommandBuffer<EntityStore> var3) {
      try {
         Config var4 = AetherhavenWalkPlugin.config();
         if (!var4.noTeleport || !Switches.npcs() || var2 == null) {
            return;
         }

         if (var3.getComponent(var1, AetherhavenAllowedTeleport.getComponentType()) == null) {
            return;
         }

         if (var2.getWorld() != null) {
            return;
         }

         TransformComponent var5 = (TransformComponent)var3.getComponent(var1, TransformComponent.getComponentType());
         NPCComponent var6 = (NPCComponent)var3.getComponent(var1, NPCComponent.getComponentType());
         if (var5 == null || var6 == null) {
            return;
         }

         Vector3d var7 = var5.getPosition();
         Vector3d var8 = var2.getPosition();
         if (var8 == null || Math.hypot(var8.x - var7.x, var8.z - var7.z) > (double)96.0F) {
            return;
         }

         double var9 = Math.hypot(var8.x - var7.x, var8.z - var7.z);
         double var11 = var7.y - var8.y;
         if (var9 < (double)1.0F && Math.abs(var11) < (double)1.0F) {
            return;
         }

         if (var9 < (double)1.5F && var11 > (double)0.0F && var11 <= (double)4.5F) {
            return;
         }

         if (TripGuard.trapped(var1)) {
            return;
         }

         VillagerAutonomyState var13 = (VillagerAutonomyState)var3.getComponent(var1, VillagerAutonomyState.getComponentType());
         boolean var14 = near(var8, var6.getLeashPoint());
         if (!var14 && var13 != null) {
            var14 = var13.getTargetPoiUuid() != null && near(var8, var13.getTargetX(), var13.getTargetY(), var13.getTargetZ());
            if (!var14) {
               var14 = near(var8, var13.getCurrentTravelWaypoint());
            }
         }

         if (!var14) {
            var14 = near(var8, VillagerRouteSystem.jobDestination(var1));
         }

         TouristAutonomyState var15 = (TouristAutonomyState)var3.getComponent(var1, TouristAutonomyState.getComponentType());
         boolean var16 = false;
         if (var15 != null) {
            if (var15.getPhase() == 3 || AetherhavenConstants.isTouristPortalReturnPoi(var15.getTargetPoiUuid())) {
               return;
            }

            if (!var14 && var15.getTargetPoiUuid() != null) {
               var14 = near(var8, var15.getTargetX(), var15.getTargetY(), var15.getTargetZ());
            }

            var16 = true;
         }

         if (!var14) {
            return;
         }

         long var10000 = Math.round(var9);
         String var17 = var10000 + " blocks to " + Math.round(var8.x) + "," + Math.round(var8.y) + "," + Math.round(var8.z);
         var2.setPosition(var7);
         var2.setRotation(var5.getRotation());
         var2.withoutVelocityReset();
         BLOCKED.incrementAndGet();
         boolean var18 = false;
         if (var13 != null && var13.getPhase() == 1) {
            PENDING.add(var1);
            var18 = true;
         } else if (var16) {
            long var19 = System.currentTimeMillis();
            long[] var21 = (long[])TOURIST_REFUSALS.computeIfAbsent(var1, (var0) -> new long[2]);
            if (var19 - var21[1] > 60000L) {
               var21[0] = 0L;
            }

            var21[0]++;
            var21[1] = var19;
            boolean var22 = var15.getTargetPoiUuid() != null && Math.hypot(var15.getTargetX() - var7.x, var15.getTargetZ() - var7.z) < (double)12.0F;
            if (var21[0] >= 3L) {
               TripGuard.markTrapped(var1);
               TOURIST_REFUSALS.remove(var1);
            } else if (!var22) {
               TouristRouteSystem.PENDING.add(var1);
               var18 = true;
            }
         }

         if (var4.debug || LOGGED.incrementAndGet() <= 30) {
            HytaleLogger.Api var24 = (HytaleLogger.Api)LOG.atInfo();
            long var10001 = Math.round(var7.x);
            var24.log("[Aetherfolk] kept a villager at " + var10001 + "," + Math.round(var7.y) + "," + Math.round(var7.z) + " from being teleported " + var17 + (var18 ? "; the trip is dropped and they pick something else" : "") + " (" + BLOCKED.get() + " so far)");
         }
      } catch (Throwable var23) {
      }

   }

   private static boolean near(Vector3d var0, Vector3d var1) {
      return var1 != null && near(var0, var1.x, var1.y, var1.z);
   }

   private static boolean near(Vector3d var0, double var1, double var3, double var5) {
      return Math.hypot(var0.x - var1, var0.z - var5) <= (double)2.0F && Math.abs(var0.y - var3) <= (double)3.0F;
   }
}
