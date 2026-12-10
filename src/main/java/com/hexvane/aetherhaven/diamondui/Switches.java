package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.common.plugin.PluginManifest;
import com.hypixel.hytale.server.core.plugin.PluginBase;
import com.hypixel.hytale.server.core.plugin.PluginManager;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import java.util.UUID;

final class Switches {
   static final String BUILT_IN_DIAMOND_UI = "com.hexvane.aetherhaven.diamondui.DiamondUi";
   private static volatile Boolean builtIn;
   private static volatile Boolean ui;

   private Switches() {
   }

   static boolean npcs() {
      try {
         return AetherhavenWalkPlugin.config().immersiveNpcs;
      } catch (Throwable var1) {
         return true;
      }
   }

   static void setNpcs(boolean var0) {
      Config var1 = AetherhavenWalkPlugin.config();
      var1.immersiveNpcs = var0;
      var1.persist();
   }

   static boolean builtIn() {
      Boolean var0 = builtIn;
      if (var0 == null) {
         try {
            Class.forName("com.hexvane.aetherhaven.diamond.DiamondHud", false, Switches.class.getClassLoader());
            var0 = Boolean.TRUE;
         } catch (Throwable var2) {
            var0 = Boolean.FALSE;
         }

         builtIn = var0;
      }

      return var0;
   }

   static boolean ui() {
      Boolean var0 = ui;
      if (var0 == null) {
         boolean var1 = false;

         try {
            Class.forName("com.hexvane.aetherhaven.diamondui.DiamondUi", false, Switches.class.getClassLoader());
            var1 = true;
         } catch (Throwable var5) {
         }

         if (!var1) {
            try {
               for(PluginBase var3 : PluginManager.get().getPlugins()) {
                  PluginManifest var4 = var3.getManifest();
                  if (var4 != null && "DiamondUI".equalsIgnoreCase(var4.getName())) {
                     var1 = true;
                     break;
                  }
               }
            } catch (Throwable var6) {
            }
         }

         var0 = var1;
         ui = var0;
      }

      return var0;
   }

   static boolean look(UUID var0) {
      if (builtIn()) {
         return false;
      } else {
         try {
            if (var0 != null) {
               String var1 = CamWatch.style(var0);
               if ("classic".equals(var1)) {
                  return false;
               }

               if ("cinematic".equals(var1)) {
                  return true;
               }
            }

            return AetherhavenWalkPlugin.config().diamondHud;
         } catch (Throwable var2) {
            return true;
         }
      }
   }

   static boolean look(PlayerRef var0) {
      return look(var0 == null ? null : var0.getUuid());
   }

   static boolean diamond(UUID var0) {
      return ui() && look(var0);
   }

   static boolean diamond(PlayerRef var0) {
      return diamond(var0 == null ? null : var0.getUuid());
   }

   static void setDiamond(UUID var0, boolean var1) {
      CamWatch.setStyle(var0, var1 ? "cinematic" : "classic");
   }
}
