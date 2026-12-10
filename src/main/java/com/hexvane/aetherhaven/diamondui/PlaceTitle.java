package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.speech.DialogueMessagePlainText;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.PlotFootprintRecord;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.FormattedMessage;
import com.hypixel.hytale.protocol.packets.interface_.EventTitleStyle;
import com.hypixel.hytale.protocol.packets.interface_.ShowEventTitle;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.WorldMapTracker;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import org.joml.Vector3d;

final class PlaceTitle {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   static final long TICK_MS = 500L;
   static final int OUT_TICKS = 6;
   static final int ZONE_TICKS = 2;
   static final int STRUCT_OUT_TICKS = 4;
   static final long TITLE_GAP_MS = 6000L;
   static final long MAX_WAIT_MS = 15000L;
   static final long FORGET_MS = 10000L;
   static final float DURATION = 5.0F;
   static final float FADE = 0.5F;
   private static final Map<UUID, St> STATES = new ConcurrentHashMap<>();
   private static volatile boolean started;
   private static volatile boolean warned;

   static void gone(UUID var0) {
      if (var0 != null) {
         STATES.remove(var0);
      }
   }

   private PlaceTitle() {
   }

   static synchronized void start() {
      if (!started) {
         started = true;

         try {
            HytaleServer.get().getTaskScheduler().scheduleAtFixedRate(PlaceTitle::pump, 3000L, 500L, TimeUnit.MILLISECONDS);
         } catch (Throwable var1) {
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] place titles off: " + String.valueOf(var1));
         }

      }
   }

   static boolean townStep(St var0, boolean var1, UUID var2, boolean var3) {
      if (var1) {
         var0.townId = var2;
         var0.townShown = var2 != null;
         var0.outTicks = 0;
         return false;
      } else if (var2 == null) {
         if (++var0.outTicks >= 6) {
            var0.townId = null;
            var0.townShown = false;
         }

         return false;
      } else {
         var0.outTicks = 0;
         if (!var2.equals(var0.townId)) {
            var0.townId = var2;
            var0.townShown = false;
         }

         if (var3 && !var0.townShown) {
            var0.townShown = true;
            return true;
         } else {
            return false;
         }
      }
   }

   static boolean zoneStep(St var0, String var1, boolean var2, long var3) {
      if (!var0.zoneSeeded) {
         if (var1 == null) {
            return false;
         } else {
            var0.zoneSeeded = true;
            var0.shownRegion = var1;
            var0.candRegion = null;
            var0.candTicks = 0;
            return false;
         }
      } else if (var1 != null && !var1.equals(var0.shownRegion)) {
         if (!var1.equals(var0.candRegion)) {
            var0.candRegion = var1;
            var0.candTicks = 1;
            var0.candNew = !var2;
            var0.candSince = var3;
            return false;
         } else if (++var0.candTicks < 2) {
            return false;
         } else if (var0.candNew) {
            var0.shownRegion = var1;
            var0.candRegion = null;
            return false;
         } else if (var3 - var0.lastTitle < 6000L && var3 - var0.candSince < 15000L) {
            return false;
         } else {
            var0.shownRegion = var1;
            var0.candRegion = null;
            return true;
         }
      } else {
         var0.candRegion = null;
         var0.candTicks = 0;
         return false;
      }
   }

   static void zoneQuiet(St var0, String var1) {
      var0.candRegion = null;
      var0.candTicks = 0;
      if (var1 != null) {
         var0.zoneSeeded = true;
         var0.shownRegion = var1;
      }
   }

   static boolean structStep(St var0, boolean var1, String var2) {
      if (var1) {
         var0.structKey = var2;
         var0.structOut = 0;
         return false;
      } else if (var2 == null) {
         if (++var0.structOut >= 4) {
            var0.structKey = null;
         }

         return false;
      } else {
         var0.structOut = 0;
         if (!var2.equals(var0.structKey)) {
            var0.structKey = var2;
            return true;
         } else {
            return false;
         }
      }
   }

   static void structQuiet(St var0, String var1) {
      var0.structOut = 0;
      var0.structKey = var1;
   }

   static double distance(int var0, int var1, int var2, int var3, int var4, int var5) {
      double var6 = var0 < var2 ? (double)(var2 - var0) : (double)Math.max(0, var0 - var4);
      double var8 = var1 < var3 ? (double)(var3 - var1) : (double)Math.max(0, var1 - var5);
      return Math.sqrt(var6 * var6 + var8 * var8);
   }

   private static boolean on(boolean var0) {
      return on(var0, (UUID)null);
   }

   private static boolean on(boolean var0, UUID var1) {
      return on(var0 ? 0 : 1, var1);
   }

   private static boolean on(int var0, UUID var1) {
      try {
         Config var2 = AetherhavenWalkPlugin.config();
         boolean var3 = var0 == 0 ? var2.placeTitleTowns : (var0 == 1 ? var2.placeTitleZones : var2.placeTitleStructures);
         return var2.placeTitles && var3 && (var1 == null || Switches.diamond(var1));
      } catch (Throwable var4) {
         return true;
      }
   }

   static void pump() {
      try {
         long var0 = System.currentTimeMillis();
         STATES.values().removeIf((var2) -> var0 - var2.seen > 10000L);
         if (!on(0, (UUID)null) && !on(1, (UUID)null) && !on(2, (UUID)null) && !on(3, (UUID)null)) {
            return;
         }

         for(World var3 : Universe.get().getWorlds().values()) {
            if (var3.getPlayerCount() > 0) {
               var3.execute(() -> {
                  try {
                     tickWorld(var3);
                  } catch (Throwable var2) {
                     if (!warned) {
                        warned = true;
                        ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] place titles: " + String.valueOf(var2));
                     }
                  }

               });
            }
         }
      } catch (Throwable var4) {
      }

   }

   private static void tickWorld(World var0) {
      boolean var1 = on(0, (UUID)null);
      boolean var2 = on(1, (UUID)null);
      boolean var3 = on(2, (UUID)null);
      int var4 = 12;

      try {
         var4 = AetherhavenWalkPlugin.config().placeTitleNear;
      } catch (Throwable var34) {
      }

      TownManager var5 = null;
      if (var1) {
         try {
            var5 = AetherhavenWorldRegistries.getOrCreateTownManager(var0, AetherhavenPlugin.get());
         } catch (Throwable var33) {
         }
      }

      long var6 = System.currentTimeMillis();

      for(PlayerRef var9 : var0.getPlayerRefs()) {
         Ref<EntityStore> var10 = var9 == null ? null : var9.getReference();
         if (var10 != null && var10.isValid()) {
            var var11 = var10.getStore();
            Player var12 = (Player)var11.getComponent(var10, Player.getComponentType());
            TransformComponent var13 = (TransformComponent)var11.getComponent(var10, TransformComponent.getComponentType());
            if (var12 != null && var13 != null && !var12.isWaitingForClientReady() && Switches.diamond(var9)) {
               Vector3d var14 = var13.getPosition();
               int var15 = (int)Math.floor(var14.x);
               int var16 = (int)Math.floor(var14.z);
               St var17 = (St)STATES.get(var9.getUuid());
               boolean var18 = var17 == null;
               if (var18) {
                  var17 = new St();
                  STATES.put(var9.getUuid(), var17);
               } else if (!var0.getWorldConfig().getUuid().equals(var17.world)) {
                  var17.townId = null;
                  var17.townShown = false;
                  var17.outTicks = 0;
                  var17.shownRegion = null;
                  var17.candRegion = null;
                  var17.structKey = null;
                  var17.structOut = 0;
               }

               var17.world = var0.getWorldConfig().getUuid();
               var17.seen = var6;
               boolean var19 = false;
               if (var1 && var5 != null) {
                  TownRecord var20 = var5.findTownContainingBlock(var0.getName(), var15, var16);
                  var19 = var20 != null;
                  boolean var21 = var20 != null && nearPlot(var20, var15, var16, var4);
                  if (townStep(var17, var18, var20 == null ? null : var20.getTownId(), var21) && var20.getDisplayName() != null && !var20.getDisplayName().isBlank()) {
                     show(var9, var12, var17, Message.raw(var20.getDisplayName().trim()), (String)null, var6);
                  }
               }

               String[] var35 = null;
               if (var19) {
                  structQuiet(var17, (String)null);
               } else if (var3) {
                  var35 = RumorsLink.structureAt(var0, var14.x, var14.z);
                  if (structStep(var17, var18, var35 == null ? null : var35[0]) && var35 != null && var35[1] != null && !var35[1].isBlank()) {
                     show(var9, var12, var17, Message.raw(var35[1].trim()), (String)null, var6);
                  }
               }

               boolean var36 = var19 || var35 != null;
               boolean var22 = false;
               WorldMapTracker var23 = var9.getWorldMapTracker();
               var var24 = var12.getPlayerConfigData().getDiscoveredZones();
               if (var2 && var23 != null) {
                  WorldMapTracker.ZoneDiscoveryInfo var25 = var23.getCurrentZone();
                  String var26 = var25 == null ? null : var25.regionName();
                  String var27 = var25 == null ? null : var25.zoneName();
                  String var28 = var27 != null && !var27.isBlank() ? var27 : var26;
                  boolean var29 = var28 != null && (var17.known.contains(var28) || var26 != null && var17.known.contains(var26));
                  String var30 = RumorsLink.regionName(var0, var14.x, var14.z);
                  String var31 = var30 != null ? (var30.isBlank() ? null : var30) : var28;
                  if (var36) {
                     zoneQuiet(var17, var31);
                  } else if (zoneStep(var17, var31, var29, var6) && (var25 != null || var30 != null)) {
                     var22 = true;
                     Message var32 = var30 != null ? Message.raw(var30) : (var27 != null && !var27.isBlank() ? Message.translation("server.map.zone." + var27) : Message.translation("server.map.region." + var26));
                     show(var9, var12, var17, var32, var25 == null ? null : var25.icon(), var6);
                  }
               }

               var17.known = var24 == null ? new HashSet<>() : new HashSet<>(var24);
            }
         }
      }

   }

   static boolean nearPlot(TownRecord var0, int var1, int var2, int var3) {
      if (distance(var1, var2, var0.getCharterX(), var0.getCharterZ(), var0.getCharterX(), var0.getCharterZ()) <= (double)var3) {
         return true;
      } else {
         var var4 = var0.getPlotInstances();
         if (var4 == null) {
            return false;
         } else {
            for(PlotInstance var6 : var4) {
               PlotFootprintRecord var7 = var6 == null ? null : var6.toFootprint();
               if (var7 != null && distance(var1, var2, var7.getMinX(), var7.getMinZ(), var7.getMaxX(), var7.getMaxZ()) <= (double)var3) {
                  return true;
               }
            }

            return false;
         }
      }
   }

   static String words(Message var0, String var1) {
      try {
         if (var0 == null) {
            return null;
         } else {
            String var2 = DialogueMessagePlainText.resolve(var0, var1 == null ? "en-US" : var1);
            return var2 != null && !var2.isBlank() && !var2.startsWith("server.map.") ? var2.trim() : null;
         }
      } catch (Throwable var3) {
         return null;
      }
   }

   private static void show(PlayerRef var0, Player var1, St var2, Message var3, String var4, long var5) {
      var2.lastTitle = var5;
      String var7 = words(var3, var0.getLanguage());
      if (var7 == null || !InfoHud.placeTitle(var0, var1, var7)) {
         try {
            var0.getPacketHandler().writeNoCache(new ShowEventTitle(0.5F, 0.5F, 5.0F, var4, EventTitleStyle.Default, var3.getFormattedMessage(), (FormattedMessage)null));
         } catch (Throwable var9) {
            if (!warned) {
               warned = true;
               ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] place title could not be shown: " + String.valueOf(var9));
            }
         }

      }
   }

   static final class St {
      UUID world;
      long seen;
      long lastTitle;
      UUID townId;
      boolean townShown;
      int outTicks;
      boolean zoneSeeded;
      String shownRegion;
      String candRegion;
      int candTicks;
      boolean candNew;
      long candSince;
      Set<String> known = new HashSet<>();
      String structKey;
      int structOut;
   }
}
