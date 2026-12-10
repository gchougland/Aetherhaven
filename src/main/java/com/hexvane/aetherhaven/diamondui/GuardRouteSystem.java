package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.npc.NpcSupportUtil;
import com.hexvane.aetherhaven.patrol.GuardPatrolSystem;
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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

final class GuardRouteSystem extends EntityTickingSystem<EntityStore> {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   private static final double ADVANCE = 1.6;
   private final VillagerRouteSystem paths;
   private final Set<Dependency<EntityStore>> deps;
   private final Map<Ref<EntityStore>, Walk> walks;
   private int tickCounter;
   private boolean warned;
   private int logged;

   GuardRouteSystem(VillagerRouteSystem var1) {
      this.deps = Set.of(new SystemDependency<>(Order.AFTER, GuardPatrolSystem.class));
      this.walks = new ConcurrentHashMap<>();
      this.paths = var1;
   }

   @Nonnull
   public Set<Dependency<EntityStore>> getDependencies() {
      return this.deps;
   }

   @Nonnull
   public Query<EntityStore> getQuery() {
      return Query.<EntityStore>and(TownVillagerBinding.getComponentType(), NPCComponent.getComponentType(), TransformComponent.getComponentType());
   }

   public void tick(float var1, int var2, @Nonnull ArchetypeChunk<EntityStore> var3, @Nonnull Store<EntityStore> var4, @Nonnull CommandBuffer<EntityStore> var5) {
      Config var6 = AetherhavenWalkPlugin.config();
      if (var6.pathing && var6.guardRoutes && Switches.npcs()) {
         try {
            this.run(var6, var2, var3, var4);
         } catch (Throwable var8) {
            if (!this.warned) {
               this.warned = true;
               ((HytaleLogger.Api)((HytaleLogger.Api)LOG.atWarning()).withCause(var8)).log("[Aetherfolk] guard route problem (first occurrence shown, guards use the game's own pathing meanwhile): " + String.valueOf(var8));
            }
         }
      }

   }

   private void run(Config var1, int var2, ArchetypeChunk<EntityStore> var3, Store<EntityStore> var4) {
      TownVillagerBinding var5 = (TownVillagerBinding)var3.getComponent(var2, TownVillagerBinding.getComponentType());
      if (var5 != null && "guard".equals(var5.getKind())) {
         var var6 = var3.getReferenceTo(var2);
         if ((++this.tickCounter & 1023) == 0) {
            this.walks.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
         }

         String var7 = NpcSupportUtil.stateName(var4, var6);
         if (var7 != null && var7.equalsIgnoreCase("Patrol")) {
            NPCComponent var8 = (NPCComponent)var3.getComponent(var2, NPCComponent.getComponentType());
            TransformComponent var9 = (TransformComponent)var3.getComponent(var2, TransformComponent.getComponentType());
            if (var8 != null && var9 != null) {
               Vector3d var10 = var8.getLeashPoint();
               if (var10 != null) {
                  Vector3d var11 = var9.getPosition();
                  World var12 = ((EntityStore)var4.getExternalData()).getWorld();
                  if (var12 != null) {
                     Walk var13 = (Walk)this.walks.get(var6);
                     boolean var14 = var13 != null && var13.lastSet != null && var13.lastSet.distanceSquared(var10) < 0.0025;
                     if (!var14) {
                        if (var13 != null && var13.target != null && !(var13.target.distanceSquared(var10) > (double)0.25F)) {
                           var13.lastSet = null;
                        } else {
                           var13 = new Walk();
                           var13.target = new Vector3d(var10);
                           this.walks.put(var6, var13);
                           if (Math.hypot(var11.x - var10.x, var11.z - var10.z) < Math.max(var1.minTrip, (double)4.0F)) {
                              var13.done = true;
                           } else {
                              var13.zones = Zones.build(var12, var5.getTownId(), var11.x, var11.y, var11.z, var10.x, var10.y, var10.z);
                              var13.search = new RouteSearch(var12, var1, this.paths.pathIndex(var12), var11, var10.x, var10.y, var10.z);
                              var13.search.setZones(var13.zones.foreign, var13.zones.own);
                           }
                        }
                     }

                     if (!var13.done) {
                        if (var13.search != null) {
                           RouteSearch.Status var15 = var13.search.step(System.nanoTime() + (long)(Math.min(var1.budgetMs, (double)1.5F) * (double)1000000.0F));
                           if (var15 == RouteSearch.Status.RUNNING) {
                              return;
                           }

                           RouteSearch var16 = var13.search;
                           var13.search = null;
                           if (var15 == RouteSearch.Status.FOUND) {
                              var13.route = var16.route();
                              var13.next = 0;
                              if (var1.debug && this.logged++ < 40) {
                                 HytaleLogger.Api var10000 = (HytaleLogger.Api)LOG.atInfo();
                                 int var10001 = var13.route.size();
                                 var10000.log("[Aetherfolk] guard route: " + var10001 + " waypoints over " + var16.expanded() + " squares, from " + Math.round(var11.x) + "," + Math.round(var11.y) + "," + Math.round(var11.z) + " to " + Math.round(var13.target.x) + "," + Math.round(var13.target.y) + "," + Math.round(var13.target.z));
                              }
                           }

                           if (var13.route == null || var13.route.isEmpty()) {
                              var13.done = true;
                              return;
                           }
                        }

                        if (var13.route != null) {
                           while(var13.next < var13.route.size() && Math.hypot(((Vector3d)var13.route.get(var13.next)).x - var11.x, ((Vector3d)var13.route.get(var13.next)).z - var11.z) < 1.6) {
                              ++var13.next;
                           }

                           if (var13.next >= var13.route.size()) {
                              if (var13.lastSet != null) {
                                 var8.setLeashPoint(new Vector3d(var13.target));
                                 var13.lastSet = null;
                              }

                              var13.done = true;
                           } else {
                              Vector3d var17 = (Vector3d)var13.route.get(var13.next);
                              if (var13.lastSet == null || var13.lastSet.distanceSquared(var17) > 0.0025) {
                                 var13.lastSet = new Vector3d(var17);
                              }

                              var8.setLeashPoint(new Vector3d(var17));
                           }
                        }
                     }
                  }
               }
            }
         } else {
            this.walks.remove(var6);
         }
      }

   }

   private static final class Walk {
      Vector3d target;
      Vector3d lastSet;
      RouteSearch search;
      List<Vector3d> route;
      int next;
      boolean done;
      Zones zones;
   }
}
