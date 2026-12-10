package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.server.core.plugin.PluginManager;
import com.hypixel.hytale.server.core.universe.world.World;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

final class RumorsLink {
   private static final String API = "dev.rumorsfromaether.RumorsApi";
   static final long RETRY_MS = 10000L;
   private static volatile Method method;
   private static volatile long lastTry;
   private static volatile boolean broken;
   private static volatile Method regionMethod;
   private static volatile Method namesMethod;
   private static volatile long regionTry;
   private static volatile long namesTry;
   private static volatile long namesAt;
   private static volatile Map<String, Integer> names = Map.of();

   private RumorsLink() {
   }

   static String[] structureAt(World var0, double var1, double var3) {
      try {
         Method var5 = method;
         if (var5 == null) {
            long var6 = System.currentTimeMillis();
            if (broken || var6 - lastTry < 10000L) {
               return null;
            }

            lastTry = var6;
            var5 = lookup();
            if (var5 == null) {
               return null;
            }

            method = var5;
         }

         Object var9 = var5.invoke((Object)null, var0, var1, var3);
         String[] var10000;
         if (var9 instanceof String[] var7) {
            if (var7.length >= 2) {
               var10000 = var7;
               return var10000;
            }
         }

         var10000 = null;
         return var10000;
      } catch (Throwable var8) {
         method = null;
         return null;
      }
   }

   static String regionName(World var0, double var1, double var3) {
      try {
         Method var5 = regionMethod;
         if (var5 == null) {
            long var6 = System.currentTimeMillis();
            if (broken || var6 - regionTry < 10000L) {
               return null;
            }

            regionTry = var6;
            var var8 = find("dev.rumorsfromaether.RumorsApi");
            if (var8 == null) {
               return null;
            }

            try {
               var5 = var8.getMethod("regionName", Object.class, Double.TYPE, Double.TYPE);
            } catch (Throwable var10) {
               return null;
            }

            regionMethod = var5;
         }

         Object var12 = var5.invoke((Object)null, var0, var1, var3);
         String var10000;
         if (var12 instanceof String var7) {
            var10000 = var7;
         } else {
            var10000 = null;
         }

         return var10000;
      } catch (Throwable var11) {
         regionMethod = null;
         return null;
      }
   }

   static Map<String, Integer> placeWords(int var0) {
      try {
         long var1 = System.currentTimeMillis();
         if (var1 - namesAt < 1500L) {
            return names;
         }

         namesAt = var1;
         Method var3 = namesMethod;
         if (var3 == null) {
            if (broken || var1 - namesTry < 10000L) {
               return names;
            }

            namesTry = var1;
            var var4 = find("dev.rumorsfromaether.RumorsApi");
            if (var4 == null) {
               return names;
            }

            try {
               var3 = var4.getMethod("placeNames");
            } catch (Throwable var12) {
               return names;
            }

            namesMethod = var3;
         }

         Object var14 = var3.invoke((Object)null);
         if (var14 instanceof String[] var5) {
            HashMap<String, Integer> var6 = new HashMap<>();

            for(String var10 : var5) {
               if (var10 != null) {
                  String var11 = var10.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
                  if (var11.length() >= 4) {
                     var6.put(var11, var0);
                  }
               }
            }

            names = var6;
         }
      } catch (Throwable var13) {
         namesMethod = null;
      }

      return names;
   }

   private static Method lookup() {
      var var0 = find("dev.rumorsfromaether.RumorsApi");
      if (var0 == null) {
         return null;
      } else {
         try {
            return var0.getMethod("structureAt", Object.class, Double.TYPE, Double.TYPE);
         } catch (Throwable var2) {
            broken = true;
            return null;
         }
      }
   }

   private static Class<?> find(String var0) {
      try {
         return Class.forName(var0, true, RumorsLink.class.getClassLoader());
      } catch (Throwable var3) {
         try {
            PluginManager.PluginBridgeClassLoader var1 = PluginManager.get().getBridgeClassLoader();
            if (var1 != null) {
               return Class.forName(var0, true, var1);
            }
         } catch (Throwable var2) {
         }

         return null;
      }
   }
}
