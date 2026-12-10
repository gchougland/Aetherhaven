package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.Packet;
import com.hypixel.hytale.protocol.packets.interface_.CustomHud;
import com.hypixel.hytale.protocol.packets.interface_.CustomPage;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommand;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommandType;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.CustomUIPage;
import com.hypixel.hytale.server.core.entity.entities.player.pages.PageManager;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.DoubleFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class FestivalScreens {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   static final String PREFIX = "Aetherhaven/";
   static final String[][] HUDS = new String[][]{{"AetherhavenTreeClimbRace", "TreeClimbRaceHud"}, {"AetherhavenHallowsEveMaze", "HallowsEveMazeHud"}, {"AetherhavenSnowballFight", "SnowballFightHud"}, {"AetherhavenRaidHealthBar", "RaidHealthBarHud"}, {"AetherhavenFestivalActivityRoster", "FestivalActivityRosterPanel"}, {"AetherhavenWorkplaceTool", "WorkplaceToolHud"}, {"AetherhavenMineNodeEditor", "PlacedMineEditorHud"}, {"aetherhaven-community-download", "CommunityDownloadHud"}, {"AetherhavenRtsGuardRoster", "RtsGuardRosterPanel"}, {"AetherhavenRtsCommand", "RtsCommandStatusHud"}, {"AetherhavenRtsBoxSelect", "RtsBoxSelectOverlay"}, {"AetherhavenPlotCreator", "PlotCreatorStatusHud"}, {"AetherhavenPlotCreatorProgress", "PlotCreatorProgressHud"}, {"AetherhavenPlotCreatorChecklist", "PlotCreatorChecklistHud"}, {"AetherhavenPathTool", "PathToolStatusHud"}, {"AetherhavenPatrolWand", "PatrolWandStatusHud"}, {"AetherhavenPoiTool", "PoiToolLegendHud"}, {"AetherhavenShopSpot", "ShopSpotStatusHud"}, {"AetherhavenHorseTrack", "HorseTrackHud"}};
   static final String[] HUD_ROWS = new String[]{"ToolHudHotkeyRow", "ToolHudModifierHotkeyRow", "ToolHudInfoRow", "RtsGuardPortraitCell", "PathToolHudInfoRow", "PlotCreatorProgressNode", "PlotCreatorChecklistRow"};
   static final String ROSTER_ROW = "FestivalActivityRosterRow";
   static final String ROSTER_HUD = "AetherhavenFestivalActivityRoster";
   private static final String[][] ROSTER_COLOURS = new String[][]{{"#f0e6d2", "#f3e5c5"}, {"#8a8072", "#6d6658"}, {"#c8d4a8", "#8fd18f"}, {"#7a7266", "#6d6658"}};
   static final String DOT = "#RosterRowDot.Background";
   static final String[] PLACE_COLOURS = new String[]{"#f3d58a", "#d8dee6", "#d9966a"};
   private static final Pattern RANK_ROW = Pattern.compile("^(.* #LeaderboardRows\\[\\d+\\]) #RankLabel\\.TextSpans$");
   private static final Pattern DIGITS = Pattern.compile("(\\d+)");
   private static volatile boolean started;
   private static volatile boolean warned;
   static final String PROGRESS_HUD = "AetherhavenPlotCreatorProgress";
   private static final Pattern PROGRESS_NODE = Pattern.compile("^(#ProgressNodes\\[(\\d+)\\]) #(\\w+)\\.(\\w+)$");
   static final String WORKPLACE_HUD = "AetherhavenWorkplaceTool";
   static final String[][] MODE_TABS = new String[][]{{"AetherhavenWorkplaceTool", "#BuildingStaffModeTabs.SelectedTab", "BUILD", "CREATE", "SELECT", "RESIZE", "MINESHAFT"}, {"AetherhavenPathTool", "#PathToolModeTabs.SelectedTab", "Move", "Rotate", "Place", "Remove", "Restyle", "ReplaceFilter", "StyleDesigner"}, {"AetherhavenPatrolWand", "#PatrolWandModeTabs.SelectedTab", "Build", "Assign", "Remove"}};
   private static final String[][] EYEBROWS = new String[][]{{"AetherhavenWorkplaceTool", "#ToolEyebrow.Text", "Workplace tool"}, {"AetherhavenPathTool", "#PathToolHudTitleText.Text", "Path tool"}, {"AetherhavenPatrolWand", "#PatrolWandHudTitleText.Text", "Patrol wand"}};
   private static final String[][] TOOL_SWAPS = new String[][]{{"#9aa4b0", "#96896c"}, {"#b8e0c0", "#8fd18f"}, {"#f4e8c8", "#f3e5c5"}, {"#a8d4b0", "#8fd18f"}, {"#dce4ec", "#e6dcc0"}, {"UI/Custom/NodeEmpty.png", "UI/Custom/Aetherhaven/AetherWalk/ShopDiamond.png"}, {"UI/Custom/NodeFull.png", "UI/Custom/Aetherhaven/AetherWalk/CB_On.png"}};
   private static final double MARK_SCALE = 0.9285714285714286;
   static final long STAR_STEP = 100L;
   private static final Map<UUID, Watch> WATCHED = new ConcurrentHashMap<>();

   private FestivalScreens() {
   }

   static synchronized void start() {
      if (!started) {
         started = true;

         try {
            PacketAdapters.registerOutbound(FestivalScreens::onOutbound);
            HytaleServer.get().getTaskScheduler().scheduleAtFixedRate(FestivalScreens::tick, 1000L, 100L, TimeUnit.MILLISECONDS);
         } catch (Throwable var1) {
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] festival screens off: " + String.valueOf(var1));
         }

      }
   }

   private static boolean enabled(PlayerRef var0) {
      try {
         return AetherhavenWalkPlugin.config().constructionStyle && Switches.diamond(var0);
      } catch (Throwable var2) {
         return false;
      }
   }

   static boolean onOutbound(PlayerRef var0, Packet var1) {
      if (var1 instanceof CustomHud var2) {
         if (var2.commands != null && var2.hudId != null) {
            try {
               if (!isHud(var2.hudId)) {
                  return false;
               }

               if (!enabled(var0)) {
                  UiDebug.noteOnce(var0, "off|" + var2.hudId, "hud " + var2.hudId + ": left alone (the diamond HUD or constructionStyle is off)");
                  return false;
               }

               int var3 = var2.commands.length;
               var2.commands = hud(var2.hudId, ToolHuds.hideWhereKeys(var2.commands));
               String var4 = ManagementStyle.swapped(var2.commands);
               if (UiDebug.on(var0) && var4.startsWith("swapped")) {
                  UiDebug.note(var0, "hud " + var2.hudId + ": " + var4 + " (" + var3 + " -> " + var2.commands.length + " commands)");
               }
            } catch (Throwable var5) {
               UiDebug.error(var0, "festival hud", var5);
               if (!warned) {
                  warned = true;
                  ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] festival hud: " + String.valueOf(var5));
               }
            }

            return false;
         }
      }

      return false;
   }

   static boolean isHud(String var0) {
      for(String[] var4 : HUDS) {
         if (var4[0].equals(var0)) {
            return true;
         }
      }

      return false;
   }

   static String swapFile(String var0) {
      if (var0 == null) {
         return null;
      } else {
         String var1 = var0.trim();
         if (var1.startsWith("Aetherhaven/") && var1.endsWith(".ui")) {
            String var2 = var1.substring("Aetherhaven/".length(), var1.length() - 3);

            for(String[] var6 : HUDS) {
               if (var6[1].equals(var2)) {
                  return "Aetherhaven/" + var2 + "_Walk.ui";
               }
            }

            if ("FestivalActivityRosterRow".equals(var2)) {
               return "Aetherhaven/" + var2 + "_Walk.ui";
            } else {
               for(String var10 : HUD_ROWS) {
                  if (var10.equals(var2)) {
                     return "Aetherhaven/" + var2 + "_Walk.ui";
                  }
               }

               if ("QuestBoardXpBarSeparator".equals(var2)) {
                  return "Aetherhaven/RaidBarSeparator_Walk.ui";
               } else {
                  return null;
               }
            }
         } else {
            return null;
         }
      }
   }

   static List<String> hudFiles() {
      ArrayList<String> var0 = new ArrayList<>();

      for(String[] var4 : HUDS) {
         var0.add("Aetherhaven/" + var4[1] + "_Walk.ui");
      }

      var0.add("Aetherhaven/FestivalActivityRosterRow_Walk.ui");

      for(String var15 : HUD_ROWS) {
         var0.add("Aetherhaven/" + var15 + "_Walk.ui");
      }

      for(String var16 : new String[]{"ToolHudHotkeyRow", "ToolHudModifierHotkeyRow"}) {
         for(String var8 : new String[]{"do", "nav", "set", "undo"}) {
            var0.add("Aetherhaven/" + var16 + "_Walk" + ToolHuds.suffix(var8) + ".ui");
            var0.add("Aetherhaven/" + var16 + "_Walk" + ToolHuds.suffix(var8) + "Q.ui");
         }
      }

      var0.add("Aetherhaven/RaidBarSeparator_Walk.ui");
      return var0;
   }

   static CustomUICommand[] hud(String var0, CustomUICommand[] var1) {
      UICommandBuilder var2 = new UICommandBuilder();
      boolean var3 = "AetherhavenFestivalActivityRoster".equals(var0);
      boolean var4 = ToolHuds.alsoHud(var0);
      var1 = ToolHuds.rows(var0, var1);
      boolean var5 = false;
      ArrayList<CustomUICommand> var6 = new ArrayList<>();

      for(CustomUICommand var10 : var1) {
         if (var10 != null) {
            if (var4 && var10.type == CustomUICommandType.Set && var10.data != null) {
               String var11 = ToolHuds.plain(var10.selector, var10.data);
               if (var11 != null) {
                  var10.data = var11;
               }
            }

            if (var10.selector != null && var10.selector.startsWith("#AlsoRows[")) {
               var5 = true;
            }

            if (var10.type == CustomUICommandType.Append && var10.text != null) {
               String var19 = swapFile(var10.text);
               if (var19 != null) {
                  var10.text = var19;
               }
            } else if (var0.startsWith("AetherhavenPlotCreator") && var10.type == CustomUICommandType.Set && var10.data != null) {
               String var18 = toolSwap(var10.data);
               if (var18 != null) {
                  var10.data = var18;
               }
            } else if (var3 && var10.type == CustomUICommandType.Set && var10.selector != null && var10.data != null && !var10.selector.endsWith(".TextSpans") && !var10.selector.endsWith(".Text")) {
               String var17 = rosterColour(var10.data);
               if (var10.selector.endsWith("#RosterRowDot.Background") && var17 != null) {
                  var2.setObject(var10.selector, ManagementStyle.pip(var17));
                  continue;
               }

               if (var17 != null) {
                  var10.data = ManagementStyle.quote(var17);
               }
            }

            var6.add(var10);
         }
      }

      if (var5) {
         var2.set("#AlsoBlock.Visible", true);
      }

      modeWords(var0, var1, var2);
      if ("AetherhavenPlotCreatorProgress".equals(var0)) {
         nodeNumbers(var1, var2);
      }

      for(CustomUICommand var16 : var2.getCommands()) {
         var6.add(var16);
      }

      return (CustomUICommand[])var6.toArray(new CustomUICommand[0]);
   }

   static void nodeNumbers(CustomUICommand[] var0, UICommandBuilder var1) {
      LinkedHashMap<String, Integer> var2 = new LinkedHashMap<>();
      HashSet<String> var3 = new HashSet<>();

      for(CustomUICommand var7 : var0) {
         if (var7 != null && var7.type == CustomUICommandType.Set && var7.selector != null) {
            Matcher var8 = PROGRESS_NODE.matcher(var7.selector);
            if (var8.matches()) {
               String var9 = var8.group(1);
               var2.putIfAbsent(var9, Integer.parseInt(var8.group(2)));
               String var10000 = var8.group(3);
               String var10 = var10000 + "." + var8.group(4);
               String var11 = var7.data == null ? "" : var7.data;
               if (var10.equals("NodeIconCurrent.Visible") && var11.contains("true")) {
                  var3.add(var9);
               }

               if (var10.equals("NodeIconNormal.AssetPath") && (var11.contains("CB_On") || var11.contains("NodeFull"))) {
                  var3.add(var9);
               }
            }
         }
      }

      for(var var13 : var2.entrySet()) {
         String var10001 = var13.getKey();
         var1.set(var10001 + " #NodeNumber.Text", String.valueOf(var13.getValue() + 1));
         var10001 = var13.getKey();
         var1.set(var10001 + " #NodeNumber.Style.TextColor", var3.contains(var13.getKey()) ? "#1b1f29" : "#96896c");
      }

   }

   private static int steps(String var0) {
      return "AetherhavenPathTool".equals(var0) ? 3 : Integer.MAX_VALUE;
   }

   static void modeWords(String var0, CustomUICommand[] var1, UICommandBuilder var2) {
      for(String[] var6 : MODE_TABS) {
         if (var6[0].equals(var0)) {
            for(CustomUICommand var10 : var1) {
               if (var10 != null && var10.type == CustomUICommandType.Set && var10.selector != null && var10.data != null && var10.selector.endsWith(var6[1])) {
                  String var11 = ManagementStyle.text(var10.data, (String)null);
                  if (var11 != null) {
                     var11 = var11.trim();
                     String[] var12 = (String[])Arrays.copyOfRange(var6, 2, var6.length);

                     for(String var16 : var12) {
                        var2.set("#ModeOn" + var16 + ".Visible", var16.equals(var11));
                     }

                     String var25 = ToolHuds.where(var12, Math.min(steps(var0), var12.length), var11);

                     for(String[] var17 : EYEBROWS) {
                        if (var17[0].equals(var0) && var25 != null) {
                           String var18 = var17[2];

                           for(CustomUICommand var22 : var1) {
                              if (var22 != null && var22.type == CustomUICommandType.Set && var17[1].equals(var22.selector) && var22.data != null) {
                                 String var23 = ManagementStyle.text(var22.data, (String)null);
                                 if (var23 != null && !var23.isBlank()) {
                                    var18 = var23.trim();
                                 }
                              }
                           }

                           var2.set(var17[1], var18 + "  ·  " + var25);
                        }
                     }
                  }
               }
            }
         }
      }

   }

   static String toolSwap(String var0) {
      if (var0 == null) {
         return null;
      } else {
         String var1 = var0;

         for(String[] var5 : TOOL_SWAPS) {
            for(int var6 = var1.toLowerCase(Locale.ROOT).indexOf(var5[0].toLowerCase(Locale.ROOT)); var6 >= 0; var6 = var1.toLowerCase(Locale.ROOT).indexOf(var5[0].toLowerCase(Locale.ROOT), var6 + var5[1].length())) {
               String var10000 = var1.substring(0, var6);
               var1 = var10000 + var5[1] + var1.substring(var6 + var5[0].length());
            }
         }

         return var1.equals(var0) ? null : var1;
      }
   }

   static String rosterColour(String var0) {
      if (var0 == null) {
         return null;
      } else {
         String var1 = var0.toLowerCase(Locale.ROOT);

         for(String[] var5 : ROSTER_COLOURS) {
            if (var1.contains(var5[0])) {
               return var5[1];
            }
         }

         return null;
      }
   }

   static int place(String var0) {
      if (var0 == null) {
         return 0;
      } else {
         Matcher var1 = DIGITS.matcher(var0);
         if (!var1.find()) {
            return 0;
         } else {
            try {
               return Integer.parseInt(var1.group(1));
            } catch (NumberFormatException var3) {
               return 0;
            }
         }
      }
   }

   static boolean leaderboard(PlayerRef var0, UICommandBuilder var1, CustomUICommand var2, String var3) {
      if (var2 != null && var2.selector != null && var2.data != null) {
         Matcher var4 = RANK_ROW.matcher(var2.selector);
         if (!var4.matches()) {
            return false;
         } else {
            String var5 = var4.group(1);
            int var6 = place(ManagementStyle.text(var2.data, var3));
            if (var6 < 1) {
               return false;
            } else {
               String var7 = var6 <= 3 ? PLACE_COLOURS[var6 - 1] : "#96896c";
               String var8 = String.valueOf(var6);
               if (NameFont.supports(var8)) {
                  NameFont.show(var1, var5 + " #RankGlyphs", "RG", var8, var6 < 10 ? (double)24.0F : (double)20.0F, (double)40.0F, 52, 0, var7, (double)0.0F, (DoubleFunction<String>)null, 3);
                  var1.set(var5 + " #RankGlyphs.Visible", true);
                  var1.set(var5 + " #RankLabel.Visible", false);
               } else {
                  var1.set(var5 + " #RankLabel.TextSpans", Message.raw(var8));
                  var1.set(var5 + " #RankLabel.Style.TextColor", var7);
               }

               if (var6 > 3) {
                  return true;
               } else {
                  var1.set(var5 + " #Mark" + var6 + ".Visible", true);
                  if (var6 == 1) {
                     var1.set(var5 + " #NameLabel.Style.TextColor", "#f3d58a");
                     watch(var0, var5);
                  }

                  return true;
               }
            }
         }
      } else {
         return false;
      }
   }

   static void watch(PlayerRef var0, String var1) {
      if (var0 != null && var0.getUuid() != null) {
         try {
            if (!AetherhavenWalkPlugin.config().dialogueSparkle) {
               return;
            }
         } catch (Throwable var3) {
         }

         Watch var2 = new Watch();
         var2.pr = var0;
         var2.row = var1;
         var2.until = System.currentTimeMillis() + 600000L;
         WATCHED.put(var0.getUuid(), var2);
      }
   }

   static void forget(UUID var0) {
      if (var0 != null) {
         WATCHED.remove(var0);
      }

   }

   static void stars(UICommandBuilder var0, String var1, long var2) {
      int[][] var4 = DialogueFx.starsAt(var2);

      for(int var5 = 0; var5 < var4.length; ++var5) {
         String var6 = var1 + " #Mark1 #Star" + var5;
         int[] var7 = var4[var5];
         var0.set(var6 + ".Visible", var7 != null);
         if (var7 != null) {
            int var8 = Math.max(2, (int)Math.round((double)var7[2] * 0.9285714285714286));
            int var9 = (int)Math.round((double)var7[0] * 0.9285714285714286) - var8 / 2;
            int var10 = (int)Math.round((double)var7[1] * 0.9285714285714286) - var8 / 2;
            Anchor var11 = new Anchor();
            var11.setLeft(Value.of(var9));
            var11.setTop(Value.of(var10));
            var11.setWidth(Value.of(var8));
            var11.setHeight(Value.of(var8));
            var0.setObject(var6 + ".Anchor", var11);
         }
      }

   }

   private static void tick() {
      if (!WATCHED.isEmpty()) {
         long var0 = System.currentTimeMillis();

         for(var var3 : WATCHED.entrySet()) {
            Watch var4 = (Watch)var3.getValue();

            try {
               var var5 = var4.pr.getReference();
               if (var5 != null && var5.isValid() && var0 <= var4.until) {
                  var var6 = var5.getStore();
                  World var7 = ((EntityStore)var6.getExternalData()).getWorld();
                  var7.execute(() -> send((UUID)var3.getKey(), var4, var5, var6, var0));
               } else {
                  WATCHED.remove(var3.getKey(), var4);
               }
            } catch (Throwable var8) {
               WATCHED.remove(var3.getKey(), var4);
               ((HytaleLogger.Api)LOG.atFine()).log("[Aetherfolk] leaderboard stars: " + String.valueOf(var8));
            }
         }

      }
   }

   private static void send(UUID var0, Watch var1, Ref<EntityStore> var2, Store<EntityStore> var3, long var4) {
      try {
         Player var6 = (Player)var3.getComponent(var2, Player.getComponentType());
         PageManager var7 = var6 == null ? null : var6.getPageManager();
         CustomUIPage var8 = var7 == null ? null : var7.getCustomPage();
         String var9 = var8 == null ? "" : var8.getClass().getSimpleName();
         if (var8 == null || !var9.endsWith("LeaderboardPage") && !var9.equals("TestPage")) {
            WATCHED.remove(var0, var1);
            return;
         }

         UICommandBuilder var10 = new UICommandBuilder();
         stars(var10, var1.row, var4);
         StringBuilder var11 = new StringBuilder();

         for(int[] var15 : DialogueFx.starsAt(var4)) {
            var11.append(var15 == null ? "-" : var15[0] + "," + var15[1] + "," + var15[2]).append(';');
         }

         if (var11.toString().equals(var1.lastKey)) {
            return;
         }

         var1.lastKey = var11.toString();
         var7.updateLegacyCustomPage(new CustomPage(var8.getClass().getName(), false, false, var8.getLifetime(), var10.getCommands(), UIEventBuilder.EMPTY_EVENT_BINDING_ARRAY));
      } catch (Throwable var16) {
         WATCHED.remove(var0, var1);
         ((HytaleLogger.Api)LOG.atFine()).log("[Aetherfolk] leaderboard stars: " + String.valueOf(var16));
      }

   }

   private static final class Watch {
      PlayerRef pr;
      String row;
      String lastKey;
      long until;
   }
}
