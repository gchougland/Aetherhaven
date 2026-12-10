package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

final class Stalls {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   private static final long BEAT_MS = 50L;
   private static final long FIRST_LOOK_MS = 300L;
   private static final long SECOND_LOOK_MS = 700L;
   private static final long REPORT_OVER_MS = 400L;
   private static final Map<World, Beat> BEATS = new ConcurrentHashMap<>();
   private static volatile boolean started;
   private static long lastReport;
   static volatile int reported;

   private Stalls() {
   }

   static synchronized void start() {
      if (!started) {
         started = true;

         try {
            HytaleServer.get().getTaskScheduler().scheduleAtFixedRate(Stalls::post, 3000L, 50L, TimeUnit.MILLISECONDS);
            Thread var0 = new Thread(Stalls::watch, "Aetherfolk-stall-watch");
            var0.setDaemon(true);
            var0.start();
         } catch (Throwable var1) {
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] stall watch off: " + String.valueOf(var1));
         }

      }
   }

   private static void post() {
      try {
         for(World var1 : Universe.get().getWorlds().values()) {
            if (var1.getPlayerCount() > 0) {
               Beat var2 = (Beat)BEATS.computeIfAbsent(var1, (var0) -> new Beat());
               if (!var2.posted) {
                  var2.posted = true;
                  var1.execute(() -> {
                     var2.thread = Thread.currentThread();
                     var2.posted = false;
                     long var2x = System.nanoTime();
                     long var4 = (var2x - var2.at) / 1000000L;
                     var2.at = var2x;
                     if (var4 >= 400L) {
                        report(var1, var2, var4);
                     }

                     var2.look1 = null;
                     var2.look2 = null;
                     var2.gcAtBeat = gcMs();
                  });
               }
            }
         }
      } catch (Throwable var3) {
      }

   }

   private static void watch() {
      while(true) {
         try {
            Thread.sleep(50L);
            long var0 = System.nanoTime();

            for(Beat var3 : BEATS.values()) {
               long var4 = (var0 - var3.at) / 1000000L;
               if (var4 >= 300L && var3.look1 == null) {
                  var3.look1 = stack(var3.thread);
               }

               if (var4 >= 700L && var3.look2 == null) {
                  var3.look2 = stack(var3.thread);
               }
            }
         } catch (InterruptedException var6) {
            return;
         } catch (Throwable var7) {
         }
      }
   }

   private static void report(World var0, Beat var1, long var2) {
      long var4 = System.currentTimeMillis();
      if (var4 - lastReport >= 5000L) {
         lastReport = var4;
         ++reported;
         long var6 = var1.gcAtBeat >= 0L ? Math.max(0L, gcMs() - var1.gcAtBeat) : -1L;
         Runtime var8 = Runtime.getRuntime();
         long var9 = var8.totalMemory() - var8.freeMemory() >> 20;
         long var11 = var8.maxMemory() >> 20;
         HytaleLogger.Api var10000 = (HytaleLogger.Api)LOG.atWarning();
         String var10001 = var0.getName();
         var10000.log("[Aetherfolk] STALL: world '" + var10001 + "' stopped for " + var2 + " ms | garbage collection during it: " + (var6 < 0L ? "?" : var6 + " ms") + " | memory " + var9 + " of " + var11 + " MB | running at 0.3 s: " + (var1.look1 == null ? "-" : var1.look1) + " | running at 0.7 s: " + (var1.look2 == null ? "-" : var1.look2));
      }
   }

   private static long gcMs() {
      long var0 = 0L;

      for(GarbageCollectorMXBean var3 : ManagementFactory.getGarbageCollectorMXBeans()) {
         long var4 = var3.getCollectionTime();
         if (var4 > 0L) {
            var0 += var4;
         }
      }

      return var0;
   }

   private static String stack(Thread var0) {
      if (var0 == null) {
         return "?";
      } else {
         StackTraceElement[] var1 = var0.getStackTrace();
         if (var1.length == 0) {
            return "(idle)";
         } else {
            StringBuilder var2 = new StringBuilder();

            for(int var3 = 0; var3 < Math.min(2, var1.length); ++var3) {
               var2.append(var3 > 0 ? " < " : "").append(frame(var1[var3]));
            }

            int var8 = 0;
            String var4 = null;

            for(int var5 = 2; var5 < var1.length && var8 < 5; ++var5) {
               String var6 = var1[var5].getClassName();
               if (!var6.startsWith("java.") && !var6.startsWith("jdk.") && !var6.startsWith("sun.") && !var6.startsWith("it.unimi.") && !var6.startsWith("com.hypixel.hytale.component.")) {
                  String var7 = frame(var1[var5]);
                  if (!var7.equals(var4)) {
                     var2.append(" << ").append(var7);
                     var4 = var7;
                     ++var8;
                  }
               }
            }

            return var2.toString();
         }
      }
   }

   private static String frame(StackTraceElement var0) {
      String var10000 = var0.getClassName();
      return var10000 + "." + var0.getMethodName() + (var0.getLineNumber() > 0 ? ":" + var0.getLineNumber() : "");
   }

   private static final class Beat {
      volatile long at = System.nanoTime();
      volatile Thread thread;
      volatile boolean posted;
      String look1;
      String look2;
      volatile long gcAtBeat = -1L;
   }
}
