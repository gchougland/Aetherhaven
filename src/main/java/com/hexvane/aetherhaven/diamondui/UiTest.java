package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.ui.RaidHealthBarUi;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.hud.CustomUIHud;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

final class UiTest {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   static final String PREFIX = "Aetherhaven/";
   static final long STEP_MS = 6500L;
   static final long HUD_MS = 6000L;
   private static final Map<String, Screen> SCREENS = new LinkedHashMap<>();
   private static final String[] NAMES = new String[]{"Mira Oakhand", "Tobias Reed", "Elder Wren", "Sable", "Pip Marsh", "Hanna", "Corvin"};
   private static final Map<UUID, ScheduledFuture<?>> WALKS = new ConcurrentHashMap<>();

   private UiTest() {
   }

   static synchronized Map<String, Screen> screens() {
      if (!SCREENS.isEmpty()) {
         return SCREENS;
      } else {
         hud("hallows-countdown-hud", "AetherhavenHallowsEveMaze", "HallowsEveMazeHud", (var0) -> {
            var0.set("#HallowsEveCountdownPanel.Visible", true);
            var0.set("#HallowsEveRacePanel.Visible", false);
            var0.set("#HallowsEveCountdownText.TextSpans", Message.raw("3"));
         }, "Hallow's Eve maze: the countdown before the race");
         hud("hallows-race-hud", "AetherhavenHallowsEveMaze", "HallowsEveMazeHud", (var0) -> {
            var0.set("#HallowsEveCountdownPanel.Visible", false);
            var0.set("#HallowsEveRacePanel.Visible", true);
            var0.set("#HallowsEveTimerLabel.TextSpans", Message.raw("TIME"));
            var0.set("#HallowsEveTimerText.TextSpans", Message.raw("1:23.4"));
            var0.set("#HallowsEveOrbsText.TextSpans", Message.raw("Orbs 3 / 8"));
         }, "Hallow's Eve maze: the race");
         hud("treeclimb-hud", "AetherhavenTreeClimbRace", "TreeClimbRaceHud", (var0) -> {
            var0.set("#TreeClimbTimerLabel.TextSpans", Message.raw("CLIMB"));
            var0.set("#TreeClimbTimerText.TextSpans", Message.raw("0:48.2"));
         }, "Tree Climb: the race timer");
         hud("snowball-hud", "AetherhavenSnowballFight", "SnowballFightHud", (var0) -> {
            var0.set("#SnowballTitle.TextSpans", Message.raw("Snowball Fight"));
            var0.set("#SnowballHudPanel #SnowballBarFillTrack #SnowballBarFill.FlexWeight", 640);
            var0.set("#SnowballHudPanel #SnowballBarFillTrack #SnowballBarFillRemainder.FlexWeight", 360);
            var0.set("#SnowballHudPanel #SnowballBarFillTrack #SnowballBarFill.Visible", true);
            var0.set("#SnowballLife2Fg.Visible", false);
         }, "Snowball fight: the bar and two snowflakes lit of three");
         hud("raid-hud", "AetherhavenRaidHealthBar", "RaidHealthBarHud", (var0) -> {
            var0.set("#RaidTitle.TextSpans", Message.raw("The Raid"));

            try {
               RaidHealthBarUi.apply(var0, 7, 12);
            } catch (Throwable var2) {
               ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] ui test raid bar: " + String.valueOf(var2));
            }

         }, "The raid health bar (7 of 12 left)");
         hud("roster-hud", "AetherhavenFestivalActivityRoster", "FestivalActivityRosterPanel", UiTest::roster, "The festival roster on the left");

         for(ManagementStyle.Kind var3 : ManagementStyle.Kind.values()) {
            String var4 = ManagementStyle.firstFile(var3);
            if (var4 != null) {
               String var5 = var3.name().toLowerCase(Locale.ROOT).replace('_', '-');
               Consumer<UICommandBuilder> var10000;
               switch (var3) {
                  case HALLOWS_LB -> var10000 = (var0) -> leaderboard(var0, "HallowsEve", "Hallow's Eve Maze", "1:42.8");
                  case MARKET_LB -> var10000 = (var0) -> leaderboard(var0, "Market", "Market Day", "412 coins");
                  case SNOWBALL_LB -> var10000 = (var0) -> leaderboard(var0, "Snowball", "Snowball Fight", "18 hits");
                  case TREECLIMB_LB -> var10000 = (var0) -> leaderboard(var0, "TreeClimb", "Tree Climb", "0:48.2");
                  case REWARD -> var10000 = UiTest::reward;
                  default -> var10000 = null;
               }

               var var6 = var10000;
               SCREENS.put(var5, new Screen(var5, false, (String)null, var4, var6, var6 == null ? "window, empty (layout and file load)" : "window with sample data"));
            }
         }

         return SCREENS;
      }
   }

   private static void hud(String var0, String var1, String var2, Consumer<UICommandBuilder> var3, String var4) {
      SCREENS.put(var0, new Screen(var0, true, var1, "Aetherhaven/" + var2 + ".ui", var3, var4));
   }

   static List<String> names() {
      return new ArrayList<>(screens().keySet());
   }

   private static void leaderboard(UICommandBuilder var0, String var1, String var2, String var3) {
      var0.set("#LeaderboardTitleText.TextSpans", Message.raw(var2));
      var0.set("#LeaderboardHintText.TextSpans", Message.raw("The best results of everyone in the town this year."));
      var0.set("#YourBestText.TextSpans", Message.raw("Your best: " + var3));
      var0.set("#PageCloseButton.TextSpans", Message.raw("Close"));
      String var4 = "#LeaderboardListPanel #LeaderboardScroll #LeaderboardRows";

      for(int var5 = 0; var5 < NAMES.length; ++var5) {
         var0.append(var4, "Aetherhaven/" + var1 + "LeaderboardRow.ui");
         String var6 = var4 + "[" + var5 + "]";
         var0.set(var6 + " #RankLabel.TextSpans", Message.raw("#" + (var5 + 1)));
         var0.set(var6 + " #NameLabel.TextSpans", Message.raw(NAMES[var5]));
         // The tree climb row shows a time, the other rows a score.
         var0.set(var6 + ("TreeClimb".equals(var1) ? " #TimeLabel.TextSpans" : " #ScoreLabel.TextSpans"), Message.raw(var5 == 0 ? var3 : "2:" + (10 + var5 * 7) + ".0"));
      }

   }

   private static void reward(UICommandBuilder var0) {
      var0.set("#FestivalRewardTitleText.TextSpans", Message.raw("Festival prizes"));
      var0.set("#FestivalRewardHeadline.TextSpans", Message.raw("You won the maze!"));
      var0.set("#FestivalRewardSubtext.TextSpans", Message.raw("The town thanks you. Your prizes:"));
      var0.set("#FestivalRewardCloseButton.TextSpans", Message.raw("Take them"));
      var0.set("#RewardScroll.Visible", true);
      String[][] var1 = new String[][]{{"Golden Pumpkin", "x3"}, {"Autumn Wreath", "x1"}, {"Coins", "x250"}};

      for(int var2 = 0; var2 < var1.length; ++var2) {
         var0.append("#RewardScroll #RewardRows", "Aetherhaven/FestivalRewardWindowRow.ui");
         String var3 = "#RewardScroll #RewardRows[" + var2 + "]";
         var0.set(var3 + " #RewardName.TextSpans", Message.raw(var1[var2][0]));
         var0.set(var3 + " #RewardAmount.TextSpans", Message.raw(var1[var2][1]));
      }

   }

   private static void roster(UICommandBuilder var0) {
      String var1 = "#FestivalRosterShell #FestivalRosterPanel";
      var0.set(var1 + " #FestivalRosterTitle.TextSpans", Message.raw("Snowball Fight"));
      String var2 = var1 + " #FestivalRosterRows";
      String[] var3 = new String[]{"Mira Oakhand", "Tobias Reed", "Elder Wren", "Pip Marsh"};
      String[] var4 = new String[]{"In the fight", "In the fight", "Out", "Waiting"};

      for(int var5 = 0; var5 < var3.length; ++var5) {
         var0.append(var2, "Aetherhaven/FestivalActivityRosterRow.ui");
         String var6 = var2 + "[" + var5 + "]";
         boolean var7 = var5 == 2;
         var0.set(var6 + " #RosterRowName.TextSpans", Message.raw(var3[var5]));
         var0.set(var6 + " #RosterRowName.Style.TextColor", var7 ? "#8a8072" : "#f0e6d2");
         var0.set(var6 + " #RosterRowDot.Background", var7 ? "#8a8072" : "#f0e6d2");
         if (var5 < 2) {
            var0.set(var6 + " #RosterRowStatus.Visible", false);
            var0.set(var6 + " #RosterRowRight #RosterRowLives.Visible", true);
            var0.set(var6 + " #RosterLife2Fg.Visible", var5 == 0);
         } else {
            var0.set(var6 + " #RosterRowStatus.TextSpans", Message.raw(var4[var5]));
            var0.set(var6 + " #RosterRowStatus.Style.TextColor", var7 ? "#7a7266" : "#c8d4a8");
         }
      }

      var0.set(var2 + ".Visible", true);
      var0.set(var1 + " #FestivalRosterEmpty.Visible", false);
   }

   static String open(PlayerRef var0, Store<EntityStore> var1, Ref<EntityStore> var2, String var3) {
      Screen var4 = (Screen)screens().get(var3 == null ? "" : var3.toLowerCase(Locale.ROOT).trim());
      if (var4 == null) {
         return "No screen called '" + var3 + "'. /af ui list shows them.";
      } else {
         Player var5 = (Player)var1.getComponent(var2, Player.getComponentType());
         if (var5 == null) {
            return "Could not open it.";
         } else if (var4.hud()) {
            var5.getHudManager().removeCustomHud(var0, var4.hudId());
            TestHud var6 = new TestHud(var0, var4);
            var5.getHudManager().addCustomHud(var0, var6);
            World var7 = ((EntityStore)var1.getExternalData()).getWorld();
            HytaleServer.get().getTaskScheduler().schedule(() -> var7.execute(() -> {
                  try {
                     if (var5.getHudManager().getCustomHud(var4.hudId()) == var6) {
                        var5.getHudManager().removeCustomHud(var0, var4.hudId());
                     }
                  } catch (Throwable var5x) {
                     ((HytaleLogger.Api)LOG.atFine()).log("[Aetherfolk] ui test hud: " + String.valueOf(var5x));
                  }

               }), 6000L, TimeUnit.MILLISECONDS);
            String var8 = var4.name();
            return var8 + ": " + var4.about() + " (shown for 6 seconds)";
         } else {
            var5.getPageManager().openCustomPage(var2, var1, new TestPage(var0, var4));
            String var10000 = var4.name();
            return var10000 + ": " + var4.about() + " (Esc closes it)";
         }
      }
   }

   static boolean walking(UUID var0) {
      return var0 != null && WALKS.containsKey(var0);
   }

   static void gone(UUID var0) {
      if (var0 != null) {
         var var1 = (ScheduledFuture)WALKS.remove(var0);
         if (var1 != null) {
            var1.cancel(false);
         }

      }
   }

   static void stop(PlayerRef var0) {
      var var1 = (ScheduledFuture)WALKS.remove(var0.getUuid());
      if (var1 != null) {
         var1.cancel(false);
      }

   }

   static void walk(PlayerRef var0, Store<EntityStore> var1, Ref<EntityStore> var2, World var3) {
      stop(var0);
      var var4 = names();
      int[] var5 = new int[]{0};
      ScheduledFuture<?>[] var6 = new ScheduledFuture<?>[1];
      Runnable var7 = () -> var3.execute(() -> {
            try {
               if (WALKS.get(var0.getUuid()) != var6[0] || !var2.isValid()) {
                  return;
               }

               if (var5[0] >= var4.size()) {
                  stop(var0);
                  var0.sendMessage(Message.raw("[Aetherfolk] That was every screen (" + var4.size() + "). /af ui <name> opens one again."));
                  return;
               }

               int var10004 = var5[0];
               int var10001 = var5[0];
               var5[0] = var10004 + 1;
               String var6x = (String)var4.get(var10001);
               String var7x = open(var0, var1, var2, var6x);
               var0.sendMessage(Message.raw("[Aetherfolk] " + var5[0] + "/" + var4.size() + "  " + var7x));
            } catch (Throwable var8) {
               UiDebug.error(var0, "ui test", var8);
               ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] ui test: " + String.valueOf(var8));
               stop(var0);
            }

         });
      var6[0] = HytaleServer.get().getTaskScheduler().scheduleAtFixedRate(var7, 300L, 6500L, TimeUnit.MILLISECONDS);
      WALKS.put(var0.getUuid(), var6[0]);
   }

   static record Screen(String name, boolean hud, String hudId, String file, Consumer<UICommandBuilder> sample, String about) {
   }

   static final class TestPage extends InteractiveCustomUIPage<TestPage.Data> {
      private final Screen screen;

      TestPage(PlayerRef var1, Screen var2) {
         super(var1, CustomPageLifetime.CanDismiss, UiTest.TestPage.Data.CODEC);
         this.screen = var2;
      }

      public void build(Ref<EntityStore> var1, UICommandBuilder var2, UIEventBuilder var3, Store<EntityStore> var4) {
         var2.append(this.screen.file());
         if (this.screen.sample() != null) {
            this.screen.sample().accept(var2);
         }

      }

      static final class Data {
         static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new).build();
      }
   }

   static final class TestHud extends CustomUIHud {
      private final Screen screen;

      TestHud(PlayerRef var1, Screen var2) {
         super(var1, var2.hudId());
         this.screen = var2;
      }

      protected void build(UICommandBuilder var1) {
         var1.append(this.screen.file());
         if (this.screen.sample() != null) {
            this.screen.sample().accept(var1);
         }

      }
   }
}
