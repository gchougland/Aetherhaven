package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.autonomy.VillagerAutonomyState;
import com.hexvane.aetherhaven.autonomy.VillagerAutonomySystem;
import com.hexvane.aetherhaven.npc.NpcAnimationPlayback;
import com.hexvane.aetherhaven.npc.NpcFaceVisuals;
import com.hexvane.aetherhaven.npc.NpcStandStill;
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
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.AnimationSlot;
import com.hypixel.hytale.server.core.entity.AnimationUtils;
import com.hypixel.hytale.server.core.entity.nameplate.Nameplate;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.physics.util.PhysicsMath;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

final class Gossip {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   static final double MAX_DISTANCE = (double)5.5F;
   static final long MIN_MS = 6000L;
   static final long MAX_MS = 11000L;
   static final long COOLDOWN_MS = 90000L;
   static final long HARD_LIMIT_MS = 40000L;
   static final String[][] MOODS = new String[][]{{"Greet,Agree,Story,Laugh,Explain", "Heart,Star"}, {"Story,Explain,Question,Surprise,Explain", "Surprise,Surprise,Heart"}, {"Explain,Disagree,Story,Disagree", "Sigh,Gloom,Angry"}};
   private static final int[] MOOD_WEIGHTS = new int[]{55, 30, 15};
   private static final Map<Ref<EntityStore>, Session> BY_REF = new ConcurrentHashMap<>();
   private static final Map<Ref<EntityStore>, Long> COOL = new ConcurrentHashMap<>();
   private static final Random RND = new Random();
   static final AtomicInteger CHATS = new AtomicInteger();
   private static final AtomicInteger LOGGED = new AtomicInteger();
   private static volatile boolean started;
   private static int sweep;
   private static final Map<String, Long> TALKED = new ConcurrentHashMap<>();

   private Gossip() {
   }

   static synchronized void start(Config var0) {
      if (!started && var0 != null) {
         started = true;

         try {
            EntityStore.REGISTRY.registerSystem(new Tick());
         } catch (Throwable var2) {
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] villager chats could not register their system: " + String.valueOf(var2));
         }

      }
   }

   static int pickMood(Random var0) {
      int var1 = var0.nextInt(100);
      int var2 = 0;

      for(int var3 = 0; var3 < MOOD_WEIGHTS.length; ++var3) {
         var2 += MOOD_WEIGHTS[var3];
         if (var1 < var2) {
            return var3;
         }
      }

      return 0;
   }

   static long length(Random var0) {
      return 6000L + (long)(var0.nextDouble() * (double)5000.0F);
   }

   static long turn(Random var0) {
      return 2200L + (long)(var0.nextDouble() * (double)1600.0F);
   }

   static boolean closeEnough(Vector3d var0, Vector3d var1) {
      return Math.hypot(var0.x - var1.x, var0.z - var1.z) <= (double)5.5F && Math.abs(var0.y - var1.y) < (double)2.0F;
   }

   static String villagerName(Ref<EntityStore> var0, Store<EntityStore> var1) {
      try {
         Nameplate var2 = var0 != null && var0.isValid() ? (Nameplate)var1.getComponent(var0, Nameplate.getComponentType()) : null;
         String var3 = var2 == null ? null : var2.getText();
         if (var3 == null) {
            return null;
         } else {
            var3 = var3.replaceAll("<[^>]*>", "").trim();
            if (!var3.isEmpty() && var3.length() <= 40) {
               String var4 = var3.split("\\s+")[0];
               return var4.isEmpty() ? null : var4;
            } else {
               return null;
            }
         }
      } catch (Throwable var5) {
         return null;
      }
   }

   static boolean finished(Session var0, long var1) {
      return var0.said >= var0.words.length && var1 >= var0.lineEndsAt && (var1 >= var0.endsAt || var1 - var0.lineEndsAt > 1500L);
   }

   private static String pairKey(Ref<EntityStore> var0, Ref<EntityStore> var1, Store<EntityStore> var2) {
      String var3 = LineBook.who(var0, var2).own();
      String var4 = LineBook.who(var1, var2).own();
      if (!var3.equals("all") && !var4.equals("all")) {
         return var3.compareTo(var4) < 0 ? var3 + "|" + var4 : var4 + "|" + var3;
      } else {
         return null;
      }
   }

   private static String playerNear(Store<EntityStore> var0, Vector3d var1) {
      try {
         Config var2 = AetherhavenWalkPlugin.config();
         var var3 = WalkBy.playersNear(var0, var1, var2.bubbleLineRange);
         if (var3.isEmpty()) {
            return null;
         } else if (!var2.bubbleNames) {
            return "";
         } else {
            PlayerRef var4 = (PlayerRef)var0.getComponent(((WalkBy.Near)var3.get(0)).ref(), PlayerRef.getComponentType());
            String var5 = var4 == null ? null : var4.getUsername();
            return var5 != null && !var5.isBlank() ? var5.trim() : "";
         }
      } catch (Throwable var6) {
         return null;
      }
   }

   static boolean inChat(Ref<EntityStore> var0) {
      return !BY_REF.isEmpty() && BY_REF.containsKey(var0);
   }

   static Ref<EntityStore> partnerOf(Ref<EntityStore> var0) {
      if (!BY_REF.isEmpty() && var0 != null) {
         Session var1 = (Session)BY_REF.get(var0);
         if (var1 != null && !var1.over) {
            return var0.equals(var1.a) ? var1.b : var1.a;
         } else {
            return null;
         }
      } else {
         return null;
      }
   }

   static void clearForTests() {
      BY_REF.clear();
      COOL.clear();
   }

   static boolean offer(Config var0, Ref<EntityStore> var1, Ref<EntityStore> var2, Store<EntityStore> var3, CommandBuffer<EntityStore> var4) {
      try {
         if (Switches.npcs() && !(var0.lookNpcChatChance <= (double)0.0F) && var1 != null && var2 != null && !var1.equals(var2) && var1.isValid() && var2.isValid() && started) {
            long var5 = System.currentTimeMillis();
            if (!inChat(var1) && !inChat(var2) && !coolingDown(var1, var5) && !coolingDown(var2, var5) && !(RND.nextDouble() >= var0.lookNpcChatChance)) {
               if (free(var1, var3) && free(var2, var3) && Voice.free(var1, var5) && Voice.free(var2, var5)) {
                  TransformComponent var7 = (TransformComponent)var3.getComponent(var1, TransformComponent.getComponentType());
                  TransformComponent var8 = (TransformComponent)var3.getComponent(var2, TransformComponent.getComponentType());
                  NPCComponent var9 = (NPCComponent)var3.getComponent(var1, NPCComponent.getComponentType());
                  NPCComponent var10 = (NPCComponent)var3.getComponent(var2, NPCComponent.getComponentType());
                  VillagerAutonomyState var11 = (VillagerAutonomyState)var3.getComponent(var1, VillagerAutonomyState.getComponentType());
                  VillagerAutonomyState var12 = (VillagerAutonomyState)var3.getComponent(var2, VillagerAutonomyState.getComponentType());
                  if (var7 != null && var8 != null && var9 != null && var10 != null && var11 != null && var12 != null && closeEnough(var7.getPosition(), var8.getPosition())) {
                     long var13 = length(RND);
                     Vector3d var15 = new Vector3d(var7.getPosition());
                     Vector3d var16 = new Vector3d(var8.getPosition());
                     Session var17 = new Session(var1, var2, var5, var13, pickMood(RND), var15, var16, RND.nextInt(2), turn(RND));
                     LineBook.Chat var18 = null;

                     try {
                        var var19 = var17.speaker == 0 ? var1 : var2;
                        var var20 = var17.speaker == 0 ? var2 : var1;
                        String var21 = pairKey(var1, var2, var3);
                        Long var22 = var21 == null ? null : (Long)TALKED.get(var21);
                        boolean var23 = var22 != null && var5 - var22 < 10800000L;
                        if (var21 != null) {
                           TALKED.put(var21, var5);
                           if (TALKED.size() > 4096) {
                              TALKED.entrySet().removeIf((var2x) -> var5 - (Long)var2x.getValue() > 10800000L);
                           }
                        }

                        var18 = LineBook.chat(LineBook.who(var19, var3), LineBook.who(var20, var3), var17.mood, playerNear(var3, var15), var23, RND);
                     } catch (Throwable var24) {
                     }

                     if (var18 != null && var18.otherStarts()) {
                        var17.speaker ^= 1;
                     }

                     var17.words = var18 != null ? var18.words() : BubbleLines.chat(var17.mood, RND);
                     BY_REF.put(var1, var17);
                     BY_REF.put(var2, var17);
                     Voice.hold(var1, "gossip", var13, var5);
                     Voice.hold(var2, "gossip", var13, var5);
                     AhBusy.ourTurn(var1, var13);
                     AhBusy.ourTurn(var2, var13);
                     CHATS.incrementAndGet();
                     settle(var1, var9, var11, var15, var13, var5, var3, var4);
                     settle(var2, var10, var12, var16, var13, var5, var3, var4);
                     if (LOGGED.incrementAndGet() <= 25) {
                        HytaleLogger.Api var10000 = (HytaleLogger.Api)LOG.atInfo();
                        String var10001 = var9.getRoleName();
                        var10000.log("[Aetherfolk] two villagers stop for a chat (" + var10001 + " and " + var10.getRoleName() + ", " + Math.round((double)var13 / (double)1000.0F) + " s, mood " + var17.mood + "); " + CHATS.get() + " chats so far");
                     }

                     return true;
                  } else {
                     return false;
                  }
               } else {
                  return false;
               }
            } else {
               return false;
            }
         } else {
            return false;
         }
      } catch (Throwable var25) {
         BY_REF.remove(var1);
         BY_REF.remove(var2);
         if (LOGGED.incrementAndGet() <= 3) {
            ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] villager chat could not start: " + String.valueOf(var25));
         }

         return false;
      }
   }

   private static boolean coolingDown(Ref<EntityStore> var0, long var1) {
      Long var3 = (Long)COOL.get(var0);
      return var3 != null && var1 < var3;
   }

   private static boolean free(Ref<EntityStore> var0, Store<EntityStore> var1) {
      if (!Alarm.PANIC.containsKey(var0) && var1.getComponent(var0, TownVillagerBinding.getComponentType()) != null && var1.getComponent(var0, MountedComponent.getComponentType()) == null) {
         VillagerAutonomyState var2 = (VillagerAutonomyState)var1.getComponent(var0, VillagerAutonomyState.getComponentType());
         NPCComponent var3 = (NPCComponent)var1.getComponent(var0, NPCComponent.getComponentType());
         return var2 != null && var3 != null && var2.getPhase() <= 1 && !NpcFaceVisuals.isInInteractionDialogue(var0, var3) && !AhBusy.busy(var0, var1);
      } else {
         return false;
      }
   }

   private static void settle(Ref<EntityStore> var0, NPCComponent var1, VillagerAutonomyState var2, Vector3d var3, long var4, long var6, Store<EntityStore> var8, CommandBuffer<EntityStore> var9) {
      var2.setPhase(0);
      var2.setTargetPoiUuid((UUID)null);
      var2.clearTravelWaypoints();
      var2.setPathFailureReason("CHAT");
      var2.setTravelStuckTicks(0);
      var2.resetAutonomyStallTracking();
      var2.setNextDecisionEpochMs(var6 + var4 + 1500L);
      var9.putComponent(var0, VillagerAutonomyState.getComponentType(), var2);
      VillagerAutonomySystem.clearAutonomySeekState(var0, var1, var9);
      NpcStandStill.hold(var0, var8, var1, var3, var9);
   }

   static final class Session {
      final Ref<EntityStore> a;
      final Ref<EntityStore> b;
      final long startedAt;
      final long endsAt;
      final String[] gestures;
      final String[] emotes;
      final Vector3d holdA;
      final Vector3d holdB;
      volatile int speaker;
      volatile long turnEndsAt;
      final long[] nextGestureAt = new long[2];
      volatile boolean over;
      final int mood;
      volatile String[] words = new String[0];
      volatile int said;
      volatile int turnNo;
      volatile int bubbleTurn = -1;
      volatile long lineEndsAt;

      Session(Ref<EntityStore> var1, Ref<EntityStore> var2, long var3, long var5, int var7, Vector3d var8, Vector3d var9, int var10, long var11) {
         this.a = var1;
         this.b = var2;
         this.startedAt = var3;
         this.endsAt = var3 + var5;
         this.mood = var7;
         this.gestures = Gossip.MOODS[var7][0].split(",");
         this.emotes = Gossip.MOODS[var7][1].split(",");
         this.holdA = var8;
         this.holdB = var9;
         this.speaker = var10;
         this.turnEndsAt = var3 + var11;
      }
   }

   static final class Tick extends EntityTickingSystem<EntityStore> {
      private final Set<Dependency<EntityStore>> deps;
      private boolean warned;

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
         if (!Gossip.BY_REF.isEmpty()) {
            var var6 = var3.getReferenceTo(var2);
            Session var7 = (Session)Gossip.BY_REF.get(var6);
            if (var7 != null) {
               try {
                  if ((++Gossip.sweep & 1023) == 0) {
                     Gossip.COOL.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
                     Gossip.BY_REF.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
                  }

                  this.run(var1, var6, var7, var2, var3, var4, var5);
               } catch (Throwable var11) {
                  Gossip.BY_REF.remove(var7.a);
                  Gossip.BY_REF.remove(var7.b);
                  if (!this.warned) {
                     this.warned = true;
                     ((HytaleLogger.Api)Gossip.LOG.atWarning()).log("[Aetherfolk] villager chat problem (first occurrence shown; the villagers carry on): " + String.valueOf(var11));
                  }

                  try {
                     NPCComponent var9 = (NPCComponent)var3.getComponent(var2, NPCComponent.getComponentType());
                     if (var9 != null) {
                        NpcStandStill.release(var6, (NPCComponent)var9, var5);
                     }
                  } catch (Throwable var10) {
                  }
               }

            }
         }
      }

      private void run(float var1, Ref<EntityStore> var2, Session var3, int var4, ArchetypeChunk<EntityStore> var5, Store<EntityStore> var6, CommandBuffer<EntityStore> var7) {
         long var8 = System.currentTimeMillis();
         boolean var10 = var2.equals(var3.a);
         var var11 = var10 ? var3.b : var3.a;
         NPCComponent var12 = (NPCComponent)var5.getComponent(var4, NPCComponent.getComponentType());
         TransformComponent var13 = (TransformComponent)var5.getComponent(var4, TransformComponent.getComponentType());
         VillagerAutonomyState var14 = (VillagerAutonomyState)var5.getComponent(var4, VillagerAutonomyState.getComponentType());
         if (var12 != null && var13 != null && var14 != null) {
            if (Alarm.PANIC.containsKey(var2)) {
               Gossip.BY_REF.remove(var2);
               var3.over = true;
            } else {
               boolean var15 = var3.over || !Switches.npcs() || !var11.isValid() || Gossip.finished(var3, var8) || var8 - var3.startedAt > 40000L || Alarm.PANIC.containsKey(var2) || Alarm.PANIC.containsKey(var11) || NpcFaceVisuals.isInInteractionDialogue(var2, var12);
               if (var15) {
                  boolean var27 = Gossip.finished(var3, var8) && !var3.over;
                  var3.over = true;
                  this.end(var2, var12, var14, var8, var27, var6, var7);
               } else {
                  Vector3d var16 = var10 ? var3.holdA : var3.holdB;
                  NpcStandStill.maintainHold(var2, var12, var16, var7);
                  var14.setNextDecisionEpochMs(Math.max(var8, var3.endsAt) + 1500L);
                  var7.putComponent(var2, VillagerAutonomyState.getComponentType(), var14);
                  Voice.hold(var2, "gossip", 1500L, var8);
                  TransformComponent var17 = (TransformComponent)var6.getComponent(var11, TransformComponent.getComponentType());
                  if (var17 != null) {
                     face(var13, var17.getPosition(), var1);
                  }

                  int var18 = var10 ? 0 : 1;
                  String var19 = null;
                  synchronized(var3) {
                     if (var8 >= var3.turnEndsAt) {
                        var3.speaker ^= 1;
                        ++var3.turnNo;
                        var3.turnEndsAt = var8 + Gossip.turn(Gossip.RND);
                        var3.nextGestureAt[var3.speaker] = 0L;
                        if (Gossip.RND.nextInt(100) < 40) {
                           var var21 = var3.speaker == 0 ? var3.b : var3.a;
                           TalkLife.spawn(var21, var3.emotes[Gossip.RND.nextInt(var3.emotes.length)], var7);
                        }
                     }

                     if (var3.speaker == var18 && var3.bubbleTurn != var3.turnNo) {
                        var3.bubbleTurn = var3.turnNo;
                        String[] var28 = var3.words;
                        if (var3.said < var28.length) {
                           var19 = var28[var3.said++];
                           long var22 = (long)var19.length() * Math.max(10L, AetherhavenWalkPlugin.config().bubbleLetterMs) + 1300L;
                           var3.turnEndsAt = Math.max(var3.turnEndsAt, var8 + var22);
                           var3.lineEndsAt = var8 + var22;
                           if (var19 != null && var19.contains("{other}")) {
                              var19 = withName(var19, var11, var6);
                           }
                        }
                     }
                  }

                  if (var19 != null) {
                     sayLine(var2, var13, var6, var19);
                  }

                  if (var3.speaker == var18 && var8 >= var3.nextGestureAt[var18]) {
                     var3.nextGestureAt[var18] = var8 + 1900L;
                     String var20 = var3.gestures[Gossip.RND.nextInt(var3.gestures.length)];

                     try {
                        AnimationUtils.playAnimation(var2, AnimationSlot.Action, TalkMouth.setFor(TalkMouth.rigOf(var2, var6)), var20, false, var6);
                     } catch (Throwable var25) {
                     }
                  }

               }
            }
         }
      }

      private static void sayLine(Ref<EntityStore> var0, TransformComponent var1, Store<EntityStore> var2, String var3) {
         try {
            Config var4 = AetherhavenWalkPlugin.config();
            if (!var4.bubbles || !var4.bubbleNpcChat) {
               return;
            }

            World var5 = ((EntityStore)var2.getExternalData()).getWorld();
            if (var5 == null || Thoughts.nearestPlayer(var2, var1.getPosition(), var4.bubbleLineRange) < (double)0.0F) {
               return;
            }

            if (Bubbles.activeNear(var5, var1.getPosition(), var4.bubbleLineRange + var4.bubbleCrowdRadius) >= var4.bubbleMaxNear) {
               return;
            }

            Bubbles.show(var0, var5, var0, (UUID)null, var3, Bubbles.Kind.WALKBY, true);
         } catch (Throwable var6) {
         }

      }

      private void end(Ref<EntityStore> var1, NPCComponent var2, VillagerAutonomyState var3, long var4, boolean var6, Store<EntityStore> var7, CommandBuffer<EntityStore> var8) {
         Gossip.BY_REF.remove(var1);
         Gossip.COOL.put(var1, var4 + 90000L);
         NpcStandStill.release(var1, (NPCComponent)var2, var8);
         var3.setPhase(0);
         var3.setTargetPoiUuid((UUID)null);
         var3.setPathFailureReason("");
         var3.setNextDecisionEpochMs(var4 + 400L);
         var8.putComponent(var1, VillagerAutonomyState.getComponentType(), var3);
         Voice.clear(var1);
         if (var6 && Gossip.RND.nextInt(100) < 70) {
            try {
               Voice.hold(var1, "goodbye wave", 2500L, var4);
               NpcAnimationPlayback.play(var1, var2, AnimationSlot.Status, "Wave", var8);
               AhBusy.claimWave(var1, 2500L);
            } catch (Throwable var10) {
            }
         }

      }

      static String withName(String var0, Ref<EntityStore> var1, Store<EntityStore> var2) {
         String var3 = Gossip.villagerName(var1, var2);
         if (var3 == null) {
            String var4 = var0.replace(", {other}", "").replace(" {other}", "").replace("{other}, ", "").replace("{other}! ", "").replace("{other}", "").strip();
            return var4.isEmpty() ? "Hello!" : Character.toUpperCase(var4.charAt(0)) + var4.substring(1);
         } else {
            return var0.replace("{other}", var3);
         }
      }

      private static void face(TransformComponent var0, Vector3d var1, float var2) {
         Vector3d var3 = var0.getPosition();
         double var4 = var1.x - var3.x;
         double var6 = var1.z - var3.z;
         if (!(var4 * var4 + var6 * var6 < 0.04)) {
            double var8 = (double)PhysicsMath.headingFromDirection(var4, var6);
            double var10 = (double)var0.getRotation().yaw();
            double var12 = GazeBrain.wrap(var8 - var10);
            double var14 = Math.toRadians((double)200.0F) * (double)Math.max(var2, 0.001F);
            double var16 = Math.abs(var12) <= var14 ? var12 : Math.signum(var12) * var14;
            var0.getRotation().setYaw((float)GazeBrain.wrap(var10 + var16));
         }
      }
   }
}
