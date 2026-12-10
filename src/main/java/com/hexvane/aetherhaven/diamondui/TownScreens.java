package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.guide.GuideMarkdownUiAppender;
import com.hexvane.aetherhaven.plugin.AetherhavenFeatures;
import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hexvane.aetherhaven.townsfolk.TownsfolkWorkType;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommand;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommandType;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class TownScreens {
   static final String ICON_DIR = "UI/Custom/Aetherhaven/AetherWalk/";
   static final String[] JOURNAL_FILES = new String[]{"TownWorkforce", "TownWorkHeader", "TownWorkRow", "TownWorkCell", "TownBills", "TownBillRow", "GuideMdHeading", "GuideMdParagraph", "GuideMdBullet", "GuideMdBulletNested", "GuideScheduleLegendRow", "GuideScheduleDayRow", "GuideTopicRow", "TouristManifestRow", "TownPortalColorPresetSwatch", "VillagerGiftHistoryTierBlock", "QuestJournalObjectiveRow", "TownJournalPlotRow"};
   private static final String[][] ACCENTS = new String[][]{{"#8EC48773", "Spring"}, {"#E8C86873", "Summer"}, {"#E0905073", "Autumn"}, {"#8AB0D073", "Winter"}};
   private static final String[][] COLOURS = new String[][]{{"Spring", "#8fd694"}, {"Summer", "#ffb454"}, {"Autumn", "#e2704a"}, {"Winter", "#9fd3f2"}};
   private static final Pattern CHARTER_ICON = Pattern.compile("Aetherhaven_Charter_Icon_([A-Za-z]+)\\.png");
   private static final Pattern SCHEDULE_SEGMENT = Pattern.compile("#S\\d+\\.Background$");
   private static final String[][] GUIDE_COLOURS = new String[][]{{"#3a4558", "#3a3326"}, {"#3d4f6a", "#4a5c70"}, {"#4a6b42", "#4a6b42"}, {"#4a6d62", "#4a6d62"}, {"#5c4a72", "#6a5278"}, {"#6b5a42", "#6b5a42"}, {"#7a5c3a", "#8a6a34"}};
   private static final Pattern TODAY_CELL = Pattern.compile("\\[(\\d+)\\]\\[(\\d+)\\] #TodayHighlight\\.Visible$");
   private static final Pattern TIER = Pattern.compile("Tier:\\s*(\\d+)");
   private static final Pattern CHUNKS = Pattern.compile("Claimed chunks:\\s*(\\d+)");
   private static final Pattern SPOT = Pattern.compile("Charter at\\s*(-?\\d+),\\s*(-?\\d+),\\s*(-?\\d+)");
   private static final Pattern TIER_LABEL = Pattern.compile("(Label \\{[^}]*?Text: \"[^\"]*)\\s\\|\\s([^\"]*)\\s\\|\\s([^\"]*\"[^}]*?)Style: \\(FontSize: 14, TextColor: #e8c984\\);");
   private static final Pattern CELL_SET = Pattern.compile("^(.*#Cells\\[(\\d+)\\]) #(Priority\\.Text|Skill\\.Style\\.TextColor)$");
   private static final String[] PIPS = new String[]{"P0", "P1", "P2", "P3", "P4", "PX"};
   private static final Pattern BILL_DUE = Pattern.compile("^.*#BillsRows\\[\\d+\\] #Due\\.TextSpans$");
   static final String RESIDENT_ROW = "Aetherhaven/TownJournalVillagerRow.ui";
   static final String RESIDENT_ROW_WALK = "Aetherhaven/TownJournalResidentRow_Walk.ui";
   static final int WORK_ROWS_SHOWN = 4;
   private static final Map<String, Boolean> IMAGES = new ConcurrentHashMap<>();

   static String guideColour(String var0) {
      if (var0 == null) {
         return null;
      } else {
         String var1 = var0;

         for(String[] var5 : GUIDE_COLOURS) {
            var1 = var1.replace(var5[0], var5[1]).replace(var5[0].toUpperCase(), var5[1]);
         }

         return var1;
      }
   }

   private TownScreens() {
   }

   static String seasonOf(CustomUICommand[] var0) {
      if (var0 == null) {
         return null;
      } else {
         for(CustomUICommand var4 : var0) {
            if (var4 != null && var4.selector != null && var4.data != null && var4.selector.equals("#SeasonAccent.Background")) {
               String var5 = var4.data.toUpperCase(Locale.ROOT);

               for(String[] var9 : ACCENTS) {
                  if (var5.contains(var9[0])) {
                     return var9[1];
                  }
               }
            }
         }

         return null;
      }
   }

   static String seasonColour(String var0) {
      for(String[] var4 : COLOURS) {
         if (var4[0].equals(var0)) {
            return var4[1];
         }
      }

      return "#d6b46a";
   }

   static String seasonIcon(String var0) {
      return "UI/Custom/Aetherhaven/AetherWalk/Ico" + (var0 == null ? "Spring" : var0) + ".png";
   }

   static CustomUICommand[] calendar(CustomUICommand[] var0) {
      String var1 = seasonOf(var0);
      String var2 = seasonColour(var1);
      ArrayList<CustomUICommand> var3 = new ArrayList<>();

      for(CustomUICommand var7 : var0) {
         if (var7 != null) {
            String var8 = var7.selector;
            if (var7.type == CustomUICommandType.Set && var8 != null) {
               if (var8.contains("#Flourish") && !var8.endsWith(".Visible") || var8.endsWith(" #CellFrame.Background") || var8.endsWith(" #CellBackground.Background") || var8.endsWith(" #TodayHighlight.Background") || var8.endsWith(" #DayNumber.Style.TextColor")) {
                  continue;
               }

               if (var8.equals("#SeasonAccent.Background")) {
                  var7.data = ManagementStyle.quote(var2 + "99");
               } else if (var8.equals("#SeasonHeader.Style.TextColor")) {
                  var7.data = ManagementStyle.quote(var2);
               } else if (var8.equals("#CalendarTitleText.Style.TextColor")) {
                  var7.data = ManagementStyle.quote("#b89b55");
               } else if (var8.endsWith(" #Portrait.AssetPath") && var7.data != null && var7.data.contains("gift-box")) {
                  var7.data = ManagementStyle.quote(seasonIcon(var1));
               }
            }

            var3.add(var7);
         }
      }

      int var9 = todayOf(var0);
      if (var9 > 0) {
         var3.add(new CustomUICommand(CustomUICommandType.Set, "#CalendarDayLine.Text", ManagementStyle.quote("Day " + var9 + " of 28"), (String)null));

         for(int var10 = 1; var10 <= Math.min(var9, 28); ++var10) {
            var3.add(new CustomUICommand(CustomUICommandType.Set, "#CalendarTick" + var10 + ".Background", ManagementStyle.quote(var10 == var9 ? "#f3e5c5" : var2), (String)null));
         }
      }

      return (CustomUICommand[])var3.toArray(new CustomUICommand[0]);
   }

   static int todayOf(CustomUICommand[] var0) {
      if (var0 == null) {
         return 0;
      } else {
         for(CustomUICommand var4 : var0) {
            if (var4 != null && var4.selector != null && var4.data != null && var4.data.contains("true")) {
               Matcher var5 = TODAY_CELL.matcher(var4.selector);
               if (var5.find()) {
                  return Integer.parseInt(var5.group(1)) * 7 + Integer.parseInt(var5.group(2)) + 1;
               }
            }
         }

         return 0;
      }
   }

   static String[] charterFacts(String var0) {
      if (var0 == null) {
         return null;
      } else {
         Matcher var1 = TIER.matcher(var0);
         Matcher var2 = CHUNKS.matcher(var0);
         if (var1.find() && var2.find()) {
            Matcher var3 = SPOT.matcher(var0);
            String var4 = var3.find() ? var3.group(1) + ", " + var3.group(2) + ", " + var3.group(3) : "";
            return new String[]{var1.group(1), var2.group(1), var4};
         } else {
            return null;
         }
      }
   }

   static String amendmentsTree(String var0) {
      if (var0 == null) {
         return null;
      } else {
         String var1 = var0.replace("Background: #7bad99;", "Background: #2a241b;");
         Matcher var2 = TIER_LABEL.matcher(var1);
         StringBuilder var3 = new StringBuilder();

         while(var2.find()) {
            String var10002 = var2.group(1);
            var2.appendReplacement(var3, Matcher.quoteReplacement(var10002 + " · " + var2.group(2) + " · " + var2.group(3) + "Style: (FontName: \"Secondary\", FontSize: 11, LetterSpacing: 2.5, TextColor: #beb08c, RenderBold: true, RenderUppercase: true);"));
         }

         var2.appendTail(var3);
         return var3.toString();
      }
   }

   static String charterIcon(String var0) {
      if (var0 == null) {
         return null;
      } else {
         Matcher var1 = CHARTER_ICON.matcher(var0);
         if (!var1.find()) {
            return null;
         } else {
            String var10000;
            switch (var1.group(1)) {
               case "Pickaxe" -> var10000 = "UI/Custom/Aetherhaven/AetherWalk/PfIco_pickaxe.png";
               case "Axe" -> var10000 = "UI/Custom/Aetherhaven/AetherWalk/PfIco_woodworking.png";
               case "Farmer" -> var10000 = "UI/Custom/Aetherhaven/AetherWalk/PfIco_farming.png";
               case "Bull" -> var10000 = "UI/Custom/Aetherhaven/AetherWalk/PfIco_bull.png";
               case "Blacksmith" -> var10000 = "UI/Custom/Aetherhaven/AetherWalk/PfIco_forge.png";
               case "MultipleUsers" -> var10000 = "UI/Custom/Aetherhaven/AetherWalk/PfIco_group.png";
               case "Emotions" -> var10000 = "UI/Custom/Aetherhaven/AetherWalk/PfIco_vitality.png";
               default -> var10000 = null;
            }

            return var10000;
         }
      }
   }

   static boolean isJournalFragment(String var0) {
      if (var0 == null) {
         return false;
      } else {
         String var1 = var0.trim();

         for(String var5 : JOURNAL_FILES) {
            if (var1.equals("Aetherhaven/" + var5 + ".ui")) {
               return true;
            }
         }

         return false;
      }
   }

   static String journalFragmentSwap(String var0) {
      return isJournalFragment(var0) ? var0.trim().substring(0, var0.trim().length() - 3) + "_Walk.ui" : null;
   }

   static List<String> workColumns() {
      ArrayList<String> var0 = new ArrayList<>();

      try {
         boolean var1 = true;

         try {
            var1 = AetherhavenFeatures.isLoaded(AetherhavenPluginIds.COMMERCE);
         } catch (LinkageError | RuntimeException var6) {
         }

         for(TownsfolkWorkType var5 : TownsfolkWorkType.values()) {
            if (var5.availableForNewWork() && (var5 != TownsfolkWorkType.COMMERCE || var1)) {
               var0.add(JobPalette.keyOfWorkType(var5.id));
            }
         }
      } catch (Throwable var7) {
         var0.clear();
      }

      return var0;
   }

   static String pipFor(String var0) {
      if (var0 == null) {
         return "P0";
      } else {
         String var1 = var0.trim();
         if (var1.equals("X")) {
            return "PX";
         } else {
            return !var1.equals("1") && !var1.equals("2") && !var1.equals("3") && !var1.equals("4") ? "P0" : "P" + var1;
         }
      }
   }

   static String skillColour(String var0, String var1) {
      String var2 = var0 == null ? "" : var0.toLowerCase(Locale.ROOT);
      if (var2.startsWith("#778591")) {
         return "#5a5040";
      } else {
         return var2.startsWith("#eccb81") ? JobPalette.colour(var1) : "#96896c";
      }
   }

   static CustomUICommand[] journalFragments(CustomUICommand[] var0) {
      boolean var1 = false;
      List<String> var2 = null;
      HashMap<String, Integer> var3 = new HashMap<>();
      UICommandBuilder var4 = null;
      int var5 = 0;

      for(CustomUICommand var9 : var0) {
         if (var9 != null) {
            if (var9.type == CustomUICommandType.Append && var9.text != null && "Aetherhaven/TownJournalVillagerRow.ui".equals(var9.text.trim()) && var9.selector != null && var9.selector.contains("#TownVillagerRowList")) {
               var9.text = "Aetherhaven/TownJournalResidentRow_Walk.ui";
            } else {
               if (var9.type == CustomUICommandType.Append && var9.text != null && var9.text.trim().equals("Aetherhaven/TownWorkRow.ui")) {
                  ++var5;
               }

               if (var9.type == CustomUICommandType.Set && var9.selector != null && var9.data != null && BILL_DUE.matcher(var9.selector).matches() && var9.data.toLowerCase(Locale.ROOT).contains("overdue")) {
                  if (var4 == null) {
                     var4 = new UICommandBuilder();
                  }

                  String var10001 = var9.selector;
                  var4.set(var10001.substring(0, var9.selector.length() - ".TextSpans".length()) + ".Style.TextColor", "#e2704a");
               }

               if (var9.type == CustomUICommandType.Set && var9.selector != null && var9.data != null && var9.selector.endsWith(" #MdImage.AssetPath")) {
                  if (!guideImageExists(ManagementStyle.text(var9.data, (String)null))) {
                     if (var4 == null) {
                        var4 = new UICommandBuilder();
                     }

                     String var31 = var9.selector;
                     var4.set(var31.substring(0, var9.selector.length() - " #MdImage.AssetPath".length()) + ".Visible", false);
                  }
               } else if (var9.type == CustomUICommandType.Append && var9.text != null) {
                  String var25 = journalFragmentSwap(var9.text);
                  if (var25 != null) {
                     String var26 = var9.text.trim();
                     boolean var27 = var26.equals("Aetherhaven/TownWorkHeader.ui");
                     boolean var28 = var26.equals("Aetherhaven/TownWorkCell.ui");
                     if ((var27 || var28) && var9.selector != null) {
                        if (var2 == null) {
                           var2 = workColumns();
                        }

                        int var29 = (Integer)var3.merge(var9.selector + (var27 ? "|h" : "|c"), 1, Integer::sum) - 1;
                        String var30 = var29 < var2.size() ? (String)var2.get(var29) : null;
                        if (var30 != null) {
                           var25 = "Aetherhaven/" + (var27 ? "TownWorkHeader_" : "TownWorkCell_") + var30 + "_Walk.ui";
                        }
                     }

                     var9.text = var25;
                     var1 = true;
                  }
               } else if (var9.type == CustomUICommandType.Set && var9.selector != null && var9.data != null && SCHEDULE_SEGMENT.matcher(var9.selector).find()) {
                  String var24 = guideColour(var9.data);
                  if (!var24.equals(var9.data)) {
                     var9.data = var24;
                     var1 = true;
                  }
               } else if (var9.type == CustomUICommandType.Set && var9.selector != null && var9.data != null && var9.selector.contains("#WorkColumns[") && var9.selector.endsWith(" #Icon.AssetPath")) {
                  var9.data = ManagementStyle.quote("UI/Custom/Aetherhaven/AetherWalk/NB_Dia.png");
                  var1 = true;
               } else if (var9.type == CustomUICommandType.Set && var9.selector != null && var9.data != null) {
                  Matcher var10 = CELL_SET.matcher(var9.selector);
                  if (var10.matches()) {
                     if (var2 == null) {
                        var2 = workColumns();
                     }

                     int var11 = Integer.parseInt(var10.group(2));
                     String var12 = var11 < var2.size() ? (String)var2.get(var11) : null;
                     if (!var10.group(3).startsWith("Priority")) {
                        var9.data = ManagementStyle.quote(skillColour(ManagementStyle.text(var9.data, (String)null), var12));
                        var1 = true;
                     } else {
                        String var13 = ManagementStyle.text(var9.data, (String)null);
                        String var14 = pipFor(var13);
                        if (var4 == null) {
                           var4 = new UICommandBuilder();
                        }

                        for(String var18 : PIPS) {
                           var4.set(var10.group(1) + " #" + var18 + ".Visible", var18.equals(var14));
                        }

                        if (!var13.matches("[1-4]")) {
                           var9.data = ManagementStyle.quote("");
                        }

                        var1 = true;
                     }
                  }
               }
            }
         }
      }

      if (var5 > 4) {
         if (var4 == null) {
            var4 = new UICommandBuilder();
         }

         var4.set("#WorkMore.Visible", true);
      }

      return var4 == null ? null : var4.getCommands();
   }

   static boolean guideImageExists(String var0) {
      if (var0 != null && !var0.isBlank()) {
         String var1 = var0.trim();

         try {
            if (AetherhavenWalkPlugin.config().dropAetherhavenPictures && TextureDiet.matches(var1)) {
               return false;
            }
         } catch (Throwable var3) {
         }

         return !var1.startsWith("UI/") && !var1.startsWith("Icons/") ? true : (Boolean)IMAGES.computeIfAbsent(var1, (var0x) -> {
            try {
               ClassLoader loader = GuideMarkdownUiAppender.class.getClassLoader();
               return loader == null || loader.getResource("Common/" + var0x) != null;
            } catch (Throwable var2) {
               return true;
            }
         });
      } else {
         return false;
      }
   }
}
