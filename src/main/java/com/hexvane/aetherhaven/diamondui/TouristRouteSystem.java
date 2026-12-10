package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.AetherhavenConstants;
import com.hexvane.aetherhaven.tourist.TouristAutonomyState;
import com.hexvane.aetherhaven.tourist.TouristAutonomySystem;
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
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.npc.systems.RoleSystems;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

final class TouristRouteSystem extends EntityTickingSystem<EntityStore> {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   static final Set<Ref<EntityStore>> PENDING = ConcurrentHashMap.newKeySet();
   private final Set<Dependency<EntityStore>> deps;
   private final Query<EntityStore> query;
   private final Map<Ref<EntityStore>, Plan> plans;
   private long windowStart;
   private long windowUsed;
   private int sweep;
   private boolean warned;

   TouristRouteSystem() {
      this.deps = Set.of(new SystemDependency<>(Order.AFTER, TouristAutonomySystem.class), new SystemDependency<>(Order.BEFORE, RoleSystems.BehaviourTickSystem.class));
      this.query = Query.<EntityStore>and(TownsfolkCharacterBinding.getComponentType(), TouristAutonomyState.getComponentType(), NPCComponent.getComponentType(), TransformComponent.getComponentType());
      this.plans = new ConcurrentHashMap<>();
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

   public void tick(float var1, int var2, @Nonnull ArchetypeChunk<EntityStore> var3, @Nonnull Store<EntityStore> var4, @Nonnull CommandBuffer<EntityStore> var5) {
      Config var6 = AetherhavenWalkPlugin.config();
      if (var6.pathing && Switches.npcs()) {
         try {
            this.run(var6, var2, var3, var4, var5);
         } catch (Throwable var8) {
            if (!this.warned) {
               this.warned = true;
               ((HytaleLogger.Api)((HytaleLogger.Api)LOG.atWarning()).withCause(var8)).log("[Aetherfolk] visitor route problem (first one shown; visitors walk the game's way meanwhile): " + String.valueOf(var8));
            }
         }

      }
   }

   private void run(Config var1, int var2, ArchetypeChunk<EntityStore> var3, Store<EntityStore> var4, CommandBuffer<EntityStore> var5) {
      var var6 = var3.getReferenceTo(var2);
      if ((++this.sweep & 1023) == 0) {
         this.plans.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
         PENDING.removeIf((var0) -> var0 == null || !var0.isValid());
      }

      TouristAutonomyState var7 = (TouristAutonomyState)var3.getComponent(var2, TouristAutonomyState.getComponentType());
      NPCComponent var8 = (NPCComponent)var3.getComponent(var2, NPCComponent.getComponentType());
      TransformComponent var9 = (TransformComponent)var3.getComponent(var2, TransformComponent.getComponentType());
      if (var7 != null && var8 != null && var9 != null) {
         Vector3d var10 = var9.getPosition();
         World var11 = ((EntityStore)var4.getExternalData()).getWorld();
         if (!PENDING.isEmpty() && PENDING.remove(var6)) {
            var7.clearTravelWaypoints();
            var7.clearTravelTarget();
            var7.setPhase(0);
            var7.setTravelStuckTicks(0);
            var7.resetAutonomyStallTracking();
            Vector3d var33 = var11 == null ? null : TripGuard.openSpot(VillagerRouteSystem.sharedTerrain(var11, var1), var10);
            var8.setLeashPoint(var33 != null ? var33 : new Vector3d(var10));
            var5.putComponent(var6, TouristAutonomyState.getComponentType(), var7);
            var5.putComponent(var6, NPCComponent.getComponentType(), var8);
            this.plans.remove(var6);
         } else if (var7.getPhase() == 1 && var7.getTargetPoiUuid() != null && !AetherhavenConstants.isTouristPortalReturnPoi(var7.getTargetPoiUuid()) && var11 != null) {
            double var12 = var7.getTargetX();
            double var14 = var7.getTargetY();
            double var16 = var7.getTargetZ();
            long var18 = (long)Objects.hash(new Object[]{var7.getTargetPoiUuid(), Math.round(var12 * (double)4.0F), Math.round(var16 * (double)4.0F)});
            Plan var20 = (Plan)this.plans.get(var6);
            long var21 = System.currentTimeMillis();
            if (var20 == null || var20.key != var18) {
               var20 = new Plan();
               var20.key = var18;
               var20.startedMs = var21;
               this.plans.put(var6, var20);
               if (Math.hypot(var10.x - var12, var10.z - var16) < Math.max(var1.minTrip, (double)4.0F)) {
                  var20.done = true;
                  return;
               }

               long var23 = RouteCache.key(var10.x, var10.y, var10.z, var12, var14, var16);
               RouteCache var25 = var1.routeCacheMinutes > (double)0.0F ? RouteCache.of(var11) : null;
               List<Vector3d> var26 = var25 == null ? null : var25.get(var23, var1.routeCacheMinutes);
               if (var26 != null) {
                  this.apply(var7, var8, var6, var5, var10, var26);
                  var20.done = true;
                  return;
               }

               if (var25 != null && var25.failedRecently(var23)) {
                  var20.done = true;
                  return;
               }

               TownVillagerBinding var27 = (TownVillagerBinding)var3.getComponent(var2, TownVillagerBinding.getComponentType());
               Zones var28 = Zones.build(var11, var27 == null ? null : var27.getTownId(), var10.x, var10.y, var10.z, var12, var14, var16);
               var20.search = new RouteSearch(VillagerRouteSystem.sharedTerrain(var11, var1), var1, VillagerRouteSystem.sharedPathIndex(var11), var10, var12, var14, var16);
               var20.search.setWorld(var11);
               var20.search.setZones(var28.foreign, var28.own);
            }

            if (!var20.done && var20.search != null) {
               long var34 = System.nanoTime();
               if (var34 - this.windowStart > 50000000L) {
                  this.windowStart = var34;
                  this.windowUsed = 0L;
               }

               long var35 = (long)(var1.budgetMs * (double)1000000.0F * (double)0.5F);
               if (this.windowUsed < var35) {
                  RouteSearch.Status var36 = var20.search.step(var34 + Math.min(var35 - this.windowUsed, 1000000L));
                  this.windowUsed += System.nanoTime() - var34;
                  if (var36 != RouteSearch.Status.RUNNING) {
                     RouteSearch var37 = var20.search;
                     var20.search = null;
                     var20.done = true;
                     long var29 = RouteCache.key(var10.x, var10.y, var10.z, var12, var14, var16);
                     RouteCache var31 = RouteCache.of(var11);
                     if (var36 == RouteSearch.Status.FOUND && !var37.route().isEmpty()) {
                        var var32 = var37.route();
                        if (var31 != null && var1.routeCacheMinutes > (double)0.0F) {
                           var31.put(var29, var32);
                        }

                        this.apply(var7, var8, var6, var5, var10, var32);
                        if (var1.debug) {
                           HytaleLogger.Api var10000 = (HytaleLogger.Api)LOG.atInfo();
                           int var10001 = var32.size();
                           var10000.log("[Aetherfolk] visitor route planned: " + var10001 + " waypoints from " + Math.round(var10.x) + "," + Math.round(var10.y) + "," + Math.round(var10.z) + " to " + Math.round(var12) + "," + Math.round(var14) + "," + Math.round(var16));
                        }
                     } else if (var31 != null) {
                        var31.fail(var29);
                     }

                     return;
                  }
               }

               if (var21 - var20.startedMs < 2500L) {
                  Pause.start(var6, var21 + 150L);
               }

            }
         } else {
            this.plans.remove(var6);
         }
      }
   }

   private void apply(TouristAutonomyState var1, NPCComponent var2, Ref<EntityStore> var3, CommandBuffer<EntityStore> var4, Vector3d var5, List<Vector3d> var6) {
      int var7 = 0;
      double var8 = Double.MAX_VALUE;

      for(int var10 = 0; var10 < var6.size(); ++var10) {
         double var11 = Math.hypot(((Vector3d)var6.get(var10)).x - var5.x, ((Vector3d)var6.get(var10)).z - var5.z);
         if (var11 < var8) {
            var8 = var11;
            var7 = var10;
         }
      }

      if (var8 < (double)1.0F && var7 + 1 < var6.size()) {
         ++var7;
      }

      ArrayList<Vector3d> var13 = new ArrayList<>(var6.subList(var7, var6.size()));
      if (!var13.isEmpty()) {
         var1.setTravelWaypoints(var13);
         Vector3d var14 = var1.getCurrentTravelWaypoint();
         if (var14 != null) {
            var2.setLeashPoint(var14);
         }

         var4.putComponent(var3, TouristAutonomyState.getComponentType(), var1);
         var4.putComponent(var3, NPCComponent.getComponentType(), var2);
      }
   }

   private static final class Plan {
      long key;
      RouteSearch search;
      long startedMs;
      boolean done;
   }
}
