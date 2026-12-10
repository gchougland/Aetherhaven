package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.server.core.plugin.PluginManager;
import com.hypixel.hytale.server.core.universe.world.World;
import java.lang.reflect.Method;

final class NoticeLink {
   private static final String API = "dev.rumorsfromaether.NoticeApi";
   static final long RETRY_MS = 10000L;
   private static volatile Class<?> api;
   private static volatile long lastTry;

   private NoticeLink() {
   }

   private static Class<?> api() {
      var var0 = api;
      if (var0 != null) {
         return var0;
      } else {
         long var1 = System.currentTimeMillis();
         if (var1 - lastTry < 10000L) {
            return null;
         } else {
            lastTry = var1;
            var0 = find("dev.rumorsfromaether.NoticeApi");
            if (var0 != null) {
               api = var0;
            }

            return var0;
         }
      }
   }

   private static Object call(String var0, Class<?>[] var1, Object... var2) {
      try {
         var var3 = api();
         if (var3 == null) {
            return null;
         } else {
            Method var4 = var3.getMethod(var0, var1);
            return var4.invoke((Object)null, var2);
         }
      } catch (Throwable var5) {
         api = null;
         return null;
      }
   }

   static boolean enabled() {
      Object var1 = call("enabled", new Class[0]);
      boolean var10000;
      if (var1 instanceof Boolean var0) {
         if (var0) {
            var10000 = true;
            return var10000;
         }
      }

      var10000 = false;
      return var10000;
   }

   static long today(World var0) {
      Object var2 = call("today", new Class[]{Object.class}, var0);
      long var10000;
      if (var2 instanceof Long var1) {
         var10000 = var1;
      } else {
         var10000 = Long.MIN_VALUE;
      }

      return var10000;
   }

   static String townId(World var0, String var1) {
      Object var3 = call("townIdFor", new Class[]{Object.class, String.class}, var0, var1);
      String var10000;
      if (var3 instanceof String var2) {
         var10000 = var2;
      } else {
         var10000 = null;
      }

      return var10000;
   }

   static String[][] board(String var0, String var1, long var2) {
      Object var5 = call("board", new Class[]{String.class, String.class, Long.TYPE}, var0, var1, var2);
      String[][] var10000;
      if (var5 instanceof String[][] var4) {
         var10000 = var4;
      } else {
         var10000 = new String[0][];
      }

      return var10000;
   }

   static int newCount(String var0, String var1, long var2) {
      Object var5 = call("newCount", new Class[]{String.class, String.class, Long.TYPE}, var0, var1, var2);
      int var10000;
      if (var5 instanceof Integer var4) {
         var10000 = var4;
      } else {
         var10000 = 0;
      }

      return var10000;
   }

   static String[][] pinnedPlaces(String var0) {
      Object var2 = call("pinnedPlaces", new Class[]{String.class}, var0);
      String[][] var10000;
      if (var2 instanceof String[][] var1) {
         var10000 = var1;
      } else {
         var10000 = new String[0][];
      }

      return var10000;
   }

   static void unpinPlace(String var0, String var1) {
      call("unpinPlace", new Class[]{String.class, String.class}, var0, var1);
   }

   static void markSeen(String var0, String var1, String[] var2) {
      call("markSeen", new Class[]{String.class, String.class, String[].class}, var0, var1, var2);
   }

   static String act(World var0, String var1, String var2) {
      Object var4 = call("act", new Class[]{Object.class, String.class, String.class}, var0, var1, var2);
      String var10000;
      if (var4 instanceof String var3) {
         var10000 = var3;
      } else {
         var10000 = null;
      }

      return var10000;
   }

   private static Class<?> find(String var0) {
      try {
         return Class.forName(var0, true, NoticeLink.class.getClassLoader());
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
