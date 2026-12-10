package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.autonomy.ShopClerkWorkService;
import com.hexvane.aetherhaven.autonomy.VillagerAutonomyState;
import com.hexvane.aetherhaven.autonomy.VillagerAutonomySystem;
import com.hexvane.aetherhaven.npc.NpcFaceVisuals;
import com.hexvane.aetherhaven.npc.NpcStandStill;
import com.hexvane.aetherhaven.poi.PoiEntry;
import com.hexvane.aetherhaven.poi.PoiInteractionKind;
import com.hexvane.aetherhaven.poi.PoiRegistry;
import com.hexvane.aetherhaven.rts.RtsHostileQuery;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.townsfolk.TownsfolkCharacterBinding;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.SystemGroup;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.spatial.SpatialResource;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

final class Alarm {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   static final long KEEP_MS = 6000L;
   static final long REACT_MS = 2500L;
   static final long MAX_TOTAL_MS = 300000L;
   static final double ARRIVE_BLOCKS = (double)2.5F;
   static final double RUN_FACTOR = 1.6;
   private static final long CALM_MS = 8000L;
   private static final ArrayDeque<Event> EVENTS = new ArrayDeque<>();
   static final Map<Ref<EntityStore>, Panic> PANIC = new ConcurrentHashMap<>();
   private static final Map<Ref<EntityStore>, Long> CALM = new ConcurrentHashMap<>();
   static final AtomicInteger FRIGHTS = new AtomicInteger();
   private static final AtomicInteger LOGGED = new AtomicInteger();
   private static volatile boolean started;
   private static int sweep;
   private static final Map<Ref<EntityStore>, Long> OUCH = new ConcurrentHashMap<>();
   private static final Random OUCH_RND = new Random();

   private Alarm() {
   }

   static synchronized void start(Config var0) {
      if (!started && var0 != null) {
         started = true;

         try {
            EntityStore.REGISTRY.registerSystem(new Hit());
            EntityStore.REGISTRY.registerSystem(new Tick());
            ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] alarm is on: townspeople run and hide when a villager or a player nearby is hurt");
         } catch (Throwable var2) {
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] alarm could not register its systems: " + String.valueOf(var2));
         }

      }
   }

   static boolean running(Ref<EntityStore> var0) {
      if (PANIC.isEmpty()) {
         return false;
      } else {
         Panic var1 = (Panic)PANIC.get(var0);
         return var1 != null && var1.stage == 0;
      }
   }

   static boolean skipRole(String var0, String var1) {
      if (var0 != null && var1 != null && !var1.isBlank()) {
         String var2 = var0.toLowerCase(Locale.ROOT);

         for(String var6 : var1.split(",")) {
            String var7 = var6.strip().toLowerCase(Locale.ROOT);
            if (!var7.isEmpty() && var2.contains(var7)) {
               return true;
            }
         }

         return false;
      } else {
         return false;
      }
   }

   static Spot pickShelter(List<Spot> var0, double var1, double var3, double var5, double var7, double var9) {
      Spot var11 = null;
      double var12 = Double.MAX_VALUE;
      double var14 = Math.hypot(var1 - var5, var3 - var7);

      for(Spot var17 : var0) {
         if (var17.inBuilding) {
            double var18 = Math.hypot((double)var17.x + (double)0.5F - var1, (double)var17.z + (double)0.5F - var3);
            if (!(var18 > var9)) {
               double var20 = Math.hypot((double)var17.x + (double)0.5F - var5, (double)var17.z + (double)0.5F - var7);
               if (!(var20 < (double)5.0F) || !(var14 > (double)6.0F)) {
                  double var22 = var18;
                  if (var20 < var14) {
                     var22 = var18 + (double)25.0F + (var14 - var20);
                  }

                  if (var17.kind == 1) {
                     var22 -= (double)4.0F;
                  } else if (var17.kind == 2) {
                     var22 -= (double)2.0F;
                  }

                  if (var22 < var12) {
                     var12 = var22;
                     var11 = var17;
                  }
               }
            }
         }
      }

      return var11;
   }

   static Event nearest(double var0, double var2, double var4, double var6, long var8, long var10) {
      synchronized(EVENTS) {
         Event var13 = null;
         double var14 = Double.MAX_VALUE;

         for(Event var17 : EVENTS) {
            if (var8 - var17.at <= var10) {
               double var18 = Math.sqrt((var17.x - var0) * (var17.x - var0) + (var17.z - var4) * (var17.z - var4));
               if (var18 <= var6 && Math.abs(var17.y - var2) <= (double)12.0F && var18 < var14) {
                  var14 = var18;
                  var13 = var17;
               }
            }
         }

         return var13;
      }
   }

   static boolean hasEvents(long var0) {
      synchronized(EVENTS) {
         return !EVENTS.isEmpty() && var0 - ((Event)EVENTS.peekLast()).at <= 6000L;
      }
   }

   static void record(Event var0) {
      synchronized(EVENTS) {
         EVENTS.addLast(var0);

         while(!EVENTS.isEmpty() && var0.at - ((Event)EVENTS.peekFirst()).at > 6000L) {
            EVENTS.removeFirst();
         }

      }
   }

   static void clearForTests() {
      synchronized(EVENTS) {
         EVENTS.clear();
      }

      PANIC.clear();
      CALM.clear();
   }

   static void ouch(Ref<EntityStore> var0, Ref<EntityStore> var1, Store<EntityStore> var2) {
      try {
         long var3 = System.currentTimeMillis();
         Long var5 = (Long)OUCH.get(var0);
         if (var5 != null && var3 < var5) {
            return;
         }

         OUCH.put(var0, var3 + 8000L);
         if (OUCH.size() > 1024) {
            OUCH.entrySet().removeIf((var2x) -> (Long)var2x.getValue() < var3);
         }

         BubbleLines.Line var6 = LineBook.say(LineBook.who(var0, var2), "r_hit", (String)null, OUCH_RND);
         World var7 = ((EntityStore)var2.getExternalData()).getWorld();
         if (var6 == null || var7 == null) {
            return;
         }

         var7.execute(() -> {
            if (var0.isValid() && var1.isValid()) {
               WalkBy.say(var0, var1, var6, var7);
            }

         });
      } catch (Throwable var8) {
      }

   }

   static boolean villagerNear(Store<EntityStore> var0, Vector3d var1, double var2) {
      try {
         var var4 = var0.getResource(NPCPlugin.get().getNpcSpatialResource());
         if (var4 == null) {
            return false;
         }

         var var5 = SpatialResource.<EntityStore>getThreadLocalReferenceList();
         var4.getSpatialStructure().collect(var1, var2, var5);

         for(var var7 : var5) {
            var var8 = var7;
            if (var8 != null && var8.isValid() && var0.getComponent(var8, TownVillagerBinding.getComponentType()) != null) {
               return true;
            }
         }
      } catch (Throwable var9) {
      }

      return false;
   }

   static final class Event {
      final double x;
      final double y;
      final double z;
      final double ax;
      final double az;
      final long at;
      final boolean player;

      Event(double var1, double var3, double var5, double var7, double var9, long var11, boolean var13) {
         this.x = var1;
         this.y = var3;
         this.z = var5;
         this.ax = var7;
         this.az = var9;
         this.at = var11;
         this.player = var13;
      }
   }

   static final class Spot {
      final UUID id;
      final int x;
      final int y;
      final int z;
      final int kind;
      final boolean inBuilding;

      Spot(UUID var1, int var2, int var3, int var4, int var5, boolean var6) {
         this.id = var1;
         this.x = var2;
         this.y = var3;
         this.z = var4;
         this.kind = var5;
         this.inBuilding = var6;
      }
   }

   static final class Panic {
      final long started;
      long hideUntil;
      long lastEmote;
      int stage;
      UUID poi;
      double tx;
      double ty;
      double tz;
      Vector3d holdAt;
      double dangerX;
      double dangerZ;
      String how = "";

      Panic(long var1) {
         this.started = var1;
      }
   }

   static final class Hit extends DamageEventSystem {
      @Nonnull
      public Query<EntityStore> getQuery() {
         return Query.<EntityStore>and(TransformComponent.getComponentType());
      }

      public SystemGroup<EntityStore> getGroup() {
         return DamageModule.get().getInspectDamageGroup();
      }

      public void handle(int var1, @Nonnull ArchetypeChunk<EntityStore> var2, @Nonnull Store<EntityStore> var3, @Nonnull CommandBuffer<EntityStore> var4, @Nonnull Damage var5) {
         Config var6 = AetherhavenWalkPlugin.config();
         if (var6.alarm && Switches.npcs()) {
            try {
               if (var5.isCancelled() || var5.getAmount() <= 0.0F) {
                  return;
               }

               Damage.Source var8 = var5.getSource();
               if (var8 instanceof Damage.EntitySource) {
                  Damage.EntitySource var7 = (Damage.EntitySource)var8;
                  if (var7.getRef() != null) {
                     var var21 = var2.getReferenceTo(var1);
                     var var9 = var7.getRef();
                     if (var9.equals(var21)) {
                        return;
                     }

                     PlayerRef var10 = (PlayerRef)var3.getComponent(var9, PlayerRef.getComponentType());
                     if (var10 != null && var2.getComponent(var1, PlayerRef.getComponentType()) == null) {
                        boolean var11 = var2.getComponent(var1, TownVillagerBinding.getComponentType()) != null || var2.getComponent(var1, TownsfolkCharacterBinding.getComponentType()) != null;
                        if (var11) {
                           Alarm.ouch(var21, var9, var3);
                           return;
                        }

                        if (RtsHostileQuery.isAggressiveNpc(var21, var3)) {
                           TransformComponent var12 = (TransformComponent)var2.getComponent(var1, TransformComponent.getComponentType());
                           if (var12 != null && Alarm.villagerNear(var3, var12.getPosition(), (double)40.0F)) {
                              PlayerMood.fought(var10.getUuid());
                           }
                        }
                     }

                     boolean var22 = var2.getComponent(var1, PlayerRef.getComponentType()) != null;
                     boolean var23 = var2.getComponent(var1, TownVillagerBinding.getComponentType()) != null;
                     if ((!var22 || !var6.alarmForPlayer) && (!var23 || !var6.alarmForVillagers)) {
                        return;
                     }

                     if (var22 && var3.getComponent(var9, PlayerRef.getComponentType()) != null) {
                        return;
                     }

                     TransformComponent var13 = (TransformComponent)var2.getComponent(var1, TransformComponent.getComponentType());
                     if (var13 == null) {
                        return;
                     }

                     Vector3d var14 = var13.getPosition();
                     double var15 = var14.x;
                     double var17 = var14.z;
                     TransformComponent var19 = (TransformComponent)var3.getComponent(var9, TransformComponent.getComponentType());
                     if (var19 != null) {
                        var15 = var19.getPosition().x;
                        var17 = var19.getPosition().z;
                     }

                     Alarm.record(new Event(var14.x, var14.y, var14.z, var15, var17, System.currentTimeMillis(), var22));
                     return;
                  }
               }

               return;
            } catch (Throwable var20) {
               if (Alarm.LOGGED.incrementAndGet() <= 3) {
                  ((HytaleLogger.Api)Alarm.LOG.atWarning()).log("[Aetherfolk] alarm could not read a damage event: " + String.valueOf(var20));
               }
            }

         }
      }
   }

   static final class Tick extends EntityTickingSystem<EntityStore> {
      private final Set<Dependency<EntityStore>> deps;
      private boolean warned;
      private static final Random RND_WORDS = new Random();

      Tick() {
         this.deps = Set.of(new SystemDependency<>(Order.AFTER, VillagerAutonomySystem.class));
      }

      @Nonnull
      public Set<Dependency<EntityStore>> getDependencies() {
         return this.deps;
      }

      @Nonnull
      public Query<EntityStore> getQuery() {
         return Query.<EntityStore>and(VillagerAutonomyState.getComponentType(), NPCComponent.getComponentType(), TransformComponent.getComponentType(), TownVillagerBinding.getComponentType());
      }

      public void tick(float var1, int var2, @Nonnull ArchetypeChunk<EntityStore> var3, @Nonnull Store<EntityStore> var4, @Nonnull CommandBuffer<EntityStore> var5) {
         Config var6 = AetherhavenWalkPlugin.config();
         boolean var7 = var6.alarm && Switches.npcs();
         var var8 = var3.getReferenceTo(var2);
         long var9 = System.currentTimeMillis();
         Panic var11 = (Panic)Alarm.PANIC.get(var8);
         if (var11 != null || var7 && Alarm.hasEvents(var9)) {
            try {
               if ((++Alarm.sweep & 2047) == 0) {
                  Alarm.PANIC.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
                  Alarm.CALM.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
               }

               this.run(var6, var8, var11, var9, var2, var3, var4, var5);
            } catch (Throwable var15) {
               Alarm.PANIC.remove(var8);
               if (!this.warned) {
                  this.warned = true;
                  ((HytaleLogger.Api)Alarm.LOG.atWarning()).log("[Aetherfolk] alarm problem (first occurrence shown; the villager carries on normally): " + String.valueOf(var15));
               }

               try {
                  NPCComponent var13 = (NPCComponent)var3.getComponent(var2, NPCComponent.getComponentType());
                  if (var13 != null) {
                     NpcStandStill.release(var8, (NPCComponent)var13, var5);
                  }
               } catch (Throwable var14) {
               }
            }

         }
      }

      private void run(Config var1, Ref<EntityStore> var2, Panic var3, long var4, int var6, ArchetypeChunk<EntityStore> var7, Store<EntityStore> var8, CommandBuffer<EntityStore> var9) {
         NPCComponent var10 = (NPCComponent)var7.getComponent(var6, NPCComponent.getComponentType());
         TransformComponent var11 = (TransformComponent)var7.getComponent(var6, TransformComponent.getComponentType());
         VillagerAutonomyState var12 = (VillagerAutonomyState)var7.getComponent(var6, VillagerAutonomyState.getComponentType());
         TownVillagerBinding var13 = (TownVillagerBinding)var7.getComponent(var6, TownVillagerBinding.getComponentType());
         if (var10 != null && var11 != null && var12 != null) {
            Vector3d var14 = var11.getPosition();
            long var15 = (long)(var1.alarmHideSeconds * (double)1000.0F);
            if (var3 == null || var1.alarm && Switches.npcs()) {
               if (var3 == null) {
                  Long var24 = (Long)Alarm.CALM.get(var2);
                  if (var24 == null || var4 >= var24) {
                     if (!Alarm.skipRole(var10.getRoleName(), var1.alarmSkipRoles) && !NpcFaceVisuals.isInInteractionDialogue(var2, var10) && var8.getComponent(var2, MountedComponent.getComponentType()) == null) {
                        Event var26 = Alarm.nearest(var14.x, var14.y, var14.z, var1.alarmRange, var4, 2500L);
                        if (var26 != null) {
                           if (var12.getPhase() == 2) {
                              try {
                                 ShopClerkWorkService.interrupt(var2, var8, var10, var9);
                              } catch (Throwable var23) {
                              }

                              var12.clearTravelAndPoiState();
                              var12.setPhase(0);
                           }

                           this.begin(var1, var2, var10, var12, var13, var14, var26, var4, var15, var8, var9);
                        }
                     }
                  }
               } else {
                  Event var17 = Alarm.nearest(var14.x, var14.y, var14.z, var1.alarmRange * (double)1.5F, var4, 2500L);
                  if (var17 != null) {
                     var3.hideUntil = Math.max(var3.hideUntil, var4 + var15);
                     var3.dangerX = var17.ax;
                     var3.dangerZ = var17.az;
                  }

                  if (var4 - var3.started > 300000L) {
                     this.finish(var2, var10, var12, var3, var4, "gave up after 5 minutes", var9, var8);
                  } else if (var3.stage == 0) {
                     double var25 = var3.poi == null ? (double)0.0F : Math.hypot(var14.x - var3.tx, var14.z - var3.tz);
                     boolean var20 = var3.poi != null && (var12.getPhase() != 1 || !var3.poi.equals(var12.getTargetPoiUuid())) && var4 - var3.started > 800L;
                     boolean var21 = var3.poi == null || var25 <= (double)2.5F && Math.abs(var14.y - var3.ty) < (double)3.0F;
                     boolean var22 = var4 - var3.started > (long)(var1.alarmRunSeconds * (double)1000.0F);
                     if (var21 || var20 || var22) {
                        var3.how = var3.poi == null ? "no building near, hiding where it stood" : (var21 ? "reached the building" : (var20 ? "the way in was lost, hiding where it stood" : "took too long, hiding where it stood"));
                        this.hide(var2, var10, var12, var3, var14, var4, var15, var9, var8);
                     }

                  } else {
                     if (var3.holdAt != null) {
                        NpcStandStill.maintainHold(var2, var10, var3.holdAt, var9);
                     }

                     var12.setNextDecisionEpochMs(var3.hideUntil + 1000L);
                     var9.putComponent(var2, VillagerAutonomyState.getComponentType(), var12);
                     if (var4 - var3.lastEmote > 14000L && var4 + 3000L < var3.hideUntil) {
                        var3.lastEmote = var4;
                        TalkLife.spawn(var2, "Gloom", var9);
                        TransformComponent var18 = (TransformComponent)var8.getComponent(var2, TransformComponent.getComponentType());
                        if (var18 != null) {
                           words(var2, var8, var18.getPosition(), "d_hide", Bubbles.Kind.THOUGHT, 0.35);
                        }
                     }

                     if (var4 >= var3.hideUntil) {
                        this.finish(var2, var10, var12, var3, var4, "danger over", var9, var8);
                     }

                  }
               }
            } else {
               this.finish(var2, var10, var12, var3, var4, "switched off", var9, var8);
            }
         }
      }

      private static void words(Ref<EntityStore> var0, Store<EntityStore> var1, Vector3d var2, String var3, Bubbles.Kind var4, double var5) {
         try {
            Config var7 = AetherhavenWalkPlugin.config();
            if (!var7.bubbles || RND_WORDS.nextDouble() >= var5 || Thoughts.nearestPlayer(var1, var2, var7.bubbleLineRange) < (double)0.0F) {
               return;
            }

            String var8 = LineBook.pick(LineBook.who(var0, var1), var3, RND_WORDS);
            World var9 = ((EntityStore)var1.getExternalData()).getWorld();
            if (var8 == null || var9 == null) {
               return;
            }

            var9.execute(() -> {
               if (var0.isValid()) {
                  Bubbles.show(var0, var9, var0, (UUID)null, var8, var4, var4 != Bubbles.Kind.THOUGHT);
               }

            });
         } catch (Throwable var10) {
         }

      }

      private void begin(Config var1, Ref<EntityStore> var2, NPCComponent var3, VillagerAutonomyState var4, TownVillagerBinding var5, Vector3d var6, Event var7, long var8, long var10, Store<EntityStore> var12, CommandBuffer<EntityStore> var13) {
         Panic var14 = new Panic(var8);
         var14.dangerX = var7.ax;
         var14.dangerZ = var7.az;
         var14.hideUntil = var8 + var10;
         Spot var15 = null;

         try {
            var15 = this.findShelter(var1, var5, var6, var7, var12);
         } catch (Throwable var17) {
            ((HytaleLogger.Api)Alarm.LOG.atInfo()).log("[Aetherfolk] alarm: could not look for a building: " + String.valueOf(var17));
         }

         Alarm.PANIC.put(var2, var14);
         Voice.clear(var2);
         Voice.hold(var2, "alarm", 2500L, var8);
         Alarm.FRIGHTS.incrementAndGet();
         TalkLife.spawn(var2, "Surprise", var13);
         var14.lastEmote = var8;
         words(var2, var12, var6, "d_flee", Bubbles.Kind.WALKBY, 0.6);
         if (var15 == null) {
            var14.how = "no building near, hiding where it stood";
            this.logStart(var3, var6, var7, (Spot)null);
            this.hide(var2, var3, var4, var14, var6, var8, var10, var13, var12);
         } else {
            var14.poi = var15.id;
            var14.tx = (double)var15.x + (double)0.5F;
            var14.ty = (double)var15.y + 0.02;
            var14.tz = (double)var15.z + (double)0.5F;
            var4.setPhase(1);
            var4.resetAutonomyStallTracking();
            var4.setTravelTarget(var14.tx, var14.ty, var14.tz, var15.id);
            var4.setPathFailureReason("");
            var4.setTravelStuckTicks(0);
            var4.clearTravelWaypoints();
            var13.putComponent(var2, VillagerAutonomyState.getComponentType(), var4);
            var3.setLeashPoint(new Vector3d(var14.tx, var14.ty, var14.tz));
            VillagerAutonomySystem.applyAutonomyRoleState(var2, var3, var13);
            var13.putComponent(var2, NPCComponent.getComponentType(), var3);
            this.logStart(var3, var6, var7, var15);
         }
      }

      private Spot findShelter(Config var1, TownVillagerBinding var2, Vector3d var3, Event var4, Store<EntityStore> var5) {
         AetherhavenPlugin var6 = AetherhavenPlugin.get();
         World var7 = ((EntityStore)var5.getExternalData()).getWorld();
         if (var6 != null && var7 != null && var2 != null && var2.getTownId() != null) {
            PoiRegistry var8 = AetherhavenWorldRegistries.getPoiRegistry(var7);
            if (var8 == null) {
               return null;
            } else {
               ArrayList<Spot> var9 = new ArrayList<>();
               double var10 = var1.alarmShelterRadius;

               for(PoiEntry var13 : var8.listByTown(var2.getTownId())) {
                  if (!(Math.abs((double)var13.getX() + (double)0.5F - var3.x) > var10) && !(Math.abs((double)var13.getZ() + (double)0.5F - var3.z) > var10) && !(Math.abs((double)var13.getY() - var3.y) > (double)10.0F)) {
                     PoiInteractionKind var14 = var13.getInteractionKind();
                     int var15 = var14 == PoiInteractionKind.SLEEP ? 1 : (var14 != PoiInteractionKind.USE_CONTAINER && var14 != PoiInteractionKind.WORK_SURFACE ? 0 : 2);
                     var9.add(new Spot(var13.getId(), var13.getX(), var13.getY(), var13.getZ(), var15, var13.getPlotId() != null));
                  }
               }

               return Alarm.pickShelter(var9, var3.x, var3.z, var4.ax, var4.az, var10);
            }
         } else {
            return null;
         }
      }

      private void hide(Ref<EntityStore> var1, NPCComponent var2, VillagerAutonomyState var3, Panic var4, Vector3d var5, long var6, long var8, CommandBuffer<EntityStore> var10, Store<EntityStore> var11) {
         var4.stage = 1;
         var4.holdAt = new Vector3d(var5);
         var4.hideUntil = Math.max(var4.hideUntil, var6 + var8);
         var3.setPhase(0);
         var3.setTargetPoiUuid((UUID)null);
         var3.clearTravelWaypoints();
         var3.setPathFailureReason("ALARM");
         var3.setTravelStuckTicks(0);
         var3.resetAutonomyStallTracking();
         var3.setNextDecisionEpochMs(var4.hideUntil + 1000L);
         var10.putComponent(var1, VillagerAutonomyState.getComponentType(), var3);
         VillagerAutonomySystem.clearAutonomySeekState(var1, var2, var10);
         NpcStandStill.hold(var1, var11, var2, var5, var10);
         var4.lastEmote = var6;
         TalkLife.spawn(var1, "Gloom", var10);
         if (Alarm.LOGGED.incrementAndGet() <= 40) {
            HytaleLogger.Api var10000 = (HytaleLogger.Api)Alarm.LOG.atInfo();
            String var10001 = var2.getRoleName();
            var10000.log("[Aetherfolk] alarm: " + var10001 + " is hiding at " + Math.round(var5.x) + "," + Math.round(var5.y) + "," + Math.round(var5.z) + " (" + var4.how + "), for " + Math.round((double)(var4.hideUntil - var6) / (double)1000.0F) + " s");
         }

      }

      private void finish(Ref<EntityStore> var1, NPCComponent var2, VillagerAutonomyState var3, Panic var4, long var5, String var7, CommandBuffer<EntityStore> var8, Store<EntityStore> var9) {
         Alarm.PANIC.remove(var1);
         Alarm.CALM.put(var1, var5 + 8000L);
         NpcStandStill.release(var1, (NPCComponent)var2, var8);
         var3.setPhase(0);
         var3.setTargetPoiUuid((UUID)null);
         var3.clearTravelWaypoints();
         var3.setPathFailureReason("");
         var3.setNextDecisionEpochMs(var5);
         var8.putComponent(var1, VillagerAutonomyState.getComponentType(), var3);
         TalkLife.spawn(var1, "Sigh", var8);
         if ("danger over".equals(var7)) {
            TransformComponent var10 = (TransformComponent)var9.getComponent(var1, TransformComponent.getComponentType());
            if (var10 != null) {
               words(var1, var9, var10.getPosition(), "d_relief", Bubbles.Kind.WALKBY, (double)0.5F);
            }
         }

         if (Alarm.LOGGED.incrementAndGet() <= 40) {
            HytaleLogger.Api var10000 = (HytaleLogger.Api)Alarm.LOG.atInfo();
            String var10001 = var2.getRoleName();
            var10000.log("[Aetherfolk] alarm: " + var10001 + " comes out again (" + var7 + ")");
         }

      }

      private void logStart(NPCComponent var1, Vector3d var2, Event var3, Spot var4) {
         if (Alarm.LOGGED.incrementAndGet() <= 40) {
            HytaleLogger.Api var10000 = (HytaleLogger.Api)Alarm.LOG.atInfo();
            String var10001 = var1.getRoleName();
            var10000.log("[Aetherfolk] alarm: " + var10001 + " saw " + (var3.player ? "a player" : "a villager") + " get hurt " + Math.round(Math.hypot(var3.x - var2.x, var3.z - var2.z)) + " blocks away; " + (var4 == null ? "no building near enough" : "running to a building " + Math.round(Math.hypot((double)var4.x + (double)0.5F - var2.x, (double)var4.z + (double)0.5F - var2.z)) + " blocks away (" + (var4.kind == 1 ? "bed" : (var4.kind == 2 ? "chest / work surface" : "other")) + ")") + "; " + Alarm.FRIGHTS.get() + " frights so far");
         }

      }
   }
}
