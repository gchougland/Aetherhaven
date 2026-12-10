package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.logger.HytaleLogger;
import java.io.BufferedWriter;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Properties;

final class PathOpts {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   static volatile boolean roadFirst = true;
   static volatile double roadMinTrip = (double)12.0F;
   static volatile boolean smoothing = true;
   static volatile int smoothSpan = 24;
   static volatile double maxSegment = (double)16.0F;
   static volatile boolean lanes = true;
   static volatile double laneOffset = 0.35;
   static volatile boolean sharedTerrain = true;
   static volatile double terrainSeconds = (double)10.0F;
   static volatile boolean lookAhead = true;
   static volatile double lookAheadSeconds = 0.6;
   static volatile boolean circleDetect = true;
   static volatile boolean stuckMemory = true;
   static volatile double stuckMemorySeconds = (double)150.0F;
   static volatile double climbHoldSeconds = 0.6;
   static volatile boolean curves = true;
   static volatile double curveRadius = 1.6;
   static volatile double pauseChance = (double)0.25F;
   static volatile double pauseMinTrip = (double)16.0F;

   private PathOpts() {
   }

   static void load(Path var0) {
      try {
         Properties var1 = new Properties();
         boolean var2 = Files.exists(var0, new LinkOption[0]);
         if (var2) {
            InputStream var3 = Files.newInputStream(var0);

            try {
               var1.load(var3);
            } catch (Throwable var7) {
               if (var3 != null) {
                  try {
                     var3.close();
                  } catch (Throwable var6) {
                     var7.addSuppressed(var6);
                  }
               }

               throw var7;
            }

            if (var3 != null) {
               var3.close();
            }
         }

         roadFirst = bool(var1, "roadFirst", roadFirst);
         roadMinTrip = num(var1, "roadMinTrip", roadMinTrip, (double)8.0F, (double)500.0F);
         smoothing = bool(var1, "smoothing", smoothing);
         smoothSpan = (int)num(var1, "smoothSpan", (double)smoothSpan, (double)2.0F, (double)60.0F);
         maxSegment = num(var1, "maxSegment", maxSegment, (double)4.0F, (double)40.0F);
         lanes = bool(var1, "lanes", lanes);
         laneOffset = num(var1, "laneOffset", laneOffset, 0.1, (double)0.5F);
         sharedTerrain = bool(var1, "sharedTerrain", sharedTerrain);
         terrainSeconds = num(var1, "terrainSeconds", terrainSeconds, (double)1.0F, (double)120.0F);
         lookAhead = bool(var1, "lookAhead", lookAhead);
         lookAheadSeconds = num(var1, "lookAheadSeconds", lookAheadSeconds, 0.2, (double)5.0F);
         circleDetect = bool(var1, "circleDetect", circleDetect);
         stuckMemory = bool(var1, "stuckMemory", stuckMemory);
         stuckMemorySeconds = num(var1, "stuckMemorySeconds", stuckMemorySeconds, (double)10.0F, (double)3600.0F);
         climbHoldSeconds = num(var1, "climbHoldSeconds", climbHoldSeconds, (double)0.0F, (double)5.0F);
         curves = bool(var1, "curves", curves);
         curveRadius = num(var1, "curveRadius", curveRadius, 0.4, (double)4.0F);
         pauseChance = num(var1, "pauseChance", pauseChance, (double)0.0F, (double)1.0F);
         pauseMinTrip = num(var1, "pauseMinTrip", pauseMinTrip, (double)4.0F, (double)200.0F);
         boolean var9 = num(var1, "version", (double)1.0F, (double)0.0F, (double)1000.0F) < (double)3.0F;
         if (var9 && var2 && Math.abs(roadMinTrip - (double)28.0F) < 1.0E-9) {
            roadMinTrip = (double)12.0F;
         }

         if (!var2 || var9) {
            save(var0);
         }
      } catch (Throwable var8) {
         ((HytaleLogger.Api)LOG.atWarning()).log("[AetherhavenWalk] walking upgrade settings not read (defaults used): " + String.valueOf(var8));
      }

   }

   private static void save(Path var0) throws Exception {
      Properties var1 = new Properties();
      var1.setProperty("version", "3");
      var1.setProperty("roadFirst", String.valueOf(roadFirst));
      var1.setProperty("roadMinTrip", String.valueOf(roadMinTrip));
      var1.setProperty("smoothing", String.valueOf(smoothing));
      var1.setProperty("smoothSpan", String.valueOf(smoothSpan));
      var1.setProperty("maxSegment", String.valueOf(maxSegment));
      var1.setProperty("lanes", String.valueOf(lanes));
      var1.setProperty("laneOffset", String.valueOf(laneOffset));
      var1.setProperty("sharedTerrain", String.valueOf(sharedTerrain));
      var1.setProperty("terrainSeconds", String.valueOf(terrainSeconds));
      var1.setProperty("lookAhead", String.valueOf(lookAhead));
      var1.setProperty("lookAheadSeconds", String.valueOf(lookAheadSeconds));
      var1.setProperty("circleDetect", String.valueOf(circleDetect));
      var1.setProperty("stuckMemory", String.valueOf(stuckMemory));
      var1.setProperty("stuckMemorySeconds", String.valueOf(stuckMemorySeconds));
      var1.setProperty("climbHoldSeconds", String.valueOf(climbHoldSeconds));
      var1.setProperty("curves", String.valueOf(curves));
      var1.setProperty("curveRadius", String.valueOf(curveRadius));
      var1.setProperty("pauseChance", String.valueOf(pauseChance));
      var1.setProperty("pauseMinTrip", String.valueOf(pauseMinTrip));
      Files.createDirectories(var0.getParent());
      BufferedWriter var2 = Files.newBufferedWriter(var0);

      try {
         var1.store(var2, "Aetherhaven Walk, walking upgrades (0.19). roadFirst: long trips are planned as walk to the nearest drawn path, follow the path network, walk off it to the target (much cheaper to plan, and villagers stay on your roads). roadMinTrip: trips shorter than this many blocks are planned directly. smoothing / smoothSpan / maxSegment: straight lines instead of a waypoint on every block (along paths and over plain open ground only, never near walls or water), at most maxSegment blocks long (the game gives up on a waypoint after 12 seconds, so keep this under about 25). lanes / laneOffset: on wide paths villagers keep to one side so two villagers going opposite ways pass each other instead of walking through each other. sharedTerrain / terrainSeconds: route searches share what they have read of the world for this long. lookAhead / lookAheadSeconds: the next waypoints are checked as the villager walks, and the route is replanned when something has been built on it. circleDetect: a villager that walks around without getting anywhere is replanned early (before the game teleports it to its destination). stuckMemory / stuckMemorySeconds: places where villagers got stuck are avoided by the others for this long. curves / curveRadius (0.62.75): the corners of a route become curves that start and end curveRadius blocks before and after the corner (only where a body can walk all of it). pauseChance / pauseMinTrip (0.62.75): on a trip of at least pauseMinTrip blocks a villager now and then (this chance per trip) stops for a moment somewhere on the way, at a junction if there is one, and looks around. climbHoldSeconds: once the climb height of a walking villager has changed it is not changed again for this long, so a villager passing low furniture does not flip between hopping and stepping every tick (0 switches this off).");
      } catch (Throwable var6) {
         if (var2 != null) {
            try {
               var2.close();
            } catch (Throwable var5) {
               var6.addSuppressed(var5);
            }
         }

         throw var6;
      }

      if (var2 != null) {
         var2.close();
      }

   }

   private static boolean bool(Properties var0, String var1, boolean var2) {
      String var3 = var0.getProperty(var1);
      return var3 == null ? var2 : Boolean.parseBoolean(var3.trim());
   }

   private static double num(Properties var0, String var1, double var2, double var4, double var6) {
      String var8 = var0.getProperty(var1);
      if (var8 == null) {
         return var2;
      } else {
         try {
            return Math.max(var4, Math.min(var6, Double.parseDouble(var8.trim())));
         } catch (NumberFormatException var10) {
            return var2;
         }
      }
   }
}
