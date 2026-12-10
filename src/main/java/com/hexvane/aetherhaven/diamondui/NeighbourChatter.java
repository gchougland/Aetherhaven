package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.npc.NpcFaceVisuals;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

final class NeighbourChatter extends EntityTickingSystem<EntityStore> {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   private static final long CHECK_MS = 500L;
   private static final Random RND = new Random();
   private final Map<Ref<EntityStore>, Boolean> neighbour = new ConcurrentHashMap<>();
   private final Map<Ref<EntityStore>, State> states = new ConcurrentHashMap<>();
   private final Map<UUID, Long> playerNext = new ConcurrentHashMap<>();
   private boolean warned;
   private int logged;
   private int sweep;

   @Nonnull
   public Query<EntityStore> getQuery() {
      return Query.<EntityStore>and(NPCComponent.getComponentType(), TransformComponent.getComponentType());
   }

   public void tick(float var1, int var2, @Nonnull ArchetypeChunk<EntityStore> var3, @Nonnull Store<EntityStore> var4, @Nonnull CommandBuffer<EntityStore> var5) {
      Config var6 = AetherhavenWalkPlugin.config();
      if (var6.neighbourBubbles && var6.bubbles && Switches.npcs()) {
         var var7 = var3.getReferenceTo(var2);

         try {
            if (!this.isNeighbour(var7, var4)) {
               return;
            }

            long var8 = System.currentTimeMillis();
            State var10 = (State)this.states.computeIfAbsent(var7, (var2x) -> {
               State fresh = new State();
               fresh.nextThink = var8 + 20000L + (long)RND.nextInt(60000);
               return fresh;
            });
            if (var8 < var10.nextCheck) {
               return;
            }

            var10.nextCheck = var8 + 500L;
            if ((++this.sweep & 1023) == 0) {
               this.states.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
               this.playerNext.entrySet().removeIf((var2x) -> (Long)var2x.getValue() < var8);
            }

            NPCComponent var11 = (NPCComponent)var3.getComponent(var2, NPCComponent.getComponentType());
            TransformComponent var12 = (TransformComponent)var3.getComponent(var2, TransformComponent.getComponentType());
            World var13 = ((EntityStore)var4.getExternalData()).getWorld();
            if (var11 == null || var12 == null || var13 == null || NpcFaceVisuals.isInInteractionDialogue(var7, var11) || TalkLife.BY_NPC.containsKey(var7) || Bubbles.speaking(var7) || !Voice.free(var7, var8) || Alarm.PANIC.containsKey(var7)) {
               return;
            }

            Vector3d var14 = var12.getPosition();
            if (Bubbles.activeNear(var13, var14, var6.bubbleCrowdRadius) >= var6.bubbleMaxNear) {
               return;
            }

            boolean var15 = var11.getRoleName() != null && var11.getRoleName().toLowerCase(Locale.ROOT).contains("kweebec");
            if (var8 >= var10.nextHello) {
               for(WalkBy.Near var18 : WalkBy.playersNear(var4, var14, var6.neighbourHelloRange)) {
                  Long var19 = (Long)this.playerNext.get(var18.id());
                  if ((var19 == null || var8 >= var19) && Bubbles.enabled(var18.id()) && !TalkLife.BY_PLAYER.containsKey(var18.id()) && Sight.sees(var7, var14, var18.ref(), var4, (double)180.0F)) {
                     var10.nextHello = var8 + (long)(var6.neighbourHelloSeconds * (double)1000.0F * (0.7 + 0.6 * RND.nextDouble()));
                     if (!(RND.nextDouble() >= var6.neighbourHelloChance)) {
                        this.playerNext.put(var18.id(), var8 + 20000L);
                        LineBook.Who var20 = LineBook.who(var7, var4);
                        BubbleLines.Line var21 = null;
                        if (RND.nextDouble() < (double)0.5F) {
                           var21 = LineBook.say(var20, "hello", (String)null, RND);
                        }

                        if (var21 == null) {
                           BubbleLines.Mood var22 = Thoughts.raining(var4, var14, var6.neighbourHelloRange) ? BubbleLines.Mood.RAIN : BubbleLines.timeMood(Thoughts.dayProgress(var4));
                           String var23 = LineBook.pick(var20, LineBook.passSit(var22), RND);
                           var21 = var23 == null ? LineBook.say(var20, "hello", (String)null, RND) : LineBook.dress(var23, LineBook.passSit(var22));
                        }

                        BubbleLines.Line var29 = var21 != null ? var21 : ReactLines.pick(var15 ? ReactLines.KWEEBEC_HELLO : ReactLines.NEIGHBOUR_HELLO, (String)null, RND);
                        var var30 = var18.ref();
                        var13.execute(() -> {
                           if (var7.isValid() && var30.isValid()) {
                              WalkBy.say(var7, var30, var29, var13);
                           }

                        });
                        if (var6.lookDebug && this.logged++ < 30) {
                           ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] neighbour bubble: " + var11.getRoleName() + " says hello");
                        }

                        return;
                     }
                     break;
                  }
               }
            }

            if (var8 >= var10.nextThink) {
               var10.nextThink = var8 + (long)(var6.neighbourThinkSeconds * (double)1000.0F * (0.6 + 0.8 * RND.nextDouble()));
               if (Thoughts.nearestPlayer(var4, var14, var6.bubbleLineRange) < (double)0.0F) {
                  return;
               }

               var var25 = var15 ? ReactLines.KWEEBEC_THINK : ReactLines.NEIGHBOUR_THINK;
               LineBook.Who var26 = LineBook.who(var7, var4);
               String var27 = LineBook.thought(var26, 100.0F, 100.0F, 100.0F, Thoughts.raining(var4, var14, var6.bubbleLineRange), Thoughts.dayProgress(var4), RND);
               String var28 = var27 != null ? var27 : (String)var25.get(RND.nextInt(var25.size()));
               var13.execute(() -> {
                  if (var7.isValid()) {
                     Bubbles.show(var7, var13, var7, (UUID)null, var28, Bubbles.Kind.THOUGHT, false);
                  }

               });
               if (var6.lookDebug && this.logged++ < 30) {
                  ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] neighbour bubble: " + var11.getRoleName() + " thinks out loud");
               }
            }
         } catch (Throwable var24) {
            if (!this.warned) {
               this.warned = true;
               ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] neighbour bubbles problem (first shown): " + String.valueOf(var24));
            }
         }

      }
   }

   private boolean isNeighbour(Ref<EntityStore> var1, Store<EntityStore> var2) {
      Boolean var3 = (Boolean)this.neighbour.get(var1);
      if (var3 == null) {
         boolean var4 = false;

         try {
            if (!NeighbourTalk.isAetherhavenOwn(var1, var2)) {
               NeighbourTalk.RoleInfo var5 = NeighbourTalk.infoFor(var1, var2);
               var4 = var5 != null && var5.eligible;
            }
         } catch (Throwable var6) {
         }

         var3 = var4;
         this.neighbour.put(var1, var3);
         if (this.neighbour.size() > 4096) {
            this.neighbour.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
         }
      }

      return var3;
   }

   private static final class State {
      long nextCheck;
      long nextHello;
      long nextThink;
   }
}
