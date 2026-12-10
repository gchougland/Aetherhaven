package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.BlockMount;
import com.hypixel.hytale.protocol.Color;
import com.hypixel.hytale.protocol.ComponentUpdate;
import com.hypixel.hytale.protocol.ComponentUpdateType;
import com.hypixel.hytale.protocol.Direction;
import com.hypixel.hytale.protocol.EntityPart;
import com.hypixel.hytale.protocol.EntityUpdate;
import com.hypixel.hytale.protocol.IntangibleUpdate;
import com.hypixel.hytale.protocol.Model;
import com.hypixel.hytale.protocol.ModelParticle;
import com.hypixel.hytale.protocol.ModelTransform;
import com.hypixel.hytale.protocol.ModelUpdate;
import com.hypixel.hytale.protocol.MovementControllerType;
import com.hypixel.hytale.protocol.MountedUpdate;
import com.hypixel.hytale.protocol.NameplateUpdate;
import com.hypixel.hytale.protocol.Position;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.protocol.ToClientPacket;
import com.hypixel.hytale.protocol.TransformUpdate;
import com.hypixel.hytale.protocol.packets.entities.EntityUpdates;
import com.hypixel.hytale.protocol.packets.entities.SpawnModelParticles;
import com.hypixel.hytale.protocol.packets.world.PlaySoundEvent3D;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.PositionUtil;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.joml.Vector3d;
import org.joml.Vector3f;

final class Bubbles {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   static final int TIERS = 8;
   static final double MAX_LINE_WEIGHT = (double)35.0F;
   static final long PAGE_GAP_MS = 400L;
   static final long ART_EVERY_MS = 300L;
   static final long ART_LIFE_MS = 660L;
   static final EntityPart PART;
   private static final Set<String> SCALE_LOGGED;
   static final double GAP = -0.7;
   static final double BAND_SHIFT = 0.9;
   static final double TWO_LINE_DROP = 0.18;
   static final long REFRESH_MS = 1000L;
   static final int MAX_TEXT = 160;
   static final String DOTS = "AetherWalk_Bub_Dots";
   private static final long TICK_MS = 50L;
   private static final Random RND;
   static final String THOUGHT_LEAD = "... ";
   static final double LINE_GAP = 0.28;
   static final double THOUGHT_LIFT = (double)0.25F;
   private static final Set<UUID> OFF;
   private static final Set<UUID> SELF_OFF;
   private static final Set<UUID> SOUND_OFF;
   private static Path prefsFile;
   private static final Map<Object, Show> SHOWS;
   private static final Map<Object, Long> LAST_START;
   private static ScheduledFuture<?> ticker;
   private static volatile Model floatingModel;
   private static volatile float floatingScale;
   static final double HELPER_MODEL_SCALE = 0.001;
   private static boolean warned;
   private static final AtomicInteger LOGGED;

   private Bubbles() {
   }

   static double weight(String var0) {
      double var1 = (double)0.0F;

      for(int var3 = 0; var3 < var0.length(); ++var3) {
         char var4 = var0.charAt(var3);
         if (var4 != 'W' && var4 != 'M') {
            if (var4 != 'w' && var4 != 'm') {
               if (var4 != ' ' && var4 != 'i' && var4 != 'l' && var4 != '1' && var4 != '!' && var4 != '|' && var4 != '\'' && var4 != '.' && var4 != ',' && var4 != ':' && var4 != ';') {
                  if (var4 != 't' && var4 != 'f' && var4 != 'r' && var4 != 'j' && var4 != '(' && var4 != ')' && var4 != '[' && var4 != ']') {
                     if (var4 != 's' && var4 != 'e' && var4 != 'c' && var4 != 'a' && var4 != 'z') {
                        if (var4 >= 'A' && var4 <= 'Z') {
                           ++var1;
                        } else {
                           ++var1;
                        }
                     } else {
                        var1 += 0.85;
                     }
                  } else {
                     var1 += 0.65;
                  }
               } else {
                  var1 += (double)0.5F;
               }
            } else {
               ++var1;
            }
         } else {
            var1 += (double)2.0F;
         }
      }

      return var1;
   }

   static int tier(double var0) {
      return Math.max(0, Math.min(7, (int)Math.ceil(var0 / (double)5.0F) - 1));
   }

   static List<String> wrap(String var0) {
      ArrayList<String> var1 = new ArrayList<>();
      String var2 = "";

      for(String var6 : var0.trim().split("\\s+")) {
         String var7;
         int var8;
         for(var7 = var6; weight(var7) > (double)35.0F && var7.length() > 1; var7 = var7.substring(var8)) {
            for(var8 = var7.length(); var8 > 1 && weight(var7.substring(0, var8)) > (double)35.0F; --var8) {
            }

            if (!var2.isEmpty()) {
               var1.add(var2);
               var2 = "";
            }

            var1.add(var7.substring(0, var8));
         }

         if (!var7.isEmpty()) {
            String var9 = var2.isEmpty() ? var7 : var2 + " " + var7;
            if (!(weight(var9) <= (double)35.0F) && !var2.isEmpty()) {
               var1.add(var2);
               var2 = var7;
            } else {
               var2 = var9;
            }
         }
      }

      if (!var2.isEmpty()) {
         var1.add(var2);
      }

      return var1;
   }

   static List<String[]> pages(String var0) {
      String var1 = var0 == null ? "" : var0.trim();
      if (var1.length() > 160) {
         var1 = var1.substring(0, 160).trim() + "..";
      }

      var var2 = wrap(var1);
      ArrayList<String[]> var3 = new ArrayList<>();

      for(int var4 = 0; var4 < var2.size(); var4 += 2) {
         var3.add(var4 + 1 < var2.size() ? new String[]{(String)var2.get(var4), (String)var2.get(var4 + 1)} : new String[]{(String)var2.get(var4)});
      }

      return var3;
   }

   static List<String[]> onePage(String var0) {
      var var1 = pages(var0);
      return var1.isEmpty() ? var1 : List.<String[]>of(var1.get(0));
   }

   static long[] revealTimes(String var0, long var1) {
      long[] var3 = new long[var0.length()];
      long var4 = 0L;

      for(int var6 = 0; var6 < var0.length(); ++var6) {
         char var7 = var0.charAt(var6);
         var4 += var7 == ' ' ? var1 / 2L : var1;
         var3[var6] = var4;
         if (var6 + 1 < var0.length() && var0.charAt(var6 + 1) == ' ') {
            if (var7 != '!' && var7 != '?') {
               if (var7 == '.') {
                  var4 += var6 > 0 && var0.charAt(var6 - 1) == '.' ? 160L : 300L;
               } else if (var7 == ',' || var7 == ';' || var7 == ':') {
                  var4 += 200L;
               }
            } else {
               var4 += 420L;
            }
         }
      }

      return var3;
   }

   static long holdMs(int var0) {
      return Math.max(2200L, Math.min(5500L, 1500L + 45L * (long)var0));
   }

   static String[] partial(String[] var0, int var1) {
      String[] var2 = new String[var0.length];
      int var3 = 0;

      for(int var4 = 0; var4 < var0.length; ++var4) {
         String var5 = var0[var4];
         int var6 = Math.max(0, Math.min(var5.length(), var1 - var3));
         var2[var4] = var6 == 0 ? "" : (var6 == var5.length() ? var5 : var5.substring(0, var6) + pad(var5.substring(var6)));
         var3 += var5.length() + 1;
      }

      return var2;
   }

   static String pad(String var0) {
      int var1 = (int)Math.round(weight(var0) / (double)0.5F);
      return " ".repeat(Math.max(0, var1));
   }

   static String thoughtText(String var0) {
      String var1 = var0 == null ? "" : var0.strip();
      return !var1.isEmpty() && !var1.startsWith("...") && !var1.startsWith("…") ? "... " + var1 : var1;
   }

   static List<Frame> frames(List<String[]> var0, Kind var1, long var2) {
      ArrayList<Frame> var4 = new ArrayList<>();
      long var5 = 0L;

      for(int var7 = 0; var7 < var0.size(); ++var7) {
         String[] var8 = (String[])var0.get(var7);
         if (var1 == Bubbles.Kind.THOUGHT && var7 == 0) {
         }

         String var9 = String.join(" ", var8);
         long[] var10 = revealTimes(var9, var2);
         int var11 = var1 == Bubbles.Kind.THOUGHT && var7 == 0 && var9.startsWith("... ") && var9.length() > "... ".length() ? "... ".length() : 0;

         for(int var12 = var11; var12 < var9.length(); ++var12) {
            if (var9.charAt(var12) != ' ') {
               boolean var13 = var12 == var11 || var9.charAt(var12 - 1) == ' ';
               var4.add(new Frame(var5 + var10[var12] - var10[var11], var7, partial(var8, var12 + 1), var13, true, var12 + 1, 0));
            }
         }

         var5 += (var9.isEmpty() ? 0L : var10[var9.length() - 1] - var10[var11]) + holdMs(var9.length());
         if (var7 + 1 < var0.size()) {
            var5 += 400L;
         }
      }

      var4.add(new Frame(var5, -1, (String[])null, false, false, 0, 0));
      return var4;
   }

   static long[] pageEnds(List<Frame> var0, int var1) {
      long[] var2 = new long[Math.max(0, var1)];
      long var3 = var0.isEmpty() ? 0L : ((Frame)var0.get(var0.size() - 1)).at();
      Arrays.fill(var2, var3);

      for(int var5 = 0; var5 + 1 < var1; ++var5) {
         for(Frame var7 : var0) {
            if (var7.page() == var5 + 1) {
               var2[var5] = var7.at() - 400L;
               break;
            }
         }
      }

      return var2;
   }

   static String picture(boolean var0, boolean var1, int var2, int var3) {
      return "AetherWalk_Bub_" + (var0 ? 'd' : 'g') + (var1 ? 't' : 's') + var2 + "_" + var3;
   }

   static String band(boolean var0, int var1, int var2) {
      return "AetherWalk_Bub_b" + (var0 ? 't' : 's') + Math.max(1, Math.min(2, var1)) + "_" + Math.max(0, Math.min(7, var2));
   }

   static String veil(int var0, int var1) {
      int var10000 = Math.max(1, Math.min(2, var0));
      return "AetherWalk_Bub_bv" + var10000 + "_" + Math.max(0, Math.min(7, var1));
   }

   static String veilFor(String[] var0) {
      double var1 = (double)0.0F;

      for(String var6 : var0) {
         var1 = Math.max(var1, weight(var6));
      }

      return veil(Math.max(1, Math.min(2, var0.length)), tier(var1));
   }

   static double[] veilSide(double var0, double var2, double var4, double var6, double var8) {
      double var10 = var4 - var0;
      double var12 = var6 - var2;
      double var14 = Math.sqrt(var10 * var10 + var12 * var12);
      return !(var14 < 1.0E-6) && var8 != (double)0.0F ? new double[]{var10 / var14 * var8, var12 / var14 * var8} : new double[]{(double)0.0F, (double)0.0F};
   }

   static String pictureFor(String var0, boolean var1, boolean var2, String[] var3) {
      double var4 = (double)0.0F;

      for(String var9 : var3) {
         var4 = Math.max(var4, weight(var9));
      }

      int var10 = Math.max(1, Math.min(2, var3.length));
      if ("balloon".equals(var0)) {
         return picture(var1, var2, var10, tier(var4));
      } else {
         return "none".equals(var0) ? null : band(var2, var10, tier(var4));
      }
   }

   static double[] textHeights(int var0, double var1, double var3) {
      double var5 = var0 == 1 ? -0.6 : -0.32;
      double var7 = var1 + var5 + var3;
      return var0 == 1 ? new double[]{var7} : new double[]{var7 + 0.15 - 0.056, var7 - 0.15 - 0.016};
   }

   static double artHeight(int var0, double var1, double var3) {
      return var1 + (var0 == 1 ? -0.6 : -0.32) + var3;
   }

   static double[] lineHeights(int var0, double var1, double var3, boolean var5) {
      double var6 = var1 + var3 + (var5 ? (double)0.25F : (double)0.0F);
      double[] var8 = new double[Math.max(1, var0)];

      for(int var9 = 0; var9 < var8.length; ++var9) {
         var8[var9] = var6 + (double)(var8.length - 1 - var9) * 0.28;
      }

      return var8;
   }

   static double bandHeight(double[] var0, double var1) {
      double var3 = var0[var0.length - 1];
      double var5 = var0[0];
      return (var3 + var5) / (double)2.0F + var1;
   }

   static double range(Kind var0, Config var1) {
      return var0 == Bubbles.Kind.SAY ? var1.bubbleChatRange : var1.bubbleLineRange;
   }

   static void loadPrefs(Path var0) {
      prefsFile = var0;
      Properties var1 = new Properties();
      if (Files.exists(var0, new LinkOption[0])) {
         try {
            InputStream var2 = Files.newInputStream(var0);

            try {
               var1.load(var2);
            } catch (Throwable var14) {
               if (var2 != null) {
                  try {
                     var2.close();
                  } catch (Throwable var12) {
                     var14.addSuppressed(var12);
                  }
               }

               throw var14;
            }

            if (var2 != null) {
               var2.close();
            }
         } catch (IOException var15) {
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] bubble preferences could not be read: " + String.valueOf(var15));
         }
      }

      for(String var3 : var1.stringPropertyNames()) {
         try {
            UUID var4 = UUID.fromString(var3);
            String var5 = var1.getProperty(var3, "");

            for(String var9 : var5.split(",")) {
               switch (var9.trim()) {
                  case "off":
                     OFF.add(var4);
                     break;
                  case "selfoff":
                     SELF_OFF.add(var4);
                     break;
                  case "soundoff":
                     SOUND_OFF.add(var4);
               }
            }
         } catch (IllegalArgumentException var13) {
         }
      }

   }

   private static synchronized void savePrefs() {
      if (prefsFile != null) {
         Properties var0 = new Properties();
         HashSet<UUID> var1 = new HashSet<>(OFF);
         var1.addAll(SELF_OFF);
         var1.addAll(SOUND_OFF);

         for(UUID var3 : var1) {
            ArrayList<String> var4 = new ArrayList<>();
            if (OFF.contains(var3)) {
               var4.add("off");
            }

            if (SELF_OFF.contains(var3)) {
               var4.add("selfoff");
            }

            if (SOUND_OFF.contains(var3)) {
               var4.add("soundoff");
            }

            var0.setProperty(var3.toString(), String.join(",", var4));
         }

         try {
            OutputStream var8 = Files.newOutputStream(prefsFile);

            try {
               var0.store(var8, "Aetherfolk bubble preferences per player (off = no bubbles at all for them, selfoff = not their own, soundoff = no blips)");
            } catch (Throwable var6) {
               if (var8 != null) {
                  try {
                     var8.close();
                  } catch (Throwable var5) {
                     var6.addSuppressed(var5);
                  }
               }

               throw var6;
            }

            if (var8 != null) {
               var8.close();
            }
         } catch (IOException var7) {
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] bubble preferences could not be saved: " + String.valueOf(var7));
         }

      }
   }

   static boolean enabled(UUID var0) {
      return !OFF.contains(var0);
   }

   static boolean seesSelf(UUID var0) {
      return !SELF_OFF.contains(var0);
   }

   static boolean hearsBlips(UUID var0) {
      return !SOUND_OFF.contains(var0);
   }

   static void setEnabled(UUID var0, boolean var1) {
      if (var1) {
         OFF.remove(var0);
      } else {
         OFF.add(var0);
      }

      savePrefs();
   }

   static void setSelf(UUID var0, boolean var1) {
      if (var1) {
         SELF_OFF.remove(var0);
      } else {
         SELF_OFF.add(var0);
      }

      savePrefs();
   }

   static void setBlips(UUID var0, boolean var1) {
      if (var1) {
         SOUND_OFF.remove(var0);
      } else {
         SOUND_OFF.add(var0);
      }

      savePrefs();
   }

   static synchronized void start() {
      if (ticker == null) {
         ticker = HytaleServer.get().getTaskScheduler().scheduleAtFixedRate(Bubbles::tickAll, 1000L, 50L, TimeUnit.MILLISECONDS);
      }
   }

   static synchronized void stop() {
      if (ticker != null) {
         ticker.cancel(false);
         ticker = null;
      }

      SHOWS.clear();
   }

   static int active() {
      return SHOWS.size();
   }

   static boolean speaking(Object var0) {
      Show var1 = (Show)SHOWS.get(var0);
      return var1 != null && !var1.wantEnd;
   }

   static long sinceLast(Object var0, long var1) {
      Long var3 = (Long)LAST_START.get(var0);
      return var3 == null ? 2305843009213693951L : var1 - var3;
   }

   static int activeNear(World var0, Vector3d var1, double var2) {
      int var4 = 0;
      double var5 = var2 * var2;

      for(Show var8 : SHOWS.values()) {
         if (!var8.wantEnd && var8.world == var0 && var8.kind != Bubbles.Kind.SAY && var8.lastPos != null) {
            double var9 = var8.lastPos.x - var1.x;
            double var11 = var8.lastPos.y - var1.y;
            double var13 = var8.lastPos.z - var1.z;
            if (var9 * var9 + var11 * var11 + var13 * var13 <= var5) {
               ++var4;
            }
         }
      }

      return var4;
   }

   static void clear(Object var0) {
      Show var1 = (Show)SHOWS.remove(var0);
      if (var1 != null) {
         var1.wantEnd = true;
         var1.world.execute(() -> var1.removeAll());
      }

   }

   static void forgetPlayer(UUID var0) {
      clear(var0);
   }

   static String townName(World var0, Ref<EntityStore> var1) {
      try {
         AetherhavenPlugin var2 = AetherhavenPlugin.get();
         TownManager var3 = var2 == null ? null : AetherhavenWorldRegistries.getOrCreateTownManager(var0, var2);
         if (var3 != null && var1 != null && var1.isValid()) {
            var var4 = var1.getStore();
            TransformComponent var5 = (TransformComponent)var4.getComponent(var1, TransformComponent.getComponentType());
            TownRecord var6 = var5 == null ? null : var3.findTownContainingBlock(var0.getName(), (int)Math.floor(var5.getPosition().x), (int)Math.floor(var5.getPosition().z));
            if (var6 == null) {
               TownVillagerBinding var7 = (TownVillagerBinding)var4.getComponent(var1, TownVillagerBinding.getComponentType());
               var6 = var7 != null && var7.getTownId() != null ? var3.getTown(var7.getTownId()) : null;
            }

            if (var6 != null && var6.getDisplayName() != null && !var6.getDisplayName().isBlank()) {
               return var6.getDisplayName().trim();
            }
         }
      } catch (Throwable var8) {
      }

      return "town";
   }

   static void show(Object var0, World var1, Ref<EntityStore> var2, UUID var3, String var4, Kind var5, boolean var6) {
      Config var7 = AetherhavenWalkPlugin.config();
      if (var7.bubbles && var1 != null && var2 != null && var4 != null && !var4.isBlank()) {
         if (var4.contains("{town}")) {
            var4 = var4.replace("{town}", townName(var1, var2));
         }

         if (var5 == Bubbles.Kind.THOUGHT) {
            var4 = thoughtText(var4);
         }

         var var8 = pages(var4);
         if (!var8.isEmpty()) {
            Show var9 = new Show(var0, var1, var2, var3, var8, var5, var6);
            Show var10 = (Show)SHOWS.put(var0, var9);
            if (var3 == null && !var9.frames.isEmpty()) {
               long var11 = ((Frame)var9.frames.get(var9.frames.size() - 1)).at() + 660L;
               Voice.hold(var2, var5 == Bubbles.Kind.THOUGHT ? "thought" : "words", var11, System.currentTimeMillis());

               try {
                  var1.execute(() -> AhBusy.ourTurn(var2, var11));
               } catch (Throwable var14) {
               }
            }

            if (var5 != Bubbles.Kind.SAY) {
               LAST_START.put(var0, System.currentTimeMillis());
               if (LAST_START.size() > 4096) {
                  LAST_START.keySet().removeIf((var0x) -> {
                     boolean var10000;
                     if (var0x instanceof Ref<?> var1x) {
                        if (!var1x.isValid()) {
                           var10000 = true;
                           return var10000;
                        }
                     }

                     var10000 = false;
                     return var10000;
                  });
               }
            }

            if (var10 != null) {
               var10.wantEnd = true;
               Objects.requireNonNull(var10);
               var1.execute(var10::removeAll);
            }

            start();
         }
      }
   }

   static void chat(PlayerRef var0, String var1) {
      Config var2 = AetherhavenWalkPlugin.config();
      if (var2.bubbles && var2.bubbleChat && var0 != null && var1 != null && enabled(var0.getUuid())) {
         String var3 = var1.trim();
         if (!var3.isEmpty() && !var3.startsWith("/")) {
            UUID var4 = var0.getWorldUuid();
            World var5 = var4 == null ? null : Universe.get().getWorld(var4);
            var var6 = var0.getReference();
            if (var5 != null && var6 != null && var6.isValid()) {
               show(var0.getUuid(), var5, var6, var0.getUuid(), var3, Bubbles.Kind.SAY, false);
            }
         }
      }
   }

   private static void tickAll() {
      try {
         if (SHOWS.isEmpty()) {
            return;
         }

         for(Show var1 : SHOWS.values()) {
            if (!var1.queued) {
               var1.queued = true;

               try {
                  var1.world.execute(() -> {
                     long var1x = Load.start();

                     try {
                        if (!var1.tick(System.currentTimeMillis())) {
                           SHOWS.remove(var1.key, var1);
                        }
                     } catch (Throwable var7) {
                        SHOWS.remove(var1.key, var1);
                        if (!warned) {
                           warned = true;
                           ((HytaleLogger.Api)((HytaleLogger.Api)LOG.atWarning()).withCause(var7)).log("[Aetherfolk] a bubble failed (first occurrence shown; the others carry on): " + String.valueOf(var7));
                        }
                     } finally {
                        var1.queued = false;
                        Load.add(0, var1x);
                     }

                  });
               } catch (Throwable var3) {
                  var1.queued = false;
                  SHOWS.remove(var1.key, var1);
               }
            }
         }
      } catch (Throwable var4) {
      }

   }

   private static Model floatingModel() {
      Model var0 = floatingModel;
      if (var0 == null) {
         try {
            ModelAsset var1 = (ModelAsset)ModelAsset.getAssetMap().getAsset("Mouse");
            if (var1 != null) {
               var0 = com.hypixel.hytale.server.core.asset.type.model.config.Model.createScaledModel(var1, 0.001F).toPacket();
               var0.hitbox = null;
               ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] bubble text helper model ready (Mouse, shrunk to 0.001; entity scale " + floatingScale + ")");
            } else {
               ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] bubble text helper: the Mouse model was not found, using a bare model");
            }
         } catch (Throwable var2) {
            var0 = null;
         }

         if (var0 == null) {
            var0 = new Model();
            var0.scale = 0.001F;
            floatingScale = 1.0F;
         }

         floatingModel = var0;
      }

      return var0;
   }

   private static int soundIndex() {
      try {
         return SoundEvent.getAssetMap().getIndexOrDefault(AetherhavenWalkPlugin.config().bubbleSoundEvent, -1);
      } catch (Throwable var1) {
         return -1;
      }
   }

   private static void send(PlayerRef var0, ToClientPacket var1) {
      try {
         var0.getPacketHandler().writeNoCache(var1);
      } catch (Throwable var3) {
      }

   }

   private static ModelTransform transform(Vector3d var0, double var1) {
      ModelTransform var3 = new ModelTransform();
      var3.position = PositionUtil.toPositionPacket(new Vector3d(var0.x, var0.y + var1, var0.z));
      var3.bodyOrientation = PositionUtil.toDirectionPacket(new Rotation3f(0.0F, 0.0F, 0.0F));
      var3.lookOrientation = PositionUtil.toDirectionPacket(new Rotation3f(0.0F, 0.0F, 0.0F));
      return var3;
   }

   private static void spawnLine(PlayerRef var0, int var1, int var2, Vector3d var3, double var4, String var6) {
      if (LOGGED.getAndIncrement() < 4) {
         ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] words sent: helper " + var1 + (var2 >= 0 ? " riding entity " + var2 : " (follows by position)") + ", " + String.format("%.2f", var4) + " above the feet, to " + var0.getUsername() + ": \"" + var6.strip() + "\"");
      }

      ComponentUpdate[] var7 = var2 >= 0 ? new ComponentUpdate[]{new IntangibleUpdate(), new NameplateUpdate(var6, (Color)null), new ModelUpdate(floatingModel(), floatingScale), new TransformUpdate(transform(var3, var4)), new MountedUpdate(var2, new Vector3f(0.0F, (float)var4, 0.0F), (String)null, MovementControllerType.Minecart, (BlockMount)null)} : new ComponentUpdate[]{new IntangibleUpdate(), new NameplateUpdate(var6, (Color)null), new ModelUpdate(floatingModel(), floatingScale), new TransformUpdate(transform(var3, var4))};
      send(var0, new EntityUpdates((int[])null, new EntityUpdate[]{new EntityUpdate(var1, (ComponentUpdateType[])null, var7)}));
   }

   private static void sendText(PlayerRef var0, int var1, String var2) {
      send(var0, new EntityUpdates((int[])null, new EntityUpdate[]{new EntityUpdate(var1, (ComponentUpdateType[])null, new ComponentUpdate[]{new NameplateUpdate(var2, (Color)null)})}));
   }

   static boolean say(PlayerRef var0, String var1, boolean var2) {
      UUID var3 = var0.getWorldUuid();
      World var4 = var3 == null ? null : Universe.get().getWorld(var3);
      var var5 = var0.getReference();
      if (var4 != null && var5 != null && var5.isValid()) {
         show(var0.getUuid(), var4, var5, var0.getUuid(), var1, var2 ? Bubbles.Kind.THOUGHT : Bubbles.Kind.SAY, false);
         return true;
      } else {
         return false;
      }
   }

   static {
      PART = EntityPart.Entity;
      SCALE_LOGGED = ConcurrentHashMap.newKeySet();
      RND = new Random();
      OFF = ConcurrentHashMap.newKeySet();
      SELF_OFF = ConcurrentHashMap.newKeySet();
      SOUND_OFF = ConcurrentHashMap.newKeySet();
      SHOWS = new ConcurrentHashMap<>();
      LAST_START = new ConcurrentHashMap<>();
      floatingScale = 0.001F;
      LOGGED = new AtomicInteger();
   }

   static enum Kind {
      SAY,
      WALKBY,
      THOUGHT;
   }

   static record Frame(long at, int page, String[] text, boolean wordStart, boolean typing, int shown, int dots) {
   }

   private static final class Show {
      final Object key;
      final World world;
      final Ref<EntityStore> speaker;
      final UUID speakerId;
      final List<String[]> pages;
      final List<Frame> frames;
      final Kind kind;
      final boolean blip;
      final long startedAt = System.currentTimeMillis();
      volatile boolean wantEnd;
      volatile boolean queued;
      volatile Vector3d lastPos;
      int frameIndex = -1;
      int speakerNet = -1;
      double heightAdjust = Double.NaN;
      double headTop = 1.9;
      double partScale = (double)1.0F;
      double sentX = Double.NaN;
      double sentY;
      double sentZ;
      int shownPage = -1;
      boolean pageClosed;
      String[] shownText = new String[0];
      long lastArt;
      long nextArt;
      long lastRefresh;
      final long[] pageEnd;
      final Map<UUID, int[]> ids = new HashMap<>();
      long lastBlip;
      boolean blipped;
      final Map<UUID, boolean[]> have = new HashMap<>();

      Show(Object var1, World var2, Ref<EntityStore> var3, UUID var4, List<String[]> var5, Kind var6, boolean var7) {
         this.key = var1;
         this.world = var2;
         this.speaker = var3;
         this.speakerId = var4;
         this.pages = var5;
         this.kind = var6;
         this.blip = var7;
         this.frames = Bubbles.frames(var5, var6, Math.max(10L, AetherhavenWalkPlugin.config().bubbleLetterMs));
         this.pageEnd = Bubbles.pageEnds(this.frames, var5.size());
      }

      int[] newIds(int var1) {
         int[] var2 = new int[var1];

         for(int var3 = 0; var3 < var1; ++var3) {
            var2[var3] = this.world.getEntityStore().takeNextNetworkId();
         }

         return var2;
      }

      void follow(List<PlayerRef> var1, Vector3d var2, double[] var3, int var4) {
         boolean var5 = Double.isNaN(this.sentX) || Math.abs(var2.x - this.sentX) > 0.01 || Math.abs(var2.y - this.sentY) > 0.01 || Math.abs(var2.z - this.sentZ) > 0.01;
         if (var5) {
            this.sentX = var2.x;
            this.sentY = var2.y;
            this.sentZ = var2.z;

            for(PlayerRef var7 : var1) {
               boolean[] var8 = (boolean[])this.have.get(var7.getUuid());
               int[] var9 = (int[])this.ids.get(var7.getUuid());
               if (var8 != null && var9 != null) {
                  ArrayList<EntityUpdate> var10 = new ArrayList<>(var4);

                  for(int var11 = 0; var11 < var4 && var11 < var8.length && var11 < var9.length && var11 < var3.length; ++var11) {
                     if (var8[var11]) {
                        var10.add(new EntityUpdate(var9[var11], (ComponentUpdateType[])null, new ComponentUpdate[]{new TransformUpdate(Bubbles.transform(var2, var3[var11]))}));
                     }
                  }

                  if (!var10.isEmpty()) {
                     Bubbles.send(var7, new EntityUpdates((int[])null, (EntityUpdate[])var10.toArray(new EntityUpdate[0])));
                  }
               }
            }

         }
      }

      boolean tick(long var1) {
         if (this.wantEnd) {
            return false;
         } else {
            Config var3 = AetherhavenWalkPlugin.config();
            if (var3.bubbles && this.speaker.isValid()) {
               var var4 = this.world.getEntityStore().getStore();
               TransformComponent var5 = (TransformComponent)var4.getComponent(this.speaker, TransformComponent.getComponentType());
               if (var5 == null) {
                  this.removeAll();
                  return false;
               } else {
                  if (this.speakerNet < 0) {
                     NetworkId var6 = (NetworkId)var4.getComponent(this.speaker, NetworkId.getComponentType());
                     if (var6 == null) {
                        this.removeAll();
                        return false;
                     }

                     this.speakerNet = var6.getId();
                  }

                  if (Double.isNaN(this.heightAdjust)) {
                     this.heightAdjust = (double)0.0F;

                     try {
                        BoundingBox var45 = (BoundingBox)var4.getComponent(this.speaker, BoundingBox.getComponentType());
                        if (var45 != null && var45.getBoundingBox() != null) {
                           this.heightAdjust = Math.max((double)0.0F, var45.getBoundingBox().max.y - 1.9);
                           this.headTop = Math.max(0.4, var45.getBoundingBox().max.y);
                        }
                     } catch (Throwable var43) {
                     }

                     try {
                        ModelComponent var46 = (ModelComponent)var4.getComponent(this.speaker, ModelComponent.getComponentType());
                        float var7 = var46 != null && var46.getModel() != null ? var46.getModel().getScale() : 1.0F;
                        if (var7 > 0.05F && var7 < 20.0F) {
                           this.partScale = (double)var7;
                        }

                        String var8 = var46 != null && var46.getModel() != null ? String.valueOf(var46.getModel().getModelAssetId()) : "?";
                        if (Math.abs(var7 - 1.0F) > 0.01F && Bubbles.SCALE_LOGGED.add(var8)) {
                           ((HytaleLogger.Api)Bubbles.LOG.atInfo()).log("[Aetherfolk] bubble on a scaled model: " + var8 + " scale " + String.format("%.2f", var7) + ", head top " + String.format("%.2f", this.headTop) + " (the band is drawn at 1/" + String.format("%.2f", var7) + ")");
                        }
                     } catch (Throwable var44) {
                     }
                  }

                  Vector3d var47 = var5.getPosition();
                  this.lastPos = new Vector3d(var47.x, var47.y, var47.z);
                  long var48 = var1 - this.startedAt;

                  int var9;
                  for(var9 = Math.max(this.frameIndex, 0); var9 + 1 < this.frames.size() && ((Frame)this.frames.get(var9 + 1)).at() <= var48; ++var9) {
                  }

                  Frame var10 = (Frame)this.frames.get(var9);
                  boolean var11 = var9 != this.frameIndex;
                  boolean var12 = false;
                  if (var11) {
                     for(int var13 = Math.max(0, this.frameIndex + 1); var13 <= var9; ++var13) {
                        var12 |= ((Frame)this.frames.get(var13)).wordStart();
                     }
                  }

                  this.frameIndex = var9;
                  int var49 = var10.page();
                  var var14 = this.viewersIn(var3, var47);
                  boolean var15 = "ride".equals(var3.bubbleFollow);
                  boolean var16 = "sync".equals(var3.bubbleFollow);
                  boolean var17 = !"villager".equals(var3.bubbleBandOn);
                  long var18 = var49 >= 0 ? this.pageEnd[var49] : ((Frame)this.frames.get(this.frames.size() - 1)).at();
                  boolean var20 = var49 < 0 || var48 >= var18 - 660L;
                  if (var20) {
                     boolean var10000;
                     label452: {
                        if (!this.pageClosed && this.shownPage >= 0) {
                           label440: {
                              if (this.lastArt == 0L) {
                                 if (var49 < 0 || var48 >= var18) {
                                    break label440;
                                 }
                              } else if (var1 >= this.lastArt + 660L - 25L) {
                                 break label440;
                              }

                              var10000 = false;
                              break label452;
                           }
                        }

                        var10000 = true;
                     }

                     boolean var50 = var10000;
                     if (var50) {
                        if (!this.pageClosed) {
                           this.removeFromAll();
                           this.pageClosed = true;
                        }

                        if (var49 < 0) {
                           this.removeAll();
                           return false;
                        } else {
                           return true;
                        }
                     } else {
                        if (!var15) {
                           int var51 = ((String[])this.pages.get(this.shownPage)).length;
                           this.follow(var14, var47, Bubbles.lineHeights(var51, this.headTop, -0.7, this.kind == Bubbles.Kind.THOUGHT), var51);
                        }

                        return true;
                     }
                  } else {
                     String[] var21 = (String[])this.pages.get(var49);
                     String[] var22 = var10.text();
                     int var23 = var21.length;
                     if (var49 != this.shownPage) {
                        this.removeFromAll();
                        this.shownPage = var49;
                        this.pageClosed = false;
                        this.lastArt = 0L;
                        this.nextArt = 0L;
                        this.shownText = new String[var23];
                        Arrays.fill(this.shownText, "");
                     }

                     HashSet<UUID> var24 = new HashSet<>();
                     double[] var25 = Bubbles.lineHeights(var23, this.headTop, -0.7, this.kind == Bubbles.Kind.THOUGHT);
                     boolean var26 = false;

                     for(int var27 = 0; var27 < var23; ++var27) {
                        var26 |= !var22[var27].isBlank();
                     }

                     boolean var52 = var1 - this.lastRefresh >= 1000L;
                     if (var52) {
                        this.lastRefresh = var1;
                     }

                     for(PlayerRef var29 : var14) {
                        UUID var30 = var29.getUuid();
                        var24.add(var30);
                        boolean[] var31 = (boolean[])this.have.computeIfAbsent(var30, (var1x) -> new boolean[var23]);
                        int[] var32 = (int[])this.ids.computeIfAbsent(var30, (var2) -> this.newIds(var23));

                        for(int var33 = 0; var33 < var23; ++var33) {
                           if (!var31[var33]) {
                              if (!var22[var33].isBlank()) {
                                 var31[var33] = true;
                                 boolean var34 = var3.bubbleSelfRide && var30.equals(this.speakerId) && this.speakerNet >= 0;
                                 Bubbles.spawnLine(var29, var32[var33], !var15 && !var34 ? -1 : this.speakerNet, var47, var25[var33], var22[var33]);
                              }
                           } else if (var52 || var11 && !var22[var33].equals(this.shownText[var33])) {
                              Bubbles.sendText(var29, var32[var33], var22[var33]);
                           }
                        }
                     }

                     this.shownText = (String[])var22.clone();
                     if (var16) {
                        List<PlayerRef> var53 = null;

                        for(PlayerRef var59 : var14) {
                           if (var59.getUuid().equals(this.speakerId)) {
                              if (!var3.bubbleSelfRide) {
                                 var53 = List.of(var59);
                              }
                           } else {
                              boolean[] var62 = (boolean[])this.have.get(var59.getUuid());
                              int[] var65 = (int[])this.ids.get(var59.getUuid());
                              if (var62 != null && var65 != null) {
                                 Sync.put(var59.getUuid(), this.speakerNet, var65, var62, var25);
                              }
                           }
                        }

                        if (var53 != null) {
                           this.follow(var53, var47, var25, var23);
                        }
                     } else if (!var15) {
                        this.follow(var14, var47, var25, var23);
                     }

                     var var54 = this.have.entrySet().iterator();

                     while(var54.hasNext()) {
                        var var57 = var54.next();
                        if (!var24.contains(var57.getKey())) {
                           var54.remove();
                           int[] var60 = (int[])this.ids.remove(var57.getKey());
                           PlayerRef var63 = this.find((UUID)var57.getKey());
                           if (var63 != null && var60 != null) {
                              this.removeLines(var63, (boolean[])var57.getValue(), var60);
                           }
                        }
                     }

                     if (var26 && (this.nextArt == 0L || var1 >= this.nextArt)) {
                        this.nextArt = this.nextArt != 0L && var1 - this.nextArt <= 300L ? this.nextArt + 300L : var1 + 300L;
                        this.lastArt = var1;
                        boolean var55 = this.kind == Bubbles.Kind.THOUGHT;
                        float var58 = (float)(Bubbles.bandHeight(var25, 0.9) - (var25.length >= 2 ? (this.kind == Bubbles.Kind.THOUGHT ? var3.bubbleTwoLineThought : var3.bubbleTwoLineSay) : (double)0.0F));
                        float var61 = (float)(this.headTop + (var25[var25.length - 1] - this.headTop) * 0.45);
                        Color var64 = new Color((byte)-1, (byte)-1, (byte)-1);
                        HashMap<String, SpawnModelParticles> var66 = new HashMap<>();
                        boolean var67 = var55 && var3.bubbleVeil && var3.bubbleArt && "band".equals(var3.bubbleLook);

                        for(PlayerRef var35 : var14) {
                           int var36 = this.speakerNet;
                           float var37 = 0.0F;
                           if (var17) {
                              boolean[] var38 = (boolean[])this.have.get(var35.getUuid());
                              int[] var39 = (int[])this.ids.get(var35.getUuid());
                              if (var38 == null || var39 == null || var38.length == 0 || !var38[0]) {
                                 continue;
                              }

                              var36 = var39[0];
                              var37 = (float)var25[0];
                           }

                           String var69 = var3.bubbleArt ? Bubbles.pictureFor(var3.bubbleLook, Switches.diamond(var35), var55, var21) : null;
                           ArrayList<ModelParticle> var70 = new ArrayList<>(3);
                           float var40 = var17 ? 1000.0F : (float)((double)1.0F / this.partScale);
                           if (var69 != null) {
                              var70.add(new ModelParticle(var69, var40, var64, Bubbles.PART, (String)null, new Vector3f(0.0F, (var58 - var37) * var40, 0.0F), (Direction)null, false, false));
                           }

                           if (var67 && var69 != null && var35.getTransform() != null) {
                              Vector3d var41 = var35.getTransform().getPosition();
                              double[] var42 = Bubbles.veilSide(var47.x, var47.z, var41.x, var41.z, var3.bubbleVeilToward);
                              var70.add(new ModelParticle(Bubbles.veilFor(var21), var40, var64, Bubbles.PART, (String)null, new Vector3f((float)var42[0] * var40, (var58 - var37) * var40, (float)var42[1] * var40), (Direction)null, false, false));
                           }

                           if (var55 && var3.bubbleThoughtDots) {
                              var70.add(new ModelParticle("AetherWalk_Bub_Dots", var40, var64, Bubbles.PART, (String)null, new Vector3f(0.0F, (var61 - var37) * var40, 0.0F), (Direction)null, false, false));
                           }

                           if (!var70.isEmpty()) {
                              if (!var17 && !var67) {
                                 int net = var36;
                                 SpawnModelParticles var71 = var66.computeIfAbsent(var69 + "|" + var55 + "|" + var40, (var2) -> new SpawnModelParticles(net, var70.toArray(new ModelParticle[0])));
                                 Bubbles.send(var35, var71);
                              } else {
                                 Bubbles.send(var35, new SpawnModelParticles(var36, (ModelParticle[])var70.toArray(new ModelParticle[0])));
                              }
                           }
                        }
                     }

                     if (var11 && var3.bubbleSound && var10.typing()) {
                        this.sound(var3, var1, var47, var12, var14);
                     }

                     return true;
                  }
               }
            } else {
               this.removeAll();
               return false;
            }
         }
      }

      List<PlayerRef> viewersIn(Config var1, Vector3d var2) {
         ArrayList<PlayerRef> var3 = new ArrayList<>();
         double var4 = Bubbles.range(this.kind, var1);

         for(PlayerRef var7 : this.world.getPlayerRefs()) {
            try {
               if (var7 != null && var7.getTransform() != null && Bubbles.enabled(var7.getUuid()) && (this.speakerId == null || !this.speakerId.equals(var7.getUuid()) || var1.bubbleSelf && Bubbles.seesSelf(var7.getUuid())) && var7.getTransform().getPosition().distance(var2) <= var4) {
                  var3.add(var7);
               }
            } catch (Throwable var9) {
            }
         }

         return var3;
      }

      void sound(Config var1, long var2, Vector3d var4, boolean var5, List<PlayerRef> var6) {
         boolean var7 = false;
         float var8 = 1.0F;
         float var9 = 0.35F;
         if (this.kind == Bubbles.Kind.SAY && var5 && var2 - this.lastBlip >= 110L) {
            var7 = true;
            var8 = 0.9F + Bubbles.RND.nextFloat() * 0.45F;
         } else if (this.kind != Bubbles.Kind.SAY && !this.blipped && (this.kind == Bubbles.Kind.THOUGHT || this.blip)) {
            var7 = true;
            var8 = this.kind == Bubbles.Kind.THOUGHT ? 0.8F : 1.05F;
            var9 = this.kind == Bubbles.Kind.THOUGHT ? 0.4F : 0.45F;
         }

         if (var7) {
            this.blipped = true;
            this.lastBlip = var2;
            int var10 = Bubbles.soundIndex();
            if (var10 >= 0) {
               for(PlayerRef var12 : var6) {
                  if (Bubbles.hearsBlips(var12.getUuid())) {
                     Bubbles.send(var12, new PlaySoundEvent3D(var10, SoundCategory.SFX, (Integer)null, new Position(var4.x, var4.y + 1.6, var4.z), var9, var8));
                  }
               }

            }
         }
      }

      PlayerRef find(UUID var1) {
         for(PlayerRef var3 : this.world.getPlayerRefs()) {
            if (var3 != null && var1.equals(var3.getUuid())) {
               return var3;
            }
         }

         return null;
      }

      void removeFromAll() {
         for(var var2 : new ArrayList<>(this.have.entrySet())) {
            PlayerRef var3 = this.find((UUID)var2.getKey());
            int[] var4 = (int[])this.ids.get(var2.getKey());
            if (var3 != null && var4 != null) {
               this.removeLines(var3, (boolean[])var2.getValue(), var4);
            }
         }

         this.have.clear();
         this.ids.clear();
      }

      void removeLines(PlayerRef var1, boolean[] var2, int[] var3) {
         Sync.drop(var1.getUuid(), this.speakerNet);
         int var4 = 0;
         int[] var5 = new int[var3.length];

         for(int var6 = 0; var6 < var3.length && var6 < var2.length; ++var6) {
            if (var2[var6]) {
               var5[var4++] = var3[var6];
            }
         }

         if (var4 > 0) {
            Bubbles.send(var1, new EntityUpdates(Arrays.copyOf(var5, var4), (EntityUpdate[])null));
         }

      }

      void removeAll() {
         this.wantEnd = true;

         try {
            this.removeFromAll();
         } catch (Throwable var2) {
         }

      }
   }
}
