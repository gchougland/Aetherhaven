package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.Packet;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.protocol.packets.interface_.CustomPage;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageEvent;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageEventType;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommand;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommandType;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bson.BsonDocument;

final class ConstructionStyle {
   static final String OLD_UI = "Aetherhaven/PlotConstructionPage.ui";
   static final String NEW_UI = "Aetherhaven/PlotConstructionPage_Walk.ui";
   static final String OLD_CELL = "Aetherhaven/PlotConstructionMaterialCell.ui";
   static final String NEW_CELL = "Aetherhaven/PlotConstructionMaterialCell_Walk.ui";
   static final String OLD_ROW = "Aetherhaven/PlotConstructionMaterialRow.ui";
   static final String NEW_ROW = "Aetherhaven/PlotConstructionMaterialRow_Walk.ui";
   static final String OLD_MEMBER_ROW = "Aetherhaven/TownMemberRow.ui";
   static final String NEW_MEMBER_ROW = "Aetherhaven/TownMemberRow_Walk.ui";
   static final String OLD_ASSIGN_ROW = "Aetherhaven/WorkplaceAssignRoleRow.ui";
   static final String NEW_ASSIGN_ROW = "Aetherhaven/WorkplaceAssignRoleRow_Walk.ui";
   static final String OLD_SLOT_ROW = "Aetherhaven/HouseResidentSlotRow.ui";
   static final String NEW_SLOT_ROW = "Aetherhaven/HouseResidentSlotRow_Walk.ui";
   static final String OLD_ENTRY_ROW = "Aetherhaven/HouseResidentAssignRow.ui";
   static final String NEW_ENTRY_ROW = "Aetherhaven/HouseResidentAssignRow_Walk.ui";
   static final String PAGE_KEY = ".PlotConstructionPage";
   static final String TITLE = "#ShellTitleText.TextSpans";
   static final String NAME = "#BuildingTitle.TextSpans";
   static final String PROGRESS = "#MaterialsProgress.TextSpans";
   static final String PROGRESS_VISIBLE = "#MaterialsProgress.Visible";
   static final String MATERIALS_GRID = "#MaterialsScroll #MaterialsGrid";
   private static final Map<UUID, Fit> FITS = new ConcurrentHashMap<>();
   static final int TITLE_WIDTH = 460;
   static final int NAME_WIDTH = 520;
   static final int SEGS = 24;
   static final int TRACK_WIDTH = 252;
   static final int ROW_H = 100;
   private static final Map<UUID, Boolean> OURS = new ConcurrentHashMap<>();
   private static final Map<String, String> COLORS = Map.of("#3d913f", "#8fd18f", "#962f2f", "#e8a0a0");
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   private static volatile boolean started;
   private static volatile boolean warned;
   private static final Map<UUID, Boolean> BUILD_OFF = new ConcurrentHashMap<>();
   static final String SOUND_BUILD = "AetherWalk_Build";
   static final int FULL_CONTENT = 540;
   static final int MIN_CONTENT = 250;
   static final int CONTENT_NUDGE = 16;
   private static final String[] HEAVY = new String[]{"PlayerShopNpcBuyRow", "TouristManifestRow", "GuardManifestRow", "WorkplaceAssignSection", "PerkTreeTabStrip", "ProductionUpgradeTreeSlot", "HouseResidentRow", "VillagerRow"};
   static final int CELL_W = 72;
   static final int CELL_GAP = 6;
   static final int COUNT_FONT = 13;
   static final int PER_ROW = 6;
   static final int MIN_FONT = 9;

   private ConstructionStyle() {
   }

   static synchronized void start() {
      if (!started) {
         started = true;

         try {
            PacketAdapters.registerOutbound(ConstructionStyle::onOutbound);
            PacketAdapters.registerInbound(ConstructionStyle::onInbound);
         } catch (Throwable var1) {
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] construction screen style off: " + String.valueOf(var1));
         }

      }
   }

   private static boolean enabled() {
      try {
         return AetherhavenWalkPlugin.config().constructionStyle;
      } catch (Throwable var1) {
         return true;
      }
   }

   static boolean onOutbound(PlayerRef var0, Packet var1) {
      if (var1 instanceof CustomPage var2) {
         if (var2.commands != null && isPage(var2.key, var2.commands)) {
            try {
               if (!enabled() || !Switches.diamond(var0)) {
                  return false;
               }

               CustomUICommand[] var3 = rewrite(var0 == null ? null : var0.getUuid(), var2.commands, var0 == null ? null : var0.getLanguage());
               if (var3 != null && var3.length > 0) {
                  CustomUICommand[] var4 = new CustomUICommand[var2.commands.length + var3.length];
                  System.arraycopy(var2.commands, 0, var4, 0, var2.commands.length);
                  System.arraycopy(var3, 0, var4, var2.commands.length, var3.length);
                  var2.commands = var4;
               }
            } catch (Throwable var5) {
               if (!warned) {
                  warned = true;
                  ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] construction screen style: " + String.valueOf(var5));
               }
            }
         }
      }

      return false;
   }

   static void gone(UUID var0) {
      if (var0 != null) {
         FITS.remove(var0);
         OURS.remove(var0);
         BUILD_OFF.remove(var0);
      }
   }

   static boolean onInbound(PlayerRef var0, Packet var1) {
      try {
         if (var0 != null && var1 instanceof CustomPageEvent var2) {
            if (var2.type == CustomPageEventType.Data && var2.data != null) {
               UUID var3 = var0.getUuid();
               if (!isBuildClick(var2.data) || !(Boolean)OURS.getOrDefault(var3, false) || (Boolean)BUILD_OFF.getOrDefault(var3, false)) {
                  return false;
               }

               if (!AetherhavenWalkPlugin.config().constructionSounds) {
                  return false;
               }

               SoundUtil.playSoundEvent2dToPlayer(var0, "AetherWalk_Build", SoundCategory.UI);
               return false;
            }
         }

         return false;
      } catch (Throwable var4) {
         return false;
      }
   }

   static boolean isBuildClick(String var0) {
      return var0 != null && var0.replace(" ", "").contains("\"Action\":\"Build\"");
   }

   static boolean isPage(String var0, CustomUICommand[] var1) {
      if (var0 != null && var0.endsWith(".PlotConstructionPage")) {
         return true;
      } else {
         if (var1 != null) {
            for(CustomUICommand var5 : var1) {
               if (var5 != null && var5.type == CustomUICommandType.Append && var5.text != null && "Aetherhaven/PlotConstructionPage.ui".equals(var5.text.trim())) {
                  return true;
               }
            }
         }

         return false;
      }
   }

   static CustomUICommand[] rewrite(UUID var0, CustomUICommand[] var1, String var2) {
      boolean var3 = false;

      for(CustomUICommand var7 : var1) {
         if (var7 != null && var7.type == CustomUICommandType.Append && var7.text != null && "Aetherhaven/PlotConstructionPage.ui".equals(var7.text.trim())) {
            var3 = true;
         }
      }

      if (var3 && var0 != null) {
         OURS.put(var0, true);
      }

      if (!var3 && var0 != null && !(Boolean)OURS.getOrDefault(var0, false)) {
         return null;
      } else {
         String var25 = null;
         String var26 = null;
         String var27 = null;
         String var28 = null;
         boolean var8 = false;
         Fit var9 = !var3 && var0 != null ? (Fit)FITS.computeIfAbsent(var0, (var0x) -> new Fit()) : new Fit();
         if (var3 && var0 != null) {
            FITS.put(var0, var9);
         }

         int var10 = 0;
         Boolean var11 = null;
         Boolean var12 = null;
         Boolean var13 = null;
         boolean var14 = var3;
         ArrayList<String> var15 = new ArrayList<>();
         ArrayList<String> var16 = new ArrayList<>();

         for(CustomUICommand var20 : var1) {
            if (var20 != null) {
               if (var20.type == CustomUICommandType.Clear && "#MaterialsScroll #MaterialsGrid".equals(var20.selector)) {
                  var9.rows = 0;
                  var14 = true;
               } else if (var20.type == CustomUICommandType.Append && var20.text != null) {
                  String var36 = var20.text.trim();
                  if ("Aetherhaven/PlotConstructionPage.ui".equals(var36)) {
                     var20.text = "Aetherhaven/PlotConstructionPage_Walk.ui";
                  } else if ("Aetherhaven/PlotConstructionMaterialCell.ui".equals(var36)) {
                     var20.text = "Aetherhaven/PlotConstructionMaterialCell_Walk.ui";
                  } else if ("Aetherhaven/TownMemberRow.ui".equals(var36)) {
                     var20.text = "Aetherhaven/TownMemberRow_Walk.ui";
                  } else if ("Aetherhaven/WorkplaceAssignRoleRow.ui".equals(var36)) {
                     var20.text = "Aetherhaven/WorkplaceAssignRoleRow_Walk.ui";
                  } else if ("Aetherhaven/HouseResidentSlotRow.ui".equals(var36)) {
                     var20.text = "Aetherhaven/HouseResidentSlotRow_Walk.ui";
                  } else if ("Aetherhaven/HouseResidentAssignRow.ui".equals(var36)) {
                     var20.text = "Aetherhaven/HouseResidentAssignRow_Walk.ui";
                  } else if ("Aetherhaven/PlotConstructionMaterialRow.ui".equals(var36)) {
                     var20.text = "Aetherhaven/PlotConstructionMaterialRow_Walk.ui";
                     ++var10;
                     ++var9.rows;
                     var14 = true;
                  }
               } else if (var20.type == CustomUICommandType.Set && var20.selector != null && var20.data != null) {
                  if (var20.selector.endsWith(".Style.TextColor")) {
                     var20.data = recolor(var20.data);
                  } else if (var20.selector.endsWith(" #Count.TextSpans")) {
                     String var21 = var20.selector.substring(0, var20.selector.length() - " #Count.TextSpans".length());
                     String var22 = DialogueWords.plain(var20.data, var2);
                     if (var22 != null && var21.startsWith("#MaterialsScroll #MaterialsGrid")) {
                        var15.add(var21);
                        var16.add(var22);
                     }
                  } else if (var20.selector.equals("#ShellTitleText.TextSpans")) {
                     var25 = DialogueWords.plain(var20.data, var2);
                  } else if (var20.selector.equals("#BuildingTitle.TextSpans")) {
                     var26 = DialogueWords.plain(var20.data, var2);
                  } else if (var20.selector.equals("#TabPlotButton.Disabled")) {
                     var11 = var20.data.contains("true");
                  } else if (var20.selector.equals("#TabPlayersButton.Disabled")) {
                     var12 = var20.data.contains("true");
                  } else if (var20.selector.equals("#ManagementPlotActions.Visible")) {
                     var13 = var20.data.contains("true");
                  } else if (var20.selector.equals("#BuildButton.Disabled") && var0 != null) {
                     BUILD_OFF.put(var0, var20.data.contains("true"));
                  } else if (var20.selector.equals("#MaterialsProgress.TextSpans")) {
                     var27 = var20.data;
                  } else if (var20.selector.equals("#MaterialsProgress.Visible")) {
                     var8 = var20.data.contains("false");
                  }

                  if (var20.selector.equals("#TreasuryLabel.TextSpans")) {
                     var28 = var20.data;
                  } else if (var20.selector.equals("#Description.TextSpans")) {
                     String var35 = DialogueWords.plain(var20.data, var2);
                     var9.descChars = var35 == null ? 0 : var35.length();
                     var14 = true;
                  } else if (var20.selector.equals("#RecordsWindow.Anchor")) {
                     var9.mgmt = true;
                     var14 = true;
                  } else if (var20.selector.endsWith(".Visible") && var20.selector.indexOf(32) < 0) {
                     var9.vis.put(var20.selector.substring(1, var20.selector.length() - ".Visible".length()), var20.data.contains("true"));
                     var14 = true;
                  }
               }
            }
         }

         UICommandBuilder var29 = new UICommandBuilder();
         boolean var30 = false;
         if (var11 != null) {
            var29.set("#TabPlotCur.Visible", var11);
            var30 = true;
         }

         if (var12 != null) {
            var29.set("#TabPlayersCur.Visible", var12);
            var30 = true;
         }

         if (var13 != null) {
            var29.set("#WTearFlow.Visible", var13);
            var30 = true;
         }

         if (var25 != null) {
            titleCommands(var29, var25);
            var30 = true;
         }

         if (var26 != null) {
            nameCommands(var29, var26);
            var30 = true;
         }

         int[] var31 = var27 == null ? null : readProgress(var27);
         if (var31 != null) {
            trackCommands(var29, var31[0], var31[1]);
            var30 = true;
         } else if (var8) {
            var29.set("#WTrack.Visible", false);
            var29.setObject("#WTrackWrap.Anchor", trackRoom(false));
            var30 = true;
         }

         if (var28 != null) {
            long[] var32 = readGold(var28);
            if (var32 != null) {
               goldCommands(var29, var32[0], var32[1]);
               var30 = true;
            }
         }

         if (var10 > 0) {
            var29.setObject("#MaterialsScroll.Anchor", scrollAnchor(var9.rows));
            var30 = true;
         }

         if (!var15.isEmpty()) {
            double var33 = (double)0.0F;

            for(String var23 : var16) {
               var33 = Math.max(var33, countWidth(var23));
            }

            int[] var39 = cellFit(var33, var15.size(), var9.mgmt);

            for(int var41 = 0; var41 < var15.size(); ++var41) {
               Anchor var24 = new Anchor();
               var24.setWidth(Value.of(var39[0]));
               var24.setHeight(Value.of(96));
               var24.setRight(Value.of(6));
               var29.setObject((String)var15.get(var41) + ".Anchor", var24);
               if (var39[1] != 13) {
                  var29.set((String)var15.get(var41) + " #Count.Style.FontSize", (float)var39[1]);
               }
            }

            var30 = true;
         }

         if (var14) {
            int var34 = var9.plotTab() ? plotContentHeight(var9) : 540;
            int var37 = windowHeight(var9.mgmt, var34);
            if (var34 != var9.sentContent || var37 != var9.sentWindow) {
               var9.sentContent = var34;
               var9.sentWindow = var37;
               Anchor var40 = new Anchor();
               var40.setLeft(Value.of(16));
               var40.setHeight(Value.of(var34));
               var29.setObject("#PlotTabContent.Anchor", var40);
               Anchor var42 = new Anchor();
               var42.setWidth(Value.of(var9.mgmt ? 860 : 620));
               var42.setHeight(Value.of(var37));
               var29.setObject("#RecordsWindow.Anchor", var42);
               var30 = true;
            }
         }

         return var30 ? var29.getCommands() : null;
      }
   }

   static int plotContentHeight(Fit var0) {
      for(String var4 : HEAVY) {
         if (var0.on(var4)) {
            return 540;
         }
      }

      int var5 = 66;
      if (var0.on("Description")) {
         var5 += 16 + 20 * Math.max(1, (var0.descChars + 59) / 60);
      }

      if (var0.on("TreasuryRow")) {
         var5 += 58;
      }

      if (var0.on("MaterialsHeader")) {
         var5 += 32;
      }

      if (!Boolean.FALSE.equals(var0.vis.get("MaterialsScroll")) && var0.rows > 0) {
         var5 += Math.min(var0.rows, 3) * 100 + 4;
      }

      if (var0.on("MaterialsProgress")) {
         var5 += 53;
      }

      if (var0.on("DecorationBuildRow")) {
         var5 += 40 + (var0.on("DecorationBuildHint") ? 46 : 0);
      }

      if (var0.on("ManagementPlotActions")) {
         var5 += 57;
      }

      if (var0.on("PlotActionRow")) {
         var5 += 86;
      }

      return Math.max(250, Math.min(540, var5 + 8));
   }

   static int windowHeight(boolean var0, int var1) {
      return var1 + 88 + (var0 ? 70 : 0);
   }

   static long[] readGold(String var0) {
      try {
         BsonDocument var1 = BsonDocument.parse(var0).get("0").asDocument();
         BsonDocument var2 = var1.containsKey("Params") ? var1.get("Params").asDocument() : var1.get("MessageParams").asDocument();
         return new long[]{Long.parseLong(var2.getString("available").getValue().trim()), Long.parseLong(var2.getString("required").getValue().trim())};
      } catch (Throwable var3) {
         return null;
      }
   }

   static void goldCommands(UICommandBuilder var0, long var1, long var3) {
      String var5 = String.format("%,d", var3);
      int var6 = (int)Math.ceil((double)var5.length() * 12.2) + 8;
      Anchor var7 = new Anchor();
      var7.setWidth(Value.of(26 + var6));
      var7.setHeight(Value.of(28));
      var0.setObject("#WGoldRow.Anchor", var7);
      Anchor var8 = new Anchor();
      var8.setWidth(Value.of(var6));
      var8.setHeight(Value.of(28));
      var0.setObject("#WGoldNeed.Anchor", var8);
      var0.set("#WGoldNeed.Text", var5);
      var0.set("#WGoldNeed.Style.TextColor", var1 >= var3 ? "#d6b46a" : "#e5645c");
      var0.set("#WGoldHave.Style.TextColor", var1 >= var3 ? "#beb08c" : "#c98a84");
      Object[] var10003 = new Object[]{var1};
      var0.set("#WGoldHave.Text", "you have " + String.format("%,d", var10003));
      var0.set("#WGoldBox.Visible", true);
      var0.set("#WGoldHave.Visible", true);
      var0.set("#TreasuryLabel.Visible", false);
   }

   static double countWidth(String var0) {
      return var0 == null ? (double)0.0F : DialogueWords.width(var0, 0, var0.length()) * (double)13.0F / (double)17.0F * 1.08 + (double)4.0F;
   }

   static int[] cellFit(double var0, int var2, boolean var3) {
      int var4 = Math.max(1, Math.min(6, var2));
      int var5 = var3 ? 740 : 530;
      int var6 = Math.max(72, var5 / var4 - 6);
      int var7 = Math.max(72, (int)Math.ceil(var0));
      if (var7 <= var6) {
         return new int[]{var7, 13};
      } else {
         int var8 = Math.max(9, (int)Math.floor((double)(13 * var6) / var0));
         return new int[]{var6, var8};
      }
   }

   static Anchor scrollAnchor(int var0) {
      Anchor var1 = new Anchor();
      var1.setHeight(Value.of(Math.min(var0, 3) * 100));
      var1.setBottom(Value.of(4));
      return var1;
   }

   static int[] readProgress(String var0) {
      try {
         BsonDocument var1 = BsonDocument.parse(var0).get("0").asDocument();
         BsonDocument var2 = var1.containsKey("Params") ? var1.get("Params").asDocument() : var1.get("MessageParams").asDocument();
         int var3 = Integer.parseInt(var2.getString("ready").getValue().trim());
         int var4 = Integer.parseInt(var2.getString("total").getValue().trim());
         return var4 <= 0 ? null : new int[]{Math.max(0, Math.min(var3, var4)), var4};
      } catch (Throwable var5) {
         return null;
      }
   }

   static void trackCommands(UICommandBuilder var0, int var1, int var2) {
      int var3 = Math.min(var2, 24);
      int var4 = var1 >= var2 ? var3 : (int)Math.floor((double)var1 * (double)var3 / (double)var2);
      double var5 = var3 <= 1 ? (double)252.0F : ((double)252.0F - (double)3.0F * (double)(var3 - 1)) / (double)var3;

      for(int var7 = 0; var7 < 24; ++var7) {
         if (var7 < var3) {
            int var8 = (int)Math.round((double)var7 * (var5 + (double)3.0F));
            int var9 = (int)Math.round((double)var7 * (var5 + (double)3.0F) + var5);
            Anchor var10 = new Anchor();
            var10.setLeft(Value.of(var8));
            var10.setTop(Value.of(0));
            var10.setWidth(Value.of(Math.max(1, var9 - var8)));
            var10.setHeight(Value.of(6));
            var0.setObject("#WS" + var7 + ".Anchor", var10);
            var0.setObject("#WL" + var7 + ".Anchor", var10);
         }

         var0.set("#WS" + var7 + ".Visible", var7 < var3);
         var0.set("#WL" + var7 + ".Visible", var7 < var4);
      }

      var0.set("#WTrack.Visible", true);
      var0.setObject("#WTrackWrap.Anchor", trackRoom(true));
   }

   static Anchor trackRoom(boolean var0) {
      Anchor var1 = new Anchor();
      var1.setTop(Value.of(var0 ? 8 : 0));
      var1.setHeight(Value.of(var0 ? 6 : 0));
      return var1;
   }

   static void nameCommands(UICommandBuilder var0, String var1) {
      String var2 = var1.trim();
      if (NameFont.supports(var2)) {
         NameFont.show(var0, "#WNameGlyphs", "WNG", var2, (double)30.0F, (double)520.0F, 40, 0, (String)null);
         var0.set("#WNameGlyphs.Visible", true);
         var0.set("#BuildingTitle.Visible", false);
         slot(var0, Math.ceil(NameFont.layout(var2, (double)30.0F, (double)520.0F).width()));
      } else {
         slot(var0, Math.min((double)520.0F, (double)var2.length() * (double)17.0F + (double)10.0F));
         var0.set("#WNameGlyphs.Visible", false);
         var0.set("#BuildingTitle.Visible", true);
      }

   }

   static void slot(UICommandBuilder var0, double var1) {
      Anchor var3 = new Anchor();
      var3.setWidth(Value.of((int)Math.max((double)40.0F, var1) + 28));
      var3.setHeight(Value.of(40));
      var0.setObject("#WNameSlot.Anchor", var3);
   }

   static void titleCommands(UICommandBuilder var0, String var1) {
      String var2 = var1.trim().toUpperCase(Locale.ROOT);
      if (NameFont.supports(var2)) {
         NameFont.show(var0, "#WTitleGlyphs", "WTG", var2, (double)13.0F, (double)460.0F, 22, 0, "#a8a08a");
         var0.set("#WTitleGlyphs.Visible", true);
         var0.set("#ShellTitleText.Visible", false);
      } else {
         var0.set("#WTitleGlyphs.Visible", false);
         var0.set("#ShellTitleText.Visible", true);
      }

   }

   static String recolor(String var0) {
      String var1 = var0;
      String var2 = var0.toLowerCase(Locale.ROOT);

      for(var var4 : COLORS.entrySet()) {
         int var5 = var2.indexOf((String)var4.getKey());
         if (var5 >= 0) {
            String var10000 = var1.substring(0, var5);
            var1 = var10000 + (String)var4.getValue() + var1.substring(var5 + ((String)var4.getKey()).length());
         }
      }

      return var1;
   }

   static List<String> uiFiles() {
      return List.of("Aetherhaven/PlotConstructionPage_Walk.ui", "Aetherhaven/PlotConstructionMaterialCell_Walk.ui", "Aetherhaven/PlotConstructionMaterialRow_Walk.ui", "Aetherhaven/TownMemberRow_Walk.ui", "Aetherhaven/WorkplaceAssignRoleRow_Walk.ui", "Aetherhaven/HouseResidentSlotRow_Walk.ui", "Aetherhaven/HouseResidentAssignRow_Walk.ui");
   }

   static final class Fit {
      final Map<String, Boolean> vis = new HashMap<>();
      int rows;
      int descChars;
      int sentContent = -1;
      int sentWindow = -1;
      boolean mgmt;

      boolean on(String var1) {
         return Boolean.TRUE.equals(this.vis.get(var1));
      }

      boolean plotTab() {
         return !Boolean.FALSE.equals(this.vis.get("PlotTabContent"));
      }
   }
}
