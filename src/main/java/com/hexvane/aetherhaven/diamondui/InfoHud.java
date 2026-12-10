package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.inventory.BenchAdjacentChestUtil;
import com.hexvane.aetherhaven.inventory.InventoryMaterials;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.warehouse.TownWarehouse;
import com.hexvane.aetherhaven.warehouse.WarehouseAccess;
import com.hexvane.aetherhaven.warehouse.TownWarehouse.Page;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.Packet;
import com.hypixel.hytale.protocol.packets.interface_.CustomHud;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommand;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommandType;
import com.hexvane.aetherhaven.ModScheduler;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.hud.CustomUIHud;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.CombinedItemContainer;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.PatchStyle;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bson.BsonDocument;
import org.bson.BsonValue;
import org.joml.Vector3i;

final class InfoHud {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   static final String HUD_ID = "Aetherhaven.CoreHud";
   static final String OLD_UI = "Aetherhaven/AetherhavenHud.ui";
   static final String NEW_UI = "Aetherhaven/InfoHud_Walk.ui";
   static final int PLACE_RIGHT = 5;
   static final int WIDTH = 388;
   static final int BASE_H = 58;
   static final int ROW_H = 30;
   static final int QUEST_GAP = 7;
   static final String[] SEASONS = new String[]{"Spring", "Summer", "Autumn", "Winter"};
   private static final int[][] SEASON_RGB = new int[][]{{143, 214, 148}, {255, 180, 84}, {226, 112, 74}, {159, 211, 242}};
   private static final int[] CREAM = new int[]{243, 229, 197};
   static final String[] RES_TYPES = new String[]{"Wood_All", "Rock", "Soils"};
   private static final String[][] RES_ITEMS = new String[][]{{"Wood_Beech_Trunk", "Wood_Oak_Trunk", "Wood_Birch_Trunk", "Wood_Softwood_Trunk", "Wood_Hardwood_Planks", "Wood_Softwood_Planks"}, {"Rock_Stone", "Rock_Stone_Cobble", "Rock_Stone_Brick"}, {"Soil_Dirt", "Soil_Grass", "Soil_Mud", "Soil_Clay"}};
   private static final Pattern DATE = Pattern.compile("^\\s*(\\p{L}+)\\s+(\\d{1,2})\\s*,\\s*[\\p{L}.]*\\s*(\\d+)\\s*$");
   private static final Pattern CLOCK = Pattern.compile("^\\s*(\\d{1,2}):(\\d{2})\\s*([aApP])[mM]\\s*$");
   private static final ThreadLocal<Boolean> MINE = ThreadLocal.withInitial(() -> false);
   private static final ConcurrentHashMap<UUID, St> STATES = new ConcurrentHashMap<>();
   private static volatile boolean warned;
   private static ScheduledFuture<?> driver;
   private static final Pattern QROW = Pattern.compile("#QuestRow([123])(?: #(\\w+))?\\.(\\S+)$");
   private static final Pattern PROGRESS = Pattern.compile("(\\d+)\\s*/\\s*(\\d+)");
   static final int QSLOTS = 36;
   static final int QPIPS = 10;
   static final int PIP_EXTRA = 14;
   static final int QHEADER = 33;
   static final int QPAD = 6;
   static final double RULE_LEFT = (double)59.0F;
   static final double RULE_W = (double)328.0F;
   private static final long REVEAL_MS = 70L;
   // The place title is drawn in its letters' full colour for its whole stay, then hidden. The client cannot fade a
   // group's opacity from the server, and tinting the letters toward black as a fade read as a dark, muddy name.
   static final double[] PLACE_ALPHA = new double[]{(double)1.0F, (double)1.0F};
   static final long[] PLACE_DELAY_MS = new long[]{0L, 4800L};

   private InfoHud() {
   }

   static St state(UUID var0) {
      return (St)STATES.computeIfAbsent(var0, (var0x) -> new St());
   }

   static void drop(UUID var0) {
      STATES.remove(var0);
      QuestLetters.forget(var0);
   }

   static synchronized void start() {
      try {
         PacketAdapters.registerOutbound(InfoHud::onOutbound);
         if (driver == null) {
            driver = ModScheduler.scheduleAtFixedRate(InfoHud::pump, 2000L, 120L, TimeUnit.MILLISECONDS);
         }
      } catch (Throwable var1) {
         ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] info panel style off: " + String.valueOf(var1));
      }

   }

   static void refresh(PlayerRef var0) {
      try {
         World var1 = var0 == null ? null : Universe.get().getWorld(var0.getWorldUuid());
         if (var1 == null) {
            return;
         }

         var1.execute(() -> {
            try {
               var var1x = var0.getReference();
               if (var1x == null || !var1x.isValid()) {
                  return;
               }

               Player var2 = (Player)var1x.getStore().getComponent(var1x, Player.getComponentType());
               CustomUIHud var3 = var2 == null ? null : var2.getHudManager().getCustomHud("Aetherhaven.CoreHud");
               if (var3 == null) {
                  return;
               }

               drop(var0.getUuid());
               var3.show();
               forgetSent(var3);
            } catch (Throwable var4) {
            }

         });
      } catch (Throwable var2) {
      }

   }

   static void forgetSent(Object var0) {
      try {
         Field var1 = var0.getClass().getDeclaredField("previous");
         var1.setAccessible(true);
         var1.set(var0, (Object)null);
      } catch (Throwable var2) {
         if (!warned) {
            warned = true;
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] could not reset the game's panel after switching the HUD: " + String.valueOf(var2));
         }
      }

   }

   static boolean enabled() {
      try {
         return AetherhavenWalkPlugin.config().infoHud;
      } catch (Throwable var1) {
         return true;
      }
   }

   static boolean onOutbound(PlayerRef var0, Packet var1) {
      if (var1 instanceof CustomHud var2) {
         if ("Aetherhaven.CoreHud".equals(var2.hudId) && var2.commands != null) {
            if ((Boolean)MINE.get()) {
               return false;
            }

            try {
               if (!enabled() || var0 == null || !Switches.diamond(var0)) {
                  return false;
               }

               CustomUICommand[] var3 = rewrite(var0.getUuid(), var2.commands, var0.getLanguage());
               if (var3 != null) {
                  CustomUICommand[] var4 = new CustomUICommand[var2.commands.length + var3.length];
                  System.arraycopy(var2.commands, 0, var4, 0, var2.commands.length);
                  System.arraycopy(var3, 0, var4, var2.commands.length, var3.length);
                  var2.commands = var4;
               }
            } catch (Throwable var5) {
               if (!warned) {
                  warned = true;
                  ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] info panel style: " + String.valueOf(var5));
               }
            }

            return false;
         }
      }

      return false;
   }

   static CustomUICommand[] rewrite(UUID var0, CustomUICommand[] var1) {
      return rewrite(var0, var1, (String)null);
   }

   static CustomUICommand[] rewrite(UUID var0, CustomUICommand[] var1, String var2) {
      St var3 = state(var0);
      boolean var4 = false;
      String var5 = null;
      String var6 = null;
      boolean[] var7 = new boolean[3];

      for(CustomUICommand var11 : var1) {
         if (var11 != null && var11.type == CustomUICommandType.Set && var11.selector != null && var11.data != null) {
            Matcher var12 = QROW.matcher(var11.selector);
            if (var12.find()) {
               int var13 = Integer.parseInt(var12.group(1)) - 1;
               String var14 = var12.group(2);
               String var15 = var12.group(3);
               if ("QuestTitle".equals(var14) && var15.equals("TextSpans")) {
                  String var16 = DialogueWords.plain(var11.data, var2);
                  var3.qTitle[var13] = var16 == null ? null : var16.trim();
                  var7[var13] = true;
               } else if ("QuestObjectives".equals(var14) && var15.equals("TextSpans")) {
                  var3.qObj[var13] = DialogueWords.plain(var11.data, var2);
                  var7[var13] = true;
               } else if (var14 == null && var15.equals("Visible")) {
                  var3.qShown[var13] = var11.data.contains("true");
                  var7[var13] = true;
               }
            }
         }
      }

      for(int var17 = 0; var17 < 3; ++var17) {
         if (var7[var17]) {
            var3.qDots[var17] = dots(var3.qObj[var17]);
         }
      }

      for(CustomUICommand var25 : var1) {
         if (var25 != null) {
            if (var25.type == CustomUICommandType.Append && var25.text != null && "Aetherhaven/AetherhavenHud.ui".equals(var25.text.trim())) {
               var25.text = "Aetherhaven/InfoHud_Walk.ui";
               var4 = true;
            } else if (var25.type == CustomUICommandType.Set && var25.selector != null && var25.data != null) {
               String var27 = var25.selector;
               if (var27.endsWith("#ClockText.TextSpans")) {
                  var5 = rawText(var25.data);
               } else if (var27.endsWith("#DateText.TextSpans")) {
                  var6 = rawText(var25.data);
               } else if (var27.endsWith("#GoldRow.Visible")) {
                  var3.wantGold = var25.data.contains("true");
                  var25.data = boolData(rowVisible(var3));
               } else if (var27.endsWith("#StatusPanel.Anchor")) {
                  readAnchor(var25.data, true, var3);
                  var25.data = anchorData(var3, true);
               } else if (var27.endsWith("#QuestPanel.Anchor")) {
                  readAnchor(var25.data, false, var3);
                  var25.data = anchorData(var3, false);
               } else if (!var27.endsWith("#QuestTitle.Style.HorizontalAlignment") && !var27.endsWith("#QuestObjectives.Style.HorizontalAlignment")) {
                  Matcher var29 = QROW.matcher(var27);
                  if (var29.find() && var29.group(2) == null && var29.group(3).equals("Anchor")) {
                     int var30 = Integer.parseInt(var29.group(1)) - 1;
                     var25.data = rowAnchorData(var25.data, var3.qDots[var30] != null && var3.qShown[var30] ? 14 : 0);
                  }
               } else {
                  var25.data = (new UICommandBuilder()).set("#X.Style.HorizontalAlignment", "End").getCommands()[0].data;
               }
            }
         }
      }

      UICommandBuilder var19 = new UICommandBuilder();
      boolean var21 = false;
      if (var5 != null) {
         var3.clockText = var5;
         applyClock(var19, var5, var3.tod);
         var21 = true;
      }

      if (var6 != null) {
         var3.dateText = var6;
         applyDate(var19, var6);
         Matcher var23 = DATE.matcher(var6);
         int var26 = var23.matches() ? seasonIndex(var23.group(1)) : -1;
         if (var26 != var3.season) {
            var3.season = var26;

            for(int var28 = 0; var28 < 3; ++var28) {
               if (var3.qShown[var28] && var3.qTitle[var28] != null) {
                  titleCommands(var19, var3, var28);
               }
            }
         }

         var21 = true;
      }

      for(int var24 = 0; var24 < 3; ++var24) {
         if (var7[var24] || var4) {
            questCommands(var19, var3, var24);
            var21 = true;
         }
      }

      if (var4 && (var5 == null || var6 == null)) {
         if (!var3.clockText.isEmpty()) {
            applyClock(var19, var3.clockText, var3.tod);
         }

         if (!var3.dateText.isEmpty()) {
            applyDate(var19, var3.dateText);
         }

         var21 = true;
      }

      if (var4) {
         GoldMode.set(var19, "#WResRow.Visible", var3.res != null, var3);
         GoldMode.set(var19, "#GoldRightContent.Visible", var3.reveal >= 1, var3);
         applyRes(var19, var3.res, var3.reveal);
         var21 = true;
      }

      // Diamond UI: the quest objectives are drawn from letter pictures with the HUD's soft shadow (QuestLetters)
      return QuestLetters.quest(var21 ? var19.getCommands() : null, var1, var0, var2);
   }

   static int[] dots(String var0) {
      if (var0 == null) {
         return null;
      } else {
         Matcher var1 = PROGRESS.matcher(var0);

         while(var1.find()) {
            int var2 = Integer.parseInt(var1.group(1));
            int var3 = Integer.parseInt(var1.group(2));
            if (var3 >= 1 && var3 <= 10 && var2 <= var3) {
               return new int[]{var2, var3};
            }
         }

         return null;
      }
   }

   private static String rowAnchorData(String var0, int var1) {
      try {
         BsonDocument var2 = BsonDocument.parse(var0).get("0").asDocument();
         Anchor var3 = new Anchor();
         Integer var4 = num(var2, "Height");
         Integer var5 = num(var2, "Bottom");
         if (var4 != null) {
            var3.setHeight(Value.of(var4 + var1));
         }

         if (var5 != null) {
            var3.setBottom(Value.of(var5));
         }

         return (new UICommandBuilder()).setObject("#X.Anchor", var3).getCommands()[0].data;
      } catch (Throwable var6) {
         return var0;
      }
   }

   static int questExtra(St var0) {
      int var1 = -27;

      for(int var2 = 0; var2 < 3; ++var2) {
         if (var0.qShown[var2] && var0.qDots[var2] != null) {
            var1 += 14;
         }
      }

      return var1;
   }

   static String titleTint(int var0, double var1) {
      double var3 = Math.min((double)1.0F, Math.max((double)0.0F, var1 / 0.9));
      var3 = var3 * var3 * ((double)3.0F - (double)2.0F * var3);
      int[] var5 = var0 >= 0 ? SEASON_RGB[var0] : new int[]{243, 202, 99};
      StringBuilder var6 = new StringBuilder("#");

      for(int var7 = 0; var7 < 3; ++var7) {
         double var8 = (double)var5[var7] + (double)(CREAM[var7] - var5[var7]) * var3;
         var6.append(String.format("%02x", Math.min(255, (int)Math.round((double)255.0F * Math.min((double)1.0F, var8 / (double)CREAM[var7])))));
      }

      return var6.toString();
   }

   static void questCommands(UICommandBuilder var0, St var1, int var2) {
      if (var1.qShown[var2]) {
         titleCommands(var0, var1, var2);
         String var3 = Integer.toString(var2 + 1);
         String var4 = "#QuestRow" + var3 + " #Q" + var3 + "PG";
         int[] var5 = var1.qDots[var2];
         if (var5 == null) {
            var0.set(var4 + ".Visible", false);
         } else {
            for(int var6 = 0; var6 < 10; ++var6) {
               String var7 = var4 + " #Q" + var3 + "P" + var6;
               var0.set(var7 + ".Visible", var6 < var5[1]);
               var0.setObject(var7 + ".Background", new PatchStyle(Value.of("Aetherhaven/AetherWalk/" + (var6 < var5[0] ? "QB_Dot" : "QB_DotDark") + ".png")));
            }

            Anchor var8 = new Anchor();
            var8.setRight(Value.of(0));
            var8.setBottom(Value.of(6));
            var8.setWidth(Value.of(var5[1] * 14 - 2));
            var8.setHeight(Value.of(12));
            var0.setObject(var4 + ".Anchor", var8);
            var0.set(var4 + ".Visible", true);
         }
      }
   }

   static void titleCommands(UICommandBuilder var0, St var1, int var2) {
      String var3 = Integer.toString(var2 + 1);
      String var4 = "#QuestRow" + var3 + " #Q" + var3 + "TG";
      String var5 = var1.qTitle[var2];
      if (var5 != null && !var5.isEmpty() && NameFont.fits(var5, 36)) {
         double var6 = DiamondHudShadow.titleWidth(var5, (double)16.0F, (double)330.0F);
         int var8 = var1.season;
         DiamondHudShadow.show(var0, var4, "Q" + var3 + "T", var5, (double)16.0F, (double)330.0F, 26, 0, (String)null, (double)0.0F, (var3x) -> titleTint(var8, var3x / var6), 36);
         Anchor var9 = new Anchor();
         var9.setRight(Value.of(0));
         var9.setTop(Value.of(9));
         var9.setWidth(Value.of((int)Math.ceil(var6)));
         var9.setHeight(Value.of(26));
         var0.setObject(var4 + ".Anchor", var9);
         var0.set(var4 + ".Visible", true);
         var0.set("#QuestRow" + var3 + " #QuestTitle.Visible", false);
      } else {
         var0.set(var4 + ".Visible", false);
         var0.set("#QuestRow" + var3 + " #QuestTitle.Visible", true);
      }

   }

   static boolean rowVisible(St var0) {
      return GoldMode.want(var0) && (var0.coins || var0.res != null || GoldMode.shown(var0));
   }

   static int statusHeight(St var0) {
      return 58 + (!GoldMode.want(var0) || !var0.coins && var0.res == null && !GoldMode.shown(var0) ? 0 : 30) + (var0.placeOn ? 30 : 0);
   }

   static String rawText(String var0) {
      try {
         BsonValue var1 = BsonDocument.parse(var0).get("0");
         if (var1 != null && var1.isDocument() && var1.asDocument().containsKey("RawText")) {
            return var1.asDocument().getString("RawText").getValue();
         }

         if (var1 != null && var1.isString()) {
            return var1.asString().getValue();
         }
      } catch (Throwable var2) {
      }

      return null;
   }

   static String boolData(boolean var0) {
      return (new UICommandBuilder()).set("#X.Visible", var0).getCommands()[0].data;
   }

   private static Integer num(BsonDocument var0, String var1) {
      BsonValue var2 = var0.get(var1);
      return var2 != null && var2.isNumber() ? (int)Math.round(var2.asNumber().doubleValue()) : null;
   }

   private static void readAnchor(String var0, boolean var1, St var2) {
      try {
         BsonDocument var3 = BsonDocument.parse(var0).get("0").asDocument();
         if (var1) {
            var2.sTop = num(var3, "Top");
            var2.sRight = num(var3, "Right");
            var2.sLeft = num(var3, "Left");
            var2.sBottom = num(var3, "Bottom");
         } else {
            var2.qTop = num(var3, "Top");
            var2.qRight = num(var3, "Right");
            var2.qLeft = num(var3, "Left");
            var2.qBottom = num(var3, "Bottom");
            var2.qW = num(var3, "Width");
            var2.qH = num(var3, "Height");
         }
      } catch (Throwable var4) {
      }

   }

   private static String anchorData(St var0, boolean var1) {
      return (new UICommandBuilder()).setObject("#X.Anchor", anchor(var0, var1)).getCommands()[0].data;
   }

   static Anchor anchor(St var0, boolean var1) {
      Anchor var2 = new Anchor();
      if (var1) {
         if (var0.sLeft != null) {
            var2.setLeft(Value.of(var0.sLeft));
         }

         if (var0.sRight != null) {
            var2.setRight(Value.of(var0.sRight));
         } else if (var0.sLeft == null) {
            var2.setRight(Value.of(20));
         }

         if (var0.sTop != null) {
            var2.setTop(Value.of(var0.sTop));
         } else if (var0.sBottom == null) {
            var2.setTop(Value.of(20));
         }

         if (var0.sBottom != null) {
            var2.setBottom(Value.of(var0.sBottom));
         }

         var2.setWidth(Value.of(388));
         var2.setHeight(Value.of(statusHeight(var0)));
      } else {
         if (var0.qLeft != null) {
            var2.setLeft(Value.of(var0.qLeft));
         }

         if (var0.qRight != null) {
            var2.setRight(Value.of(var0.qRight));
         }

         if (var0.qBottom != null) {
            var2.setBottom(Value.of(var0.qBottom));
         }

         if (var0.qTop != null) {
            var2.setTop(Value.of(questTop(var0)));
         }

         if (var0.qW != null) {
            var2.setWidth(Value.of(var0.qW));
         }

         if (var0.qH != null) {
            var2.setHeight(Value.of(Math.max(40, var0.qH + questExtra(var0))));
         }
      }

      return var2;
   }

   static int questTop(St var0) {
      if (var0.qTop == null) {
         return 0;
      } else {
         return var0.sTop != null && var0.qRight != null && var0.sRight != null && var0.qTop >= var0.sTop + 40 ? var0.sTop + 58 + 7 : var0.qTop;
      }
   }

   static int[] seasonRgb(int var0) {
      return SEASON_RGB[var0];
   }

   static int seasonIndex(String var0) {
      if (var0 == null) {
         return -1;
      } else {
         byte var10000;
         switch (var0.toLowerCase(Locale.ROOT)) {
            case "spring":
               var10000 = 0;
               break;
            case "summer":
               var10000 = 1;
               break;
            case "autumn":
            case "fall":
               var10000 = 2;
               break;
            case "winter":
               var10000 = 3;
               break;
            default:
               var10000 = -1;
         }

         return var10000;
      }
   }

   static String diaTint(int var0) {
      int[] var1 = SEASON_RGB[var0];
      return String.format("#%02x%02x%02x", var1[0], var1[1], var1[2]);
   }

   static String tint(int var0) {
      int[] var1 = SEASON_RGB[var0];
      StringBuilder var2 = new StringBuilder("#");

      for(int var3 = 0; var3 < 3; ++var3) {
         var2.append(String.format("%02x", Math.min(255, (int)Math.round((double)255.0F * Math.min((double)1.0F, (double)var1[var3] / (double)CREAM[var3])))));
      }

      return var2.toString();
   }

   static String gradTint(int var0, double var1) {
      double var3 = Math.min((double)1.0F, Math.max((double)0.0F, ((var1 - (double)59.0F) / (double)327.0F - 0.18) / 0.47));
      var3 = var3 * var3 * ((double)3.0F - (double)2.0F * var3);
      int[] var5 = SEASON_RGB[var0];
      StringBuilder var6 = new StringBuilder("#");

      for(int var7 = 0; var7 < 3; ++var7) {
         double var8 = (double)var5[var7] + (double)(CREAM[var7] - var5[var7]) * var3;
         var6.append(String.format("%02x", Math.min(255, (int)Math.round((double)255.0F * Math.min((double)1.0F, var8 / (double)CREAM[var7])))));
      }

      return var6.toString();
   }

   static int timeOfDay(String var0) {
      Matcher var1 = CLOCK.matcher(var0 == null ? "" : var0);
      if (!var1.matches()) {
         return 1;
      } else {
         int var2 = Integer.parseInt(var1.group(1)) % 12;
         if (Character.toLowerCase(var1.group(3).charAt(0)) == 'p') {
            var2 += 12;
         }

         int var3 = var2 * 60 + Integer.parseInt(var1.group(2));
         if (var3 >= 265 && var3 < 392) {
            return 0;
         } else if (var3 >= 392 && var3 < 1048) {
            return 1;
         } else {
            return var3 >= 1048 && var3 < 1175 ? 0 : 2;
         }
      }
   }

   static int worldTod(Store<EntityStore> var0) {
      try {
         WorldTimeResource var1 = (WorldTimeResource)var0.getResource(WorldTimeResource.getResourceType());
         if (var1 == null) {
            return -1;
         } else if (!var1.isScaledDayTimeWithinRange(0.23, 0.31) && !var1.isScaledDayTimeWithinRange(0.69, 0.77)) {
            return var1.isScaledDayTimeWithinRange(0.31, 0.69) ? 1 : 2;
         } else {
            return 0;
         }
      } catch (Throwable var2) {
         return -1;
      }
   }

   static void applyClock(UICommandBuilder var0, String var1, int var2) {
      int var3 = var2 >= 0 ? var2 : timeOfDay(var1);
      String[] var4 = new String[]{"Dawn", "Day", "Night"};

      for(int var5 = 0; var5 < 3; ++var5) {
         var0.set("#WTod" + var4[var5] + ".Visible", var5 == var3);
      }

      if (NameFont.fits(var1) && CLOCK.matcher(var1).matches()) {
         DiamondHudShadow.show(var0, "#WClockGlyphs", "WC", var1.trim(), (double)20.0F, (double)0.0F, 26, 0, (String)null);
         double var7 = Math.ceil(NameFont.measure(var1.trim(), (double)20.0F));
         var0.setObject("#WClockGlyphs.Anchor", box((int)((double)350.0F - var7), 15, (int)var7, 26));
         var0.set("#WClockGlyphs.Visible", true);
         var0.set("#WClockFallback.Visible", false);
      } else {
         var0.set("#WClockGlyphs.Visible", false);
         var0.set("#WClockFallback.Text", var1.trim());
         var0.set("#WClockFallback.Visible", true);
      }

   }

   static void applyDate(UICommandBuilder var0, String var1) {
      Matcher var2 = DATE.matcher(var1 == null ? "" : var1);
      int var3 = var2.matches() ? seasonIndex(var2.group(1)) : -1;
      DiamondHudShadow.setBool(var0, "#WDia.Visible", var3 >= 0);
      if (var3 >= 0) {
         var0.setObject("#WDia.Background", (new PatchStyle(Value.of("Aetherhaven/AetherWalk/WDia.png"))).setColor(Value.of(diaTint(var3))));
      }

      for(int var4 = 0; var4 < 4; ++var4) {
         String var10001 = SEASONS[var4];
         DiamondHudShadow.setBool(var0, "#WIco" + var10001 + ".Visible", var4 == var3);
         var10001 = SEASONS[var4];
         DiamondHudShadow.setBool(var0, "#WRule" + var10001 + ".Visible", var4 == var3);
      }

      if (var3 >= 0 && NameFont.fits(var2.group(1)) && NameFont.fits(var2.group(2))) {
         String var10 = var2.group(1);
         String var5 = var2.group(2);
         DiamondHudShadow.show(var0, "#WSeasonGlyphs", "WS", var10, (double)21.0F, (double)0.0F, 26, 0, tint(var3), (double)65.0F, (var1x) -> gradTint(var3, var1x));
         double var6 = Math.ceil(NameFont.measure(var10, (double)21.0F));
         var0.setObject("#WSeasonGlyphs.Anchor", box(65, 15, (int)var6, 26));
         DiamondHudShadow.show(var0, "#WDayGlyphs", "WD", var5, (double)21.0F, (double)0.0F, 26, 0, (String)null, (double)65.0F + var6 + (double)9.0F, (var1x) -> gradTint(var3, var1x));
         double var8 = Math.ceil(NameFont.measure(var5, (double)21.0F));
         var0.setObject("#WDayGlyphs.Anchor", box((int)((double)65.0F + var6 + (double)9.0F), 15, (int)var8, 26));
         DiamondHudShadow.setBool(var0, "#WSeasonGlyphs.Visible", true);
         DiamondHudShadow.setBool(var0, "#WDayGlyphs.Visible", true);
         DiamondHudShadow.setBool(var0, "#WDateFallback.Visible", false);
         DiamondHudShadow.setText(var0, "#WYear.Text", "Year " + var2.group(3));
      } else {
         DiamondHudShadow.setBool(var0, "#WSeasonGlyphs.Visible", false);
         DiamondHudShadow.setBool(var0, "#WDayGlyphs.Visible", false);
         DiamondHudShadow.setText(var0, "#WDateFallback.Text", var1 == null ? "" : var1.trim());
         DiamondHudShadow.setBool(var0, "#WDateFallback.Visible", true);
         DiamondHudShadow.setText(var0, "#WYear.Text", "");
      }

   }

   static Anchor box(int var0, int var1, int var2, int var3) {
      Anchor var4 = new Anchor();
      var4.setLeft(Value.of(var0));
      var4.setTop(Value.of(var1));
      var4.setWidth(Value.of(var2));
      var4.setHeight(Value.of(var3));
      return var4;
   }

   static int slotWidth(String var0) {
      int var1 = 0;

      for(int var2 = 0; var2 < var0.length(); ++var2) {
         if (var0.charAt(var2) == ',' || var0.charAt(var2) == '.') {
            ++var1;
         }
      }

      return 22 + (int)Math.ceil((double)(var0.length() - var1) * 10.3 + (double)var1 * (double)5.0F + (double)8.0F);
   }

   static void applyRes(UICommandBuilder var0, int[] var1) {
      applyRes(var0, var1, 4);
   }

   static void applyRes(UICommandBuilder var0, int[] var1, int var2) {
      if (var1 != null) {
         int var10 = 120;

         for(int var4 = 0; var4 < 3; ++var4) {
            int var5 = 2 - var4;
            String var6 = String.format("%,d", var1[var5]);
            int var7 = slotWidth(var6);
            Anchor var8 = new Anchor();
            var8.setRight(Value.of(var10));
            var8.setTop(Value.of(3));
            var8.setWidth(Value.of(var7));
            var8.setHeight(Value.of(20));
            var0.setObject("#WRes" + var5 + ".Anchor", var8);
            var0.set("#WResNum" + var5 + ".Text", var6);
            String var9 = icon(var5);
            if (var9 != null) {
               var0.set("#WResIcon" + var5 + ".AssetPath", var9);
            }

            var0.set("#WRes" + var5 + ".Visible", var2 > var4 + 1);
            var10 += var7 + 12;
         }

      } else {
         for(int var3 = 0; var3 < 3; ++var3) {
            var0.set("#WRes" + var3 + ".Visible", false);
         }

      }
   }

   private static String icon(int var0) {
      for(String var4 : RES_ITEMS[var0]) {
         String var5 = ShopHud.icon(var4);
         if (var5 != null) {
            return var5;
         }
      }

      return null;
   }

   static void pump() {
      try {
         if (!enabled()) {
            return;
         }

         for(World var1 : Universe.get().getWorlds().values()) {
            if (var1.getPlayerCount() > 0) {
               var1.execute(() -> {
                  try {
                     tickWorld(var1);
                  } catch (Throwable var2) {
                     if (!warned) {
                        warned = true;
                        ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] info panel: " + String.valueOf(var2));
                     }
                  }

               });
            }
         }
      } catch (Throwable var2) {
      }

   }

   static int[] townStorerooms(World var0, UUID var1) {
      int[] var2 = new int[3];

      try {
         TownManager var3 = AetherhavenWorldRegistries.getOrCreateTownManager(var0, AetherhavenPlugin.get());
         TownRecord var4 = var3 == null ? null : var3.findTownForPlayerInWorld(var1);
         if (var4 == null || !WarehouseAccess.canBrowse(var4, var1)) {
            return var2;
         }

         TownWarehouse var5 = var4.getWarehouse();
         if (var5 == null) {
            return var2;
         }

         int var6 = var5.slots(Page.GENERAL);

         for(int var7 = 0; var7 < var6; ++var7) {
            ItemStack var8 = var5.stack(Page.GENERAL, (short)var7);
            if (var8 != null && !ItemStack.isEmpty(var8)) {
               for(int var9 = 0; var9 < 3; ++var9) {
                  if (InventoryMaterials.itemStackHasResourceType(var8, RES_TYPES[var9])) {
                     var2[var9] += var8.getQuantity();
                  }
               }
            }
         }
      } catch (Throwable var10) {
      }

      return var2;
   }

   private static void tickWorld(World var0) {
      boolean var2 = true;
      boolean var3 = true;

      try {
         var2 = AetherhavenWalkPlugin.config().infoHudResources;
         var3 = AetherhavenWalkPlugin.config().infoHudWarehouse;
      } catch (Throwable var23) {
      }

      for(PlayerRef var6 : var0.getPlayerRefs()) {
         Ref<EntityStore> var7 = var6 == null ? null : var6.getReference();
         if (var7 != null && var7.isValid()) {
            var var8 = var7.getStore();
            Player var9 = (Player)var8.getComponent(var7, Player.getComponentType());
            if (var9 != null && var9.getHudManager().getCustomHud("Aetherhaven.CoreHud") != null && Switches.diamond(var6)) {
               St var10 = state(var6.getUuid());
               int var11 = worldTod(var8);
               var10.tod = var11;
               if (var11 >= 0 && var11 != var10.sentTod) {
                  var10.sentTod = var11;
                  UICommandBuilder var12 = new UICommandBuilder();
                  String[] var13 = new String[]{"Dawn", "Day", "Night"};

                  for(int var14 = 0; var14 < 3; ++var14) {
                     var12.set("#WTod" + var13[var14] + ".Visible", var14 == var11);
                  }

                  send(var6, var9, var12);
               }

               Vector3i var15 = TargetUtil.getTargetBlock(var7, (double)5.0F, var8);
               String var16 = "";
               if (var15 != null) {
                  BlockType var17 = ChunkSectionBlockUtil.blockType(var0, var15.x(), var15.y(), var15.z());
                  if (var17 != null && var17.getId() != null) {
                     var16 = var17.getId();
                  }
               }

               boolean var18 = var16.contains("Plot_Sign");
               int[] var19 = null;
               if (var18 && var2) {
                  CombinedItemContainer var20 = BenchAdjacentChestUtil.combinedPlayerAndAdjacentChestsForBlock(var0, var8, var7, var15.x(), var15.y(), var15.z());
                  var19 = new int[]{InventoryMaterials.countResourceType(var20, RES_TYPES[0]), InventoryMaterials.countResourceType(var20, RES_TYPES[1]), InventoryMaterials.countResourceType(var20, RES_TYPES[2])};
                  if (var3) {
                     int[] var21 = townStorerooms(var0, var6.getUuid());

                     for(int var22 = 0; var22 < 3; ++var22) {
                        var19[var22] += var21[var22];
                     }
                  }
               }

               // The gold shows always (journal "Show total gold": On), only at shops, shop spots, quest boards and plot signs (Auto),
               // or never (Off: the journal's gold toggle, wantGold, hides it). See GoldMode.
               update(var6, var9, GoldMode.coins(var6, var9, var16), var19);
            }
         }
      }

   }

   static void update(PlayerRef var0, Player var1, boolean var2, int[] var3) {
      St var4 = state(var0.getUuid());
      GoldMode.tick(var0, var1, var4);
      int[] var5 = var4.res;
      boolean var6 = !Arrays.equals(var5, var3);
      boolean var7 = var4.coins != var2;
      if (var6 || var7) {
         boolean var8 = var4.coins || var5 != null;
         var4.coins = var2;
         var4.res = var3;
         boolean var9 = var2 || var3 != null;
         UICommandBuilder var10 = new UICommandBuilder();
         boolean var11 = false;
         boolean var12 = false;
         if (var9 && !var8) {
            var4.rowShown = true;
            var4.reveal = 1;
            GoldMode.set(var10, "#GoldRow.Visible", GoldMode.want(var4), var4);
            GoldMode.set(var10, "#GoldRightContent.Visible", true, var4);
            var11 = true;
         } else if (!var9 && var8) {
            ++var4.revealGen;
            if (var4.reveal > 1 && var5 != null) {
               var12 = true;
               var4.fadeFloor = 0;
               var4.fadeRes = var5;
            } else {
               var4.rowShown = false;
               var4.reveal = 0;
               GoldMode.set(var10, "#GoldRow.Visible", false, var4);
               GoldMode.set(var10, "#GoldRightContent.Visible", false, var4);
            }
         } else if (var9 && var3 == null && var4.reveal > 1) {
            if (var5 != null) {
               var12 = true;
               var4.fadeFloor = 1;
               var4.fadeRes = var5;
               ++var4.revealGen;
            } else {
               var4.reveal = 1;
            }
         } else if (var9 && var3 != null && var4.reveal < 4) {
            var11 = true;
         }

         if (!var12) {
            GoldMode.set(var10, "#WResRow.Visible", var3 != null, var4);
            applyRes(var10, var3, var4.reveal);
         }

         var10.setObject("#StatusPanel.Anchor", anchor(var4, true));
         if (var4.qTop != null) {
            var10.setObject("#QuestPanel.Anchor", anchor(var4, false));
         }

         if (var4.placeOn) {
            placeAnchor(var10, var4);
         }

         send(var0, var1, var10);
         if (var11 && GoldMode.want(var4)) {
            reveal(var0, var4, ++var4.revealGen);
         }

         if (var12) {
            fade(var0, var4, var4.revealGen);
         }

      }
   }

   static void send(PlayerRef var0, Player var1, UICommandBuilder var2) {
      if (Switches.diamond(var0)) {
         CustomUIHud var3 = var1.getHudManager().getCustomHud("Aetherhaven.CoreHud");
         if (var3 != null) {
            MINE.set(true);

            try {
               var3.update(false, var2);
            } finally {
               MINE.set(false);
            }

         }
      }
   }

   private static void reveal(PlayerRef var0, St var1, int var2) {
      ModScheduler.schedule(() -> {
         try {
            World var3 = Universe.get().getWorld(var0.getWorldUuid());
            if (var3 == null) {
               return;
            }

            var3.execute(() -> {
               if (var2 == var1.revealGen && var1.rowShown) {
                  var var3x = var0.getReference();
                  if (var3x != null && var3x.isValid()) {
                     Player var4 = (Player)var3x.getStore().getComponent(var3x, Player.getComponentType());
                     if (var4 != null) {
                        int var5 = var1.res != null ? 4 : 1;
                        if (var1.reveal < var5) {
                           ++var1.reveal;
                           UICommandBuilder var6 = new UICommandBuilder();
                           applyRes(var6, var1.res, var1.reveal);
                           send(var0, var4, var6);
                           if (var1.reveal < var5) {
                              reveal(var0, var1, var2);
                           }

                        }
                     }
                  }
               }
            });
         } catch (Throwable var4) {
         }

      }, 70L, TimeUnit.MILLISECONDS);
   }

   private static void fade(PlayerRef var0, St var1, int var2) {
      ModScheduler.schedule(() -> {
         try {
            World var3 = Universe.get().getWorld(var0.getWorldUuid());
            if (var3 == null) {
               return;
            }

            var3.execute(() -> {
               if (var2 == var1.revealGen && var1.reveal > var1.fadeFloor) {
                  var var3x = var0.getReference();
                  if (var3x != null && var3x.isValid()) {
                     Player var4 = (Player)var3x.getStore().getComponent(var3x, Player.getComponentType());
                     if (var4 != null) {
                        --var1.reveal;
                        UICommandBuilder var5 = new UICommandBuilder();
                        applyRes(var5, var1.fadeRes, var1.reveal);
                        if (var1.reveal <= var1.fadeFloor && var1.fadeFloor > 0) {
                           GoldMode.set(var5, "#WResRow.Visible", false, var1);
                        } else if (var1.reveal <= 0) {
                           var1.rowShown = false;
                           GoldMode.set(var5, "#WResRow.Visible", false, var1);
                           GoldMode.set(var5, "#GoldRow.Visible", false, var1);
                           GoldMode.set(var5, "#GoldRightContent.Visible", false, var1);
                           var5.setObject("#StatusPanel.Anchor", anchor(var1, true));
                           if (var1.qTop != null) {
                              var5.setObject("#QuestPanel.Anchor", anchor(var1, false));
                           }

                           if (var1.placeOn) {
                              placeAnchor(var5, var1);
                           }
                        }

                        send(var0, var4, var5);
                        if (var1.reveal > var1.fadeFloor) {
                           fade(var0, var1, var2);
                        }

                     }
                  }
               }
            });
         } catch (Throwable var4) {
         }

      }, 70L, TimeUnit.MILLISECONDS);
   }

   static String grey(double var0) {
      int var2 = (int)Math.round((double)255.0F * Math.max((double)0.0F, Math.min((double)1.0F, var0)));
      return String.format("#%02x%02x%02x", var2, var2, var2);
   }

   static void placeRight(UICommandBuilder var0, String var1) {
      Anchor var2 = new Anchor();
      var2.setRight(Value.of(5));
      var2.setWidth(Value.of((int)Math.ceil(Math.min((double)308.0F, NameFont.measure(var1, (double)19.0F)))));
      var2.setHeight(Value.of(26));
      var0.setObject("#WPlaceGlyphs.Anchor", var2);
   }

   static void placeFrame(UICommandBuilder var0, String var1, double var2) {
      NameFont.tint(var0, "#WPlaceGlyphs", "WPN", var1, grey(var2));
   }

   static void placeAnchor(UICommandBuilder var0, St var1) {
      Anchor var2 = new Anchor();
      var2.setLeft(Value.of(0));
      var2.setRight(Value.of(0));
      var2.setTop(Value.of(50 + (rowVisible(var1) ? 30 : 0)));
      var2.setHeight(Value.of(34));
      var0.setObject("#WPlacePanel.Anchor", var2);
   }

   static boolean placeTitle(PlayerRef var0, Player var1, String var2) {
      try {
         if (enabled() && Switches.diamond(var0) && var1.getHudManager().getCustomHud("Aetherhaven.CoreHud") != null && NameFont.supports(var2)) {
            St var3 = state(var0.getUuid());
            int var4 = ++var3.placeGen;
            var3.placeOn = true;
            UICommandBuilder var5 = new UICommandBuilder();
            placeAnchor(var5, var3);
            var5.setObject("#StatusPanel.Anchor", anchor(var3, true));
            if (var3.qTop != null) {
               var5.setObject("#QuestPanel.Anchor", anchor(var3, false));
            }

            NameFont.show(var5, "#WPlaceGlyphs", "WPN", var2.trim(), (double)19.0F, (double)308.0F, 26, 0, grey((double)1.0F));
            placeRight(var5, var2.trim());
            placeFrame(var5, var2.trim(), (double)0.0F);
            var5.set("#WPlacePanel.Visible", true);
            send(var0, var1, var5);
            placeStep(var0, var3, var4, 0, var2.trim());
            return true;
         } else {
            return false;
         }
      } catch (Throwable var6) {
         st_off(var0);
         return false;
      }
   }

   private static void st_off(PlayerRef var0) {
      try {
         state(var0.getUuid()).placeOn = false;
      } catch (Throwable var2) {
      }

   }

   private static void placeStep(PlayerRef var0, St var1, int var2, int var3, String var4) {
      ModScheduler.schedule(() -> {
         try {
            World var5 = Universe.get().getWorld(var0.getWorldUuid());
            if (var5 == null) {
               return;
            }

            var5.execute(() -> {
               if (var2 == var1.placeGen) {
                  var var5x = var0.getReference();
                  if (var5x != null && var5x.isValid()) {
                     Player var6 = (Player)var5x.getStore().getComponent(var5x, Player.getComponentType());
                     if (var6 != null) {
                        UICommandBuilder var7 = new UICommandBuilder();
                        placeFrame(var7, var4, PLACE_ALPHA[var3]);
                        if (var3 == PLACE_ALPHA.length - 1) {
                           var1.placeOn = false;
                           var7.set("#WPlacePanel.Visible", false);
                           var7.setObject("#StatusPanel.Anchor", anchor(var1, true));
                           if (var1.qTop != null) {
                              var7.setObject("#QuestPanel.Anchor", anchor(var1, false));
                           }
                        }

                        send(var0, var6, var7);
                        if (var3 + 1 < PLACE_ALPHA.length) {
                           placeStep(var0, var1, var2, var3 + 1, var4);
                        }

                     }
                  }
               }
            });
         } catch (Throwable var6) {
         }

      }, PLACE_DELAY_MS[var3], TimeUnit.MILLISECONDS);
   }

   static final class St {
      volatile boolean wantGold = true;
      volatile boolean coins;
      volatile int[] res;
      volatile int tod = -1;
      int sentTod = -1;
      volatile int reveal;
      volatile int revealGen;
      volatile int placeGen;
      volatile int fadeFloor;
      volatile int[] fadeRes;
      volatile boolean placeOn;
      volatile boolean rowShown;
      Integer sTop;
      Integer sRight;
      Integer sLeft;
      Integer sBottom;
      Integer qTop;
      Integer qRight;
      Integer qLeft;
      Integer qBottom;
      Integer qW;
      Integer qH;
      String clockText = "";
      String dateText = "";
      final String[] qTitle = new String[3];
      final String[] qObj = new String[3];
      final boolean[] qShown = new boolean[3];
      final int[][] qDots = new int[3][];
      volatile int season = -1;
      long slideStart;
      volatile int slideGen;
   }
}
