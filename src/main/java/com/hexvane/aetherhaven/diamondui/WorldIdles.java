package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.autonomy.VillagerAutonomyState;
import com.hexvane.aetherhaven.autonomy.VillagerAutonomySystem;
import com.hexvane.aetherhaven.autonomy.VillagerBlockUtil;
import com.hexvane.aetherhaven.autonomy.VillagerLifeVisuals;
import com.hexvane.aetherhaven.autonomy.WorkTravelRecovery;
import com.hexvane.aetherhaven.npc.NpcFaceVisuals;
import com.hexvane.aetherhaven.npc.NpcStandStill;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.builtin.mounts.MountedComponent;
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
import com.hypixel.hytale.protocol.BlockSoundEvent;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.physics.util.PhysicsMath;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

final class WorldIdles extends EntityTickingSystem<EntityStore> {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   private static final long WALK_LIMIT_MS = 15000L;
   private final Set<Dependency<EntityStore>> deps;
   private static final Map<Ref<EntityStore>, Idle> BY_REF = new ConcurrentHashMap<>();
   private static final Map<String, Ref<EntityStore>> TAKEN = new ConcurrentHashMap<>();
   private final Map<Ref<EntityStore>, Long> nextTry;
   private final Map<Ref<EntityStore>, double[]> still;
   private final Map<Ref<EntityStore>, Seat> seats;
   private final Random rnd;
   private boolean warned;
   private int logged;
   private int sweep;
   private final Set<String> blocksLogged;

   WorldIdles() {
      this.deps = Set.of(new SystemDependency<>(Order.AFTER, VillagerAutonomySystem.class));
      this.nextTry = new ConcurrentHashMap<>();
      this.still = new ConcurrentHashMap<>();
      this.seats = new ConcurrentHashMap<>();
      this.rnd = new Random();
      this.blocksLogged = ConcurrentHashMap.newKeySet();
   }

   static boolean busy(Ref<EntityStore> var0) {
      return !BY_REF.isEmpty() && BY_REF.containsKey(var0);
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
      var var7 = var3.getReferenceTo(var2);

      try {
         if ((++this.sweep & 4095) == 0) {
            BY_REF.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
            TAKEN.values().removeIf((var0) -> var0 == null || !var0.isValid() || !BY_REF.containsKey(var0));
            this.nextTry.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
            this.still.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
            this.seats.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
         }

         NPCComponent var8 = (NPCComponent)var3.getComponent(var2, NPCComponent.getComponentType());
         TransformComponent var9 = (TransformComponent)var3.getComponent(var2, TransformComponent.getComponentType());
         VillagerAutonomyState var10 = (VillagerAutonomyState)var3.getComponent(var2, VillagerAutonomyState.getComponentType());
         if (var8 == null || var9 == null || var10 == null) {
            return;
         }

         long var11 = System.currentTimeMillis();
         Idle var13 = (Idle)BY_REF.get(var7);
         boolean var14 = !var6.worldIdles || !Switches.npcs();
         if (var13 != null) {
            this.run(var6, var7, var8, var9, var10, var13, var4, var5, var11, var14);
            return;
         }

         if (var14) {
            return;
         }

         boolean var15 = this.standing(var7, var9.getPosition(), var11);
         if (var4.getComponent(var7, MountedComponent.getComponentType()) != null) {
            this.seated(var6, var7, var8, var10, var4, var11);
            return;
         }

         Long var16 = (Long)this.nextTry.get(var7);
         if (var16 == null) {
            this.nextTry.put(var7, var11 + 5000L + (long)this.rnd.nextInt(15000));
            return;
         }

         if (var11 < var16) {
            return;
         }

         this.nextTry.put(var7, var11 + (long)(var6.idleCheckSeconds * (double)1000.0F * (0.7 + 0.6 * this.rnd.nextDouble())));
         if (!var15 || var10.getPhase() != 0 || !free(var7, var8, var4, var11)) {
            return;
         }

         World var17 = ((EntityStore)var4.getExternalData()).getWorld();
         if (var17 == null) {
            return;
         }

         float var18 = Thoughts.dayProgress(var4);
         boolean var19 = var18 >= 0.85F || var18 < 0.05F;
         boolean var20 = var18 >= 0.24F && var18 < 0.32F;
         if ((var19 || var20) && this.rnd.nextDouble() < var6.idleYawnChance) {
            try {
               long var27 = VillagerLifeVisuals.ambient(var7, var19 ? "Sleepy" : "Stretch", var4);
               Voice.hold(var7, var19 ? "yawn" : "stretch", Math.max(1500L, var27), var11);
               AhBusy.ourTurn(var7, Math.max(1500L, var27));
            } catch (Throwable var24) {
            }

            return;
         }

         Spot var21 = null;
         if (this.rnd.nextDouble() < var6.propInspectChance * Reactions.lively(var4, var7, var11)) {
            int[] var22 = Interests.takePlaced(var17, var9.getPosition(), var6.idleRange, var11, var6.interestPropMinutes);
            Vector3d var23 = var22 == null ? null : standBeside(var17, var22[0], var22[1], var22[2], var9.getPosition());
            if (var23 != null) {
               var21 = new Spot(var17.getName() + ":" + var22[0] + "," + var22[1] + "," + var22[2], var23, (double)var22[0] + (double)0.5F, (double)var22[2] + (double)0.5F, "Inspect", "newly placed block", var22[0], var22[1], var22[2]);
            }
         }

         if (var21 == null) {
            if (this.rnd.nextDouble() >= var6.idleChance) {
               return;
            }

            var21 = this.find(var6, var17, var9.getPosition(), Thoughts.dayProgress(var4));
         }

         if (var21 == null) {
            return;
         }

         var13 = new Idle();
         var13.stage = 1;
         var13.stand = var21.stand();
         var13.faceX = var21.fx();
         var13.faceZ = var21.fz();
         var13.gesture = var21.gesture();
         var13.spot = var21.key();
         var13.quick = var21.block().startsWith("newly");
         var13.bx = var21.bx();
         var13.by = var21.by();
         var13.bz = var21.bz();
         var13.startedAt = var11;
         BY_REF.put(var7, var13);
         TAKEN.put(var21.key(), var7);
         var10.setNextDecisionEpochMs(var11 + 15000L + 2000L);
         var10.setPathFailureReason("IDLE");
         var5.putComponent(var7, VillagerAutonomyState.getComponentType(), var10);
         if (var6.lookDebug && this.logged++ < 40) {
            HytaleLogger.Api var10000 = (HytaleLogger.Api)LOG.atInfo();
            String var10001 = var8.getRoleName();
            var10000.log("[Aetherfolk] idle: " + var10001 + " walks to a " + var21.block() + " to " + var21.gesture() + " (" + Math.round(Math.sqrt(var21.stand().distanceSquared(var9.getPosition()))) + " blocks)");
         }
      } catch (Throwable var25) {
         BY_REF.remove(var7);
         if (!this.warned) {
            this.warned = true;
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] world idles problem (first shown; villagers carry on with Aetherhaven's day): " + String.valueOf(var25));
         }
      }

   }

   private static boolean free(Ref<EntityStore> var0, NPCComponent var1, Store<EntityStore> var2, long var3) {
      return !NpcFaceVisuals.isInInteractionDialogue(var0, var1) && !Gossip.inChat(var0) && !Alarm.PANIC.containsKey(var0) && !AhBusy.busy(var0, var2) && Voice.free(var0, var3) && !Bubbles.speaking(var0);
   }

   private boolean standing(Ref<EntityStore> var1, Vector3d var2, long var3) {
      double[] var5 = (double[])this.still.get(var1);
      if (var5 == null) {
         this.still.put(var1, new double[]{var2.x, var2.z, (double)var3});
         return false;
      } else {
         double var6 = var2.x - var5[0];
         double var8 = var2.z - var5[1];
         if (var6 * var6 + var8 * var8 > 0.0025) {
            var5[0] = var2.x;
            var5[1] = var2.z;
            var5[2] = (double)var3;
         }

         return (double)var3 - var5[2] > (double)2500.0F;
      }
   }

   private void run(Config var1, Ref<EntityStore> var2, NPCComponent var3, TransformComponent var4, VillagerAutonomyState var5, Idle var6, Store<EntityStore> var7, CommandBuffer<EntityStore> var8, long var9, boolean var11) {
      boolean var12 = var5.getPhase() != 0;
      if (!var11 && !var12 && !NpcFaceVisuals.isInInteractionDialogue(var2, var3) && !Gossip.inChat(var2) && !Alarm.PANIC.containsKey(var2)) {
         Vector3d var13 = var4.getPosition();
         if (var6.stage == 1) {
            double var26 = var13.x - var6.stand.x;
            double var27 = var13.z - var6.stand.z;
            if (var26 * var26 + var27 * var27 <= 0.36 && Math.abs(var13.y - var6.stand.y) < 1.2) {
               var6.stage = 2;
               var6.until = var6.quick ? var9 + 5000L + (long)this.rnd.nextInt(4000) : var9 + (long)((var1.idleMinSeconds + this.rnd.nextDouble() * Math.max((double)0.0F, var1.idleMaxSeconds - var1.idleMinSeconds)) * (double)1000.0F);
               var6.nextGesture = var9 + 300L;
               NpcStandStill.hold(var2, var7, var3, var6.stand, var8);
               if (!var6.quick && var1.bubbles && this.rnd.nextDouble() < 0.4 && Thoughts.nearestPlayer(var7, var13, var1.bubbleThoughtRange) >= (double)0.0F) {
                  boolean var28 = "Read".equals(var6.gesture) || "Ponder".equals(var6.gesture) || "Fidget".equals(var6.gesture) || "LookAround".equals(var6.gesture);
                  String var19 = LineBook.pick(LineBook.who(var2, var7), var28 ? "t_sit" : "t_craft", this.rnd);
                  World var33 = ((EntityStore)var7.getExternalData()).getWorld();
                  if (var19 != null && var33 != null) {
                     var33.execute(() -> {
                        if (var2.isValid() && !Bubbles.speaking(var2)) {
                           Bubbles.show(var2, var33, var2, (UUID)null, var19, Bubbles.Kind.THOUGHT, false);
                        }

                     });
                  }
               }

               if (var6.quick && var1.bubbles && this.rnd.nextDouble() < (double)0.5F && Thoughts.nearestPlayer(var7, var13, var1.bubbleLineRange) >= (double)0.0F) {
                  String var29 = LineBook.pick(LineBook.who(var2, var7), "r_placed", this.rnd);
                  World var30 = ((EntityStore)var7.getExternalData()).getWorld();
                  if (var29 != null && var30 != null) {
                     var30.execute(() -> {
                        if (var2.isValid() && !Bubbles.speaking(var2)) {
                           Bubbles.show(var2, var30, var2, (UUID)null, var29, Bubbles.Kind.WALKBY, true);
                        }

                     });
                  }
               }

            } else if (var9 - var6.startedAt > 15000L) {
               this.end(var1, var2, var3, var5, var6, var7, var8, var9, false);
            } else {
               if (!var1.noTeleport) {
                  WorkTravelRecovery.keepMoving(var2, var7, var8, var3, var13, var6.stand, var9);
               }

               var3.setLeashPoint(new Vector3d(var6.stand));
               VillagerAutonomySystem.applyAutonomyRoleState(var2, var3, var8);
               var8.putComponent(var2, NPCComponent.getComponentType(), var3);
               var5.setNextDecisionEpochMs(Math.max(var5.getNextDecisionEpochMs(), var9 + 3000L));
               var8.putComponent(var2, VillagerAutonomyState.getComponentType(), var5);
            }
         } else {
            NpcStandStill.maintainHold(var2, var3, var6.stand, var8);
            double var14 = (double)PhysicsMath.headingFromDirection(var6.faceX - var13.x, var6.faceZ - var13.z);
            double var16 = (double)var4.getRotation().yaw();
            double var18 = GazeBrain.wrap(var14 - var16);
            if (Math.abs(var18) > 0.05) {
               double var20 = Math.toRadians((double)240.0F) * 0.05;
               var4.getRotation().setYaw((float)GazeBrain.wrap(var16 + (Math.abs(var18) <= var20 ? var18 : Math.signum(var18) * var20)));
            }

            var5.setNextDecisionEpochMs(Math.max(var5.getNextDecisionEpochMs(), var6.until + 1500L));
            var8.putComponent(var2, VillagerAutonomyState.getComponentType(), var5);
            if (var9 >= var6.until) {
               this.end(var1, var2, var3, var5, var6, var7, var8, var9, true);
            } else {
               if (var1.idleSounds && var6.gestured && var9 >= var6.nextSound) {
                  World var31 = ((EntityStore)var7.getExternalData()).getWorld();
                  if (var31 != null) {
                     switch (var6.gesture) {
                        case "Sweep":
                           NpcSounds.block(var31, (int)Math.floor(var13.x), (int)Math.floor(var13.y - 0.05), (int)Math.floor(var13.z), BlockSoundEvent.Walk, 0.35F, var7);
                           var6.nextSound = var9 + 700L + (long)this.rnd.nextInt(500);
                           break;
                        case "Tend":
                           if (!NpcSounds.block(var31, var6.bx, var6.by, var6.bz, BlockSoundEvent.Harvest, 0.4F, var7)) {
                              NpcSounds.block(var31, var6.bx, var6.by, var6.bz, BlockSoundEvent.Walk, 0.4F, var7);
                           }

                           var6.nextSound = var9 + 1600L + (long)this.rnd.nextInt(1400);
                           break;
                        case "Read":
                           var6.nextSound = var6.until;
                           break;
                        default:
                           NpcSounds.interact(var31, var6.bx, var6.by, var6.bz, 0.5F, var7);
                           var6.nextSound = var9 + 2200L + (long)this.rnd.nextInt(2000);
                     }
                  }
               }

               if (var9 >= var6.nextGesture && Math.abs(var18) < (double)0.5F) {
                  boolean var32 = "Read".equals(var6.gesture) || "Sweep".equals(var6.gesture) || "Mix".equals(var6.gesture);
                  if (var32 && var6.gestured) {
                     var6.nextGesture = var6.until;
                     return;
                  }

                  long var34 = 3000L;

                  try {
                     var34 = Math.max(1500L, VillagerLifeVisuals.ambient(var2, var6.gesture, var7));
                  } catch (Throwable var25) {
                  }

                  var6.gestured = true;
                  long var23 = var32 ? var6.until - var9 : var34;
                  Voice.hold(var2, "idle", var23, var9);
                  AhBusy.ourTurn(var2, var23);
                  var6.nextGesture = var9 + var34 + 600L + (long)this.rnd.nextInt(2500);
               }

            }
         }
      } else {
         this.end(var1, var2, var3, var5, var6, var7, var8, var9, false);
      }
   }

   private void end(Config var1, Ref<EntityStore> var2, NPCComponent var3, VillagerAutonomyState var4, Idle var5, Store<EntityStore> var6, CommandBuffer<EntityStore> var7, long var8, boolean var10) {
      BY_REF.remove(var2);
      TAKEN.remove(var5.spot, var2);

      try {
         if (var5.gestured) {
            VillagerLifeVisuals.endAmbient(var2, var6);
         }
      } catch (Throwable var12) {
      }

      Voice.clear(var2);
      if (var4.getPhase() == 0) {
         NpcStandStill.release(var2, (NPCComponent)var3, var7);
         if ("IDLE".equals(var4.getPathFailureReason())) {
            var4.setPathFailureReason("");
         }

         var4.setNextDecisionEpochMs(var8 + 400L);
         var7.putComponent(var2, VillagerAutonomyState.getComponentType(), var4);
      }

      this.nextTry.put(var2, var8 + (long)(var1.idleCheckSeconds * (double)1000.0F * (var10 ? (double)2.0F : (double)1.0F)));
   }

   private void seated(Config var1, Ref<EntityStore> var2, NPCComponent var3, VillagerAutonomyState var4, Store<EntityStore> var5, long var6) {
      Seat var8 = (Seat)this.seats.computeIfAbsent(var2, (var3x) -> {
         Seat var4x = new Seat();
         var4x.nextAt = var6 + 4000L + (long)this.rnd.nextInt(12000);
         return var4x;
      });
      if (!var8.on) {
         if (var6 >= var8.nextAt) {
            var8.nextAt = var6 + (long)(var1.seatIdleSeconds * (double)1000.0F * (0.6 + 0.8 * this.rnd.nextDouble()));
            if (!var4.isFillingEnergy() && free(var2, var3, var5, var6)) {
               double var10 = this.rnd.nextDouble();
               String var9 = var10 < 0.45 ? "Read" : (var10 < 0.7 ? "Ponder" : (var10 < 0.85 ? "Fidget" : "LookAround"));

               long var12;
               try {
                  var12 = VillagerLifeVisuals.ambient(var2, var9, var5);
               } catch (Throwable var17) {
                  return;
               }

               boolean var14 = var9.equals("Read");
               long var15 = var14 ? 15000L + (long)this.rnd.nextInt(15000) : Math.max(1500L, var12);
               var8.on = true;
               var8.until = var6 + var15;
               Voice.hold(var2, "seated " + var9, var15, var6);
               AhBusy.ourTurn(var2, var15);
               if (var1.lookDebug && this.logged++ < 40) {
                  ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] idle: a seated villager plays " + var9 + " (" + var15 / 1000L + " s)");
               }

            }
         }
      } else {
         if (var6 >= var8.until || NpcFaceVisuals.isInInteractionDialogue(var2, var3) || Alarm.PANIC.containsKey(var2) || var4.isFillingEnergy()) {
            this.stopSeat(var8, var2, var5, var6);
         }

      }
   }

   private void stopSeat(Seat var1, Ref<EntityStore> var2, Store<EntityStore> var3, long var4) {
      var1.on = false;

      try {
         VillagerLifeVisuals.endAmbient(var2, var3);
      } catch (Throwable var7) {
      }

   }

   private Spot find(Config var1, World var2, Vector3d var3, float var4) {
      int var5 = (int)Math.round(var1.idleRange);
      int var6 = (int)Math.floor(var3.x);
      int var7 = (int)Math.floor(var3.y + 0.01);
      int var8 = (int)Math.floor(var3.z);
      ArrayList<Spot> var9 = new ArrayList<>();

      for(int var10 = var6 - var5; var10 <= var6 + var5; ++var10) {
         for(int var11 = var8 - var5; var11 <= var8 + var5; ++var11) {
            if ((var10 - var6) * (var10 - var6) + (var11 - var8) * (var11 - var8) <= var5 * var5) {
               for(int var12 = var7 - 1; var12 <= var7 + 1; ++var12) {
                  BlockType var13 = ChunkSectionBlockUtil.blockType(var2, var10, var12, var11);
                  if (var13 != null && var13 != BlockType.EMPTY && var13.getId() != null) {
                     String var14 = var13.getId().toLowerCase(Locale.ROOT);
                     String var15 = gestureFor(var1, var14, var4);
                     if (var15 != null && ChunkSectionBlockUtil.filler(var2, var10, var12, var11) == 0) {
                        String var16 = var2.getName() + ":" + var10 + "," + var12 + "," + var11;
                        if (!TAKEN.containsKey(var16)) {
                           Vector3d var17 = standBeside(var2, var10, var12, var11, var3);
                           if (var17 != null) {
                              if (var1.lookDebug && this.blocksLogged.size() < 60 && this.blocksLogged.add(var14)) {
                                 HytaleLogger.Api var10000 = (HytaleLogger.Api)LOG.atInfo();
                                 String var10001 = var13.getId();
                                 var10000.log("[Aetherfolk] idle: block " + var10001 + " -> " + var15);
                              }

                              var9.add(new Spot(var16, var17, (double)var10 + (double)0.5F, (double)var11 + (double)0.5F, var15, var13.getId(), var10, var12, var11));
                           }
                        }
                     }
                  }
               }
            }
         }
      }

      if (var9.isEmpty()) {
         return null;
      } else {
         var var18 = var9.stream().filter((var2x) -> var4 >= 0.7F && var4 < 0.8F && has(var2x.block().toLowerCase(Locale.ROOT), var1.idleLamp) || var4 >= 0.24F && var4 < 0.36F && has(var2x.block().toLowerCase(Locale.ROOT), var1.idleDoor)).toList();
         if (!var18.isEmpty() && this.rnd.nextDouble() < (double)0.75F) {
            return (Spot)var18.get(this.rnd.nextInt(var18.size()));
         } else {
            return (Spot)var9.get(this.rnd.nextInt(var9.size()));
         }
      }
   }

   static String gestureFor(Config var0, String var1) {
      return gestureFor(var0, var1, 0.5F);
   }

   static String gestureFor(Config var0, String var1, float var2) {
      if (var2 >= 0.7F && var2 < 0.8F && has(var1, var0.idleLamp)) {
         return "Tend";
      } else if (var2 >= 0.24F && var2 < 0.36F && has(var1, var0.idleDoor)) {
         return "Sweep";
      } else if (has(var1, var0.idleRead)) {
         return "Read";
      } else if (has(var1, var0.idleMix)) {
         return "Mix";
      } else if (has(var1, var0.idleCraft)) {
         return "Craft";
      } else if (has(var1, var0.idleInspect)) {
         return "Inspect";
      } else {
         return has(var1, var0.idleTend) ? "Tend" : null;
      }
   }

   private static boolean has(String var0, String var1) {
      if (var1 != null && !var1.isBlank()) {
         String[] var2 = var1.split(",");
         int var3 = var2.length;
         int var4 = 0;

         while(true) {
            if (var4 >= var3) {
               return false;
            }

            String var5 = var2[var4];
            String var6 = var5.trim().toLowerCase(Locale.ROOT);
            if (!var6.isEmpty()) {
               if (var6.endsWith("_")) {
                  if (var0.startsWith(var6)) {
                     break;
                  }
               } else if (var0.contains(var6)) {
                  break;
               }
            }

            ++var4;
         }

         return true;
      } else {
         return false;
      }
   }

   private static Vector3d standBeside(World var0, int var1, int var2, int var3, Vector3d var4) {
      Vector3d var5 = null;
      double var6 = Double.MAX_VALUE;
      int[][] var8 = new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

      for(int[] var12 : var8) {
         int var13 = var1 + var12[0];
         int var14 = var3 + var12[1];

         for(int var15 = (int)Math.floor(var4.y + 0.01) - 1; var15 <= (int)Math.floor(var4.y + 0.01) + 1; ++var15) {
            if (VillagerBlockUtil.isNpcStandColumn(var0, var13, var15, var14)) {
               double var16 = VillagerBlockUtil.resolveFeetYForStandCell(var0, var13, var15, var14);
               if (!(Math.abs(var16 - var4.y) > 1.1)) {
                  Vector3d var18 = new Vector3d((double)var13 + (double)0.5F, var16, (double)var14 + (double)0.5F);
                  double var19 = var18.distanceSquared(var4);
                  if (var19 < var6) {
                     var6 = var19;
                     var5 = var18;
                  }
                  break;
               }
            }
         }
      }

      return var5;
   }

   private static final class Idle {
      int stage;
      Vector3d stand;
      double faceX;
      double faceZ;
      String gesture;
      String spot;
      long startedAt;
      long until;
      long nextGesture;
      boolean gestured;
      boolean quick;
      int bx;
      int by;
      int bz;
      long nextSound;
   }

   private static final class Seat {
      long nextAt;
      long until;
      boolean on;
   }

   private static record Spot(String key, Vector3d stand, double fx, double fz, String gesture, String block, int bx, int by, int bz) {
   }
}
