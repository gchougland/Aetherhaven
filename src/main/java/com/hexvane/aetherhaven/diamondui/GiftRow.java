package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.packets.interface_.CustomPage;
import com.hypixel.hytale.server.core.entity.entities.player.pages.CustomUIPage;
import com.hypixel.hytale.server.core.entity.entities.player.pages.PageManager;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

final class GiftRow {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   private static final String ROOT = "#DialoguePanel #DialogueFill #DialogueColumns #DialogueRightColumn #ChoicesFrame #ChoicesScroll #ChoicesRoot[";
   private static final int GIFT_ROW_H = 54;
   private static final Map<UUID, String> SHOWN = new ConcurrentHashMap<>();
   private static Method giftItem;
   private static Method icon;
   private static boolean broken;

   private GiftRow() {
   }

   static void forget(UUID var0) {
      SHOWN.remove(var0);
   }

   static int row(DialogueStyle.Rows var0) {
      if (var0 == null) {
         return -1;
      } else {
         int var1 = Math.min(var0.count, var0.h.length);

         for(int var2 = 0; var2 < var1; ++var2) {
            if (var0.h[var2] == 54 && !var0.items[var2]) {
               return var2;
            }
         }

         return -1;
      }
   }

   static void sync(UUID var0, PlayerRef var1, PageManager var2, DialogueStyle.Rows var3, String var4) {
      if (!broken && var1 != null && var2 != null && Switches.diamond(var0)) {
         CustomUIPage var5 = var2.getCustomPage();
         int var6 = DialogueStyle.isDialogue(var5) ? row(var3) : -1;
         if (var6 >= 0 && var4 != null) {
            String var7 = (String)SHOWN.get(var0);
            if (var7 == null) {
               SHOWN.put(var0, var4);
            } else if (!var7.equals(var4)) {
               if (!DialogueFx.holdForAck(var0, var2)) {
                  try {
                     if (giftItem == null) {
                        giftItem = DialogueStyle.class.getDeclaredMethod("giftItem", UICommandBuilder.class, String.class, String.class, Boolean.TYPE, Boolean.TYPE);
                        giftItem.setAccessible(true);
                        icon = DialogueStyle.class.getDeclaredMethod("icon", String.class);
                        icon.setAccessible(true);
                     }

                     boolean var8 = icon.invoke((Object)null, var4) != null;
                     UICommandBuilder var9 = new UICommandBuilder();
                     giftItem.invoke((Object)null, var9, "#DialoguePanel #DialogueFill #DialogueColumns #DialogueRightColumn #ChoicesFrame #ChoicesScroll #ChoicesRoot[" + var6 + "]", var4, !var8, var8);
                     var2.updateLegacyCustomPage(new CustomPage(var5.getClass().getName(), false, false, var5.getLifetime(), var9.getCommands(), UIEventBuilder.EMPTY_EVENT_BINDING_ARRAY));
                     SHOWN.put(var0, var4);
                  } catch (RuntimeException | ReflectiveOperationException var10) {
                     broken = true;
                     ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] the gift row could not follow the held item: " + String.valueOf(var10));
                  }

               }
            }
         } else {
            if (var6 < 0) {
               SHOWN.remove(var0);
            }

         }
      }
   }
}
