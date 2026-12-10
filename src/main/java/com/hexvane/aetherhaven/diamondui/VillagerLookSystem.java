package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.autonomy.VillagerAutonomyState;
import com.hexvane.aetherhaven.npc.NpcAnimationPlayback;
import com.hexvane.aetherhaven.npc.NpcFaceVisuals;
import com.hexvane.aetherhaven.npc.NpcReputationWaveState;
import com.hexvane.aetherhaven.questboard.RescueCampService;
import com.hexvane.aetherhaven.townsfolk.TownsfolkCharacterBinding;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.spatial.SpatialResource;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.AnimationSlot;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.entity.EntityModule;
import com.hypixel.hytale.server.core.modules.entity.component.ActiveAnimationComponent;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.system.TransformSystems;
import com.hypixel.hytale.server.core.modules.physics.util.PhysicsMath;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.npc.role.support.StateSupport;
import com.hypixel.hytale.server.npc.systems.RoleSystems;
import com.hypixel.hytale.server.npc.systems.SteeringSystem;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

class VillagerLookSystem extends EntityTickingSystem<EntityStore> {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   private static final long CHECK_MS = 300L;
   private final Set<Dependency<EntityStore>> deps;
   private final Map<Ref<EntityStore>, GazeBrain.Npc> states;
   private final Map<Ref<EntityStore>, double[]> places;
   private final Random rnd;
   private final Map<Ref<EntityStore>, Long> npcWaveAt;
   static final long NPC_WAVE_COOLDOWN_MS = 60000L;
   private int tickCounter;
   private boolean warned;
   private int logged;
   private long statTicks;
   private long statChecks;
   private long statBlocked;
   private long statBusy;
   private long statWithCands;
   private long statGlances;
   private long statHeadWrites;
   private long statPlayersSeen;
   private long statPulled;
   private long statsAt;
   private boolean announced;
   private static final String[] EYE_NAMES = new String[15];
   private boolean eyeWarned;
   private final boolean light;
   private final Map<Ref<EntityStore>, Boolean> neighbour;
   private final Map<Ref<EntityStore>, double[]> motion;
   private final Set<Ref<EntityStore>> forced;
   private long statForced;
   private final Map<Ref<EntityStore>, Close> close;

   VillagerLookSystem() {
      this(false);
   }

   VillagerLookSystem(boolean var1) {
      this.deps = Set.of(new SystemDependency<>(Order.AFTER, RoleSystems.BehaviourTickSystem.class), new SystemDependency<>(Order.AFTER, SteeringSystem.class), new SystemDependency<>(Order.AFTER, RoleSystems.PostBehaviourSupportTickSystem.class), new SystemDependency<>(Order.BEFORE, TransformSystems.EntityTrackerUpdate.class));
      this.states = new ConcurrentHashMap<>();
      this.places = new ConcurrentHashMap<>();
      this.rnd = new Random();
      this.npcWaveAt = new ConcurrentHashMap<>();
      this.neighbour = new ConcurrentHashMap<>();
      this.motion = new ConcurrentHashMap<>();
      this.forced = ConcurrentHashMap.newKeySet();
      this.close = new ConcurrentHashMap<>();
      this.light = var1;
   }

   @Nonnull
   public Set<Dependency<EntityStore>> getDependencies() {
      return this.deps;
   }

   @Nonnull
   public Query<EntityStore> getQuery() {
      return this.light ? Query.and(NPCComponent.getComponentType(), TransformComponent.getComponentType(), HeadRotation.getComponentType(), ModelComponent.getComponentType()) : Query.and(NPCComponent.getComponentType(), TransformComponent.getComponentType(), HeadRotation.getComponentType(), ModelComponent.getComponentType(), Query.or(TownVillagerBinding.getComponentType(), TownsfolkCharacterBinding.getComponentType()));
   }

   public void tick(float var1, int var2, @Nonnull ArchetypeChunk<EntityStore> var3, @Nonnull Store<EntityStore> var4, @Nonnull CommandBuffer<EntityStore> var5) {
      Config var6 = AetherhavenWalkPlugin.config();
      if (!this.light || this.isNeighbour(var6, var3, var2, var4)) {
         if (var6.look) {
            try {
               this.run(var6, var1, var2, var3, var4, var5);
            } catch (Throwable var8) {
               if (!this.warned) {
                  this.warned = true;
                  ((HytaleLogger.Api)((HytaleLogger.Api)LOG.atWarning()).withCause(var8)).log("[Aetherfolk] head-look problem (first occurrence shown; villagers keep their normal head meanwhile): " + String.valueOf(var8));
               }
            }
         }

      }
   }

   private boolean isNeighbour(Config var1, ArchetypeChunk<EntityStore> var2, int var3, Store<EntityStore> var4) {
      if (!var1.lookNeighbours) {
         return false;
      } else {
         var var5 = var2.getReferenceTo(var3);
         Boolean var6 = (Boolean)this.neighbour.get(var5);
         if (var6 == null) {
            boolean var7 = false;

            try {
               if (!NeighbourTalk.isAetherhavenOwn(var5, var4)) {
                  NeighbourTalk.RoleInfo var8 = NeighbourTalk.infoFor(var5, var4);
                  var7 = var8 != null && var8.eligible;
               }
            } catch (Throwable var9) {
            }

            var6 = var7;
            this.neighbour.put(var5, var6);
            if (this.neighbour.size() > 4096) {
               this.neighbour.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
            }
         }

         return var6;
      }
   }

   private static float eyeOf(ModelComponent var0) {
      try {
         return var0.getModel().getEyeHeight();
      } catch (Throwable var2) {
         return 1.6F;
      }
   }

   private int lookersOf(Object var1) {
      int var2 = 0;

      for(GazeBrain.Npc var4 : this.states.values()) {
         if ((var4.phase == 1 || var4.phase == 2) && var1.equals(var4.target)) {
            ++var2;
         }
      }

      return var2;
   }

   private void run(Config var1, float var2, int var3, ArchetypeChunk<EntityStore> var4, Store<EntityStore> var5, CommandBuffer<EntityStore> var6) {
      var var7 = var4.getReferenceTo(var3);
      if ((++this.tickCounter & 4095) == 0) {
         this.states.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
         this.places.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
         this.npcWaveAt.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
         this.motion.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
         this.forced.removeIf((var0) -> var0 == null || !var0.isValid());
         this.close.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
      }

      NPCComponent var8 = (NPCComponent)var4.getComponent(var3, NPCComponent.getComponentType());
      TransformComponent var9 = (TransformComponent)var4.getComponent(var3, TransformComponent.getComponentType());
      HeadRotation var10 = (HeadRotation)var4.getComponent(var3, HeadRotation.getComponentType());
      ModelComponent var11 = (ModelComponent)var4.getComponent(var3, ModelComponent.getComponentType());
      if (var8 != null && var9 != null && var10 != null && var11 != null) {
         Vector3d var12 = var9.getPosition();
         double var13 = var12.x;
         double var15 = var12.y + (double)eyeOf(var11);
         double var17 = var12.z;
         double[] var19 = (double[])this.places.get(var7);
         if (var19 == null) {
            this.places.put(var7, new double[]{var13, var15, var17});
         } else {
            var19[0] = var13;
            var19[1] = var15;
            var19[2] = var17;
         }

         GazeBrain.Npc var20 = (GazeBrain.Npc)this.states.get(var7);
         long var21 = System.currentTimeMillis();
         if (var20 == null) {
            UUIDComponent var23 = (UUIDComponent)var4.getComponent(var3, UUIDComponent.getComponentType());
            long var24 = var23 != null ? var23.getUuid().getMostSignificantBits() ^ var23.getUuid().getLeastSignificantBits() : (long)var7.hashCode();
            var20 = new GazeBrain.Npc(GazeBrain.curiosityFor(var24));
            var20.nextCheck = var21 + (long)(var7.hashCode() & 255);
            this.states.put(var7, var20);
         }

         boolean var36 = this.standing(var7, var12, var21);
         if (this.focus(var1, var2, var4, var3, var5, var6, var7, var8, var9, var10, var11, var20, var13, var15, var17, var21, var36)) {
            return;
         }

         boolean var37 = var20.phase != 0;
         if (var37 || var21 >= var20.nextCheck) {
            if (!var37) {
               var20.nextCheck = var21 + 300L + (long)(var7.hashCode() & 127);
            }

            if (!this.announced) {
               this.announced = true;
               HytaleLogger.Api var10000 = (HytaleLogger.Api)LOG.atInfo();
               String var10001 = this.light ? "[Aetherfolk] head-look for friendly game NPCs is running (first one seen" : "[Aetherfolk] head-look is running (first villager seen";
               var10000.log(var10001 + (var1.lookTest ? "; TEST MODE: everyone in range looks at you" : "") + ")");
               this.statsAt = var21;
            }

            ++this.statTicks;
            double var25 = this.eligible(var1, var4, var3, var5, var8, var7);
            boolean var27 = var25 > (double)0.0F;
            if (var1.lookDebug && var21 - this.statsAt >= 60000L) {
               this.statsAt = var21;
               HytaleLogger.Api var42 = (HytaleLogger.Api)LOG.atInfo();
               long var44 = this.statTicks;
               var42.log("[Aetherfolk] head-look, last minute: villager ticks " + var44 + ", checks " + this.statChecks + " (not allowed " + this.statBlocked + ", busy " + this.statBusy + "), checks that saw something to look at " + this.statWithCands + " (players in range seen " + this.statPlayersSeen + "), glances started " + this.statGlances + ", always-looks started " + this.statForced + ", head writes " + this.statHeadWrites + " (head pulled away by the game: " + this.statPulled + "), villagers known " + this.states.size());
               this.statForced = 0L;
               this.statTicks = this.statChecks = this.statBlocked = this.statBusy = this.statWithCands = this.statGlances = this.statHeadWrites = this.statPlayersSeen = this.statPulled = 0L;
            }

            if (!var37) {
               ++this.statChecks;
               if (!var27) {
                  ++this.statBlocked;
               } else if (var25 < (double)1.0F) {
                  ++this.statBusy;
               }
            }

            if (!var27) {
               if (var37) {
                  this.stopEyes(var20, var7, var8, var6);
                  GazeBrain.finished(var20);
                  var20.cooldownUntil = var21 + 3000L;
               }
            } else {
               double var28 = (double)var9.getRotation().yaw();
               var var30 = var37 ? this.currentTarget(var20, var5) : this.candidates(var1, var7, var12, var5, var20, var21);
               if (!var37) {
                  if (var30.isEmpty()) {
                     return;
                  }

                  ++this.statWithCands;

                  for(GazeBrain.Cand var32 : var30) {
                     if (var32.player) {
                        ++this.statPlayersSeen;
                     }
                  }
               }

               if (var37 && var20.phase == 2 && var20.targetPlayer && !var30.isEmpty() && var1.lookStayNear > (double)0.0F) {
                  GazeBrain.Cand var38 = (GazeBrain.Cand)var30.get(0);
                  double var40 = var38.x - var13;
                  double var34 = var38.z - var17;
                  if (var40 * var40 + var34 * var34 <= var1.lookStayNear * var1.lookStayNear && var21 - var20.startAt < (long)(var1.lookStayMax * (double)1000.0F)) {
                     var20.endAt = Math.max(var20.endAt, var21 + 600L);
                  }
               }

               boolean var39 = var20.phase != 0;
               GazeBrain.step(var20, var13, var15, var17, var28, var30, var21, this.rnd, var1, this::lookersOf, true, var25);
               if (var20.phase == 3 || var20.phase == 0) {
                  this.stopEyes(var20, var7, var8, var6);
               }

               if (var20.phase != 0) {
                  if (!var39) {
                     ++this.statGlances;
                  }

                  if (!var39 && !var20.targetPlayer && var20.phase == 1 && var20.target instanceof Ref) {
                     // GazeBrain.target holds either a player UUID or an entity-store Ref; this branch is the Ref case.
                     @SuppressWarnings("unchecked")
                     Ref<EntityStore> var41 = (Ref<EntityStore>)var20.target;
                     if (!Gossip.offer(var1, var7, var41, var5, var6) && var1.lookNpcWaveChance > (double)0.0F) {
                        this.greetNeighbour(var1, var4, var3, var7, var8, var6, var21);
                     }
                  }

                  if (!var39 && var1.lookDebug && this.logged++ < 60) {
                     HytaleLogger.Api var43 = (HytaleLogger.Api)LOG.atInfo();
                     String var45 = var20.targetPlayer ? "player" : "villager";
                     var43.log("[Aetherfolk] villager glances at a " + var45 + " (hold " + (var20.endAt - var20.startAt) + " ms)");
                  }

                  if (var20.phase == 1) {
                     this.updateEyes(var1, var20, var10, var7, var8, var11, var6, var13, var15, var17, var21);
                  } else {
                     ++this.statHeadWrites;
                     this.moveHead(var1, var2, var20, var10, var28, var13, var15, var17);
                     if (var20.phase == 2) {
                        this.updateEyes(var1, var20, var10, var7, var8, var11, var6, var13, var15, var17, var21);
                     }
                  }
               }
            }
         }
      }

   }

   private boolean standing(Ref<EntityStore> var1, Vector3d var2, long var3) {
      double[] var5 = (double[])this.motion.get(var1);
      if (var5 == null) {
         this.motion.put(var1, new double[]{var2.x, var2.z, (double)var3});
         return false;
      } else {
         double var6 = var2.x - var5[0];
         double var8 = var2.z - var5[1];
         if (var6 * var6 + var8 * var8 > 4.0E-4) {
            var5[0] = var2.x;
            var5[1] = var2.z;
            var5[2] = (double)var3;
         }

         return (double)var3 - var5[2] > (double)500.0F;
      }
   }

   private boolean focus(Config var1, float var2, ArchetypeChunk<EntityStore> var3, int var4, Store<EntityStore> var5, CommandBuffer<EntityStore> var6, Ref<EntityStore> var7, NPCComponent var8, TransformComponent var9, HeadRotation var10, ModelComponent var11, GazeBrain.Npc var12, double var13, double var15, double var17, long var19, boolean var21) {
      Object var22 = null;
      Ref<EntityStore> var23 = null;
      boolean var24 = true;
      double var25 = (double)0.0F;
      double var27 = (double)0.0F;
      double var29 = (double)0.0F;
      long var31 = 0L;

      try {
         var var33 = LookFocus.of(var7, var19);
         if (var33 != null) {
            TransformComponent var34 = (TransformComponent)var5.getComponent(var33, TransformComponent.getComponentType());
            UUIDComponent var35 = (UUIDComponent)var5.getComponent(var33, UUIDComponent.getComponentType());
            if (var34 != null && var35 != null) {
               Vector3d var36 = var34.getPosition();
               var22 = var35.getUuid();
               var23 = var33;
               var25 = var36.x;
               var27 = var36.y + playerEye(var33, var5);
               var29 = var36.z;
               var31 = LookFocus.until(var7) + var1.lookFocusTailMs;
            }
         }

         if (var22 == null) {
            var var50 = Gossip.partnerOf(var7);
            double[] var53 = var50 == null ? null : (double[])this.places.get(var50);
            if (var53 != null) {
               var22 = var50;
               var23 = var50;
               var24 = false;
               var25 = var53[0];
               var27 = var53[1];
               var29 = var53[2];
               var31 = var19 + 300L;
            }
         }

         if (var22 == null) {
            NpcReputationWaveState var51 = (NpcReputationWaveState)var5.getComponent(var7, NpcReputationWaveState.getComponentType());
            if (var51 != null && var51.isWaveActive(var19) && var51.hasWaveTarget()) {
               Vector3d var54 = var51.waveTarget();
               Ref<EntityStore> var57 = null;
               double var37 = (double)9.0F;
               var var39 = var5.getResource(EntityModule.get().getPlayerSpatialResourceType());
               if (var39 != null && var54 != null) {
                  List<Ref<EntityStore>> var40 = SpatialResource.getThreadLocalReferenceList();
                  var39.getSpatialStructure().collect(var54, (double)3.0F, var40);

                  for(var var42 : var40) {
                     TransformComponent var43 = var42 != null && var42.isValid() ? (TransformComponent)var5.getComponent(var42, TransformComponent.getComponentType()) : null;
                     if (var43 != null) {
                        double var44 = var43.getPosition().distanceSquared(var54);
                        if (var44 < var37) {
                           var37 = var44;
                           var57 = var42;
                        }
                     }
                  }
               }

               if (var57 != null) {
                  TransformComponent var61 = (TransformComponent)var5.getComponent(var57, TransformComponent.getComponentType());
                  UUIDComponent var63 = (UUIDComponent)var5.getComponent(var57, UUIDComponent.getComponentType());
                  if (var61 != null && var63 != null) {
                     Vector3d var64 = var61.getPosition();
                     var22 = var63.getUuid();
                     var23 = var57;
                     var25 = var64.x;
                     var27 = var64.y + playerEye(var57, var5);
                     var29 = var64.z;
                     var31 = var51.getWaveUntilMs() + var1.lookFocusTailMs;
                  }
               }
            }
         }

         if (var22 == null && var1.lookCloseRange > (double)0.0F) {
            var var52 = this.closePlayer(var1, var7, var3, var4, var5, var8, var9, var21, var19);
            TransformComponent var55 = var52 == null ? null : (TransformComponent)var5.getComponent(var52, TransformComponent.getComponentType());
            UUIDComponent var58 = var52 == null ? null : (UUIDComponent)var5.getComponent(var52, UUIDComponent.getComponentType());
            if (var55 != null && var58 != null) {
               Vector3d var60 = var55.getPosition();
               var22 = var58.getUuid();
               var23 = var52;
               var25 = var60.x;
               var27 = var60.y + playerEye(var52, var5);
               var29 = var60.z;
               var31 = var19 + 300L;
            }
         }
      } catch (Throwable var47) {
         return this.unforce(var7, var12, var19);
      }

      if (var22 == null) {
         return this.unforce(var7, var12, var19);
      } else {
         try {
            if (!Switches.npcs() || Alarm.PANIC.containsKey(var7) || NpcFaceVisuals.isInInteractionDialogue(var7, var8)) {
               return this.unforce(var7, var12, var19);
            }

            UUIDComponent var48 = (UUIDComponent)var3.getComponent(var4, UUIDComponent.getComponentType());
            if (var48 != null && RescueCampService.isTied(var48.getUuid())) {
               return this.unforce(var7, var12, var19);
            }
         } catch (Throwable var46) {
            return this.unforce(var7, var12, var19);
         }

         if (!this.forced.contains(var7) || !var22.equals(var12.target)) {
            if (var12.phase == 0 || var12.phase == 3) {
               var12.headInit = false;
            }

            this.forced.add(var7);
            ++this.statForced;
            var12.target = var22;
            var12.targetHandle = var23;
            var12.targetPlayer = var24;
            var12.startAt = var19;
            if (var1.lookDebug && this.logged++ < 60) {
               ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] villager looks at the " + (var24 ? "player" : "villager") + " it is " + (var24 ? "speaking, waving or reacting to, or who came close" : "chatting with"));
            }
         }

         var12.phase = 2;
         var12.tx = var25;
         var12.ty = var27;
         var12.tz = var29;
         var12.endAt = Math.max(var19 + 200L, var31);
         double var49 = (double)var9.getRotation().yaw();
         boolean var56 = var5.getComponent(var7, MountedComponent.getComponentType()) != null;
         if (var1.lookTurnBody && !this.light && var21 && !var56 && !Gossip.inChat(var7) && !ShopFollow.clerk(var7) && !WorldIdles.busy(var7)) {
            double var59 = (double)PhysicsMath.headingFromDirection(var25 - var13, var29 - var17);
            double var38 = GazeBrain.wrap(var59 - var49);
            double var62 = Math.toRadians(var1.lookMaxTurn);
            if (Math.abs(var38) > var62) {
               double var65 = Math.abs(var38) - var62 * (double)0.5F;
               double var66 = Math.min(var65, Math.toRadians((double)220.0F) * (double)Math.max(var2, 0.001F));
               var49 = GazeBrain.wrap(var49 + Math.signum(var38) * var66);
               var9.getRotation().setYaw((float)var49);
            }
         }

         ++this.statHeadWrites;
         this.moveHead(var1, var2, var12, var10, var49, var13, var15, var17);
         this.updateEyes(var1, var12, var10, var7, var8, var11, var6, var13, var15, var17, var19);
         return true;
      }
   }

   private Ref<EntityStore> closePlayer(Config var1, Ref<EntityStore> var2, ArchetypeChunk<EntityStore> var3, int var4, Store<EntityStore> var5, NPCComponent var6, TransformComponent var7, boolean var8, long var9) {
      Close var11 = this.close.get(var2);
      if (var11 != null && var9 < var11.until()) {
         Ref<EntityStore> var26 = var11.ref();
         return var26 != null && var26.isValid() ? var26 : null;
      } else {
         Ref<EntityStore> var12 = null;
         boolean var13 = var5.getComponent(var2, MountedComponent.getComponentType()) != null;
         VillagerAutonomyState var14 = (VillagerAutonomyState)var3.getComponent(var4, VillagerAutonomyState.getComponentType());
         boolean var15 = (var13 || var8) && (var14 == null || !var14.isFillingEnergy()) && !AhBusy.busy(var2, var5) && !Gossip.inChat(var2);
         if (var15) {
            var var16 = var5.getResource(EntityModule.get().getPlayerSpatialResourceType());
            if (var16 != null) {
               Vector3d var17 = var7.getPosition();
               List<Ref<EntityStore>> var18 = SpatialResource.getThreadLocalReferenceList();
               var16.getSpatialStructure().collect(var17, var1.lookCloseRange, var18);
               double var19 = Double.MAX_VALUE;

               for(var var22 : var18) {
                  TransformComponent var23 = var22 != null && var22.isValid() ? (TransformComponent)var5.getComponent(var22, TransformComponent.getComponentType()) : null;
                  if (var23 != null && !(Math.abs(var23.getPosition().y - var17.y) > (double)2.5F)) {
                     double var24 = var23.getPosition().distanceSquared(var17);
                     if (var24 < var19 && Sight.sees(var2, var17, var22, var5, (double)360.0F)) {
                        var19 = var24;
                        var12 = var22;
                     }
                  }
               }
            }
         }

         this.close.put(var2, new Close(var12, var9 + 300L));
         return var12;
      }
   }

   private boolean unforce(Ref<EntityStore> var1, GazeBrain.Npc var2, long var3) {
      if (this.forced.remove(var1) && var2.phase == 2) {
         var2.endAt = Math.min(var2.endAt, var3);
         var2.lastLooked.put(var2.target, var3);
      }

      return false;
   }

   private void greetNeighbour(Config var1, ArchetypeChunk<EntityStore> var2, int var3, Ref<EntityStore> var4, NPCComponent var5, CommandBuffer<EntityStore> var6, long var7) {
      try {
         if (var5 == null || var2.getComponent(var3, TownVillagerBinding.getComponentType()) == null) {
            return;
         }

         Long var9 = (Long)this.npcWaveAt.get(var4);
         if (var9 != null && var7 - var9 < 60000L) {
            return;
         }

         if (this.rnd.nextDouble() >= var1.lookNpcWaveChance) {
            return;
         }

         if (!Voice.take(var4, "neighbour wave", 2500L, var7)) {
            return;
         }

         this.npcWaveAt.put(var4, var7);
         NpcAnimationPlayback.play(var4, var5, AnimationSlot.Status, "Wave", var6);
         AhBusy.claimWave(var4, 2500L);
         if (var1.lookDebug && this.logged++ < 60) {
            ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] villager waves at another villager");
         }
      } catch (Throwable var10) {
      }

   }

   private static String eyeSet(int var0, int var1) {
      int var2 = (var0 + 2) * 3 + var1 + 1;
      String var3 = EYE_NAMES[var2];
      if (var3 == null) {
         String var10000 = var0 < 0 ? "m" + -var0 : String.valueOf(var0);
         var3 = "AetherhavenWalk_Eyes_X" + var10000 + "_Y" + (var1 < 0 ? "m" + -var1 : String.valueOf(var1));
         EYE_NAMES[var2] = var3;
      }

      return var3;
   }

   private void updateEyes(Config var1, GazeBrain.Npc var2, HeadRotation var3, Ref<EntityStore> var4, NPCComponent var5, ModelComponent var6, CommandBuffer<EntityStore> var7, double var8, double var10, double var12, long var14) {
      if (var1.eyes) {
         if (var2.eyesSupported == null) {
            boolean var16 = false;

            try {
               var16 = var6.getModel().getAnimationSetMap().containsKey(eyeSet(1, 0));
            } catch (Throwable var31) {
            }

            var2.eyesSupported = var16;
            if (!var16 && !this.eyeWarned) {
               this.eyeWarned = true;
               ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] eye animations are not on this villager model (only humans have them, or the asset pack did not load): no eye movement for those");
            }
         }

         if (var2.eyesSupported) {
            Rotation3f var32 = var3.getRotation();
            double var17 = var2.tx - var8;
            double var19 = var2.ty - var10;
            double var21 = var2.tz - var12;
            double var23 = Math.toDegrees(GazeBrain.wrap((double)(PhysicsMath.headingFromDirection(var17, var21) - var32.yaw())));
            double var25 = Math.toDegrees((double)(PhysicsMath.pitchFromDirection(var17, var19, var21) - var32.pitch()));
            double var27 = Math.abs(var23);
            int var29 = var27 < (double)5.0F ? 0 : (var27 < (double)17.0F ? 1 : 2);
            if (var23 < (double)0.0F) {
               var29 = -var29;
            }

            int var30 = Math.abs(var25) < (double)7.0F ? 0 : (var25 > (double)0.0F ? 1 : -1);
            if ((var29 != var2.eyeX || var30 != var2.eyeY) && var14 - var2.eyeChangedAt >= 160L) {
               var2.eyeChangedAt = var14;
               var2.eyeX = var29;
               var2.eyeY = var30;
               if (var29 == 0 && var30 == 0) {
                  this.stopEyes(var2, var4, var5, var7);
               } else if (!mouthBusy(var4, var7)) {
                  var2.eyesOn = true;
                  NpcAnimationPlayback.play(var4, var5, AnimationSlot.ServerAction, eyeSet(var29, var30), var7);
               }
            }
         }
      }

   }

   private void stopEyes(GazeBrain.Npc var1, Ref<EntityStore> var2, NPCComponent var3, CommandBuffer<EntityStore> var4) {
      var1.eyeX = 0;
      var1.eyeY = 0;
      if (var1.eyesOn) {
         var1.eyesOn = false;
         releaseEyes(var2, var3, var4);
      }

   }

   static void releaseEyes(Ref<EntityStore> var0, NPCComponent var1, CommandBuffer<EntityStore> var2) {
      var2.run((var2x) -> {
         try {
            if (var0 == null || !var0.isValid()) {
               return;
            }

            ActiveAnimationComponent var3 = (ActiveAnimationComponent)var2x.getComponent(var0, ActiveAnimationComponent.getComponentType());
            String[] var4 = var3 == null ? null : var3.getActiveAnimations();
            int var5 = AnimationSlot.ServerAction.ordinal();
            String var6 = var4 != null && var5 < var4.length ? var4[var5] : null;
            if (var6 != null && !var6.startsWith("AetherhavenWalk_Eyes_")) {
               return;
            }

            NPCComponent var7 = var1 != null ? var1 : (NPCComponent)var2x.getComponent(var0, NPCComponent.getComponentType());
            if (var7 != null) {
               var7.playAnimation(var0, AnimationSlot.ServerAction, (String)null, false, var2x);
            }

            if (var3 != null) {
               var3.setPlayingAnimation(AnimationSlot.ServerAction, (String)null);
            }
         } catch (Throwable var8) {
         }

      });
   }

   private static boolean mouthBusy(Ref<EntityStore> var0, CommandBuffer<EntityStore> var1) {
      try {
         ActiveAnimationComponent var2 = (ActiveAnimationComponent)var1.getComponent(var0, ActiveAnimationComponent.getComponentType());
         String[] var3 = var2 == null ? null : var2.getActiveAnimations();
         int var4 = AnimationSlot.ServerAction.ordinal();
         String var5 = var3 != null && var4 < var3.length ? var3[var4] : null;
         return var5 != null && !var5.startsWith("AetherhavenWalk_Eyes_");
      } catch (Throwable var6) {
         return false;
      }
   }

   private void moveHead(Config var1, float var2, GazeBrain.Npc var3, HeadRotation var4, double var5, double var7, double var9, double var11) {
      Rotation3f var13 = var4.getRotation();
      double var14;
      double var16;
      double var18;
      if (var3.phase == 2) {
         double var20 = var3.tx - var7;
         double var22 = var3.ty - var9;
         double var24 = var3.tz - var11;
         double var26 = (double)PhysicsMath.headingFromDirection(var20, var24);
         double var28 = Math.max(-Math.toRadians(var1.lookMaxTurn), Math.min(Math.toRadians(var1.lookMaxTurn), GazeBrain.wrap(var26 - var5)));
         double var30 = var1.eyes && !Boolean.FALSE.equals(var3.eyesSupported) ? var1.eyeHeadShare : (double)1.0F;
         var14 = var5 + var28 * var30;
         double var32 = (double)PhysicsMath.pitchFromDirection(var20, var22, var24);
         double var34 = Math.toRadians(var1.lookMaxPitch);
         var16 = Math.max(-var34, Math.min(var34, var32)) * var30;
         var18 = Math.toRadians(var1.lookTurnSpeed);
      } else {
         var14 = var5;
         var16 = (double)0.0F;
         var18 = Math.toRadians(var1.lookReturnSpeed);
      }

      if (!var3.headInit) {
         var3.headInit = true;
         var3.headYaw = (double)var13.yaw();
         var3.headPitch = (double)var13.pitch();
      } else if (Math.abs(GazeBrain.wrap((double)var13.yaw() - var3.headYaw)) > 0.05 || Math.abs((double)var13.pitch() - var3.headPitch) > 0.05) {
         ++this.statPulled;
      }

      double var36 = var3.headYaw;
      double var37 = var3.headPitch;
      double var38 = GazeBrain.wrap(var14 - var36);
      double var39 = var16 - var37;
      double var40 = Math.min((double)1.0F, (double)9.0F * (double)var2);
      double var41 = var18 * (double)var2;
      double var42 = Math.abs(var38) < 0.02 ? var38 : Math.max(-var41, Math.min(var41, var38 * var40));
      double var43 = Math.abs(var39) < 0.02 ? var39 : Math.max(-var41, Math.min(var41, var39 * var40));
      var3.headYaw = GazeBrain.wrap(var36 + var42);
      var3.headPitch = var37 + var43;
      var13.setYaw((float)var3.headYaw);
      var13.setPitch((float)var3.headPitch);
      if (var3.phase == 3 && Math.abs(var38) < 0.03 && Math.abs(var39) < 0.03) {
         GazeBrain.finished(var3);
      }

   }

   private double eligible(Config var1, ArchetypeChunk<EntityStore> var2, int var3, Store<EntityStore> var4, NPCComponent var5, Ref<EntityStore> var6) {
      double var7 = (double)1.0F;
      if (!Switches.npcs()) {
         return (double)0.0F;
      } else {
         VillagerAutonomyState var9 = (VillagerAutonomyState)var2.getComponent(var3, VillagerAutonomyState.getComponentType());
         if (var9 != null) {
            int var10 = var9.getPhase();
            if (var10 != 0 && var10 != 1) {
               if (!var1.lookWhenBusy || var1.lookBusyFactor <= (double)0.0F || var9.isFillingEnergy()) {
                  return (double)0.0F;
               }

               var7 = var1.lookBusyFactor;
            }
         }

         if (Alarm.PANIC.containsKey(var6)) {
            return (double)0.0F;
         } else if (AhBusy.busy(var6, var4)) {
            return (double)0.0F;
         } else {
            UUIDComponent var14 = (UUIDComponent)var2.getComponent(var3, UUIDComponent.getComponentType());
            if (var14 != null && RescueCampService.isTied(var14.getUuid())) {
               return (double)0.0F;
            } else if (!NpcFaceVisuals.isInInteractionDialogue(var6, var5)) {
               try {
                  StateSupport var11 = StateSupport.get(var6, var4);
                  String var12 = var11 == null ? null : var11.getStateName();
                  if (var12 != null && var12.regionMatches(true, 0, "flee", 0, 4)) {
                     return (double)0.0F;
                  }
               } catch (Throwable var13) {
               }

               return var7;
            } else {
               return (double)0.0F;
            }
         }
      }
   }

   private List<GazeBrain.Cand> currentTarget(GazeBrain.Npc var1, Store<EntityStore> var2) {
      ArrayList<GazeBrain.Cand> var3 = new ArrayList<>(1);
      if (var1.targetHandle != null) {
         Ref<EntityStore> var4 = var1.targetHandle;
         if (!var4.isValid()) {
            return var3;
         } else {
            if (var1.targetPlayer) {
               TransformComponent var5 = var2.getComponent(var4, TransformComponent.getComponentType());
               if (var5 != null) {
                  Vector3d var6 = var5.getPosition();
                  GazeBrain.Cand var7 = new GazeBrain.Cand(var1.target, var6.x, var6.y + playerEye(var4, var2), var6.z, true, false);
                  var7.handle = var4;
                  var3.add(var7);
               }
            } else {
               double[] var9 = (double[])this.places.get(var4);
               if (var9 != null) {
                  GazeBrain.Cand var10 = new GazeBrain.Cand(var1.target, var9[0], var9[1], var9[2], false, false);
                  var10.handle = var4;
                  var3.add(var10);
               }
            }

            return var3;
         }
      } else {
         return var3;
      }
   }

   private static double playerEye(Ref<EntityStore> var0, Store<EntityStore> var1) {
      try {
         return (double)ModelComponent.getEyeHeight(var0, var1) * 0.95;
      } catch (Throwable var3) {
         return (double)1.5F;
      }
   }

   private List<GazeBrain.Cand> candidates(Config var1, Ref<EntityStore> var2, Vector3d var3, Store<EntityStore> var4, GazeBrain.Npc var5, long var6) {
      ArrayList<GazeBrain.Cand> var8 = new ArrayList<>(4);
      var var9 = var4.getResource(EntityModule.get().getPlayerSpatialResourceType());
      if (var9 != null) {
         List<Ref<EntityStore>> var10 = SpatialResource.getThreadLocalReferenceList();
         var9.getSpatialStructure().collect(var3, var1.lookRange, var10);

         for(var var12 : var10) {
            if (var12 != null && var12.isValid()) {
               UUIDComponent var13 = (UUIDComponent)var4.getComponent(var12, UUIDComponent.getComponentType());
               TransformComponent var14 = (TransformComponent)var4.getComponent(var12, TransformComponent.getComponentType());
               if (var13 != null && var14 != null && Sight.sees(var2, var3, var12, var4, (double)220.0F)) {
                  Vector3d var15 = var14.getPosition();
                  boolean var16 = false;
                  ActiveAnimationComponent var17 = (ActiveAnimationComponent)var4.getComponent(var12, ActiveAnimationComponent.getComponentType());
                  if (var17 != null) {
                     String[] var18 = var17.getActiveAnimations();
                     int var19 = AnimationSlot.Emote.ordinal();
                     var16 = var18 != null && var19 < var18.length && var18[var19] != null && !var18[var19].isBlank();
                  }

                  GazeBrain.Cand var27 = new GazeBrain.Cand(var13.getUuid(), var15.x, var15.y + playerEye(var12, var4), var15.z, true, var16);
                  var27.handle = var12;
                  if (this.light) {
                     var27.chance = var1.lookNeighbourChance;
                  }

                  var8.add(var27);
               }
            }
         }
      }

      if (var1.lookNpcs && !this.light) {
         double var20 = var1.lookNpcRange * var1.lookNpcRange;

         for(var var23 : this.places.entrySet()) {
            if (!((Ref)var23.getKey()).equals(var2) && ((Ref)var23.getKey()).getStore() == var4) {
               double[] var24 = (double[])var23.getValue();
               double var25 = var24[0] - var3.x;
               double var26 = var24[2] - var3.z;
               if (var25 * var25 + var26 * var26 <= var20) {
                  GazeBrain.Cand var28 = new GazeBrain.Cand(var23.getKey(), var24[0], var24[1], var24[2], false, false);
                  var28.handle = var23.getKey();
                  var28.holdMin = (double)1.5F;
                  var28.holdMax = (double)2.5F;
                  var8.add(var28);
               }
            }
         }
      }

      if (var6 >= var5.cooldownUntil && !this.light) {
         Interests.add(var1, var8, var2, var3, var4, var5, var6);
      }

      var var21 = LookFocus.of(var2, System.currentTimeMillis());
      if (var21 != null) {
         var8.removeIf((var1x) -> !Objects.equals(var21, ((GazeBrain.Cand)var1x).handle));
      }

      return var8;
   }

   static final class Neighbours extends VillagerLookSystem {
      Neighbours() {
         super(true);
      }
   }

   /** Closest player found for a villager, cached until the given time. */
   private record Close(Ref<EntityStore> ref, long until) {
   }
}
