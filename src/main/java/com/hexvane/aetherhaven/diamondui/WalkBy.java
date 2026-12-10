package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.autonomy.VillagerAutonomyState;
import com.hexvane.aetherhaven.npc.NpcFaceVisuals;
import com.hexvane.aetherhaven.reputation.VillagerReputationService;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hexvane.aetherhaven.villager.VillagerNeeds;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.spatial.SpatialResource;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.entity.EntityModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.Arrays;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

final class WalkBy extends EntityTickingSystem<EntityStore> {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   private static final Random RND = new Random();
   static final double LEAVE_MARGIN = (double)2.0F;
   private static final long CHECK_MS = 350L;
   private final Map<Ref<EntityStore>, State> states = new ConcurrentHashMap<>();
   static final Map<UUID, Long> PLAYER_NEXT = new ConcurrentHashMap<>();
   static int spoken;
   private int sweep;
   private boolean warned;

   static void gone(UUID var0) {
      if (var0 != null) {
         PLAYER_NEXT.remove(var0);
      }
   }

   @Nonnull
   public Query<EntityStore> getQuery() {
      return Query.<EntityStore>and(NPCComponent.getComponentType(), TransformComponent.getComponentType(), TownVillagerBinding.getComponentType());
   }

   static Near pick(List<Near> var0, Set<UUID> var1, double var2, Map<UUID, Long> var4, long var5, Predicate<UUID> var7, ToIntFunction<Near> var8, int var9) {
      Near var10 = null;

      for(Near var12 : var0) {
         if (!(var12.dist() > var2) && !var1.contains(var12.id())) {
            Long var13 = (Long)var4.get(var12.id());
            if ((var13 == null || var5 >= var13) && var7.test(var12.id()) && var8.applyAsInt(var12) < var9 && (var10 == null || var12.dist() < var10.dist())) {
               var10 = var12;
            }
         }
      }

      return var10;
   }

   static Set<UUID> stillNear(List<Near> var0, double var1) {
      HashSet<UUID> var3 = new HashSet<>();

      for(Near var5 : var0) {
         if (var5.dist() <= var1 + (double)2.0F) {
            var3.add(var5.id());
         }
      }

      return var3;
   }

   static long quietMs(double var0, Random var2) {
      return (long)((double)1000.0F * var0 * (0.8 + 0.4 * var2.nextDouble()));
   }

   public void tick(float var1, int var2, @Nonnull ArchetypeChunk<EntityStore> var3, @Nonnull Store<EntityStore> var4, @Nonnull CommandBuffer<EntityStore> var5) {
      long var6 = Load.start();

      try {
         this.tickOne(var1, var2, var3, var4, var5);
      } finally {
         Load.add(1, var6);
      }

   }

   private void tickOne(float var1, int var2, @Nonnull ArchetypeChunk<EntityStore> var3, @Nonnull Store<EntityStore> var4, @Nonnull CommandBuffer<EntityStore> var5) {
      Config var6 = AetherhavenWalkPlugin.config();
      if (var6.bubbles && var6.bubbleWalkBy && Switches.npcs()) {
         try {
            var var7 = var3.getReferenceTo(var2);
            long var8 = System.currentTimeMillis();
            State var10 = (State)this.states.computeIfAbsent(var7, (var2x) -> {
               State fresh = new State();
               fresh.nextCheck = var8 + (long)(var2x.hashCode() & 511);
               return fresh;
            });
            if (var8 < var10.nextCheck) {
               return;
            }

            var10.nextCheck = var8 + 350L;
            if ((++this.sweep & 1023) == 0) {
               this.states.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
               PLAYER_NEXT.entrySet().removeIf((var2x) -> (Long)var2x.getValue() < var8 - 60000L);
            }

            TransformComponent var11 = (TransformComponent)var3.getComponent(var2, TransformComponent.getComponentType());
            NPCComponent var12 = (NPCComponent)var3.getComponent(var2, NPCComponent.getComponentType());
            if (var11 == null || var12 == null) {
               return;
            }

            Vector3d var13 = var11.getPosition();
            if (!Double.isNaN(var10.lastX) && var8 > var10.lastAt) {
               double var14 = var13.x - var10.lastX;
               double var16 = var13.z - var10.lastZ;
               var10.moving = Math.sqrt(var14 * var14 + var16 * var16) / ((double)(var8 - var10.lastAt) / (double)1000.0F) > 0.4;
            }

            var10.lastX = var13.x;
            var10.lastZ = var13.z;
            var10.lastAt = var8;
            var var35 = playersNear(var4, var13, var6.bubbleWalkByRange + (double)2.0F);
            HashSet<UUID> var15 = new HashSet<>(var10.near);
            var10.near.clear();
            var10.near.addAll(stillNear(var35, var6.bubbleWalkByRange));
            if (!var35.isEmpty()) {
               String var36 = LineBook.who(var7, var4).own();

               for(Near var18 : var35) {
                  PlayerMood.saw(var18.id(), var36, var8);
               }
            }

            if (var35.isEmpty() || var8 < var10.quietUntil) {
               return;
            }

            if (NpcFaceVisuals.isInInteractionDialogue(var7, var12) || Gossip.inChat(var7) || Alarm.PANIC.containsKey(var7) || AhBusy.busy(var7, var4) || Bubbles.speaking(var7) || Bubbles.sinceLast(var7, var8) < 8000L || !Voice.free(var7, var8) || AhBusy.theirBubbleUp(var7)) {
               return;
            }

            VillagerAutonomyState var37 = (VillagerAutonomyState)var3.getComponent(var2, VillagerAutonomyState.getComponentType());
            if (var37 != null && var37.getPhase() != 0 && var37.getPhase() != 1) {
               return;
            }

            World var38 = ((EntityStore)var4.getExternalData()).getWorld();
            if (var38 == null) {
               return;
            }

            var var39 = var7;
            Vector3d var19 = var13;
            ArrayList<Near> var20 = new ArrayList<>();

            for(Near var22 : var35) {
               if (Sight.sees(var39, var19, var22.ref(), var4, (double)180.0F)) {
                  var20.add(var22);
               }
            }

            if (var20.isEmpty()) {
               return;
            }

            Near var40 = pick(var20, var15, var6.bubbleWalkByRange, PLAYER_NEXT, var8, (var0) -> Bubbles.enabled(var0) && !TalkLife.BY_PLAYER.containsKey(var0), (var3x) -> {
               TransformComponent var4x = (TransformComponent)var4.getComponent(var3x.ref(), TransformComponent.getComponentType());
               return var4x == null ? 0 : Bubbles.activeNear(var38, var4x.getPosition(), var6.bubbleCrowdRadius);
            }, var6.bubbleMaxNear);
            if (var40 == null) {
               return;
            }

            VillagerNeeds var41 = (VillagerNeeds)var3.getComponent(var2, VillagerNeeds.getComponentType());
            TownVillagerBinding var23 = (TownVillagerBinding)var3.getComponent(var2, TownVillagerBinding.getComponentType());
            UUIDComponent var24 = (UUIDComponent)var3.getComponent(var2, UUIDComponent.getComponentType());
            boolean var25 = var24 != null && TalkLife.hasMet(var40.id(), var24.getUuid());
            int var26 = var25 ? heartTier(var6, var4, var38, var23, var40.id(), var24.getUuid()) : 0;
            boolean var27 = Thoughts.raining(var4, var13, var6.bubbleWalkByRange);
            float var28 = Thoughts.dayProgress(var4);
            LineBook.Who var29 = LineBook.who(var7, var4);
            String var30 = PlayerMood.special(var29, var40.id(), var26, BubbleLines.timeMood(var28) == BubbleLines.Mood.NIGHT, var10.moving, var8, RND);
            BubbleLines.Line var31 = var30 == null ? null : LineBook.say(var29, var30, (String)null, RND);
            if (var31 == null) {
               var31 = LineBook.walkBy(var29, var41 == null ? 100.0F : var41.getHunger(), var41 == null ? 100.0F : var41.getEnergy(), var41 == null ? 100.0F : var41.getFun(), var27, var28, var26, RND);
            }

            if (var31 == null) {
               var31 = BubbleLines.walkBy(var41 == null ? 100.0F : var41.getHunger(), var41 == null ? 100.0F : var41.getEnergy(), var41 == null ? 100.0F : var41.getFun(), var27, var28, var23 == null ? null : var23.getKind(), var26 >= 2, RND);
               BubbleLines.Line var32 = BubbleLines.forTier(var26, RND);
               if (var32 != null) {
                  var31 = var32;
               }
            }

            var10.quietUntil = var8 + quietMs(var6.bubbleWalkByCooldownSeconds, RND);
            PLAYER_NEXT.put(var40.id(), var8 + (long)((double)1000.0F * var6.bubblePlayerGapSeconds));
            boolean var33 = var10.moving;
            BubbleLines.Line line = var31;
            var38.execute(() -> say(var7, var40.ref(), line, var38, var33));
         } catch (Throwable var34) {
            if (!this.warned) {
               this.warned = true;
               ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] walk-by lines problem (first occurrence shown; the villagers carry on): " + String.valueOf(var34));
            }
         }

      }
   }

   static void say(Ref<EntityStore> var0, Ref<EntityStore> var1, BubbleLines.Line var2, World var3) {
      say(var0, var1, var2, var3, false);
   }

   static void say(Ref<EntityStore> var0, Ref<EntityStore> var1, BubbleLines.Line var2, World var3, boolean var4) {
      if (var0 != null && var0.isValid()) {
         var var5 = var3.getEntityStore().getStore();
         Config var6 = AetherhavenWalkPlugin.config();
         var2 = named(var2, var1, var5);
         long var7 = 0L;
         String var9 = null;

         try {
            var9 = KweebecVoice.voiceOf(var0, var5);
            if (var9 != null) {
               var7 = KweebecVoice.play(var0, var5, var9, var2.voice());
            }
         } catch (Throwable var14) {
         }

         Bubbles.show(var0, var3, var0, (UUID)null, var2.text(), Bubbles.Kind.WALKBY, var7 <= 0L);
         if (!var4) {
            try {
               TalkMouth.line(var0, var2.clip(), var2.text(), var5);
            } catch (Throwable var13) {
            }
         }

         var var10 = Bubbles.frames(Bubbles.pages(var2.text()), Bubbles.Kind.WALKBY, Math.max(10L, var6.bubbleLetterMs));
         long var11 = ((Bubbles.Frame)var10.get(var10.size() - 1)).at();
         LookFocus.set(var0, var1, System.currentTimeMillis() + Math.min(12000L, var11 + 400L));
         ++spoken;
         if (var6.debug) {
            HytaleLogger.Api var10000 = (HytaleLogger.Api)LOG.atInfo();
            String var10001 = var2.text();
            var10000.log("[Aetherfolk] walk-by line: '" + var10001 + "' (voice " + (var9 == null ? "none, tick" : var9 + " " + var2.voice()) + ", gesture mood " + var2.clip() + ")");
         }

      }
   }

   static int heartTier(Config var0, Store<EntityStore> var1, World var2, TownVillagerBinding var3, UUID var4, UUID var5) {
      int var6 = 0;

      try {
         AetherhavenPlugin var7 = AetherhavenPlugin.get();
         TownManager var8 = var7 == null ? null : AetherhavenWorldRegistries.getOrCreateTownManager(var2, var7);
         TownRecord var9 = var8 != null && var3 != null && var3.getTownId() != null ? var8.getTown(var3.getTownId()) : null;
         var6 = var9 == null ? 0 : VillagerReputationService.peekReputation(var9, var4, var5);
      } catch (Throwable var10) {
      }

      return var6 >= var0.heartClose ? 3 : (var6 >= var0.heartFriend ? 2 : 1);
   }

   static BubbleLines.Line named(BubbleLines.Line var0, Ref<EntityStore> var1, Store<EntityStore> var2) {
      if (var0 != null && var0.text() != null && var0.text().contains("{player}")) {
         String var3 = null;

         try {
            PlayerRef var4 = var1 != null && var1.isValid() ? (PlayerRef)var2.getComponent(var1, PlayerRef.getComponentType()) : null;
            var3 = var4 == null ? null : var4.getUsername();
         } catch (Throwable var5) {
         }

         String var6 = var3 != null && !var3.isBlank() && AetherhavenWalkPlugin.config().bubbleNames ? var0.text().replace("{player}", var3.trim()) : nameless(var0.text());
         return new BubbleLines.Line(var6, var0.voice(), var0.clip());
      } else {
         return var0;
      }
   }

   static String nameless(String var0) {
      String var1 = var0.replace(", {player}", "").replace(" {player}", "").replace("{player}, ", "").replace("{player}! ", "").replace("{player}", "");
      var1 = var1.strip();
      return var1.isEmpty() ? "Hello!" : Character.toUpperCase(var1.charAt(0)) + var1.substring(1);
   }

   static List<Near> playersNear(Store<EntityStore> var0, Vector3d var1, double var2) {
      ArrayList<Near> var4 = new ArrayList<>();
      SpatialResource<Ref<EntityStore>, EntityStore> var5 = var0.getResource(EntityModule.get().getPlayerSpatialResourceType());
      if (var5 == null) {
         return var4;
      } else {
         List<Ref<EntityStore>> var6 = SpatialResource.getThreadLocalReferenceList();
         var5.getSpatialStructure().collect(var1, var2, var6);

         for(Ref<EntityStore> var9 : var6) {
            if (var9 != null && var9.isValid()) {
               TransformComponent var10 = (TransformComponent)var0.getComponent(var9, TransformComponent.getComponentType());
               UUIDComponent var11 = (UUIDComponent)var0.getComponent(var9, UUIDComponent.getComponentType());
               if (var10 != null && var11 != null) {
                  Vector3d var12 = var10.getPosition();
                  double var13 = var12.x - var1.x;
                  double var15 = (var12.y - var1.y) * (double)2.0F;
                  double var17 = var12.z - var1.z;
                  double var19 = Math.sqrt(var13 * var13 + var15 * var15 + var17 * var17);
                  if (var19 <= var2) {
                     var4.add(new Near(var11.getUuid(), var9, var19));
                  }
               }
            }
         }

         return var4;
      }
   }

   static String testChat(Store<EntityStore> var0, World var1, Vector3d var2) {
      ArrayList<ChatCandidate> var3 = new ArrayList<>();
      var0.forEachChunk(Query.and(NPCComponent.getComponentType(), TransformComponent.getComponentType(), TownVillagerBinding.getComponentType()), (BiConsumer<ArchetypeChunk<EntityStore>, CommandBuffer<EntityStore>>)((var2x, var3x) -> {
         for(int var4 = 0; var4 < var2x.size(); ++var4) {
            TransformComponent var5 = (TransformComponent)var2x.getComponent(var4, TransformComponent.getComponentType());
            if (var5 != null) {
               double var6 = var5.getPosition().distance(var2);
               if (var6 <= (double)14.0F) {
                  var3.add(new ChatCandidate(var2x.getReferenceTo(var4), var6));
               }
            }
         }

      }));
      if (var3.size() < 2) {
         return "needs two villagers within 14 blocks (found " + var3.size() + ")";
      } else {
         var3.sort((var0x, var1x) -> Double.compare(var0x.dist(), var1x.dist()));
         List<Ref<EntityStore>> var4 = Arrays.asList(var3.get(0).ref(), var3.get(1).ref());
         LineBook.Chat var5 = LineBook.chat(LineBook.who(var4.get(0), var0), LineBook.who(var4.get(1), var0), RND.nextInt(3), RND);
         if (var5 != null && var5.otherStarts()) {
            var4 = Arrays.asList(var4.get(1), var4.get(0));
         }

         String[] var6 = var5 != null ? var5.words() : BubbleLines.chat(RND.nextInt(3), RND);

         for(int var7 = 0; var7 < var6.length; ++var7) {
            var var8 = var4.get(var7 % 2);
            String var9 = var6[var7].contains("{other}") ? Gossip.Tick.withName(var6[var7], var4.get((var7 + 1) % 2), var0) : var6[var7];
            HytaleServer.get().getTaskScheduler().schedule(() -> var1.execute(() -> {
                  if (var8.isValid()) {
                     Bubbles.show(var8, var1, var8, (UUID)null, var9, Bubbles.Kind.WALKBY, true);
                  }

               }), 2800L * (long)var7, TimeUnit.MILLISECONDS);
         }

         return "the two nearest villagers say " + var6.length + " lines to each other (" + (var5 == null ? "old shared lines" : var5.what()) + ")";
      }
   }

   static String testNearest(Store<EntityStore> var0, World var1, Ref<EntityStore> var2, Vector3d var3) {
      AtomicReference<Ref<EntityStore>> var4 = new AtomicReference<>();
      double[] var5 = new double[]{Double.MAX_VALUE};
      Object[] var6 = new Object[3];
      var0.forEachChunk(Query.and(NPCComponent.getComponentType(), TransformComponent.getComponentType(), TownVillagerBinding.getComponentType()), (BiConsumer<ArchetypeChunk<EntityStore>, CommandBuffer<EntityStore>>)((var4x, var5x) -> {
         for(int var6x = 0; var6x < var4x.size(); ++var6x) {
            TransformComponent var7 = (TransformComponent)var4x.getComponent(var6x, TransformComponent.getComponentType());
            if (var7 != null) {
               Vector3d var8 = var7.getPosition();
               double var9 = var8.distance(var3);
               if (var9 < var5[0] && var9 <= (double)12.0F) {
                  var5[0] = var9;
                  var4.set(var4x.getReferenceTo(var6x));
                  VillagerNeeds var11 = (VillagerNeeds)var4x.getComponent(var6x, VillagerNeeds.getComponentType());
                  TownVillagerBinding var12 = (TownVillagerBinding)var4x.getComponent(var6x, TownVillagerBinding.getComponentType());
                  var6[0] = var11;
                  var6[1] = var12 == null ? null : var12.getKind();
                  var6[2] = var8;
               }
            }
         }

      }));
      if (var4.get() == null) {
         return "no villager within 12 blocks";
      } else {
         VillagerNeeds var7 = (VillagerNeeds)var6[0];
         var var8 = var4.get();
         BubbleLines.Line var9 = LineBook.walkBy(LineBook.who(var8, var0), var7 == null ? 100.0F : var7.getHunger(), var7 == null ? 100.0F : var7.getEnergy(), var7 == null ? 100.0F : var7.getFun(), Thoughts.raining(var0, (Vector3d)var6[2], (double)8.0F), Thoughts.dayProgress(var0), 0, RND);
         BubbleLines.Line var10 = var9 != null ? var9 : BubbleLines.walkBy(var7 == null ? 100.0F : var7.getHunger(), var7 == null ? 100.0F : var7.getEnergy(), var7 == null ? 100.0F : var7.getFun(), Thoughts.raining(var0, (Vector3d)var6[2], (double)8.0F), Thoughts.dayProgress(var0), (String)var6[1], false, RND);
         var1.execute(() -> say(var8, var2, var10, var1));
         return String.format("the villager %.1f blocks away says '%s' (voice %s, gesture %s)", var5[0], var10.text(), var10.voice(), var10.clip());
      }
   }

   private static record ChatCandidate(Ref<EntityStore> ref, double dist) {
   }

   static final class State {
      final Set<UUID> near = new HashSet<>();
      long nextCheck;
      long quietUntil;
      double lastX = Double.NaN;
      double lastZ;
      long lastAt;
      boolean moving;
   }

   static record Near(UUID id, Ref<EntityStore> ref, double dist) {
   }
}
