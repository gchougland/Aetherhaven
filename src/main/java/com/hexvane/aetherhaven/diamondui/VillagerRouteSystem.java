package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.autonomy.VillagerAutonomyState;
import com.hexvane.aetherhaven.autonomy.VillagerAutonomySystem;
import com.hexvane.aetherhaven.autonomy.VillagerFollowPlayerState;
import com.hexvane.aetherhaven.npc.NpcFaceVisuals;
import com.hexvane.aetherhaven.pathtool.PathToolRegistry;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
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
import com.hypixel.hytale.server.npc.role.support.StateSupport;
import com.hypixel.hytale.server.npc.systems.RoleSystems;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import org.joml.Vector3d;
import org.joml.Vector3dc;

final class VillagerRouteSystem extends EntityTickingSystem<EntityStore> {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   private static final long BUDGET_WINDOW_NANOS = 50000000L;
   private final Set<Dependency<EntityStore>> deps;
   private static final Map<Ref<EntityStore>, LeashPlan> leashPlans = new ConcurrentHashMap<>();
   private static final Map<Ref<EntityStore>, Plan> plans = new ConcurrentHashMap<>();
   private final Map<World, PathIndex> indexes;
   private long windowStart;
   private long windowUsed;
   private int tickCounter;
   private final Random rnd;
   private long startWindow;
   private int startsInWindow;
   private boolean warned;
   private int failuresLogged;
   private int diagLogged;
   private final Set<String> diagSeen;
   private static volatile VillagerRouteSystem INSTANCE;

   static Vector3d jobDestination(Ref<EntityStore> var0) {
      LeashPlan var1 = (LeashPlan)leashPlans.get(var0);
      return var1 != null && !var1.failed ? var1.desired : null;
   }

   static String describe(Ref<EntityStore> var0, Vector3d var1) {
      StringBuilder var2 = new StringBuilder();
      Plan var3 = (Plan)plans.get(var0);
      if (var3 == null) {
         var2.append("trip route: none");
      } else {
         var2.append("trip route: ").append(var3.state == VillagerRouteSystem.State.SEARCHING ? "being worked out" : (var3.route == null ? "none (the game walks it)" : var3.route.size() + " waypoints" + (var3.fromCache ? " from the cache" : "") + (var3.partial ? ", only part of the way" : "") + (var3.released ? ", given up" : "")));
         if (var3.route != null && var1 != null && !var3.route.isEmpty()) {
            Vector3d var4 = (Vector3d)var3.route.get(var3.route.size() - 1);
            var2.append(", ").append(Math.round(Math.hypot(var4.x - var1.x, var4.z - var1.z))).append(" blocks to its end");
         }

         var2.append(", retries ").append(var3.retries).append(", corners guarded ").append(var3.corners);
      }

      LeashPlan var5 = (LeashPlan)leashPlans.get(var0);
      if (var5 != null) {
         var2.append("\njob walk: to ").append(Math.round(var5.desired.x)).append(",").append(Math.round(var5.desired.y)).append(",").append(Math.round(var5.desired.z)).append(var5.failed ? " - no route, the game walks it" : (var5.search != null ? " - route being worked out" : (var5.route == null ? "" : " - waypoint " + var5.idx + " of " + var5.route.size())));
      }

      return var2.toString();
   }

   @Nonnull
   public Set<Dependency<EntityStore>> getDependencies() {
      return this.deps;
   }

   @Nonnull
   public Query<EntityStore> getQuery() {
      return Query.<EntityStore>and(VillagerAutonomyState.getComponentType(), NPCComponent.getComponentType(), TransformComponent.getComponentType());
   }

   public void tick(float var1, int var2, @Nonnull ArchetypeChunk<EntityStore> var3, @Nonnull Store<EntityStore> var4, @Nonnull CommandBuffer<EntityStore> var5) {
      Config var6 = AetherhavenWalkPlugin.config();
      if (var6.pathing && Switches.npcs()) {
         try {
            this.run(var6, var2, var3, var4, var5);
         } catch (Throwable var8) {
            if (!this.warned) {
               this.warned = true;
               ((HytaleLogger.Api)((HytaleLogger.Api)LOG.atWarning()).withCause(var8)).log("[Aetherfolk] route planning problem (first occurrence shown, the game's own walking is used meanwhile): " + String.valueOf(var8));
            }
         }
      }

   }

   private void run(Config var1, int var2, ArchetypeChunk<EntityStore> var3, Store<EntityStore> var4, CommandBuffer<EntityStore> var5) {
      var var6 = var3.getReferenceTo(var2);
      if (var1.tripGuard) {
         TransformComponent var7 = (TransformComponent)var3.getComponent(var2, TransformComponent.getComponentType());
         VillagerAutonomyState var8 = (VillagerAutonomyState)var3.getComponent(var2, VillagerAutonomyState.getComponentType());
         if (var7 != null) {
            TripGuard.watch(var6, var7.getPosition(), var8 == null ? -1 : var8.getPhase(), var1.debug);
         }
      }

      if ((++this.tickCounter & 1023) == 0) {
         plans.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
         NoTeleport.PENDING.removeIf((var0) -> var0 == null || !var0.isValid());
         Pause.sweep();
         leashPlans.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
      }

      if (!NoTeleport.PENDING.isEmpty() && NoTeleport.PENDING.remove(var6) && !TripGuard.trapped(var6)) {
         VillagerAutonomyState var42 = (VillagerAutonomyState)var3.getComponent(var2, VillagerAutonomyState.getComponentType());
         NPCComponent var44 = (NPCComponent)var3.getComponent(var2, NPCComponent.getComponentType());
         TransformComponent var9 = (TransformComponent)var3.getComponent(var2, TransformComponent.getComponentType());
         if (var42 != null && var44 != null && var9 != null && var42.getPhase() == 1) {
            TripGuard.drop(var6, var42, var44, var5, var9.getPosition(), "TELEPORT_REFUSED", var1.debug, this.terrainForStore(var4, var1));
            var5.putComponent(var6, NPCComponent.getComponentType(), var44);
            plans.remove(var6);
            return;
         }
      }

      VillagerAutonomyState var43;
      if ((var43 = (VillagerAutonomyState)var3.getComponent(var2, VillagerAutonomyState.getComponentType())) != null && var43.getPhase() == 1 && var43.getTargetPoiUuid() != null) {
         TransformComponent var45 = (TransformComponent)var3.getComponent(var2, TransformComponent.getComponentType());
         NPCComponent var46 = (NPCComponent)var3.getComponent(var2, NPCComponent.getComponentType());
         if (var45 != null && var46 != null) {
            Vector3d var10 = var45.getPosition();
            double var11 = var43.getTargetX();
            double var13 = var43.getTargetY();
            double var15 = var43.getTargetZ();
            long var17 = (long)Objects.hash(new Object[]{var43.getTargetPoiUuid(), Math.round(var11 * (double)4.0F), Math.round(var15 * (double)4.0F), var43.getNextDecisionEpochMs()});
            Plan var19 = (Plan)plans.get(var6);
            World var20 = ((EntityStore)var4.getExternalData()).getWorld();
            if ((var19 == null || var19.key != var17) && TripGuard.passOver(var6, var11, var13, var15)) {
               TripGuard.skip(var6, var43, var46, var5, var10);
               plans.remove(var6);
               return;
            }

            if (var19 == null || var19.key != var17) {
               boolean var21 = var20 == null || Math.hypot(var10.x - var11, var10.z - var15) < var1.minTrip;
               long var22 = RouteCache.key(var10.x, var10.y, var10.z, var11, var13, var15);
               RouteCache var24 = var1.routeCacheMinutes > (double)0.0F ? RouteCache.of(var20) : null;
               List<Vector3d> var25 = !var21 && var24 != null ? var24.get(var22, var1.routeCacheMinutes) : null;
               if (!var21 && var25 == null) {
                  long var26 = System.nanoTime();
                  if (var26 - this.startWindow > 40000000L) {
                     this.startWindow = var26;
                     this.startsInWindow = 0;
                  }

                  if (this.startsInWindow >= var1.searchStartsPerTick) {
                     return;
                  }
               }

               var19 = new Plan(var17);
               var19.cacheKey = var22;
               plans.put(var6, var19);
               if (var21) {
                  var19.state = VillagerRouteSystem.State.DONE;
                  return;
               }

               var19.anchorX = var10.x;
               var19.anchorZ = var10.z;
               var19.anchorMs = System.currentTimeMillis();
               if (var25 != null && this.useRoute(var1, var19, var43, var46, var6, var5, var20, var10, var25)) {
                  var19.state = VillagerRouteSystem.State.DONE;
                  var19.fromCache = true;
                  return;
               }

               if (var25 != null) {
                  var24.forget(var22);
               }

               if (var24 != null && var24.failedRecently(var22)) {
                  var19.state = VillagerRouteSystem.State.DONE;
                  if (var1.tripGuard) {
                     this.noRoute(var1, var19, var43, var46, var6, var5, var20, var10, var11, var13, var15);
                  }

                  return;
               }

               ++this.startsInWindow;
               var19.cacheable = true;
               TownVillagerBinding var51 = (TownVillagerBinding)var3.getComponent(var2, TownVillagerBinding.getComponentType());
               var19.zones = Zones.build(var20, var51 == null ? null : var51.getTownId(), var10.x, var10.y, var10.z, var11, var13, var15);
               var19.search = new RouteSearch(this.terrainFor(var20, var1, false), var1, this.pathIndex(var20), var10, var11, var13, var15);
               var19.search.setWorld(var20);
               var19.search.setZones(var19.zones.foreign, var19.zones.own);
               var19.anchorX = var10.x;
               var19.anchorZ = var10.z;
               var19.anchorMs = System.currentTimeMillis();
            }

            if (var19.state == VillagerRouteSystem.State.DONE && var20 != null && var19.pauseAt != null) {
               long var47 = System.currentTimeMillis();
               if (!var19.paused && Math.hypot(var10.x - var19.pauseAt.x, var10.z - var19.pauseAt.z) < 0.9 && Math.abs(var10.y - var19.pauseAt.y) < (double)1.5F && (!var1.alarm || !Alarm.running(var6))) {
                  var19.paused = true;
                  Pause.start(var6, var47 + 1200L + (long)(this.rnd.nextDouble() * (double)2300.0F));
                  if (var1.debug) {
                     HytaleLogger.Api var10000 = (HytaleLogger.Api)LOG.atInfo();
                     long var10001 = Math.round(var10.x);
                     var10000.log("[Aetherfolk] villager stops for a moment on the way at " + var10001 + "," + Math.round(var10.y) + "," + Math.round(var10.z));
                  }
               }

               if (Pause.active(var6, var47)) {
                  var19.anchorX = var10.x;
                  var19.anchorZ = var10.z;
                  var19.anchorMs = var47;
                  var19.troubleMs = 0L;
                  var19.resetSamples();
                  if (var43.getAutonomyStallTicks() > 30) {
                     var43.setAutonomyStallTicks(30);
                  }

                  var43.setTravelProgressStallTicks(0);
                  var5.putComponent(var6, VillagerAutonomyState.getComponentType(), var43);
                  return;
               }
            }

            if (var19.state == VillagerRouteSystem.State.DONE && var20 != null) {
               boolean var48 = false;
               if (PathOpts.circleDetect) {
                  var48 = this.checkCircle(var1, var19, var43, var46, var6, var20, var10, var11, var13, var15);
               }

               if (!var48 && var19.state == VillagerRouteSystem.State.DONE && var1.stallRecovery) {
                  this.checkStall(var1, var19, var43, var46, var3, var2, var4, var20, var10, var11, var13, var15);
               }

               if (var19.state == VillagerRouteSystem.State.DONE && PathOpts.lookAhead) {
                  this.lookAhead(var1, var19, var43, var20, var10, var11, var13, var15);
               }

               if (var19.state == VillagerRouteSystem.State.DONE) {
                  this.cornerGuard(var1, var19, var43, var46, var6, var5, var20, var10);
               }
            }

            if (var1.tripGuard && this.supervise(var1, var19, var43, var46, var6, var5, var10, var11, var13, var15, var20)) {
               return;
            }

            if (var19.state == VillagerRouteSystem.State.SEARCHING && var19.search != null) {
               if (System.currentTimeMillis() - var19.anchorMs < 4000L) {
                  Pause.start(var6, System.currentTimeMillis() + 150L);
               }

               long var49 = System.nanoTime();
               if (var49 - this.windowStart > 50000000L) {
                  this.windowStart = var49;
                  this.windowUsed = 0L;
               }

               long var23;
               if (this.windowUsed < (var23 = (long)(var1.budgetMs * (double)1000000.0F))) {
                  long var50 = Math.min(var23 - this.windowUsed, 1500000L);
                  RouteSearch.Status var27 = var19.search.step(var49 + var50);
                  this.windowUsed += System.nanoTime() - var49;
                  if (var27 != RouteSearch.Status.RUNNING) {
                     var19.state = VillagerRouteSystem.State.DONE;
                     RouteSearch var28 = var19.search;
                     var19.search = null;
                     boolean var29 = var19.replan;
                     var19.replan = false;
                     boolean var30 = var19.relaxed;
                     var19.relaxed = false;
                     boolean var31 = var19.doorSearch;
                     var19.doorSearch = false;
                     if (var27 == RouteSearch.Status.FAILED && var1.fallbackFlattest && !var19.relaxedTried && !var29 && var20 != null) {
                        var19.relaxedTried = true;
                        var19.relaxed = true;
                        RouteSearch var52 = new RouteSearch(var20, var1.relaxed(), this.pathIndex(var20), var10, var11, var13, var15);
                        var52.setZones(var19.zones == null ? null : var19.zones.foreign, var19.zones == null ? null : var19.zones.own);
                        var52.setBlocked(var19.blocked);
                        var19.search = var52;
                        var19.state = VillagerRouteSystem.State.SEARCHING;
                     } else if (var27 != RouteSearch.Status.FAILED || !var1.tripGuard || !var1.tripDoorFirst || var31 || var19.doorTried || var20 == null || !this.tryDoor(var1, var19, var20, var10, var11, var13, var15)) {
                        List<Vector3d> var32 = Collections.emptyList();
                        if (var27 == RouteSearch.Status.FAILED && var1.fallbackFlattest && (var29 || var30) && !(var32 = var28.bestEffortRoute()).isEmpty() && (var1.debug || this.failuresLogged < 5)) {
                           ++this.failuresLogged;
                           HytaleLogger.Api var58 = (HytaleLogger.Api)LOG.atInfo();
                           int var62 = var28.expanded();
                           var58.log("[Aetherfolk] no complete route (" + var62 + " squares tried); heading for the flattest ground nearest the target, " + var32.size() + " waypoints, from " + Math.round(var10.x) + "," + Math.round(var10.y) + "," + Math.round(var10.z) + " toward " + Math.round(var11) + "," + Math.round(var13) + "," + Math.round(var15));
                        }

                        if (var27 == RouteSearch.Status.FAILED && var32.isEmpty()) {
                           if (var1.debug || this.failuresLogged < 5) {
                              ++this.failuresLogged;
                              HytaleLogger.Api var60 = (HytaleLogger.Api)LOG.atInfo();
                              int var64 = var28.expanded();
                              var60.log("[Aetherfolk] no route planned (" + var64 + " squares tried, from " + Math.round(var10.x) + "," + Math.round(var10.y) + "," + Math.round(var10.z) + " to " + Math.round(var11) + "," + Math.round(var13) + "," + Math.round(var15) + "); the game walks that trip itself" + (var1.debug ? "" : " (the first few are logged; debug=true logs all)"));
                           }

                           if (var28.expanded() < 3000 && this.diagLogged < 12) {
                              var var61 = this.diagSeen;
                              long var65 = Math.round(var10.x / (double)6.0F);
                              if (var61.add(var65 + "," + Math.round(var10.y / (double)4.0F) + "," + Math.round(var10.z / (double)6.0F))) {
                                 ++this.diagLogged;

                                 try {
                                    ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] why: " + var28.diagnosis());
                                 } catch (Throwable var41) {
                                    ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] why: could not work it out: " + String.valueOf(var41));
                                 }
                              }
                           }

                           if (var1.tripGuard && var20 != null) {
                              this.noRoute(var1, var19, var43, var46, var6, var5, var20, var10, var11, var13, var15);
                           }
                        } else {
                           List<Vector3d> var33 = var27 == RouteSearch.Status.FAILED ? var32 : var28.route();
                           if (var27 == RouteSearch.Status.FOUND && var19.cacheable && !var29 && !var30 && !var31 && var1.routeCacheMinutes > (double)0.0F) {
                              RouteCache var34 = RouteCache.of(var20);
                              if (var34 != null) {
                                 var34.put(var19.cacheKey, var33);
                              }
                           }

                           if (!var33.isEmpty()) {
                              var19.anchorX = var10.x;
                              var19.anchorZ = var10.z;
                              var19.anchorMs = System.currentTimeMillis();
                              int var53 = 0;
                              double var35 = Double.MAX_VALUE;

                              for(int var37 = 0; var37 < var33.size(); ++var37) {
                                 double var38 = Math.hypot(((Vector3d)var33.get(var37)).x - var10.x, ((Vector3d)var33.get(var37)).z - var10.z);
                                 if (var38 < var35) {
                                    var35 = var38;
                                    var53 = var37;
                                 }
                              }

                              if (var35 < (double)1.0F && var53 + 1 < var33.size()) {
                                 ++var53;
                              }

                              while(var53 + 1 < var33.size()) {
                                 Vector3d var54 = (Vector3d)var33.get(var53);
                                 Vector3d var56 = (Vector3d)var33.get(var53 + 1);
                                 double var39 = (var54.x - var10.x) * (var56.x - var54.x) + (var54.z - var10.z) * (var56.z - var54.z);
                                 if (!(var39 < (double)0.0F) || !(Math.hypot(var54.x - var10.x, var54.z - var10.z) < (double)2.0F)) {
                                    break;
                                 }

                                 ++var53;
                              }

                              List<Vector3d> var55;
                              if (!(var55 = var33.subList(var53, var33.size())).isEmpty()) {
                                 var19.route = new ArrayList<>(var55);
                                 this.choosePause(var19, var10, var11, var15);
                                 var19.partial = var27 == RouteSearch.Status.FAILED;
                                 var19.routeIdx = 0;
                                 var19.resetSamples();
                                 var43.setTravelWaypoints(new ArrayList<>(var55));
                                 Vector3d var57 = var43.getCurrentTravelWaypoint();
                                 if (var57 != null) {
                                    var46.setLeashPoint(var57);
                                 }

                                 var5.putComponent(var6, VillagerAutonomyState.getComponentType(), var43);
                                 var5.putComponent(var6, NPCComponent.getComponentType(), var46);
                                 if (var1.debug) {
                                    HytaleLogger.Api var59 = (HytaleLogger.Api)LOG.atInfo();
                                    int var63 = var55.size();
                                    var59.log("[Aetherfolk] planned " + var63 + " waypoints over " + var28.expanded() + " squares, cost " + String.format("%.1f", var28.cost()) + ", from " + Math.round(var10.x) + "," + Math.round(var10.y) + "," + Math.round(var10.z) + " to " + Math.round(var11) + "," + Math.round(var13) + "," + Math.round(var15));
                                 }
                              }
                           }
                        }
                     }
                  }
               }
            }
         }
      } else {
         if (!plans.isEmpty()) {
            plans.remove(var6);
         }

         this.leashRoute(var1, var2, var3, var4, var5, var6);
      }

   }

   private void leashRoute(Config var1, int var2, ArchetypeChunk<EntityStore> var3, Store<EntityStore> var4, CommandBuffer<EntityStore> var5, Ref<EntityStore> var6) {
      NPCComponent var7 = (NPCComponent)var3.getComponent(var2, NPCComponent.getComponentType());
      TransformComponent var8 = (TransformComponent)var3.getComponent(var2, TransformComponent.getComponentType());
      if (var7 != null && var8 != null) {
         String var28;

         try {
            StateSupport var10 = StateSupport.get(var6, var4);
            var28 = var10 == null ? null : var10.getStateName();
         } catch (Throwable var26) {
            var28 = null;
         }

         Vector3d var29 = var7.getLeashPoint();
         Vector3d var11 = var8.getPosition();
         LeashPlan var12 = (LeashPlan)leashPlans.get(var6);
         if (var28 != null && var28.startsWith("AetherhavenAutonomy") && var29 != null && !Gossip.inChat(var6) && (!var1.alarm || !Alarm.running(var6))) {
            try {
               VillagerFollowPlayerState var13 = (VillagerFollowPlayerState)var3.getComponent(var2, VillagerFollowPlayerState.getComponentType());
               TownVillagerBinding var14 = (TownVillagerBinding)var3.getComponent(var2, TownVillagerBinding.getComponentType());
               if (var13 != null && var13.isActive() || var14 != null && "guard".equals(var14.getKind())) {
                  leashPlans.remove(var6);
                  return;
               }
            } catch (Throwable var27) {
            }

            Vector3d var30;
            if (var12 != null && var12.lastSet != null && Math.abs(var29.x - var12.lastSet.x) < 0.01 && Math.abs(var29.z - var12.lastSet.z) < 0.01 && Math.abs(var29.y - var12.lastSet.y) < 0.01) {
               var30 = var12.desired;
            } else {
               var30 = new Vector3d(var29);
            }

            double var31 = Math.hypot(var30.x - var11.x, var30.z - var11.z);
            if (var31 < Math.max(var1.minTrip, (double)4.0F)) {
               if (var12 != null) {
                  var7.setLeashPoint(new Vector3d(var12.desired));
                  var5.putComponent(var6, NPCComponent.getComponentType(), var7);
                  leashPlans.remove(var6);
               }

            } else {
               World var16 = ((EntityStore)var4.getExternalData()).getWorld();
               if (var16 != null) {
                  long var17 = System.currentTimeMillis();
                  if (var12 == null || var12.desired == null || Math.hypot(var12.desired.x - var30.x, var12.desired.z - var30.z) > (double)1.0F || Math.abs(var12.desired.y - var30.y) > (double)1.5F) {
                     var12 = new LeashPlan();
                     var12.desired = var30;
                     var12.startedMs = var17;
                     var12.progressMs = var17;
                     var12.progressX = var11.x;
                     var12.progressZ = var11.z;
                     var12.cacheKey = RouteCache.key(var11.x, var11.y, var11.z, var30.x, var30.y, var30.z);
                     leashPlans.put(var6, var12);
                     RouteCache var19 = var1.routeCacheMinutes > (double)0.0F ? RouteCache.of(var16) : null;
                     List<Vector3d> var20 = var19 == null ? null : var19.get(var12.cacheKey, var1.routeCacheMinutes);
                     if (var20 != null) {
                        var12.route = var20;
                        var12.idx = this.nearestAhead(var20, var11);
                     } else if (var19 != null && var19.failedRecently(var12.cacheKey)) {
                        var12.failed = true;
                     } else {
                        TownVillagerBinding var21 = (TownVillagerBinding)var3.getComponent(var2, TownVillagerBinding.getComponentType());
                        Zones var22 = Zones.build(var16, var21 == null ? null : var21.getTownId(), var11.x, var11.y, var11.z, var30.x, var30.y, var30.z);
                        var12.search = new RouteSearch(this.terrainFor(var16, var1, false), var1, this.pathIndex(var16), var11, var30.x, var30.y, var30.z);
                        var12.search.setWorld(var16);
                        var12.search.setZones(var22.foreign, var22.own);
                     }
                  }

                  if (!var12.failed) {
                     if (var12.search != null) {
                        long var32 = System.nanoTime();
                        if (var32 - this.windowStart > 50000000L) {
                           this.windowStart = var32;
                           this.windowUsed = 0L;
                        }

                        long var37 = (long)(var1.budgetMs * (double)1000000.0F);
                        if (this.windowUsed < var37) {
                           RouteSearch.Status var23 = var12.search.step(var32 + Math.min(var37 - this.windowUsed, 1500000L));
                           this.windowUsed += System.nanoTime() - var32;
                           if (var23 != RouteSearch.Status.RUNNING) {
                              RouteSearch var24 = var12.search;
                              var12.search = null;
                              if (var23 != RouteSearch.Status.FOUND || var24.route().isEmpty()) {
                                 var12.failed = true;
                                 RouteCache var40 = RouteCache.of(var16);
                                 if (var40 != null) {
                                    var40.fail(var12.cacheKey);
                                 }

                                 return;
                              }

                              var12.route = var24.route();
                              var12.idx = this.nearestAhead(var12.route, var11);
                              RouteCache var25 = RouteCache.of(var16);
                              if (var25 != null && var1.routeCacheMinutes > (double)0.0F) {
                                 var25.put(var12.cacheKey, var12.route);
                              }

                              if (var1.debug) {
                                 HytaleLogger.Api var10000 = (HytaleLogger.Api)LOG.atInfo();
                                 int var10001 = var12.route.size();
                                 var10000.log("[Aetherfolk] work walk planned: " + var10001 + " waypoints from " + Math.round(var11.x) + "," + Math.round(var11.y) + "," + Math.round(var11.z) + " to " + Math.round(var30.x) + "," + Math.round(var30.y) + "," + Math.round(var30.z));
                              }
                           }
                        }

                        if (var12.search != null) {
                           if (var17 - var12.startedMs < 4000L) {
                              Pause.start(var6, var17 + 150L);
                           }

                           return;
                        }
                     }

                     if (var12.route != null && !var12.route.isEmpty()) {
                        if (Math.hypot(var11.x - var12.progressX, var11.z - var12.progressZ) >= (double)1.0F) {
                           var12.progressX = var11.x;
                           var12.progressZ = var11.z;
                           var12.progressMs = var17;
                        } else if (var17 - var12.progressMs > 8000L && !Pause.active(var6, var17)) {
                           var12.failed = true;
                           RouteCache var35 = RouteCache.of(var16);
                           if (var35 != null) {
                              var35.forget(var12.cacheKey);
                           }

                           var7.setLeashPoint(new Vector3d(var12.desired));
                           var5.putComponent(var6, NPCComponent.getComponentType(), var7);
                           return;
                        }

                        while(var12.idx < var12.route.size() - 1) {
                           Vector3d var33 = (Vector3d)var12.route.get(var12.idx);
                           Vector3d var36 = (Vector3d)var12.route.get(var12.idx + 1);
                           boolean var38 = Math.hypot(var33.x - var11.x, var33.z - var11.z) < 0.85 && Math.abs(var33.y - var11.y) < 1.2;
                           boolean var39 = (var11.x - var33.x) * (var36.x - var33.x) + (var11.z - var33.z) * (var36.z - var33.z) > (double)0.0F && Math.hypot(var33.x - var11.x, var33.z - var11.z) < (double)2.0F;
                           if (!var38 && !var39) {
                              break;
                           }

                           ++var12.idx;
                        }

                        Vector3d var34 = var12.idx >= var12.route.size() - 1 ? var12.desired : (Vector3d)var12.route.get(var12.idx);
                        var12.lastSet = new Vector3d(var34);
                        var7.setLeashPoint(new Vector3d(var34));
                        var5.putComponent(var6, NPCComponent.getComponentType(), var7);
                     }
                  }
               }
            }
         } else {
            leashPlans.remove(var6);
         }
      } else {
         leashPlans.remove(var6);
      }
   }

   private int nearestAhead(List<Vector3d> var1, Vector3d var2) {
      int var3 = 0;
      double var4 = Double.MAX_VALUE;

      for(int var6 = 0; var6 < var1.size(); ++var6) {
         double var7 = Math.hypot(((Vector3d)var1.get(var6)).x - var2.x, ((Vector3d)var1.get(var6)).z - var2.z);
         if (var7 < var4) {
            var4 = var7;
            var3 = var6;
         }
      }

      if (var4 < (double)1.0F && var3 + 1 < var1.size()) {
         ++var3;
      }

      return var3;
   }

   private void checkStall(Config var1, Plan var2, VillagerAutonomyState var3, NPCComponent var4, ArchetypeChunk<EntityStore> var5, int var6, Store<EntityStore> var7, World var8, Vector3d var9, double var10, double var12, double var14) {
      long var16 = System.currentTimeMillis();
      if (Math.hypot(var9.x - var2.anchorX, var9.z - var2.anchorZ) >= (double)1.0F) {
         var2.anchorX = var9.x;
         var2.anchorZ = var9.z;
         var2.anchorMs = var16;
      } else if (var16 - var2.anchorMs >= (long)(var1.stallSeconds * (double)1000.0F)) {
         var2.anchorMs = var16;
         if (var2.retries < var1.stallRetries && !(Math.hypot(var9.x - var10, var9.z - var14) < (double)2.5F) && !NpcFaceVisuals.isInInteractionDialogue(var5.getReferenceTo(var6), var4)) {
            ++var2.retries;
            if (var1.tripGuard && !var2.mapped) {
               var2.mapped = true;
               TripGuard.logMap("stuck, try " + var2.retries, var5.getReferenceTo(var6), this.terrainFor(var8, var1, true), var9, var10, var12, var14, var1.debug);
            }

            if (PathOpts.stuckMemory) {
               StuckMemory.mark((int)Math.floor(var9.x), (int)Math.floor(var9.z));
            }

            Vector3d var18 = var3.getCurrentTravelWaypoint();
            double var19 = var18 != null ? var18.x : var10;
            double var21 = var19 - var9.x;
            double var23;
            double var25 = Math.hypot(var21, var23 = (var18 != null ? var18.z : var14) - var9.z);
            if (var25 > 0.3) {
               int var27 = (int)Math.floor(var9.x);
               int var28 = (int)Math.floor(var9.z);

               for(double var32 : new double[]{0.9, 1.6}) {
                  int var34 = (int)Math.floor(var9.x + var21 / var25 * var32);
                  int var35 = (int)Math.floor(var9.z + var23 / var25 * var32);
                  if (var34 != var27 || var35 != var28) {
                     var2.blocked.add(RouteSearch.columnKey(var34, var35));
                  }
               }
            }

            Config var36 = var2.retries >= 2 ? var1.flatter() : var1;
            this.startReplan(var36, var2, var8, var9, var10, var12, var14);
            if (var1.debug) {
               HytaleLogger.Api var10000 = (HytaleLogger.Api)LOG.atInfo();
               long var10001 = Math.round(var9.x);
               var10000.log("[Aetherfolk] villager stuck at " + var10001 + "," + Math.round(var9.y) + "," + Math.round(var9.z) + ", replanning around it (try " + var2.retries + " of " + var1.stallRetries + (var2.retries >= 2 ? ", flatter ground preferred" : "") + ")");
            }
         }
      }

   }

   VillagerRouteSystem() {
      this.deps = Set.of(new SystemDependency<>(Order.AFTER, VillagerAutonomySystem.class), new SystemDependency<>(Order.BEFORE, RoleSystems.BehaviourTickSystem.class));
      this.indexes = new ConcurrentHashMap<>();
      this.rnd = new Random();
      this.diagSeen = ConcurrentHashMap.newKeySet();
      INSTANCE = this;
   }

   static Terrain sharedTerrain(World var0, Config var1) {
      return (Terrain)(PathOpts.sharedTerrain && var1 == AetherhavenWalkPlugin.config() ? SharedTerrain.get(var0, var1, false) : new WalkGrid(var0, var1));
   }

   static PathIndex sharedPathIndex(World var0) {
      VillagerRouteSystem var1 = INSTANCE;
      return var1 == null ? null : var1.pathIndex(var0);
   }

   private Terrain terrainFor(World var1, Config var2, boolean var3) {
      return (Terrain)(PathOpts.sharedTerrain && var2 == AetherhavenWalkPlugin.config() ? SharedTerrain.get(var1, var2, var3) : new WalkGrid(var1, var2));
   }

   private boolean tryDoor(Config var1, Plan var2, World var3, Vector3d var4, double var5, double var7, double var9) {
      var2.doorTried = true;

      try {
         Terrain var11 = this.terrainFor(var3, var1, true);
         int[] var12 = TripGuard.findDoor(var11, var5, var7, var9);
         if (var12 == null) {
            long var15 = Math.round(var5);
            TripGuard.doorLog("no complete route to " + var15 + "," + Math.round(var7) + "," + Math.round(var9) + " and no door within 12 blocks of it", var1.debug);
            return false;
         } else {
            RouteSearch var13 = new RouteSearch(var11, var1, this.pathIndex(var3), var4, (double)var12[0] + (double)0.5F, (double)var12[1], (double)var12[2] + (double)0.5F);
            var13.setWorld(var3);
            var13.setZones(var2.zones == null ? null : var2.zones.foreign, var2.zones == null ? null : var2.zones.own);
            var13.setBlocked(var2.blocked);
            var2.search = var13;
            var2.doorSearch = true;
            var2.state = VillagerRouteSystem.State.SEARCHING;
            long var10000 = Math.round(var5);
            TripGuard.doorLog("no complete route to " + var10000 + "," + Math.round(var7) + "," + Math.round(var9) + "; trying its nearest door at " + var12[0] + "," + var12[1] + "," + var12[2], var1.debug);
            return true;
         }
      } catch (Throwable var14) {
         TripGuard.doorLog("door search could not start: " + String.valueOf(var14), var1.debug);
         return false;
      }
   }

   private void noRoute(Config var1, Plan var2, VillagerAutonomyState var3, NPCComponent var4, Ref<EntityStore> var5, CommandBuffer<EntityStore> var6, World var7, Vector3d var8, double var9, double var11, double var13) {
      RouteCache var15 = RouteCache.of(var7);
      if (var15 != null && var2.cacheKey != 0L) {
         var15.fail(var2.cacheKey);
      }

      if (!TripGuard.trapped(var5) && !TripGuard.noRouteFound(var5)) {
         if (!var2.mapped) {
            var2.mapped = true;
            TripGuard.logMap("no route planned", var5, this.terrainFor(var7, var1, true), var8, var9, var11, var13, var1.debug);
         }

         long var16 = System.currentTimeMillis();
         if (!var1.noTeleport && TripGuard.recentDrops(var5, var16) >= 3) {
            var2.released = true;
         } else {
            TripGuard.drop(var5, var3, var4, var6, var8, "no route", var1.debug, var7 == null ? null : this.terrainFor(var7, var1, true));
            plans.remove(var5);
         }
      } else {
         var2.released = true;
         if (!var2.mapped) {
            var2.mapped = true;
            long var10000 = Math.round(var8.x);
            TripGuard.doorLog("villager at " + var10000 + "," + Math.round(var8.y) + "," + Math.round(var8.z) + " has no walking way to " + Math.round(var9) + "," + Math.round(var11) + "," + Math.round(var13) + " twice in 3 minutes: left to Aetherhaven (its teleport is allowed for it)", var1.debug);
         }

      }
   }

   private boolean supervise(Config var1, Plan var2, VillagerAutonomyState var3, NPCComponent var4, Ref<EntityStore> var5, CommandBuffer<EntityStore> var6, Vector3d var7, double var8, double var10, double var12, World var14) {
      if (!var2.released && var14 != null) {
         if (TripGuard.trapped(var5)) {
            var2.released = true;
            return false;
         } else {
            if (var1.noTeleport) {
               boolean var15 = false;
               if (var3.getAutonomyStallTicks() > 60) {
                  var3.setAutonomyStallTicks(60);
                  var15 = true;
               }

               if (var3.getTravelStuckTicks() > 60) {
                  var3.setTravelStuckTicks(60);
                  var15 = true;
               }

               if (var15) {
                  var6.putComponent(var5, VillagerAutonomyState.getComponentType(), var3);
               }
            }

            long var22 = System.currentTimeMillis();
            double var17 = Math.hypot(var7.x - var8, var7.z - var12);
            if (NpcFaceVisuals.isInInteractionDialogue(var5, var4)) {
               var2.troubleMs = 0L;
               var2.anchorMs = var22;
               return false;
            } else {
               if (Math.hypot(var7.x - var2.anchorX, var7.z - var2.anchorZ) >= (double)1.0F) {
                  var2.anchorX = var7.x;
                  var2.anchorZ = var7.z;
                  var2.anchorMs = var22;
               }

               if (var17 < (double)2.5F) {
                  var2.troubleMs = 0L;
                  if (var1.noTeleport && var22 - var2.anchorMs >= 10000L) {
                     TripGuard.drop(var5, var3, var4, var6, var7, "stuck by the place", var1.debug, var14 == null ? null : this.terrainFor(var14, var1, true));
                     plans.remove(var5);
                     return true;
                  } else {
                     return false;
                  }
               } else if (var2.troubleMs != 0L) {
                  if (Math.hypot(var7.x - var2.troubleX, var7.z - var2.troubleZ) >= (double)3.0F) {
                     var2.troubleMs = 0L;
                     return false;
                  } else {
                     long var19 = var2.partial ? 4000L : (long)(var1.tripHoldSeconds * (double)1000.0F);
                     if (var22 - var2.troubleMs < var19) {
                        boolean var21 = false;
                        if (var3.getAutonomyStallTicks() > 60) {
                           var3.setAutonomyStallTicks(60);
                           var21 = true;
                        }

                        if (var3.getTravelStuckTicks() > 60) {
                           var3.setTravelStuckTicks(60);
                           var21 = true;
                        }

                        if (var21) {
                           var6.putComponent(var5, VillagerAutonomyState.getComponentType(), var3);
                        }

                        return false;
                     } else if (!var1.noTeleport && TripGuard.recentDrops(var5, var22) >= 3) {
                        var2.released = true;
                        long var10000 = Math.round(var7.x);
                        TripGuard.doorLog("villager at " + var10000 + "," + Math.round(var7.y) + "," + Math.round(var7.z) + " has had 3 trips dropped in 3 minutes and is still stuck; the game's own recovery (teleport) is let through", var1.debug);
                        return false;
                     } else {
                        TripGuard.drop(var5, var3, var4, var6, var7, "stuck", var1.debug, var14 == null ? null : this.terrainFor(var14, var1, true));
                        this.forgetCached(var2, var14);
                        plans.remove(var5);
                        return true;
                     }
                  }
               } else {
                  if (var22 - var2.anchorMs >= 1500L || var2.retries > 0 || var2.circles > 0) {
                     var2.troubleMs = var22;
                     var2.troubleX = var7.x;
                     var2.troubleZ = var7.z;
                  }

                  return false;
               }
            }
         }
      } else {
         return false;
      }
   }

   private void choosePause(Plan var1, Vector3d var2, double var3, double var5) {
      if (!var1.paused && var1.route != null && var1.route.size() >= 4 && !(PathOpts.pauseChance <= (double)0.0F)) {
         double var7 = (double)0.0F;
         Vector3d var9 = var2;
         double[] var10 = new double[var1.route.size()];

         for(int var11 = 0; var11 < var1.route.size(); ++var11) {
            Vector3d var12 = (Vector3d)var1.route.get(var11);
            var7 += Math.hypot(var12.x - var9.x, var12.z - var9.z);
            var10[var11] = var7;
            var9 = var12;
         }

         var1.pauseAt = null;
         if (!(var7 < PathOpts.pauseMinTrip) && !(this.rnd.nextDouble() >= PathOpts.pauseChance)) {
            int var23 = -1;
            ArrayList<Integer> var24 = new ArrayList<>();

            for(int var13 = 1; var13 < var1.route.size() - 3; ++var13) {
               if (!(var10[var13] < (double)0.25F * var7) && !(var10[var13] > 0.8 * var7)) {
                  var24.add(var13);
                  Vector3d var14 = (Vector3d)var1.route.get(var13 - 1);
                  Vector3d var15 = (Vector3d)var1.route.get(var13);
                  Vector3d var16 = (Vector3d)var1.route.get(Math.min(var1.route.size() - 1, var13 + 3));
                  double var17 = Math.atan2(var15.z - var14.z, var15.x - var14.x);
                  double var19 = Math.atan2(var16.z - var15.z, var16.x - var15.x);
                  double var21 = Math.abs(GazeBrain.wrap(var19 - var17));
                  if (var23 < 0 && var21 >= Math.toRadians((double)45.0F)) {
                     var23 = var13;
                  }
               }
            }

            int var25 = var23 >= 0 ? var23 : (var24.isEmpty() ? -1 : (Integer)var24.get(this.rnd.nextInt(var24.size())));
            if (var25 >= 0) {
               var1.pauseAt = new Vector3d((Vector3dc)var1.route.get(var25));
            }

         }
      }
   }

   private Terrain terrainForStore(Store<EntityStore> var1, Config var2) {
      try {
         World var3 = ((EntityStore)var1.getExternalData()).getWorld();
         return var3 == null ? null : this.terrainFor(var3, var2, true);
      } catch (Throwable var4) {
         return null;
      }
   }

   private void forgetCached(Plan var1, World var2) {
      var1.cacheable = false;
      RouteCache var3 = RouteCache.of(var2);
      if (var3 != null && var1.cacheKey != 0L) {
         var3.forget(var1.cacheKey);
      }

   }

   private boolean useRoute(Config var1, Plan var2, VillagerAutonomyState var3, NPCComponent var4, Ref<EntityStore> var5, CommandBuffer<EntityStore> var6, World var7, Vector3d var8, List<Vector3d> var9) {
      int var10 = 0;
      double var11 = Double.MAX_VALUE;

      for(int var13 = 0; var13 < var9.size(); ++var13) {
         double var14 = Math.hypot(((Vector3d)var9.get(var13)).x - var8.x, ((Vector3d)var9.get(var13)).z - var8.z);
         if (var14 < var11) {
            var11 = var14;
            var10 = var13;
         }
      }

      if (var11 > (double)4.0F) {
         return false;
      } else {
         if (var11 < (double)1.0F && var10 + 1 < var9.size()) {
            ++var10;
         }

         ArrayList<Vector3d> var18 = new ArrayList<>(var9.subList(var10, var9.size()));
         if (var18.isEmpty()) {
            return false;
         } else {
            Terrain var19 = this.terrainFor(var7, var1, true);
            synchronized(var19) {
               if (!RouteSearch.clearWide(var19, var1, new Vector3d(var8.x, var8.y + 0.02, var8.z), (Vector3d)var18.get(0), 0.3)) {
                  return false;
               }
            }

            var2.route = var18;
            this.choosePause(var2, var8, Double.NaN, Double.NaN);
            var2.partial = false;
            var2.routeIdx = 0;
            var2.resetSamples();
            var3.setTravelWaypoints(new ArrayList<>(var18));
            Vector3d var15 = var3.getCurrentTravelWaypoint();
            if (var15 != null) {
               var4.setLeashPoint(var15);
            }

            var6.putComponent(var5, VillagerAutonomyState.getComponentType(), var3);
            var6.putComponent(var5, NPCComponent.getComponentType(), var4);
            if (var1.debug) {
               HytaleLogger.Api var10000 = (HytaleLogger.Api)LOG.atInfo();
               int var10001 = var18.size();
               var10000.log("[Aetherfolk] route from the cache: " + var10001 + " waypoints from " + Math.round(var8.x) + "," + Math.round(var8.y) + "," + Math.round(var8.z) + " (" + RouteCache.hits + " cache hits, " + RouteCache.misses + " misses, " + RouteCache.failHits + " repeated failures skipped)");
            }

            return true;
         }
      }
   }

   private void startReplan(Config var1, Plan var2, World var3, Vector3d var4, double var5, double var7, double var9) {
      this.forgetCached(var2, var3);
      RouteSearch var11 = new RouteSearch(this.terrainFor(var3, var1, true), var1, this.pathIndex(var3), var4, var5, var7, var9);
      var11.setWorld(var3);
      var11.setZones(var2.zones == null ? null : var2.zones.foreign, var2.zones == null ? null : var2.zones.own);
      var11.setBlocked(var2.blocked);
      var2.search = var11;
      var2.replan = true;
      var2.doorTried = false;
      var2.partial = false;
      var2.state = VillagerRouteSystem.State.SEARCHING;
   }

   private boolean checkCircle(Config var1, Plan var2, VillagerAutonomyState var3, NPCComponent var4, Ref<EntityStore> npcRef, World var5, Vector3d var6, double var7, double var9, double var11) {
      long var13 = System.currentTimeMillis();
      if (var2.sampleMs != 0L && var13 - var2.sampleMs < 250L) {
         return false;
      } else {
         var2.sampleMs = var13;
         var2.sampleX[var2.sampleAt] = var6.x;
         var2.sampleZ[var2.sampleAt] = var6.z;
         var2.sampleAt = (var2.sampleAt + 1) % 9;
         if (var2.sampleCount < 9) {
            ++var2.sampleCount;
            return false;
         } else {
            int var15 = var2.sampleAt;
            double var16 = (double)0.0F;

            for(int var18 = 0; var18 < 8; ++var18) {
               int var19 = (var15 + var18) % 9;
               int var20 = (var15 + var18 + 1) % 9;
               var16 += Math.hypot(var2.sampleX[var20] - var2.sampleX[var19], var2.sampleZ[var20] - var2.sampleZ[var19]);
            }

            int var24 = (var15 + 9 - 1) % 9;
            double var25 = Math.hypot(var2.sampleX[var24] - var2.sampleX[var15], var2.sampleZ[var24] - var2.sampleZ[var15]);
            if (!(var16 < 1.8) && !(var25 >= 0.8)) {
               if (!(Math.hypot(var6.x - var7, var6.z - var11) < (double)2.5F) && !NpcFaceVisuals.isInInteractionDialogue(npcRef, var4)) {
                  var2.resetSamples();
                  if (var2.circles >= 4) {
                     return false;
                  } else {
                     ++var2.circles;
                     if (PathOpts.stuckMemory) {
                        StuckMemory.mark((int)Math.floor(var6.x), (int)Math.floor(var6.z));
                     }

                     Vector3d var21 = var3.getCurrentTravelWaypoint();
                     if (var21 != null) {
                        int var22 = (int)Math.floor(var21.x);
                        int var23 = (int)Math.floor(var21.z);
                        if (var22 != (int)Math.floor(var6.x) || var23 != (int)Math.floor(var6.z)) {
                           var2.blocked.add(RouteSearch.columnKey(var22, var23));
                        }
                     }

                     var2.anchorX = var6.x;
                     var2.anchorZ = var6.z;
                     var2.anchorMs = var13;
                     this.startReplan(var2.circles >= 2 ? var1.flatter() : var1, var2, var5, var6, var7, var9, var11);
                     if (var1.debug) {
                        HytaleLogger.Api var10000 = (HytaleLogger.Api)LOG.atInfo();
                        long var10001 = Math.round(var6.x);
                        var10000.log("[Aetherfolk] villager going in circles at " + var10001 + "," + Math.round(var6.y) + "," + Math.round(var6.z) + ", replanning (try " + var2.circles + " of 4)");
                     }

                     return true;
                  }
               } else {
                  var2.resetSamples();
                  return false;
               }
            } else {
               return false;
            }
         }
      }
   }

   private void cornerGuard(Config var1, Plan var2, VillagerAutonomyState var3, NPCComponent var4, Ref<EntityStore> var5, CommandBuffer<EntityStore> var6, World var7, Vector3d var8) {
      long var9 = System.currentTimeMillis();
      if (var9 - var2.cornerMs >= 250L && var2.route != null && var2.route.size() >= 2 && var2.corners < 12) {
         var2.cornerMs = var9;
         Vector3d var11 = var3.getCurrentTravelWaypoint();
         Vector3d var12 = var4.getLeashPoint();
         if (var11 != null && var12 != null && !(Math.abs(var11.x - var12.x) > 0.05) && !(Math.abs(var11.z - var12.z) > 0.05)) {
            int var13 = -1;

            for(int var14 = 0; var14 < var2.route.size(); ++var14) {
               Vector3d var15 = (Vector3d)var2.route.get(var14);
               if (Math.abs(var15.x - var11.x) < 0.05 && Math.abs(var15.z - var11.z) < 0.05 && Math.abs(var15.y - var11.y) < 0.2) {
                  var13 = var14;
                  break;
               }
            }

            if (var13 >= 1) {
               Terrain var25 = this.terrainFor(var7, var1, true);
               Vector3d var26 = new Vector3d(var8.x, var8.y + 0.02, var8.z);
               synchronized(var25) {
                  if (!RouteSearch.clearWide(var25, var1, var26, var11, 0.3)) {
                     Vector3d var17 = (Vector3d)var2.route.get(var13 - 1);
                     Vector3d var18 = null;

                     for(int var19 = 9; var19 >= 0; --var19) {
                        double var20 = (double)var19 / (double)10.0F;
                        Vector3d var22 = new Vector3d(var17.x + (var11.x - var17.x) * var20, var17.y + (var11.y - var17.y) * var20, var17.z + (var11.z - var17.z) * var20);
                        if (!(Math.hypot(var22.x - var8.x, var22.z - var8.z) < 0.95) && !((var22.x - var8.x) * (var11.x - var17.x) + (var22.z - var8.z) * (var11.z - var17.z) <= (double)0.0F) && RouteSearch.clearWide(var25, var1, var26, var22, 0.3)) {
                           var18 = var22;
                           break;
                        }
                     }

                     if (var18 != null) {
                        ArrayList<Vector3d> var27 = new ArrayList<>();
                        var27.add(var18);
                        var27.addAll(var2.route.subList(var13, var2.route.size()));
                        var2.route = var27;
                        var2.routeIdx = 0;
                        var3.setTravelWaypoints(new ArrayList<>(var27));
                        var4.setLeashPoint(var18);
                        var6.putComponent(var5, VillagerAutonomyState.getComponentType(), var3);
                        var6.putComponent(var5, NPCComponent.getComponentType(), var4);
                        ++var2.corners;
                        if (var1.debug) {
                           HytaleLogger.Api var10000 = (HytaleLogger.Api)LOG.atInfo();
                           long var10001 = Math.round(var11.x);
                           var10000.log("[Aetherfolk] corner ahead at " + var10001 + "," + Math.round(var11.z) + ": walking to " + String.format("%.1f,%.1f", var18.x, var18.z) + " first (" + var2.corners + " on this trip)");
                        }

                     }
                  }
               }
            }
         }
      }
   }

   private void lookAhead(Config var1, Plan var2, VillagerAutonomyState var3, World var4, Vector3d var5, double var6, double var8, double var10) {
      long var12 = System.currentTimeMillis();
      if (var12 - var2.lookMs >= (long)(PathOpts.lookAheadSeconds * (double)1000.0F)) {
         var2.lookMs = var12;
         if (var2.route != null && !var2.route.isEmpty() && var2.lookRetries < 3) {
            Vector3d var14 = var3.getCurrentTravelWaypoint();
            if (var14 != null) {
               int var15 = -1;

               for(int var16 = 0; var16 < var2.route.size(); ++var16) {
                  int var17 = (var2.routeIdx + var16) % var2.route.size();
                  Vector3d var18 = (Vector3d)var2.route.get(var17);
                  if (Math.abs(var18.x - var14.x) < 0.05 && Math.abs(var18.z - var14.z) < 0.05 && Math.abs(var18.y - var14.y) < 0.2) {
                     var15 = var17;
                     break;
                  }
               }

               if (var15 >= 0) {
                  var2.routeIdx = var15;
                  Terrain var21 = this.terrainFor(var4, var1, true);
                  Vector3d var22 = var5;

                  for(int var23 = var15; var23 < Math.min(var2.route.size(), var15 + 3); ++var23) {
                     Vector3d var19 = (Vector3d)var2.route.get(var23);
                     int[] var20 = RouteSearch.firstBlocked(var21, var1, var22, var19);
                     if (var20 != null) {
                        ++var2.lookRetries;
                        var2.blocked.add(RouteSearch.columnKey(var20[0], var20[1]));
                        this.startReplan(var1, var2, var4, var5, var6, var8, var10);
                        if (var1.debug) {
                           ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] route ahead is blocked at " + var20[0] + "," + var20[1] + ", planning again (try " + var2.lookRetries + " of 3)");
                        }

                        return;
                     }

                     var22 = var19;
                  }
               }
            }
         }
      }

   }

   PathIndex pathIndex(World var1) {
      try {
         AetherhavenPlugin var2 = AetherhavenPlugin.get();
         if (var2 == null) {
            return null;
         } else {
            PathToolRegistry var3 = AetherhavenWorldRegistries.getOrCreatePathToolRegistry(var1, var2);
            if (var3 == null) {
               return null;
            } else {
               PathIndex var4 = (PathIndex)this.indexes.get(var1);
               long var5 = var3.revisionHash();
               if (var4 == null || var4.revision != var5) {
                  var4 = PathIndex.build(var3);
                  this.indexes.put(var1, var4);
                  if (AetherhavenWalkPlugin.config().debug) {
                     ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] town paths indexed: " + var4.size() + " squares");
                  }
               }

               return var4;
            }
         }
      } catch (Throwable var7) {
         return null;
      }
   }

   private static final class LeashPlan {
      Vector3d desired;
      Vector3d lastSet;
      RouteSearch search;
      List<Vector3d> route;
      int idx;
      long startedMs;
      long progressMs;
      double progressX;
      double progressZ;
      boolean failed;
      long cacheKey;
   }

   private static final class Plan {
      final long key;
      State state;
      RouteSearch search;
      Zones zones;
      boolean replan;
      boolean relaxedTried;
      boolean relaxed;
      int retries;
      double anchorX;
      double anchorZ;
      long anchorMs;
      final HashSet<Long> blocked;
      static final int SAMPLES = 9;
      List<Vector3d> route;
      int routeIdx;
      long lookMs;
      int lookRetries;
      long cornerMs;
      long cacheKey;
      Vector3d pauseAt;
      boolean paused;
      boolean cacheable;
      boolean fromCache;
      int corners;
      int circles;
      boolean doorTried;
      boolean doorSearch;
      boolean partial;
      boolean released;
      boolean mapped;
      long troubleMs;
      double troubleX;
      double troubleZ;
      long sampleMs;
      final double[] sampleX;
      final double[] sampleZ;
      int sampleAt;
      int sampleCount;

      Plan(long var1) {
         this.state = VillagerRouteSystem.State.SEARCHING;
         this.blocked = new HashSet<>();
         this.sampleX = new double[9];
         this.sampleZ = new double[9];
         this.key = var1;
      }

      void resetSamples() {
         this.sampleAt = 0;
         this.sampleCount = 0;
         this.sampleMs = 0L;
      }
   }

   private static enum State {
      SEARCHING,
      DONE;
   }
}
