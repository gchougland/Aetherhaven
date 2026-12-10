package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.Packet;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.protocol.packets.interface_.CustomPage;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommand;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommandType;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBinding;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.PatchStyle;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.DoubleFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bson.BsonBoolean;
import org.bson.BsonDocument;
import org.bson.BsonValue;
import org.bson.json.JsonMode;
import org.bson.json.JsonWriterSettings;

final class QuestBoardStyle {
   static final String OLD_PAGE = "Aetherhaven/QuestBoardPage.ui";
   static final String NEW_PAGE = "Aetherhaven/QuestBoardPage_Walk.ui";
   static final String OLD_CARD = "Aetherhaven/QuestBoardCard.ui";
   static final String NEW_CARD = "Aetherhaven/QuestBoardCard_Walk.ui";
   static final String OLD_SLOT = "Aetherhaven/QuestBoardItemSlot.ui";
   static final String NEW_SLOT = "Aetherhaven/QuestBoardItemSlot_Walk.ui";
   static final String NEW_REWARD_SLOT = "Aetherhaven/QuestBoardRewardSlot_Walk.ui";
   static final String PAGE_KEY = ".QuestBoardPage";
   static final String ROW = "#QuestBoardRoot #Content #CardRowScroll #CardRow";
   static final String SOUND_ACCEPT = "AetherWalk_Accept";
   static final String TEX = "Aetherhaven/AetherWalk/";
   static final String LETTER_DIR = "UI/Custom/Aetherhaven/AetherWalk/RK_";
   static final int CARD_W = 348;
   static final int PANEL_W_PAGE = 1176;
   static final int COIN_TEXT_X = 47;
   static final int COIN_FONT = 18;
   static final int PANEL_X = 25;
   static final int PANEL_W = 299;
   static final int GAPS = 7;
   static final int PER_GAP = 4;
   static final int SEGS = 28;
   static final int SEG_W = 14;
   static final int CARD_H = 480;
   static final int PERF_Y = 342;
   static final String[] KINDS = new String[]{"hunt", "raid", "rescue", "mine", "supply"};
   static final int TITLE_X = 116;
   static final int TITLE_W = 148;
   static final String[] RANKS = new String[]{"E", "D", "C", "B", "A", "S", "SS", "SSS"};
   private static final Pattern CARD_SEL = Pattern.compile("^" + Pattern.quote("#QuestBoardRoot #Content #CardRowScroll #CardRow") + "\\[(\\d+)\\] (.*)$");
   private static final Pattern REWARD_SLOT = Pattern.compile("^#RewardItemsRow\\[(\\d+)\\] #ItemIcon\\.Slots$");
   private static final Pattern ITEM_ID = Pattern.compile("\"Id\"\\s*:\\s*\"([^\"]+)\"");
   private static final Pattern ITEM_QTY = Pattern.compile("\"Quantity\"\\s*:\\s*(\\d+)");
   private static final Pattern FIRST_INT = Pattern.compile("(\\d+)");
   private static final Pattern PROGRESS = Pattern.compile("^\\s*(\\d+)\\s+\\S+\\s+(\\d+)\\b");
   private static final Pattern ICON_RANK = Pattern.compile("([A-Za-z]+)\\.png\\s*\"?\\s*\\}?\\s*$");
   private static final Pattern FRACTION = Pattern.compile("^\\s*(\\d+)\\s*/\\s*(\\d+)\\s*$");
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   private static volatile boolean started;
   private static volatile boolean warned;
   private static final Map<UUID, Board> BOARDS = new ConcurrentHashMap<>();
   private static final Map<UUID, int[]> LIMITS = new ConcurrentHashMap<>();
   private static final Pattern ITEM_SLOT = Pattern.compile("^#(ItemRow|RewardItemsRow)\\[(\\d+)\\] #ItemIcon\\.Slots$");
   static final int TRACK_X0 = 224;
   static final int TRACK_Y = 212;

   static void gone(UUID var0) {
      if (var0 != null) {
         BOARDS.remove(var0);
         LIMITS.remove(var0);
      }
   }

   private QuestBoardStyle() {
   }

   static synchronized void start() {
      if (!started) {
         started = true;

         try {
            PacketAdapters.registerOutbound(QuestBoardStyle::onOutbound);
            PacketAdapters.registerInbound(NoticesPage::onInbound);
         } catch (Throwable var1) {
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] quest board style off: " + String.valueOf(var1));
         }

      }
   }

   private static boolean enabled() {
      try {
         return AetherhavenWalkPlugin.config().questBoardStyle;
      } catch (Throwable var1) {
         return true;
      }
   }

   private static boolean sounds() {
      try {
         return AetherhavenWalkPlugin.config().questBoardSounds;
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

               boolean var3 = hasPage(var2.commands);
               Out var4 = rewrite(var0 == null ? null : var0.getUuid(), var2.commands, var0 == null ? null : var0.getLanguage());
               if (var3 && var0 != null) {
                  addNoticesTab(var0, var2);
               }

               if (var4 != null && var4.extra != null && var4.extra.length > 0) {
                  CustomUICommand[] var5 = new CustomUICommand[var2.commands.length + var4.extra.length];
                  System.arraycopy(var2.commands, 0, var5, 0, var2.commands.length);
                  System.arraycopy(var4.extra, 0, var5, var2.commands.length, var4.extra.length);
                  var2.commands = var5;
               }

               if (var4 != null && var4.accepted && var0 != null && sounds()) {
                  SoundUtil.playSoundEvent2dToPlayer(var0, "AetherWalk_Accept", SoundCategory.UI);
               }
            } catch (Throwable var6) {
               if (!warned) {
                  warned = true;
                  ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] quest board style: " + String.valueOf(var6));
               }
            }
         }
      }

      return false;
   }

   private static boolean hasPage(CustomUICommand[] var0) {
      if (var0 != null) {
         for(CustomUICommand var4 : var0) {
            if (var4 != null && var4.type == CustomUICommandType.Append && var4.text != null && "Aetherhaven/QuestBoardPage.ui".equals(var4.text.trim())) {
               return true;
            }
         }
      }

      return false;
   }

   private static void addNoticesTab(PlayerRef var0, CustomPage var1) {
      if (NoticeLink.enabled()) {
         UICommandBuilder var2 = new UICommandBuilder();
         var2.set("#AFTabs.Visible", true);
         int var3 = unseen(var0);
         if (var3 > 0) {
            var2.set("#AFTabs #AFTabNDot.Visible", true);
            var2.set("#AFTabs #AFTabNDotLbl.Text", var3 > 9 ? "9+" : String.valueOf(var3));
         }

         CustomUICommand[] var4 = var2.getCommands();
         CustomUICommand[] var5 = (CustomUICommand[])Arrays.copyOf(var1.commands, var1.commands.length + var4.length);
         System.arraycopy(var4, 0, var5, var1.commands.length, var4.length);
         var1.commands = var5;
         UIEventBuilder var6 = new UIEventBuilder();
         var6.addEventBinding(CustomUIEventBindingType.Activating, "#AFTabs #AFTabN", (new EventData()).append("Action", "AFNotices"), false);
         var6.addEventBinding(CustomUIEventBindingType.Activating, "#AFTabs #AFTabJ", (new EventData()).append("Action", "AFJournal"), false);
         CustomUIEventBinding[] var7 = var6.getEvents();
         CustomUIEventBinding[] var8 = var1.eventBindings == null ? new CustomUIEventBinding[0] : var1.eventBindings;
         CustomUIEventBinding[] var9 = (CustomUIEventBinding[])Arrays.copyOf(var8, var8.length + var7.length);
         System.arraycopy(var7, 0, var9, var8.length, var7.length);
         var1.eventBindings = var9;
      }
   }

   private static int unseen(PlayerRef var0) {
      try {
         var var1 = var0.getReference();
         if (var1 != null && var1.isValid()) {
            World var2 = ((EntityStore)var1.getStore().getExternalData()).getWorld();
            String var3 = var0.getUuid().toString();
            String var4 = NoticeLink.townId(var2, var3);
            long var5 = NoticeLink.today(var2);
            return var4 != null && var5 != Long.MIN_VALUE ? NoticeLink.newCount(var4, var3, var5) : 0;
         } else {
            return 0;
         }
      } catch (Throwable var7) {
         return 0;
      }
   }

   static boolean isPage(String var0, CustomUICommand[] var1) {
      if (var0 != null && !var0.isEmpty()) {
         return var0.endsWith(".QuestBoardPage");
      } else {
         boolean var2 = false;
         boolean var3 = false;
         if (var1 != null) {
            for(CustomUICommand var7 : var1) {
               if (var7 != null) {
                  if (var7.type == CustomUICommandType.Append && var7.text != null && "Aetherhaven/QuestBoardPage.ui".equals(var7.text.trim())) {
                     var2 = true;
                  }

                  if (var7.type == CustomUICommandType.Set && "#TownRankIcon.AssetPath".equals(var7.selector)) {
                     var3 = true;
                  }
               }
            }
         }

         return var2 && var3;
      }
   }

   static Out rewrite(UUID var0, CustomUICommand[] var1, String var2) {
      boolean var3 = false;

      for(CustomUICommand var7 : var1) {
         if (var7 != null && var7.type == CustomUICommandType.Append && var7.text != null && "Aetherhaven/QuestBoardPage.ui".equals(var7.text.trim())) {
            var3 = true;
         }
      }

      if (!var3 && var0 != null && !BOARDS.containsKey(var0)) {
         return null;
      } else {
         Board var20 = var0 == null ? new Board() : (Board)BOARDS.computeIfAbsent(var0, (var0x) -> new Board());
         if (var3 && var0 != null) {
            BOARDS.put(var0, var20 = new Board());
         }

         TreeMap<Integer, Card> var21 = new TreeMap<>();
         ArrayList<String[]> var22 = new ArrayList<>();
         String var23 = null;
         String var8 = null;
         String var9 = null;
         String var10 = null;
         String var11 = null;
         int var12 = -1;

         for(CustomUICommand var16 : var1) {
            if (var16 != null) {
               if (var16.type == CustomUICommandType.Append && var16.text != null) {
                  String var31 = var16.text.trim();
                  if ("Aetherhaven/QuestBoardPage.ui".equals(var31)) {
                     var16.text = "Aetherhaven/QuestBoardPage_Walk.ui";
                  } else if ("Aetherhaven/QuestBoardCard.ui".equals(var31)) {
                     var16.text = "Aetherhaven/QuestBoardCard_Walk.ui";
                  } else if ("Aetherhaven/QuestBoardItemSlot.ui".equals(var31)) {
                     var16.text = "Aetherhaven/QuestBoardItemSlot_Walk.ui";
                     Matcher var36 = var16.selector == null ? null : CARD_SEL.matcher(var16.selector);
                     if (var36 != null && var36.matches() && var36.group(2).startsWith("#RewardItemsRow")) {
                        var16.text = "Aetherhaven/QuestBoardRewardSlot_Walk.ui";
                     }

                     if (var36 != null && var36.matches()) {
                        Card var19 = (Card)var21.computeIfAbsent(Integer.parseInt(var36.group(1)), Card::new0);
                        if (var36.group(2).startsWith("#ItemRow")) {
                           ++var19.itemCount;
                        }
                     }
                  }
               } else if (var16.type == CustomUICommandType.Set && var16.selector != null && var16.data != null) {
                  Matcher var17 = CARD_SEL.matcher(var16.selector);
                  if (var17.matches()) {
                     Matcher var18 = ITEM_SLOT.matcher(var17.group(2));
                     readCard((Card)var21.computeIfAbsent(Integer.parseInt(var17.group(1)), Card::new0), var17.group(2), var16.data, var2);
                     if (var18.matches()) {
                        quantities(var16, var17, var18, var22);
                     }
                  } else if (var16.selector.equals("#QuestBoardTitleText.TextSpans")) {
                     var23 = DialogueWords.plain(var16.data, var2);
                  } else if (var16.selector.equals("#TownRankIcon.AssetPath")) {
                     var8 = var16.data;
                  } else if (var16.selector.equals("#RankXpTrack #RankXpBarStack #RankXpText.TextSpans")) {
                     var9 = DialogueWords.plain(var16.data, var2);
                  } else if (var16.selector.endsWith("#RankXpFill.FlexWeight")) {
                     var12 = dataInt(var16.data, -1);
                  } else if (var16.selector.equals("#TownRankLabel.TextSpans")) {
                     var10 = DialogueWords.plain(var16.data, var2);
                  } else if (var16.selector.equals("#RankXpTitle.TextSpans")) {
                     var11 = DialogueWords.plain(var16.data, var2);
                  }
               }
            }
         }

         Out var24 = new Out();
         UICommandBuilder var25 = new UICommandBuilder();
         boolean var26 = false;
         if (var3 || var23 != null) {
            titleCommands(var25, var23 != null && !var23.isBlank() ? var23 : "Quest board");
            var26 = true;
         }

         if (var8 != null || var12 >= 0 || var9 != null) {
            rankCommands(var25, rankLetter(var8), var12, var9, var10, var11);
            var26 = true;
         }

         for(String[] var32 : var22) {
            var25.set(var32[0], var32[1]);
            var26 = true;
         }

         if (!var21.isEmpty()) {
            if (var0 != null) {
               for(Card var33 : var21.values()) {
                  if (var33.state() == QuestBoardStyle.State.OFFER && var33.index >= 0 && var33.index < 16) {
                     ((int[])LIMITS.computeIfAbsent(var0, (var0x) -> new int[16]))[var33.index] = firstInt(var33.days, 0);
                  }
               }
            }

            for(Card var34 : var21.values()) {
               cardCommands(var25, "#QuestBoardRoot #Content #CardRowScroll #CardRow[" + var34.index + "]", var34, var2, var0);
            }

            var26 = true;
            char[] var30 = new char[var21.size()];
            int var35 = 0;

            for(Card var39 : var21.values()) {
               var30[var35++] = var39.state().code;
            }

            if (!var3) {
               for(int var38 = 0; var38 < var30.length && var38 < var20.states.length; ++var38) {
                  if (var20.states[var38] == QuestBoardStyle.State.OFFER.code && var30[var38] == QuestBoardStyle.State.ACCEPTED.code) {
                     var24.accepted = true;
                  }
               }
            }

            var20.states = var30;
         }

         var24.extra = var26 ? var25.getCommands() : null;
         return var24;
      }
   }

   private static void quantities(CustomUICommand var0, Matcher var1, Matcher var2, List<String[]> var3) {
      Matcher var4 = ITEM_QTY.matcher(var0.data);
      if (var4.find()) {
         long var5 = Long.parseLong(var4.group(1));
         var0.data = skipQuality(var4.replaceAll("\"Quantity\": 1"));
         String[] var10001 = new String[2];
         String var10004 = var1.group(1);
         var10001[0] = "#QuestBoardRoot #Content #CardRowScroll #CardRow[" + var10004 + "] #" + var2.group(1) + "[" + var2.group(2) + "] #AWQty.Text";
         var10001[1] = var5 > 1L ? Long.toString(var5) : "";
         var3.add(var10001);
      }
   }

   static String skipQuality(String var0) {
      try {
         BsonDocument var1 = BsonDocument.parse(var0);
         BsonValue var2 = var1.get("0");
         if (var2 != null && var2.isArray()) {
            for(BsonValue var4 : var2.asArray()) {
               if (var4.isDocument()) {
                  var4.asDocument().put((String)"SkipItemQualityBackground", (BsonValue)BsonBoolean.TRUE);
               }
            }

            return var1.toJson(JsonWriterSettings.builder().outputMode(JsonMode.RELAXED).build());
         } else {
            return var0;
         }
      } catch (Throwable var5) {
         return var0;
      }
   }

   private static void readCard(Card var0, String var1, String var2, String var3) {
      switch (var1) {
         case "#EmptyHint.Visible":
            var0.empty = var2.contains("true");
            break;
         case "#CompletedBanner.TextSpans":
            var0.banner = DialogueWords.plain(var2, var3);
            break;
         case "#CompletedOnly.Visible":
            var0.completed = var2.contains("true");
            break;
         case "#RequestedLabel.TextSpans":
            String var6 = DialogueWords.plain(var2, var3);
            var0.kindKey = var2 + " " + (var6 == null ? "" : var6);
            break;
         case "#ObjectiveText.TextSpans":
            var0.objective = DialogueWords.plain(var2, var3);
            break;
         case "#ObjectiveText.Visible":
            var0.objectiveVisible = var2.contains("true");
            break;
         case "#ItemRow.Visible":
            var0.itemRowVisible = var2.contains("true");
            break;
         case "#RewardItemsRow.Visible":
            var0.rewardRowVisible = var2.contains("true");
            break;
         case "#QuestTitle.TextSpans":
            var0.title = DialogueWords.plain(var2, var3);
            break;
         case "#DaysLeft.TextSpans":
            var0.days = DialogueWords.plain(var2, var3);
            break;
         case "#ActionButton.TextSpans":
            var0.hasButton = true;
            var0.button = DialogueWords.plain(var2, var3);
            if (var2.contains("abandonButton")) {
               var0.accepted = true;
            }
            break;
         case "#ActionButton.Disabled":
            var0.disabled = var2.contains("true");
            break;
         case "#QuestRankIcon.AssetPath":
            var0.rank = rankLetter(var2);
            break;
         case "#ProfileButton.Visible":
            var0.rescue = var2.contains("true");
            break;
         case "#RewardReputationLine.Visible":
            var0.repVisible = var2.contains("true");
            break;
         default:
            Matcher var10 = REWARD_SLOT.matcher(var1);
            if (var10.matches()) {
               Matcher var7 = ITEM_ID.matcher(var2);
               Matcher var8 = ITEM_QTY.matcher(var2);
               int var9 = Integer.parseInt(var10.group(1));
               if (var7.find()) {
                  var0.rewardIds.put(var9, var7.group(1));
                  var0.rewards.put(var9, new long[]{var8.find() ? Long.parseLong(var8.group(1)) : 1L});
               }
            }
      }

   }

   static String rankLetter(String var0) {
      if (var0 == null) {
         return "E";
      } else {
         Matcher var1 = ICON_RANK.matcher(var0);
         if (var1.find()) {
            String var2 = var1.group(1).toUpperCase(Locale.ROOT);

            for(String var6 : RANKS) {
               if (var6.equals(var2)) {
                  return var2;
               }
            }
         }

         return "E";
      }
   }

   static int dataInt(String var0, int var1) {
      if (var0 == null) {
         return var1;
      } else {
         Matcher var2 = Pattern.compile(":\\s*(-?\\d+)").matcher(var0);
         return var2.find() ? Integer.parseInt(var2.group(1)) : var1;
      }
   }

   static int firstInt(String var0, int var1) {
      if (var0 == null) {
         return var1;
      } else {
         Matcher var2 = FIRST_INT.matcher(var0);
         return var2.find() ? Integer.parseInt(var2.group(1)) : var1;
      }
   }

   private static PatchStyle picture(String var0) {
      return new PatchStyle(Value.of("Aetherhaven/AetherWalk/" + var0 + ".png"));
   }

   private static Anchor anchor(int var0, int var1, int var2, int var3) {
      Anchor var4 = new Anchor();
      var4.setLeft(Value.of(var0));
      var4.setTop(Value.of(var1));
      var4.setWidth(Value.of(var2));
      var4.setHeight(Value.of(var3));
      return var4;
   }

   static void titleCommands(UICommandBuilder var0, String var1) {
      String var2 = var1.trim().toUpperCase(Locale.ROOT);
      if (NameFont.fits(var2)) {
         NameFont.show(var0, "#AWTitleGlyphs", "ATG", var2, (double)21.0F, (double)520.0F, 24, 0, "#d6b46a");
         var0.set("#AWTitleGlyphs.Visible", true);
         var0.set("#QuestBoardTitleText.Visible", false);
      } else {
         var0.set("#QuestBoardTitleText.Text", var2);
         var0.set("#AWTitleGlyphs.Visible", false);
         var0.set("#QuestBoardTitleText.Visible", true);
      }

   }

   static String letterPath(String var0) {
      return "UI/Custom/Aetherhaven/AetherWalk/RK_" + var0.toLowerCase(Locale.ROOT) + ".png";
   }

   static void rankCommands(UICommandBuilder var0, String var1, int var2, String var3, String var4, String var5) {
      int var6 = 0;

      for(int var7 = 0; var7 < RANKS.length; ++var7) {
         if (RANKS[var7].equals(var1)) {
            var6 = var7;
         }
      }

      boolean var15 = var6 >= RANKS.length - 1;
      var0.set("#AWHeroIc.AssetPath", letterPath(var1));
      var0.set("#AWLadI" + var6 + ".AssetPath", letterPath(var1));

      for(int var8 = 0; var8 < RANKS.length; ++var8) {
         boolean var9 = var8 < var6;
         boolean var10 = var8 == var6;
         boolean var11 = var8 > var6;
         var0.set("#AWLadP" + var8 + ".Visible", var9);
         var0.set("#AWLadF" + var8 + ".Visible", var11);
         var0.set("#AWLadC" + var8 + ".Visible", var10);
         var0.set("#AWLadTp" + var8 + ".Visible", var9);
         var0.set("#AWLadTf" + var8 + ".Visible", var11);
      }

      if (var2 >= 0 || var15) {
         double var16 = var15 ? (double)0.0F : (double)Math.max(0, Math.min(1000, var2)) / (double)1000.0F * (double)4.0F;

         for(int var18 = 0; var18 < 28; ++var18) {
            int var19 = var18 / 4;
            int var12 = var18 % 4;
            double var13 = !var15 && var19 >= var6 ? (var19 > var6 ? (double)0.0F : Math.max((double)0.0F, Math.min((double)1.0F, var16 - (double)var12))) : (double)1.0F;
            var0.set("#AWL" + var18 + ".Visible", var13 > 0.04);
            if (var13 > 0.04 && var13 < 0.999) {
               var0.setObject("#AWL" + var18 + ".Anchor", segmentAnchor(var18, Math.max(2, (int)Math.round(var13 * (double)14.0F))));
            } else {
               var0.setObject("#AWL" + var18 + ".Anchor", segmentAnchor(var18, 14));
            }
         }
      }

      if (var3 != null) {
         Matcher var17 = FRACTION.matcher(var3);
         var0.set("#AWXp.Text", var17.matches() ? var17.group(1) + " / " + var17.group(2) : var3.trim());
      }

      if (var4 != null && !var4.isBlank()) {
         var0.set("#AWTownLbl.Text", var4.trim());
      }

      if (var5 != null && !var5.isBlank()) {
         var0.set("#AWXpLbl.Text", var5.trim().matches("(?i)rank\\s*xp") ? "Rank experience" : var5.trim());
      }

   }

   static Anchor segmentAnchor(int var0, int var1) {
      int var2 = var0 / 4;
      int var3 = var0 % 4;
      return anchor(224 + var2 * 104 + 18 + var3 * 18, 209, var1, 6);
   }

   static String dawnHint(String var0) {
      if (var0 == null) {
         return "";
      } else {
         String[] var1 = var0.trim().split("\\R+");
         return var1.length > 1 ? String.join(" ", (CharSequence[])Arrays.copyOfRange(var1, 1, var1.length)).trim() : "";
      }
   }

   static String kindLabel(String var0) {
      String var10000;
      switch (var0) {
         case "hunt" -> var10000 = "HUNT";
         case "raid" -> var10000 = "RAID";
         case "rescue" -> var10000 = "RESCUE";
         case "mine" -> var10000 = "MINING";
         default -> var10000 = "SUPPLY";
      }

      return var10000;
   }

   static double kindWidth(String var0) {
      double var10000;
      switch (var0) {
         case "hunt" -> var10000 = 39.4;
         case "raid" -> var10000 = 36.4;
         case "rescue" -> var10000 = 55.9;
         case "mine" -> var10000 = (double)59.0F;
         default -> var10000 = 55.2;
      }

      return var10000;
   }

   static String kindColor(String var0) {
      String var10000;
      switch (var0) {
         case "hunt" -> var10000 = "#e5645c";
         case "raid" -> var10000 = "#e88a48";
         case "rescue" -> var10000 = "#74aae0";
         case "mine" -> var10000 = "#60c8be";
         default -> var10000 = "#8fd18f";
      }

      return var10000;
   }

   static void cardCommands(UICommandBuilder var0, String var1, Card var2, String var3, UUID var4) {
      State var5 = var2.state();
      boolean var6 = var5 == QuestBoardStyle.State.OFFER || var5 == QuestBoardStyle.State.ACCEPTED;
      boolean var7 = !var6;
      var0.set(var1 + " #AWBoxFull.Visible", var7);
      var0.set(var1 + " #AWBoxLow.Visible", var5 == QuestBoardStyle.State.ACCEPTED);
      var0.set(var1 + " #AWEmptyTitleLbl.Visible", var7);
      var0.set(var1 + " #AWBody.Visible", var5 == QuestBoardStyle.State.OFFER);
      var0.set(var1 + " #AWBodyCut.Visible", var5 == QuestBoardStyle.State.ACCEPTED);
      var0.set(var1 + " #AWNotches.Visible", var6);
      var0.set(var1 + " #AWTop.Visible", var6);
      var0.set(var1 + " #AWStud.Visible", var6);
      var0.set(var1 + " #AWRule.Visible", var6);
      var0.set(var1 + " #AWPanel.Visible", var6);
      var0.set(var1 + " #AWPipsDark.Visible", var6);
      var0.set(var1 + " #AWTear.Visible", var5 == QuestBoardStyle.State.OFFER);
      if (var6) {
         var0.setObject(var1 + " #AWTop.Background", (new PatchStyle(Value.of("Aetherhaven/AetherWalk/QB_Top.png"))).setColor(Value.of(kindColor(var2.kind()))));
      }

      if (var5 == QuestBoardStyle.State.DONE) {
         var0.set(var1 + " #CardBody.Visible", false);
         var0.set(var1 + " #EmptyHint.Text", dawnHint(var2.banner));
         var0.set(var1 + " #EmptyHint.Visible", true);
      }

      if (var6) {
         var0.set(var1 + " #QuestRankIcon.AssetPath", letterPath(var2.rank == null ? "E" : var2.rank));
         String var8 = var2.kind();
         var0.setObject(var1 + " #AWKind.Background", picture("QB_Kind_" + var8));
         var0.set(var1 + " #AWKindLbl.Text", kindLabel(var8));
         double var9 = kindWidth(var8);
         int var11 = (int)Math.round(((double)348.0F - ((double)23.0F + var9)) / (double)2.0F);
         var0.setObject(var1 + " #AWKind.Anchor", anchor(var11, 23, 17, 17));
         var0.setObject(var1 + " #AWKindLbl.Anchor", anchor(var11 + 23, 23, (int)Math.ceil(var9) + 10, 17));
         var0.set(var1 + " #AWKindLbl.Style.TextColor", kindColor(var8));
         var0.set(var1 + " #AWNo.Text", String.format("No. %02d", var2.index + 1));
         var0.set(var1 + " #AWNo.Visible", var5 == QuestBoardStyle.State.OFFER);
         var0.set(var1 + " #AWAccTop.Text", "ACCEPTED");
         var0.set(var1 + " #AWAccTop.Visible", var5 == QuestBoardStyle.State.ACCEPTED);
         titleCommands(var0, var1, var2.title);
         objectiveCommands(var0, var1, var2, var5);
         int var12 = Math.min(5, firstInt(var2.days, 0));
         int var13 = var5 == QuestBoardStyle.State.ACCEPTED ? passedDays(var4, var2.index, var12) : 0;

         for(int var14 = 0; var14 < 5; ++var14) {
            var0.set(var1 + " #AWPip" + var14 + ".Visible", var14 < var12);
            var0.set(var1 + " #AWPipR" + var14 + ".Visible", var14 >= var12 && var14 < var12 + var13);
         }

         var0.set(var1 + " #DaysLeft.Visible", true);
         int var15 = firstInt(var2.days, 0);
         if (var5 == QuestBoardStyle.State.ACCEPTED && var15 > 0) {
            var0.set(var1 + " #DaysLeft.TextSpans", Message.raw(var15 + (var15 == 1 ? " day" : " days") + " remaining"));
         }

         rewardCommands(var0, var1, var2, var5);
         buttonCommands(var0, var1, var2, var5);
      }
   }

   static int passedDays(UUID var0, int var1, int var2) {
      int[] var3 = var0 == null ? null : (int[])LIMITS.get(var0);
      return var3 != null && var1 >= 0 && var1 < var3.length && var3[var1] > 0 ? Math.max(0, Math.min(5, var3[var1]) - var2) : 0;
   }

   static void titleCommands(UICommandBuilder var0, String var1, String var2) {
      String var3 = var2 == null ? "" : var2.trim();
      String[] var4 = splitTitle(var3);
      if (var4 == null) {
         var0.set(var1 + " #QuestTitle.Visible", true);
         var0.set(var1 + " #AWT1.Visible", false);
         var0.set(var1 + " #AWT2.Visible", false);
      } else {
         var0.set(var1 + " #QuestTitle.Visible", false);
         boolean var5 = var4[1] != null;
         double var6 = var5 ? (double)18.0F : (double)21.0F;
         var0.setObject(var1 + " #AWT1P.Anchor", anchor(116, var5 ? 55 : 69, 148, 24));
         NameFont.show(var0, var1 + " #AWT1", "TA", var4[0], var6, (double)148.0F, 24, 0, (String)null);
         var0.set(var1 + " #AWT1.Visible", true);
         if (var5) {
            var0.setObject(var1 + " #AWT2P.Anchor", anchor(116, 81, 148, 24));
            NameFont.show(var0, var1 + " #AWT2", "TB", var4[1], var6, (double)148.0F, 24, 0, (String)null);
            var0.set(var1 + " #AWT2.Visible", true);
         } else {
            var0.set(var1 + " #AWT2.Visible", false);
         }

      }
   }

   static String[] splitTitle(String var0) {
      if (!var0.isEmpty() && NameFont.fits(var0, 56)) {
         if (NameFont.fits(var0) && NameFont.measure(var0, (double)21.0F) <= (double)144.0F) {
            return new String[]{var0, null};
         } else {
            String[] var1 = var0.split("\\s+");
            if (var1.length < 2) {
               return NameFont.fits(var0) ? new String[]{var0, null} : null;
            } else {
               int var2 = -1;
               double var3 = Double.MAX_VALUE;

               for(int var5 = 1; var5 < var1.length; ++var5) {
                  String var6 = String.join(" ", (CharSequence[])Arrays.copyOfRange(var1, 0, var5));
                  String var7 = String.join(" ", (CharSequence[])Arrays.copyOfRange(var1, var5, var1.length));
                  if (NameFont.fits(var6) && NameFont.fits(var7)) {
                     double var8 = Math.abs(NameFont.measure(var6, (double)18.0F) - NameFont.measure(var7, (double)18.0F));
                     if (var8 < var3) {
                        var3 = var8;
                        var2 = var5;
                     }
                  }
               }

               if (var2 < 0) {
                  return null;
               } else {
                  return new String[]{String.join(" ", (CharSequence[])Arrays.copyOfRange(var1, 0, var2)), String.join(" ", (CharSequence[])Arrays.copyOfRange(var1, var2, var1.length))};
               }
            }
         }
      } else {
         return null;
      }
   }

   static void objectiveCommands(UICommandBuilder var0, String var1, Card var2, State var3) {
      boolean var4 = false;
      boolean var5 = false;
      String var6 = var2.objective == null ? "" : var2.objective.trim();
      boolean var7 = var2.objectiveVisible && !var6.isEmpty();
      if (var7) {
         Matcher var8 = FIRST_INT.matcher(var6);
         if (var8.find()) {
            String var9 = var6.substring(0, var8.start()).trim();
            String var10 = var8.group(1);
            String var11 = var6.substring(var8.end()).trim();
            boolean var12 = NameFont.fits(var10, 4) && (var9.isEmpty() || NameFont.fits(var9, 14)) && (var11.isEmpty() || NameFont.fits(var11, 24));
            if (var12) {
               double var13 = var9.isEmpty() ? (double)0.0F : NameFont.measure(var9, (double)17.0F);
               double var15 = NameFont.measure(var10, (double)36.0F);
               double var17 = var11.isEmpty() ? (double)0.0F : NameFont.measure(var11, (double)17.0F);
               double var19 = (double)6.0F;
               double var21 = var13 + (var9.isEmpty() ? (double)0.0F : var19) + var15 + (var11.isEmpty() ? (double)0.0F : var19) + var17;
               if (var21 <= (double)285.0F) {
                  double var23 = (double)25.0F + ((double)299.0F - var21) / (double)2.0F;
                  if (!var9.isEmpty()) {
                     var0.setObject(var1 + " #AWOAP.Anchor", anchor((int)Math.round(var23), 232, (int)Math.ceil(var13) + 2, 44));
                     NameFont.show(var0, var1 + " #AWOA", "OA", var9, (double)17.0F, (double)0.0F, 44, 4, (String)null, (double)0.0F, (DoubleFunction<String>)null, 14);
                     var23 += var13 + var19;
                  }

                  var0.setObject(var1 + " #AWOBP.Anchor", anchor((int)Math.round(var23), 232, (int)Math.ceil(var15) + 2, 44));
                  NameFont.show(var0, var1 + " #AWOB", "OB", var10, (double)36.0F, (double)0.0F, 44, 0, "#d6b46a", (double)0.0F, (DoubleFunction<String>)null, 5);
                  var23 += var15 + var19;
                  if (!var11.isEmpty()) {
                     var0.setObject(var1 + " #AWOCP.Anchor", anchor((int)Math.round(var23), 232, (int)Math.ceil(var17) + 2, 44));
                     NameFont.show(var0, var1 + " #AWOC", "OC", var11, (double)17.0F, (double)0.0F, 44, 4, (String)null, (double)0.0F, (DoubleFunction<String>)null, 24);
                  }

                  var5 = true;
                  var0.set(var1 + " #AWOA.Visible", !var9.isEmpty());
                  var0.set(var1 + " #AWOB.Visible", true);
                  var0.set(var1 + " #AWOC.Visible", !var11.isEmpty());
               }
            }
         }

         var0.set(var1 + " #ObjectiveText.Visible", !var5);
         if (!var5) {
            var0.set(var1 + " #AWOA.Visible", false);
            var0.set(var1 + " #AWOB.Visible", false);
            var0.set(var1 + " #AWOC.Visible", false);
         }

         if (var3 == QuestBoardStyle.State.ACCEPTED) {
            Matcher var27 = PROGRESS.matcher(var6);
            if (var27.find()) {
               int var29 = Integer.parseInt(var27.group(1));
               int var30 = Integer.parseInt(var27.group(2));
               int var31 = var30 <= 0 ? 0 : Math.max(0, Math.min(5, (int)Math.floor((double)var29 * (double)5.0F / (double)var30)));

               for(int var32 = 0; var32 < 5; ++var32) {
                  var0.set(var1 + " #AWPs" + var32 + ".Visible", true);
                  var0.set(var1 + " #AWPl" + var32 + ".Visible", var32 < var31);
               }

               var4 = true;
            }
         }
      } else {
         var0.set(var1 + " #AWOA.Visible", false);
         var0.set(var1 + " #AWOB.Visible", false);
         var0.set(var1 + " #AWOC.Visible", false);
         int var25 = var2.itemCount;
         if (var25 > 0) {
            int var28 = var25 * 50 - 4;
            var0.setObject(var1 + " #ItemRow.Anchor", anchor(25 + Math.max(0, (299 - var28) / 2), 236, var25 * 50, 46));
         }
      }

      if (!var4) {
         for(int var26 = 0; var26 < 5; ++var26) {
            var0.set(var1 + " #AWPs" + var26 + ".Visible", false);
            var0.set(var1 + " #AWPl" + var26 + ".Visible", false);
         }
      }

   }

   static void rewardCommands(UICommandBuilder var0, String var1, Card var2, State var3) {
      boolean var4 = var3 == QuestBoardStyle.State.OFFER;
      var0.set(var1 + " #RewardLabelHeader.Visible", var4);
      var0.set(var1 + " #RewardReputationLine.Visible", var4 && var2.repVisible);
      var0.set(var1 + " #AWRepDia.Visible", var4 && var2.repVisible);
      long var5 = 0L;
      ArrayList<Integer> var7 = new ArrayList<>();

      for(var var9 : var2.rewardIds.entrySet()) {
         if (((String)var9.getValue()).toLowerCase(Locale.ROOT).contains("coin")) {
            var5 += ((long[])var2.rewards.get(var9.getKey()))[0];
            var0.set(var1 + " #RewardItemsRow[" + String.valueOf(var9.getKey()) + "].Visible", false);
         } else {
            var7.add((Integer)var9.getKey());
         }
      }

      String var13 = Long.toString(var5);
      boolean var14 = var4 && var5 > 0L && NameFont.fits(var13, 9);
      var0.set(var1 + " #AWCoin.Visible", var14);
      var0.set(var1 + " #AWAm.Visible", var14);
      if (var14) {
         double var10 = NameFont.measure(var13, (double)18.0F);
         var0.setObject(var1 + " #AWAmP.Anchor", anchor(47, 378, (int)Math.ceil(var10) + 2, 22));
         NameFont.show(var0, var1 + " #AWAm", "RA", var13, (double)18.0F, (double)0.0F, 22, 0, "#d6b46a", (double)0.0F, (DoubleFunction<String>)null, 9);
      } else if (var5 > 0L && var4) {
         for(var var11 : var2.rewardIds.entrySet()) {
            if (((String)var11.getValue()).toLowerCase(Locale.ROOT).contains("coin")) {
               var0.set(var1 + " #RewardItemsRow[" + String.valueOf(var11.getKey()) + "].Visible", true);
            }
         }
      }

      boolean var16 = var4 && (!var7.isEmpty() || var5 > 0L && !var14) && var2.rewardRowVisible;
      var0.set(var1 + " #RewardItemsRow.Visible", var16);
      if (var16) {
         int var17 = var14 ? 47 + (int)Math.ceil(NameFont.measure(var13, (double)18.0F)) + 26 : 25;
         int var12 = var7.size() + (var14 ? 0 : (var5 > 0L ? 1 : 0));
         var0.setObject(var1 + " #RewardItemsRow.Anchor", anchor(var17, 372, Math.max(38, var12 * 38), 34));
      }

   }

   static void buttonCommands(UICommandBuilder var0, String var1, Card var2, State var3) {
      boolean var4 = var3 == QuestBoardStyle.State.ACCEPTED;
      String var5 = var2.button == null ? "" : var2.button.trim();
      if (var4 && var5.equalsIgnoreCase("Leave quest")) {
         var5 = "Abandon quest";
      }

      var0.set(var1 + " #AWPill.Visible", !var4);
      var0.set(var1 + " #AWPillLbl.Visible", !var4);
      var0.set(var1 + " #AWPillLbl.Text", var4 ? "" : var5);
      var0.set(var1 + " #AWDark.Visible", var4);
      var0.set(var1 + " #AWDarkLbl.Visible", var4);
      var0.set(var1 + " #AWDarkLbl.Text", var4 ? var5 : "");
      var0.set(var1 + " #AWAccDia.Visible", var4);
      var0.set(var1 + " #AWAccLbl.Visible", var4);
      var0.set(var1 + " #AWAccLbl.Text", "ACCEPTED");
      var0.setObject(var1 + " #ActionButton.Anchor", var4 ? anchor(49, 410, 250, 34) : anchor(25, 432, 299, 34));
   }

   static List<String> uiFiles() {
      return List.of("Aetherhaven/QuestBoardPage_Walk.ui", "Aetherhaven/QuestBoardCard_Walk.ui", "Aetherhaven/QuestBoardItemSlot_Walk.ui", "Aetherhaven/QuestBoardRewardSlot_Walk.ui");
   }

   static final class Board {
      char[] states = new char[0];
   }

   static enum State {
      EMPTY('E'),
      OFFER('O'),
      ACCEPTED('A'),
      DONE('D');

      final char code;

      private State(char var3) {
         this.code = var3;
      }
   }

   static final class Card {
      int index;
      boolean empty;
      boolean completed;
      boolean accepted;
      boolean disabled;
      boolean rescue;
      boolean repVisible;
      boolean itemRowVisible;
      boolean rewardRowVisible;
      boolean hasButton;
      boolean objectiveVisible;
      String kindKey = "";
      String title;
      String objective;
      String days;
      String button;
      String rank;
      String banner;
      int itemCount;
      final Map<Integer, long[]> rewards = new HashMap<>();
      final Map<Integer, String> rewardIds = new HashMap<>();

      static Card new0(int var0) {
         Card var1 = new Card();
         var1.index = var0;
         return var1;
      }

      State state() {
         if (this.empty) {
            return QuestBoardStyle.State.EMPTY;
         } else if (this.completed) {
            return QuestBoardStyle.State.DONE;
         } else {
            return this.accepted ? QuestBoardStyle.State.ACCEPTED : QuestBoardStyle.State.OFFER;
         }
      }

      String kind() {
         String var1 = this.kindKey.toLowerCase(Locale.ROOT);
         if (var1.contains("rescue")) {
            return "rescue";
         } else if (var1.contains("raid")) {
            return "raid";
         } else if (var1.contains("mine")) {
            return "mine";
         } else {
            return var1.contains("hunt") ? "hunt" : "supply";
         }
      }
   }

   static final class Out {
      CustomUICommand[] extra;
      boolean accepted;
   }
}
