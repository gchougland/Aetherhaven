package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.autonomy.VillagerLifeState;
import com.hexvane.aetherhaven.autonomy.VillagerLifeSystem;
import com.hexvane.aetherhaven.npc.NpcReputationWaveState;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.AnimationSlot;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.modules.entity.component.ActiveAnimationComponent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.lang.reflect.Field;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

final class AhBusy {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   private static volatile boolean fieldsTried;
   private static Field fBubbleUntil;
   private static Field fNextEmote;
   private static Field fNextContextThought;
   private static volatile boolean warned;
   private static volatile Float theirChance;
   private static volatile Object mutedCfg;
   private static ScheduledFuture<?> keeper;

   private AhBusy() {
   }

   private static boolean fields() {
      if (fieldsTried) {
         return fBubbleUntil != null;
      } else {
         synchronized(AhBusy.class) {
            if (fieldsTried) {
               return fBubbleUntil != null;
            } else {
               try {
                  var var1 = VillagerLifeState.class;
                  Field var2 = var1.getDeclaredField("bubbleUntilMs");
                  Field var3 = var1.getDeclaredField("nextEmoteMs");
                  Field var4 = var1.getDeclaredField("nextContextThoughtMs");
                  var2.setAccessible(true);
                  var3.setAccessible(true);
                  var4.setAccessible(true);
                  fNextEmote = var3;
                  fNextContextThought = var4;
                  fBubbleUntil = var2;
               } catch (Throwable var6) {
                  ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] could not link up with Aetherhaven's bubbles (its bubbles may overlap ours): " + String.valueOf(var6));
               }

               fieldsTried = true;
               return fBubbleUntil != null;
            }
         }
      }
   }

   private static VillagerLifeState life(Ref<EntityStore> var0) {
      return var0 != null && var0.isValid() ? (VillagerLifeState)var0.getStore().getComponent(var0, VillagerLifeState.getComponentType()) : null;
   }

   static void ourTurn(Ref<EntityStore> var0, long var1) {
      try {
         if (!fields()) {
            return;
         }

         VillagerLifeState var3 = life(var0);
         if (var3 == null) {
            return;
         }

         long var4 = System.nanoTime() / 1000000L;
         long var6 = System.currentTimeMillis();
         if (fBubbleUntil.getLong(var3) < var4 + var1) {
            fBubbleUntil.setLong(var3, var4 + var1);
         }

         if (fNextEmote.getLong(var3) < var6 + var1 + 1200L) {
            fNextEmote.setLong(var3, var6 + var1 + 1200L);
         }

         if (fNextContextThought.getLong(var3) < var6 + var1 + 1200L) {
            fNextContextThought.setLong(var3, var6 + var1 + 1200L);
         }
      } catch (Throwable var8) {
         if (!warned) {
            warned = true;
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] Aetherhaven bubble handshake: " + String.valueOf(var8));
         }
      }

   }

   static boolean theirBubbleUp(Ref<EntityStore> var0) {
      try {
         if (!fields()) {
            return false;
         } else {
            VillagerLifeState var1 = life(var0);
            return var1 != null && fBubbleUntil.getLong(var1) > System.nanoTime() / 1000000L;
         }
      } catch (Throwable var2) {
         return false;
      }
   }

   static void claimWave(Ref<EntityStore> var0, long var1) {
      try {
         if (var0 == null || !var0.isValid()) {
            return;
         }

         var var3 = var0.getStore();
         NpcReputationWaveState var4 = (NpcReputationWaveState)var3.getComponent(var0, NpcReputationWaveState.getComponentType());
         if (var4 == null) {
            return;
         }

         long var5 = System.currentTimeMillis();
         var4.clearWaveTarget();
         if (var4.getWaveUntilMs() < var5 + var1) {
            var4.setWaveUntilMs(var5 + var1);
         }

         if (var4.getCooldownUntilMs() < var5 + var1 + 30000L) {
            var4.setCooldownUntilMs(var5 + var1 + 30000L);
         }
      } catch (Throwable var7) {
      }

   }

   static synchronized void start() {
      if (keeper == null) {
         try {
            keeper = HytaleServer.get().getTaskScheduler().scheduleAtFixedRate(AhBusy::keepWavesOurs, 5000L, 60000L, TimeUnit.MILLISECONDS);
         } catch (Throwable var1) {
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] ours-only waves off: " + String.valueOf(var1));
         }

      }
   }

   static void keepWavesOurs() {
      try {
         AetherhavenPlugin var0 = AetherhavenPlugin.get();
         if (var0 == null) {
            return;
         }

         Object var1 = var0.getConfig().get();
         if (var1 == null) {
            return;
         }

         Field var2 = var1.getClass().getDeclaredField("reputationWaveChancePerCheck");
         var2.setAccessible(true);
         boolean var3 = AetherhavenWalkPlugin.config().wave && Switches.npcs();
         float var4 = var2.getFloat(var1);
         if (var3) {
            if (var4 != 0.0F) {
               theirChance = var4;
               mutedCfg = var1;
               var2.setFloat(var1, 0.0F);
               ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] Aetherhaven's reputation wave is resting (our waves are on); its config file is unchanged");
            }
         } else if (var4 == 0.0F && theirChance != null && mutedCfg == var1) {
            var2.setFloat(var1, theirChance);
            ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] Aetherhaven's reputation wave is back (our waves are off)");
         }
      } catch (Throwable var5) {
         if (!warned) {
            warned = true;
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] ours-only waves: " + String.valueOf(var5));
         }
      }

   }

   static boolean busy(Ref<EntityStore> var0, Store<EntityStore> var1) {
      try {
         if (VillagerLifeSystem.ownsActivity(var0, var1)) {
            return true;
         }

         NpcReputationWaveState var2 = (NpcReputationWaveState)var1.getComponent(var0, NpcReputationWaveState.getComponentType());
         if (var2 != null && var2.isWaveActive(System.currentTimeMillis())) {
            return true;
         }

         ActiveAnimationComponent var3 = (ActiveAnimationComponent)var1.getComponent(var0, ActiveAnimationComponent.getComponentType());
         if (var3 != null) {
            String[] var4 = var3.getActiveAnimations();
            int var5 = AnimationSlot.Emote.ordinal();
            return var4 != null && var5 < var4.length && var4[var5] != null && !var4[var5].isBlank();
         }
      } catch (Throwable var6) {
      }

      return false;
   }

   static void holdTheirWave(Ref<EntityStore> var0, Store<EntityStore> var1, long var2) {
      try {
         NpcReputationWaveState var4 = (NpcReputationWaveState)var1.getComponent(var0, NpcReputationWaveState.getComponentType());
         if (var4 != null) {
            long var5 = System.currentTimeMillis() + var2;
            if (var4.getCooldownUntilMs() < var5) {
               var4.setCooldownUntilMs(var5);
            }
         }
      } catch (Throwable var7) {
      }

   }
}
