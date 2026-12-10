package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;

final class DialogueSound {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   static final String OPEN = "AetherWalk_Dialogue_Open";
   static final String CLOSE = "AetherWalk_Dialogue_Close";
   static final String PICK = "AetherWalk_Dialogue_Pick";
   static final String HOVER = "AetherWalk_Dialogue_Hover";
   static final String SCROLL = "AetherWalk_Dialogue_Scroll";
   static final String GIFT = "AetherWalk_Dialogue_Gift";
   static final String HEART = "AetherWalk_HeartGain";
   static final String LEVEL = "AetherWalk_LevelUp";
   private static boolean warned;

   static String pop(int var0) {
      return "AetherWalk_HeartPop" + Math.max(0, Math.min(9, var0));
   }

   private DialogueSound() {
   }

   static void play(PlayerRef var0, String var1) {
      if (var0 != null && AetherhavenWalkPlugin.config().dialogueSounds && Switches.diamond(var0)) {
         try {
            SoundUtil.playSoundEvent2dToPlayer(var0, var1, SoundCategory.UI);
         } catch (Throwable var3) {
            if (!warned) {
               warned = true;
               ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] conversation sound " + var1 + " could not play: " + String.valueOf(var3));
            }
         }

      }
   }
}
