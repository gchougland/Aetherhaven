package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.AnimationSlot;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.entity.AnimationUtils;
import com.hypixel.hytale.server.core.entity.entities.player.pages.CustomUIPage;
import com.hypixel.hytale.server.core.entity.entities.player.pages.PageManager;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

final class DialogueFarewell {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   private static final Map<UUID, Long> LAST = new ConcurrentHashMap<>();
   private static final AtomicInteger LOGGED = new AtomicInteger();

   static void gone(UUID var0) {
      if (var0 != null) {
         LAST.remove(var0);
      }
   }

   private DialogueFarewell() {
   }

   static boolean eligible(int var0, int var1, boolean var2, String var3) {
      if (var0 >= 0 && var0 >= var1) {
         return true;
      } else {
         return var2 && "resident".equals(var3);
      }
   }

   static void say(PlayerRef var0, PageManager var1) {
      try {
         Config var2 = AetherhavenWalkPlugin.config();
         if (var0 != null) {
            TalkLife.quiet(var0.getUuid(), 3500L);
         }

         if (!var2.dialogueFarewell || !Switches.npcs() || var0 == null || var1 == null) {
            return;
         }

         TalkLife.Talk var3 = (TalkLife.Talk)TalkLife.BY_PLAYER.get(var0.getUuid());
         start(var2, var0, var1, var3 == null ? null : var3.npc, "goodbye choice");
      } catch (Throwable var4) {
         ((HytaleLogger.Api)LOG.atFine()).log("[Aetherfolk] farewell: " + String.valueOf(var4));
      }

   }

   static void left(PlayerRef var0, PageManager var1, Ref<EntityStore> var2) {
      try {
         Config var3 = AetherhavenWalkPlugin.config();
         if (var0 != null) {
            TalkLife.quiet(var0.getUuid(), 3500L);
         }

         if (!var3.dialogueFarewell || !var3.dialogueFarewellOnClose || !Switches.npcs() || var0 == null || var1 == null) {
            return;
         }

         start(var3, var0, var1, var2, "left the conversation");
      } catch (Throwable var4) {
         ((HytaleLogger.Api)LOG.atFine()).log("[Aetherfolk] farewell: " + String.valueOf(var4));
      }

   }

   private static void start(Config var0, PlayerRef var1, PageManager var2, Ref<EntityStore> var3, String var4) {
      long var5 = System.currentTimeMillis();
      Long var7 = (Long)LAST.get(var1.getUuid());
      if (var7 == null || var5 - var7 >= 2500L) {
         var var8 = var1.getReference();
         if (var3 != null && var3.isValid() && var8 != null && var8.isValid()) {
            var var9 = var8.getStore();
            DialogueStyle.Rows var10 = DialogueStyle.rows(var1.getUuid());
            int var11 = var10 == null ? -1 : var10.lastRep;
            String var12 = TalkLife.status(var3, var9);
            if (var0.dialogueFarewellFriendsOnly && !eligible(var11, var0.dialogueFarewellMinRep, var0.dialogueFarewellTownsfolk, var12)) {
               if (LOGGED.incrementAndGet() <= 15) {
                  ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] farewell skipped (" + var4 + "): friends only is on, rep " + var11 + ", " + var12);
               }

            } else {
               LAST.put(var1.getUuid(), var5);
               World var13 = ((EntityStore)var9.getExternalData()).getWorld();
               String var14 = var4 + ", rep " + var11 + ", " + var12;
               HytaleServer.get().getTaskScheduler().schedule(() -> var13.execute(() -> run(var2, var8, var3, var9, var14)), 300L, TimeUnit.MILLISECONDS);
            }
         }
      }
   }

   private static void run(PageManager var0, Ref<EntityStore> var1, Ref<EntityStore> var2, Store<EntityStore> var3, String var4) {
      StringBuilder var5 = new StringBuilder();

      try {
         if (!var2.isValid() || !var1.isValid()) {
            return;
         }

         CustomUIPage var6 = var0.getCustomPage();
         if (var6 != null) {
            if (LOGGED.incrementAndGet() <= 15) {
               ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] farewell not played (" + var4 + "): another window is open (" + var6.getClass().getSimpleName() + ")");
            }

            return;
         }

         var5.append("no closing voice; ");

         try {
            String var7 = TalkMouth.setFor(TalkMouth.rigOf(var2, var3));
            AnimationUtils.playAnimation(var2, AnimationSlot.Action, var7, "Greet", false, var3);
            var5.append("gesture ").append(var7).append("/Greet; ");
         } catch (Throwable var11) {
            var5.append("gesture failed: ").append(var11.getClass().getSimpleName()).append("; ");
         }

         try {
            NPCComponent var13 = (NPCComponent)var3.getComponent(var2, NPCComponent.getComponentType());
            if (var13 != null) {
               var13.playAnimation(var2, AnimationSlot.Status, "Wave", var3);
               Voice.hold(var2, "farewell wave", 2500L, System.currentTimeMillis());
               AhBusy.claimWave(var2, 2500L);
               var5.append("Wave (status slot); ");
            }
         } catch (Throwable var10) {
            var5.append("Wave failed: ").append(var10.getClass().getSimpleName()).append("; ");
         }

         if (LOGGED.incrementAndGet() <= 15) {
            String var14 = "?";

            try {
               NPCComponent var8 = (NPCComponent)var3.getComponent(var2, NPCComponent.getComponentType());
               if (var8 != null && var8.getRoleName() != null) {
                  var14 = var8.getRoleName();
               }
            } catch (Throwable var9) {
            }

            ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] farewell (" + var4 + ") by " + var14 + ": " + String.valueOf(var5));
         }
      } catch (Throwable var12) {
         ((HytaleLogger.Api)LOG.atFine()).log("[Aetherfolk] farewell: " + String.valueOf(var12));
      }

   }
}
