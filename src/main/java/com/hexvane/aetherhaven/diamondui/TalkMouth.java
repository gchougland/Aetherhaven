package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.npc.NpcFaceVisuals;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.AnimationSlot;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.entity.AnimationUtils;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

final class TalkMouth {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   static final String SET_PREFIX = "AetherWalk_Talk_";
   private static final String HUMAN_SET = "Aetherhaven_Life_Actions";
   private static final Set<String> LOGGED = ConcurrentHashMap.newKeySet();
   private static final Map<Ref<EntityStore>, Integer> GEN = new ConcurrentHashMap<>();
   private static final String[] TALK_GESTURES = new String[]{"Explain", "Story", "Explain", "Agree", "Story", "Explain"};

   private TalkMouth() {
   }

   static String rigFor(String var0, String var1, String var2) {
      String var3 = ((var0 == null ? "" : var0) + " " + (var1 == null ? "" : var1) + " " + (var2 == null ? "" : var2)).toLowerCase(Locale.ROOT);
      if (var3.contains("kweebec")) {
         return "Kweebec";
      } else if (var3.contains("goblin")) {
         return "Goblin";
      } else if (var3.contains("trork")) {
         return "Trork";
      } else if (var3.contains("feran")) {
         return "Feran";
      } else if (var3.contains("klops")) {
         return "Klops";
      } else if (var3.contains("slothian")) {
         return "Slothian";
      } else {
         return var3.contains("skeleton") ? "Skeleton" : null;
      }
   }

   static String setFor(String var0) {
      return var0 == null ? "Aetherhaven_Life_Actions" : "AetherWalk_Talk_" + var0;
   }

   static String gestureFor(String var0, String var1, int var2) {
      switch (var0 == null ? "" : var0.toLowerCase(Locale.ROOT)) {
         case "question":
            return "Question";
         case "laugh":
            return "Laugh";
         case "gasp":
            return "Surprise";
         case "grumble":
         case "groan":
            return "Disagree";
         case "agree":
            return "Agree";
         case "greet":
            return "Greet";
         default:
            if (var1 != null) {
               String var4 = var1.strip();
               if (var4.endsWith("?")) {
                  return "Question";
               }

               if (var4.endsWith("!") && var4.length() < 60) {
                  return "Surprise";
               }
            }

            return TALK_GESTURES[Math.floorMod(var2, TALK_GESTURES.length)];
      }
   }

   static void line(Ref<EntityStore> var0, String var1, String var2, Store<EntityStore> var3) {
      Config var4 = AetherhavenWalkPlugin.config();
      if (var4.neighbourAnimate && Switches.npcs() && var0 != null && var0.isValid()) {
         World var5 = ((EntityStore)var3.getExternalData()).getWorld();
         int var6 = (Integer)GEN.merge(var0, 1, Integer::sum);
         long var7 = Math.max(5L, var4.dialogueLetterMs);
         long var9 = movingTime(var2, var7);
         var5.execute(() -> play(var0, var3, var6, var1, var2, 0, var9));
      }
   }

   static long movingTime(String var0, long var1) {
      long var3 = 0L;
      if (var0 != null && !var0.isEmpty()) {
         long[] var5 = DialogueAnim.letterTimes(var0, Math.max(5L, var1));
         var3 = var5[var5.length - 1];
      } else {
         var3 = 60L * var1;
      }

      return Math.min(14000L, Math.max(2200L, var3 + 900L));
   }

   private static void play(Ref<EntityStore> var0, Store<EntityStore> var1, int var2, String var3, String var4, int var5, long var6) {
      if (var0.isValid() && Switches.npcs() && Integer.valueOf(var2).equals(GEN.get(var0))) {
         try {
            String var8 = rigOf(var0, var1);
            String var9 = setFor(var8);
            String var10 = var5 == 0 ? gestureFor(var3, var4, ThreadLocalRandom.current().nextInt(100)) : TALK_GESTURES[ThreadLocalRandom.current().nextInt(TALK_GESTURES.length)];
            if (LOGGED.add("play-" + (var8 == null ? "none" : var8))) {
               ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] neighbour talk gestures: animation set " + var9 + (var8 == null ? " (no face rig known for this model: body gestures only)" : " (mouth, face and body)"));
            }

            AnimationUtils.playAnimation(var0, AnimationSlot.Action, var9, var10, false, var1);
         } catch (Throwable var11) {
            if (LOGGED.add("fail")) {
               ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] neighbour talk gesture failed: " + String.valueOf(var11));
            }

            return;
         }

         long var12 = 1900L;
         if (var6 - var12 > 0L) {
            World var13 = ((EntityStore)var1.getExternalData()).getWorld();
            HytaleServer.get().getTaskScheduler().schedule(() -> var13.execute(() -> play(var0, var1, var2, var3, var4, var5 + 1, var6 - var12)), var12, TimeUnit.MILLISECONDS);
         }
      }
   }

   static void end(Ref<EntityStore> var0) {
      if (var0 != null) {
         GEN.remove(var0);
      }

   }

   static String rigOf(Ref<EntityStore> var0, Store<EntityStore> var1) {
      String var2 = null;
      String var3 = null;
      String var4 = null;

      try {
         ModelComponent var5 = (ModelComponent)var1.getComponent(var0, ModelComponent.getComponentType());
         if (var5 != null && var5.getModel() != null) {
            var2 = var5.getModel().getModelAssetId();
            if (var2 != null) {
               ModelAsset var6 = (ModelAsset)ModelAsset.getAssetMap().getAsset(var2);
               if (var6 != null) {
                  var3 = var6.getModel();
               }
            }
         }

         NPCComponent var8 = (NPCComponent)var1.getComponent(var0, NPCComponent.getComponentType());
         if (var8 != null) {
            var4 = var8.getRoleName();
         }
      } catch (Throwable var7) {
      }

      return rigFor(var2, var3, var4);
   }

   static boolean aetherhavenSupports(Ref<EntityStore> var0, Store<EntityStore> var1) {
      try {
         return NpcFaceVisuals.supportsFaceExpressions(var0, var1);
      } catch (Throwable var3) {
         return false;
      }
   }
}
