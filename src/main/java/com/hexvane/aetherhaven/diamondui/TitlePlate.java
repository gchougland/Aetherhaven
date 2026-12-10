package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.Packet;
import com.hypixel.hytale.protocol.packets.interface_.CustomPage;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommand;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommandType;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.PatchStyle;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bson.BsonDocument;
import org.bson.BsonValue;

final class TitlePlate {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   private static final int SLOTS = 40;
   private static final Map<String, Object[][]> PAGES = new HashMap<>();
   private static final Map<UUID, String> PAGE = new ConcurrentHashMap<>();
   private static final Map<String, Object[]> TWO = new HashMap<>();
   private static final Map<UUID, Integer> E_TITLE = new ConcurrentHashMap<>();
   private static final Map<UUID, Integer> E_SUB = new ConcurrentHashMap<>();
   private static final Map<Integer, Double> ADV = new HashMap<>();
   private static final Set<String> SMALL = Set.of("a", "an", "the", "of", "to", "in", "on", "for", "and", "or", "with", "at", "by", "from", "into");
   private static volatile boolean started;
   private static boolean warned;

   private TitlePlate() {
   }

   private static void page(String var0, String var1, int var2) {
      PAGES.put("Aetherhaven/" + var0, new Object[][]{{var1, var2}});
   }

   static synchronized void start() {
      if (!started) {
         started = true;
         Thread var0 = new Thread(() -> {
            try {
               Thread.sleep(10000L);
               PacketAdapters.registerOutbound(TitlePlate::onOutbound);
            } catch (Throwable var1) {
               ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] title plates off: " + String.valueOf(var1));
            }

         }, "Aetherfolk-TitlePlate");
         var0.setDaemon(true);
         var0.start();
      }

   }

   static boolean onOutbound(PlayerRef var0, Packet var1) {
      try {
         if (var1 instanceof CustomPage var2) {
            if (var2.commands != null && var0 != null) {
               UUID var3 = var0.getUuid();

               for(CustomUICommand var7 : var2.commands) {
                  if (var7 != null && var7.type == CustomUICommandType.Append && (var7.selector == null || var7.selector.isEmpty()) && var7.text != null) {
                     PAGE.put(var3, var7.text.trim());
                     E_TITLE.remove(var3);
                     E_SUB.remove(var3);
                  }
               }

               String var19 = (String)PAGE.get(var3);
               Object[][] var20 = PAGES.get(var19);
               Object[] var21 = TWO.get(var19);
               if (var20 == null && var21 == null) {
                  return false;
               }

               UICommandBuilder var22 = null;

               for(Object[] var11 : var20 == null ? new Object[0][] : var20) {
                  String var12 = (String)var11[0];
                  String var13 = null;

                  for(CustomUICommand var17 : var2.commands) {
                     if (var17 != null && var17.type == CustomUICommandType.Set && var17.selector != null && var17.data != null && (var17.selector.equals("#" + var12 + ".TextSpans") || var17.selector.equals("#" + var12 + ".Text"))) {
                        var13 = var17.data;
                     }
                  }

                  if (var13 != null) {
                     String var34 = text(var13, var0.getLanguage());
                     if (var34 != null && !var34.isBlank()) {
                        if (var22 == null) {
                           var22 = new UICommandBuilder();
                        }

                        draw(var22, "#AfT" + var12, titleCase(var34), (Integer)var11[1]);
                     }
                  }
               }

               if (var21 != null) {
                  boolean var23 = false;
                  if (var19.endsWith("PlotConstructionPage_Walk.ui")) {
                     String var25 = last(var2.commands, "ShellTitleText");
                     String var28 = var25 == null ? null : text(var25, var0.getLanguage());
                     if (var28 != null && !var28.isBlank()) {
                        if (var22 == null) {
                           var22 = new UICommandBuilder();
                        }

                        E_TITLE.put(var3, drawSmallTitle(var22, "#AfTShellTitleText", titleCase(var28)) + 110);
                        var23 = true;
                     }
                  }

                  String var26 = last(var2.commands, (String)var21[0]);
                  String var29 = var26 == null ? null : text(var26, var0.getLanguage());
                  if (var29 != null) {
                     if (var22 == null) {
                        var22 = new UICommandBuilder();
                     }

                     if (var19.endsWith("PlotConstructionPage_Walk.ui")) {
                        var22.set("#AfESub.Text", var29.trim());
                     }

                     E_SUB.put(var3, capsWidth(var29.trim()) + 170);
                     var23 = true;
                  }

                  if (var23) {
                     int var30 = (Integer)var21[2];
                     int var31 = Math.max((Integer)var21[1], Math.max((Integer)E_TITLE.getOrDefault(var3, 0), (Integer)E_SUB.getOrDefault(var3, 0)));
                     var31 = Math.min(var31, var30 - 80 - 28);
                     int var33 = Math.min(150, (var30 - 80 - var31 - 28 - 4) / 2);
                     if (var33 < 30) {
                        var33 = 0;
                     }

                     var22.setObject("#AfECl.Anchor", anchor((Integer)null, (Integer)null, var31 + 28, 64));
                     var22.setObject("#AfERL.Anchor", anchor((Integer)null, (Integer)null, var33, 64));
                     var22.setObject("#AfERR.Anchor", anchor((Integer)null, (Integer)null, var33, 64));
                  }
               }

               if (var22 != null) {
                  CustomUICommand[] var24 = var22.getCommands();
                  CustomUICommand[] var27 = new CustomUICommand[var2.commands.length + var24.length];
                  System.arraycopy(var2.commands, 0, var27, 0, var2.commands.length);
                  System.arraycopy(var24, 0, var27, var2.commands.length, var24.length);
                  var2.commands = var27;
               }

               return false;
            }
         }

         return false;
      } catch (Throwable var18) {
         if (!warned) {
            warned = true;
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] title plate: " + String.valueOf(var18));
         }
      }

      return false;
   }

   private static String last(CustomUICommand[] var0, String var1) {
      String var2 = null;

      for(CustomUICommand var6 : var0) {
         if (var6 != null && var6.type == CustomUICommandType.Set && var6.selector != null && var6.data != null && (var6.selector.equals("#" + var1 + ".TextSpans") || var6.selector.equals("#" + var1 + ".Text"))) {
            var2 = var6.data;
         }
      }

      return var2;
   }

   static int drawSmallTitle(UICommandBuilder var0, String var1, String var2) {
      load();
      var var3 = layout(var2, (double)17.0F);
      int var4 = 0;
      int var5 = 0;
      if (var3 != null && !var3.isEmpty() && var3.size() <= 40) {
         var5 = width(var3);

         for(int[] var7 : var3) {
            String var8 = var1 + "g" + var4;
            var0.setObject(var8 + ".Anchor", anchor(var7[1], 0, var7[2], 17));
            var0.setObject(var8 + ".Background", new PatchStyle(Value.of(String.format("Aetherhaven/AetherWalk/NameGlyph_%04x.png", var7[0]))));
            var0.set(var8 + ".Visible", true);
            ++var4;
         }
      }

      var0.setObject(var1 + "G.Anchor", anchor((Integer)null, (Integer)null, Math.max(1, var5), 17));

      while(var4 < 40) {
         var0.set(var1 + "g" + var4 + ".Visible", false);
         ++var4;
      }

      return var5;
   }

   static int capsWidth(String var0) {
      int var1 = 0;

      for(int var2 = 0; var2 < var0.length(); ++var2) {
         var1 += var0.charAt(var2) == ' ' ? 8 : 13;
      }

      return var1;
   }

   private static String text(String var0, String var1) {
      try {
         BsonValue var2 = BsonDocument.parse(var0).get("0");
         if (var2 != null && var2.isString()) {
            return var2.asString().getValue();
         }
      } catch (Throwable var3) {
      }

      return DialogueWords.plain(var0, var1);
   }

   static String titleCase(String var0) {
      var0 = var0.trim();
      boolean var1 = var0.toUpperCase(Locale.ROOT).equals(var0);
      String[] var2 = var0.split(" ", -1);
      StringBuilder var3 = new StringBuilder();

      for(int var4 = 0; var4 < var2.length; ++var4) {
         String var5 = var2[var4];
         if (var1 || var5.length() >= 4 && var5.toUpperCase(Locale.ROOT).equals(var5)) {
            var5 = var5.toLowerCase(Locale.ROOT);
         }

         if (var4 > 0) {
            var3.append(' ');
         }

         if (var4 > 0 && SMALL.contains(var5.toLowerCase(Locale.ROOT))) {
            var3.append(var5.toLowerCase(Locale.ROOT));
         } else {
            String[] var6 = var5.split("-", -1);

            for(int var7 = 0; var7 < var6.length; ++var7) {
               if (var7 > 0) {
                  var3.append('-');
               }

               String var8 = var6[var7];
               var3.append(var8.isEmpty() ? var8 : var8.substring(0, 1).toUpperCase(Locale.ROOT) + var8.substring(1));
            }
         }
      }

      return var3.toString();
   }

   private static synchronized void load() {
      if (ADV.isEmpty()) {
         try {
            InputStream var0 = TitlePlate.class.getResourceAsStream("/aetherwalk_name_font.properties");

            try {
               Properties var1 = new Properties();
               if (var0 != null) {
                  var1.load(var0);
               }

               for(String var3 : var1.stringPropertyNames()) {
                  if (var3.startsWith("adv.")) {
                     ADV.put(Integer.parseInt(var3.substring(4), 16), Double.parseDouble(var1.getProperty(var3).trim()));
                  }
               }
            } catch (Throwable var5) {
               if (var0 != null) {
                  try {
                     var0.close();
                  } catch (Throwable var4) {
                     var5.addSuppressed(var4);
                  }
               }

               throw var5;
            }

            if (var0 != null) {
               var0.close();
            }
         } catch (Throwable var6) {
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] title plate font: " + String.valueOf(var6));
         }

         ADV.put(63, 9.24);
         ADV.put(124, 5.14);
         ADV.put(44, 4.62);
         ADV.put(33, 5.38);
         ADV.put(38, 16.14);
         ADV.put(40, 8.46);
         ADV.put(41, 8.46);
         ADV.put(47, 8.52);
      }
   }

   private static List<int[]> layout(String var0, double var1) {
      double var3 = var1 / (double)19.0F;
      double var5 = (double)0.0F;
      ArrayList<int[]> var7 = new ArrayList<>();

      for(int var8 = 0; var8 < var0.length(); ++var8) {
         char var9 = var0.charAt(var8);
         Double var10 = (Double)ADV.get(Integer.valueOf(var9));
         if (var10 == null) {
            return null;
         }

         if (var8 > 0) {
            var5 += (double)4.75F;
         }

         if (var9 != ' ') {
            var7.add(new int[]{var9, (int)Math.round(var5 * 0.785 * var3), Math.max(1, (int)Math.round((var10 + (double)4.0F) * 0.76 * var3))});
         }

         var5 += var10;
      }

      return var7;
   }

   private static int width(List<int[]> var0) {
      int var1 = 0;

      for(int[] var3 : var0) {
         var1 = Math.max(var1, var3[1] + var3[2]);
      }

      return var1;
   }

   static void draw(UICommandBuilder var0, String var1, String var2, int var3) {
      load();
      int var4 = var3 - 48;
      double var5 = (double)19.0F;
      int var7 = 45;
      var var8 = layout(var2, var5);
      boolean var10 = var8 != null && !var8.isEmpty() && var8.size() <= 40;
      int var9;
      if (var10) {
         int var11;
         for(var11 = width(var8); var11 + 2 * var7 + 28 > var4 && var7 > 28; --var7) {
         }

         for(var9 = var11 + 2 * var7; var9 + 28 > var4 && var5 > (double)14.0F; var9 = var11 + 2 * var7) {
            var5 -= (double)0.5F;
            var8 = layout(var2, var5);
            var11 = width(var8);
         }
      } else {
         var9 = Math.min(var4 - 28, var2.length() * 10 + 90);
      }

      int var19 = Math.min(150, (var3 - 80 - var9 - 32) / 2);
      if (var19 < 30) {
         var19 = 0;
      }

      var0.setObject(var1 + "RL.Anchor", anchor((Integer)null, (Integer)null, var19, 34));
      var0.setObject(var1 + "RR.Anchor", anchor((Integer)null, (Integer)null, var19, 34));
      var0.setObject(var1 + "Cl.Anchor", anchor((Integer)null, (Integer)null, var9 + 28, 34));
      var0.setObject(var1 + "Pl.Anchor", anchor(14, 0, var9, 34));
      var0.setObject(var1 + "DR.Anchor", anchor(2 + var9, 5, 24, 24));
      int var12 = 0;
      if (var10) {
         int var13 = 8 + (int)Math.round(((double)19.0F - var5) / (double)2.0F);
         int var14 = (int)Math.round(var5);

         for(int[] var16 : var8) {
            String var17 = var1 + "g" + var12;
            var0.setObject(var17 + ".Anchor", anchor(14 + var7 + var16[1], var13, var16[2], var14));
            var0.setObject(var17 + ".Background", new PatchStyle(Value.of(String.format("Aetherhaven/AetherWalk/NameGlyph_%04x.png", var16[0]))));
            var0.set(var17 + ".Visible", true);
            ++var12;
         }

         var0.set(var1 + "Fb.Visible", false);
      } else {
         var0.setObject(var1 + "Fb.Anchor", anchor(14, 0, var9, 34));
         var0.set(var1 + "Fb.Text", var2);
         var0.set(var1 + "Fb.Visible", true);
      }

      while(var12 < 40) {
         var0.set(var1 + "g" + var12 + ".Visible", false);
         ++var12;
      }

   }

   private static Anchor anchor(Integer var0, Integer var1, int var2, int var3) {
      Anchor var4 = new Anchor();
      if (var0 != null) {
         var4.setLeft(Value.of(var0));
      }

      if (var1 != null) {
         var4.setTop(Value.of(var1));
      }

      var4.setWidth(Value.of(var2));
      var4.setHeight(Value.of(var3));
      return var4;
   }

   static {
      page("BuildingProjectsPage_Walk.ui", "TitleText", 1000);
      page("CharterTownPage_Walk.ui", "CharterModalTitle", 440);
      page("DifficultyPage_Walk.ui", "DifficultyTitleText", 760);
      page("FarmerFieldPage_Walk.ui", "TitleText", 1016);
      page("FestivalGiftWindow_Walk.ui", "FestivalRewardTitleText", 440);
      page("FoodSitePage_Walk.ui", "FoodTitle", 820);
      page("GeodeOpen_Walk.ui", "GeodeOpenTitleText", 620);
      page("GrowerSitePage_Walk.ui", "GrowerTitle", 940);
      page("HandMirror_Walk.ui", "MirrorTitle", 1040);
      page("IntroQuestPromptPage_Walk.ui", "IntroPromptTitle", 520);
      page("PlotCreatorWizardPage_Walk.ui", "PlotCreatorTitleText", 560);
      page("ProductionStorageUnlocks_Walk.ui", "ProductionUnlocksTitleText", 720);
      page("QuestBoardPage_Diamond.ui", "QuestBoardTitleText", 1176);
      page("RancherAnimalShopPage_Walk.ui", "ScreenTitle", 1080);
      page("SpiritGardenPage_Walk.ui", "TitleText", 920);
      page("WallPlacementPage_Walk.ui", "WallPlacementTitle", 480);
      page("WarehousePage_Walk.ui", "TitleText", 1120);
      page("WorkplaceOrdersPage_Walk.ui", "TitleText", 1120);
      TWO.put("Aetherhaven/QuestJournal_Walk.ui", new Object[]{"PageTitle", 240, 1380});
      TWO.put("Aetherhaven/BackpackPage_Walk.ui", new Object[]{"BagName", 300, 1200});
      TWO.put("Aetherhaven/CharterAmendments_Walk.ui", new Object[]{"AfTownName", 337, 1160});
      TWO.put("Aetherhaven/WorkplaceUpgradesPage_Walk.ui", new Object[]{"AfUpName", 312, 1260});
      TWO.put("Aetherhaven/PlotConstructionPage_Walk.ui", new Object[]{"BuildingTitle", 306, 620});
   }
}
