package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

final class UiDebug {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   private static final Set<UUID> ON = ConcurrentHashMap.newKeySet();
   private static final Set<String> SEEN = ConcurrentHashMap.newKeySet();

   private UiDebug() {
   }

   static boolean on(UUID var0) {
      return var0 != null && ON.contains(var0);
   }

   static boolean on(PlayerRef var0) {
      return var0 != null && on(var0.getUuid());
   }

   static void set(UUID var0, boolean var1) {
      if (var0 != null) {
         if (var1) {
            ON.add(var0);
         } else {
            ON.remove(var0);
            SEEN.removeIf((var1x) -> var1x.startsWith(String.valueOf(var0) + "|"));
         }

      }
   }

   static void note(PlayerRef var0, String var1) {
      if (on(var0)) {
         ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk debug] " + var1);

         try {
            var0.sendMessage(Message.raw("[af debug] " + var1));
         } catch (Throwable var3) {
         }

      }
   }

   static void noteOnce(PlayerRef var0, String var1, String var2) {
      if (on(var0)) {
         var var10000 = SEEN;
         String var10001 = String.valueOf(var0.getUuid());
         if (var10000.add(var10001 + "|" + var1)) {
            note(var0, var2);
            return;
         }
      }

   }

   static void error(PlayerRef var0, String var1, Throwable var2) {
      if (on(var0)) {
         ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk debug] " + var1 + ": " + String.valueOf(var2));

         try {
            var0.sendMessage(Message.raw("[af debug] ERROR in " + var1 + ": " + String.valueOf(var2)));
         } catch (Throwable var4) {
         }

      }
   }
}
