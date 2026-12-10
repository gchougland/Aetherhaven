package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.logger.HytaleLogger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import jdk.jfr.Recording;
import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordedFrame;
import jdk.jfr.consumer.RecordedStackTrace;
import jdk.jfr.consumer.RecordedThread;
import jdk.jfr.consumer.RecordingFile;

final class LagJfr {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   private static final String[] LIBS = new String[]{"java.", "javax.", "jdk.", "sun.", "com.sun.", "it.unimi.", "com.google.", "io.netty.", "org.bson.", "org.joml.", "com.hypixel.", "kotlin.", "org.slf4j.", "org.apache.", "com.fasterxml.", "io.sentry.", "org.jline.", "ch.qos.", "org.objectweb.", "net.minecrell.", "org.rocksdb.", "com.github.benmanes."};

   private LagJfr() {
   }

   static Object start() {
      try {
         Recording var0 = new Recording();
         var0.setName("Aetherfolk lag watch");
         var0.enable("jdk.ObjectAllocationSample").with("throttle", "400/s").withStackTrace();
         var0.enable("jdk.ExecutionSample").withPeriod(Duration.ofMillis(20L)).withStackTrace();
         var0.setToDisk(true);
         var0.start();
         return var0;
      } catch (Throwable var1) {
         ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] lag watch: no Java Flight Recorder on this server (" + String.valueOf(var1) + "), the rest is measured anyway");
         return null;
      }
   }

   static String stop(Object var0, StringBuilder var1, String var2) {
      if (var0 instanceof Recording var3) {
         Path var4 = null;

         String var6;
         try {
            var3.stop();
            var4 = Files.createTempFile("aetherfolk-lag", ".jfr");
            var3.dump(var4);
            HashMap<String, Long> var5 = new HashMap<>();
            HashMap<String, Long> var36 = new HashMap<>();
            HashMap<String, Long> var7 = new HashMap<>();
            HashMap<String, Long> var8 = new HashMap<>();
            HashMap<String, Long> var9 = new HashMap<>();
            long var10 = 0L;
            long var12 = 0L;
            long var14 = 0L;

            for(RecordedEvent var17 : RecordingFile.readAllEvents(var4)) {
               String var18 = var17.getEventType().getName();
               if (var18.equals("jdk.ObjectAllocationSample")) {
                  long var19 = var17.getLong("weight");
                  String[] var21 = owner(var17.getStackTrace());
                  var5.merge(var21[1], var19, Long::sum);
                  var36.merge(var21[0], var19, Long::sum);
                  var10 += var19;
               } else if (var18.equals("jdk.ExecutionSample")) {
                  String[] var39 = owner(var17.getStackTrace());
                  var7.merge(var39[1], 1L, Long::sum);
                  var8.merge(var39[0], 1L, Long::sum);
                  ++var12;
                  RecordedThread var20 = var17.getThread("sampledThread");
                  String var40 = var20 == null ? "" : String.valueOf(var20.getJavaName());
                  if (!var2.isEmpty() && var40.contains(var2)) {
                     var9.merge(var39[1], 1L, Long::sum);
                     ++var14;
                  }
               }
            }

            var1.append("FLIGHT RECORDER, memory allocated by owner (estimated ").append(var10 >> 20).append(" MB):\n");
            share(var1, var36, var10, 12, true);
            var1.append("  by code:\n");
            share(var1, var5, var10, 25, true);
            var1.append("FLIGHT RECORDER, running code by owner, all threads (").append(var12).append(" samples):\n");
            share(var1, var8, var12, 12, false);
            var1.append("  by code:\n");
            share(var1, var7, var12, 25, false);
            var1.append("FLIGHT RECORDER, the world thread '").append(var2).append("' (").append(var14).append(" samples):\n");
            share(var1, var9, var14, 20, false);
            StringBuilder var37 = new StringBuilder("Memory by owner: ");
            var37.append(top(var36, var10, 4)).append("\nWork by owner: ").append(top(var8, var12, 4));
            String var38 = var37.toString();
            return var38;
         } catch (Throwable var34) {
            var1.append("FLIGHT RECORDER failed: ").append(var34).append("\n");
            var6 = "Flight recorder failed: " + String.valueOf(var34);
         } finally {
            try {
               var3.close();
            } catch (Throwable var33) {
            }

            if (var4 != null) {
               try {
                  Files.deleteIfExists(var4);
               } catch (Throwable var32) {
               }
            }

         }

         return var6;
      } else {
         return null;
      }
   }

   private static void share(StringBuilder var0, Map<String, Long> var1, long var2, int var4, boolean var5) {
      ArrayList<Map.Entry<String, Long>> var6 = new ArrayList<>(var1.entrySet());
      var6.sort((var0x, var1x) -> Long.compare((Long)var1x.getValue(), (Long)var0x.getValue()));

      for(int var7 = 0; var7 < Math.min(var4, var6.size()); ++var7) {
         long var8 = (Long)((Map.Entry)var6.get(var7)).getValue();
         var0.append("    ").append(String.format("%5.1f%%", var2 == 0L ? (double)0.0F : (double)100.0F * (double)var8 / (double)var2)).append("  ").append((String)((Map.Entry)var6.get(var7)).getKey());
         if (var5) {
            var0.append("  (").append(var8 >> 20).append(" MB)");
         }

         var0.append("\n");
      }

   }

   private static String top(Map<String, Long> var0, long var1, int var3) {
      ArrayList<Map.Entry<String, Long>> var4 = new ArrayList<>(var0.entrySet());
      var4.sort((var0x, var1x) -> Long.compare((Long)var1x.getValue(), (Long)var0x.getValue()));
      StringBuilder var5 = new StringBuilder();

      for(int var6 = 0; var6 < Math.min(var3, var4.size()); ++var6) {
         if (var6 > 0) {
            var5.append(", ");
         }

         var5.append((String)((Map.Entry)var4.get(var6)).getKey()).append(" ").append(Math.round(var1 == 0L ? (double)0.0F : (double)100.0F * (double)(Long)((Map.Entry)var4.get(var6)).getValue() / (double)var1)).append("%");
      }

      return var5.toString();
   }

   private static String[] owner(RecordedStackTrace var0) {
      if (var0 != null && !var0.getFrames().isEmpty()) {
         String var1 = null;
         String var2 = null;

         for(RecordedFrame var4 : var0.getFrames()) {
            if (var4.getMethod() != null && var4.getMethod().getType() != null) {
               String var5 = var4.getMethod().getType().getName();
               String var10000 = simple(var5);
               String var6 = var10000 + "." + var4.getMethod().getName();
               if (var2 == null) {
                  var2 = var6;
               }

               boolean var7 = false;

               for(String var11 : LIBS) {
                  if (var5.startsWith(var11)) {
                     var7 = true;
                     break;
                  }
               }

               if (!var7) {
                  String var12 = modName(var5);
                  return new String[]{var12, var12 + ": " + var6};
               }

               if (var1 == null && var5.startsWith("com.hypixel.") && simple(var5).contains("System")) {
                  var1 = var6;
               }
            }
         }

         if (var1 != null) {
            return new String[]{"game", "game: " + var1};
         } else {
            return new String[]{"game/java", "game/java: " + var2};
         }
      } else {
         return new String[]{"unknown", "unknown"};
      }
   }

   private static String simple(String var0) {
      int var1 = var0.lastIndexOf(46);
      return var1 < 0 ? var0 : var0.substring(var1 + 1);
   }

   private static String modName(String var0) {
      if (var0.startsWith("dev.aetherhavenwalk.")) {
         return "Aetherfolk";
      } else if (var0.startsWith("com.hexvane.aetherhaven.")) {
         return "Aetherhaven";
      } else {
         String[] var1 = var0.split("\\.");
         return var1.length >= 3 ? var1[0] + "." + var1[1] + "." + var1[2] : var0;
      }
   }
}
