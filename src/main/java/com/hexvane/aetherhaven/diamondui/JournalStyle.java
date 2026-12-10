package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.ui.PlayerTownJournalState;
import com.hexvane.aetherhaven.ui.QuestJournalPage;
import com.hexvane.aetherhaven.ui.PlayerTownJournalState.JournalTab;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.Packet;
import com.hypixel.hytale.protocol.packets.interface_.CustomPage;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageEvent;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageEventType;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommand;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommandType;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBinding;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class JournalStyle {
   static final String PAGE_KEY = ".QuestJournalPage";
   static final String OLD_PAGE = "Aetherhaven/QuestJournal.ui";
   static final String OLD_ROW = "Aetherhaven/QuestJournalRow.ui";
   static final String NEW_ROW = "Aetherhaven/QuestJournalRow_Walk.ui";
   static final String NEW_PAGE = "Aetherhaven/QuestJournal_Walk.ui";
   static final String FOOT = "Aetherhaven/QuestJournalFoot_Walk.ui";
   static final String PANE = "#QuestsPage #QuestsSplit #QuestListPane";
   static final String FOOT_ID = "#QuestsPage #QuestsSplit #QuestListPane #AFFoot";
   static final String ACTION_LIST = "AFQuestList";
   static final String ACTION_UNPIN = "AFUnpin";
   static final int MAX_PLACES = 3;
   static final int FOOT_BASE = 50;
   static final int PLACES_HEAD = 22;
   static final int PLACE_ROW = 33;
   private static final Pattern QUEST_ID = Pattern.compile("\"QuestId\"\\s*:\\s*\"([^\"]+)\"");
   private static final Pattern ARG = Pattern.compile("\"Arg\"\\s*:\\s*\"([^\"]+)\"");
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   private static volatile boolean started;
   private static volatile boolean warned;
   private static final String[] TAB_PAGES = new String[]{"Town", "Guide", "Quests", "Work", "Bills", "Settings"};
   static final String WORD_ON = "#d6b46a";
   static final String WORD_OFF = "#8a7f64";

   private JournalStyle() {
   }

   static synchronized void start() {
      if (!started) {
         started = true;

         try {
            PacketAdapters.registerOutbound(JournalStyle::onOutbound);
            PacketAdapters.registerInbound(JournalStyle::onInbound);
         } catch (Throwable var1) {
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] journal style off: " + String.valueOf(var1));
         }

      }
   }

   private static boolean enabled(PlayerRef var0) {
      try {
         return AetherhavenWalkPlugin.config().journalStyle && Switches.diamond(var0);
      } catch (Throwable var2) {
         return false;
      }
   }

   static boolean isJournal(String var0, CustomUICommand[] var1) {
      if (var0 != null && !var0.isEmpty()) {
         return var0.endsWith(".QuestJournalPage");
      } else {
         if (var1 != null) {
            for(CustomUICommand var5 : var1) {
               if (var5 != null && var5.type == CustomUICommandType.Append && var5.text != null && ("Aetherhaven/QuestJournal.ui".equals(var5.text.trim()) || "Aetherhaven/QuestJournalRow.ui".equals(var5.text.trim()))) {
                  return true;
               }
            }
         }

         return false;
      }
   }

   static boolean onOutbound(PlayerRef var0, Packet var1) {
      if (var1 instanceof CustomPage var2) {
         if (var2.commands != null && var0 != null) {
            try {
               if (!enabled(var0)) {
                  return false;
               }

               CustomUICommand[] var3 = TownScreens.journalFragments(var2.commands);
               if (var3 != null) {
                  add(var2, var3, (CustomUIEventBinding[])null);
               }

               if (!isJournal(var2.key, var2.commands)) {
                  return false;
               }

               boolean var4 = false;
               boolean var5 = false;

               for(CustomUICommand var9 : var2.commands) {
                  if (var9 != null && var9.type == CustomUICommandType.Append && var9.text != null) {
                     String var10 = var9.text.trim();
                     if ("Aetherhaven/QuestJournal.ui".equals(var10)) {
                        var4 = true;
                        var9.text = "Aetherhaven/QuestJournal_Walk.ui";
                     }

                     if ("Aetherhaven/QuestJournalRow.ui".equals(var10)) {
                        var9.text = "Aetherhaven/QuestJournalRow_Walk.ui";
                        var5 = true;
                     }
                  }
               }

               UICommandBuilder var12 = new UICommandBuilder();
               UIEventBuilder var13 = new UIEventBuilder();
               GoldMode.words(var0, var2, var12);
               tabWords(var2.commands, var12);
               if (!var4 && !var5) {
                  if (var12.getCommands().length > 0) {
                     add(var2, var12.getCommands(), (CustomUIEventBinding[])null);
                  }

                  return false;
               }

               if (var5) {
                  pinRows(var0, var2, var12, var13);
               }

               if (var4) {
                  foot(var0, var12, var13);
                  var12.set("#JournalShellTitle.Text", "Town Journal");
               }

               add(var2, var12.getCommands(), var13.getEvents());
            } catch (Throwable var11) {
               if (!warned) {
                  warned = true;
                  ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] journal style: " + String.valueOf(var11));
               }
            }

            return false;
         }
      }

      return false;
   }

   static void tabWords(CustomUICommand[] var0, UICommandBuilder var1) {
      String var2 = null;

      for(CustomUICommand var6 : var0) {
         if (var6 != null && var6.type == CustomUICommandType.Set && var6.selector != null && var6.data != null) {
            for(String var10 : TAB_PAGES) {
               if (var6.selector.equals("#" + var10 + "Page.Visible") && var6.data.replace(" ", "").contains("true")) {
                  var2 = var10;
               }
            }
         }
      }

      if (var2 != null) {
         for(String var14 : TAB_PAGES) {
            var1.set("#TabWord" + var14 + ".Style.TextColor", var14.equals(var2) ? "#d6b46a" : "#8a7f64");
         }

      }
   }

   private static void add(CustomPage var0, CustomUICommand[] var1, CustomUIEventBinding[] var2) {
      if (var1 != null && var1.length > 0) {
         CustomUICommand[] var3 = (CustomUICommand[])Arrays.copyOf(var0.commands, var0.commands.length + var1.length);
         System.arraycopy(var1, 0, var3, var0.commands.length, var1.length);
         var0.commands = var3;
      }

      if (var2 != null && var2.length > 0) {
         CustomUIEventBinding[] var5 = var0.eventBindings == null ? new CustomUIEventBinding[0] : var0.eventBindings;
         CustomUIEventBinding[] var4 = (CustomUIEventBinding[])Arrays.copyOf(var5, var5.length + var2.length);
         System.arraycopy(var2, 0, var4, var5.length, var2.length);
         var0.eventBindings = var4;
      }

   }

   private static void pinRows(PlayerRef var0, CustomPage var1, UICommandBuilder var2, UIEventBuilder var3) {
      if (var1.eventBindings != null) {
         PlayerTownJournalState var4 = state(var0);

         for(CustomUIEventBinding var8 : var1.eventBindings) {
            if (var8 != null && var8.selector != null && var8.data != null && var8.selector.endsWith(" #Select")) {
               Matcher var9 = QUEST_ID.matcher(var8.data);
               if (var9.find()) {
                  String var10 = var9.group(1);
                  String var11 = var8.selector.substring(0, var8.selector.length() - " #Select".length());
                  boolean var12 = false;

                  try {
                     var12 = var4 != null && var4.isQuestPinned(var10);
                  } catch (Throwable var14) {
                  }

                  var2.set(var11 + " #PinOn.Visible", var12);
                  var2.set(var11 + " #PinOff.Visible", !var12);
                  var3.addEventBinding(CustomUIEventBindingType.Activating, var11 + " #PinRow", (new EventData()).append("Action", "ToggleQuestPin").append("QuestId", var10), false);
               }
            }
         }

      }
   }

   private static void foot(PlayerRef var0, UICommandBuilder var1, UIEventBuilder var2) {
      GoldMode.bind(var2);
      var1.append("#QuestsPage #QuestsSplit #QuestListPane", "Aetherhaven/QuestJournalFoot_Walk.ui");
      String[][] var3 = NoticeLink.pinnedPlaces(var0.getUuid().toString());
      int var4 = Math.min(3, var3.length);

      for(int var5 = 0; var5 < var4; ++var5) {
         String var6 = "#QuestsPage #QuestsSplit #QuestListPane #AFFoot #AFPlaces #AFPl" + (var5 + 1);
         var1.set(var6 + ".Visible", true);
         var1.set(var6 + " #AFPlName.Text", var3[var5][1]);
         var2.addEventBinding(CustomUIEventBindingType.Activating, var6 + " #AFPlOff", (new EventData()).append("Action", "AFUnpin").append("Arg", var3[var5][0]), false);
      }

      if (var4 > 0) {
         var1.set("#QuestsPage #QuestsSplit #QuestListPane #AFFoot #AFPlaces.Visible", true);
         var1.setObject("#QuestsPage #QuestsSplit #QuestListPane #AFFoot #AFPlaces.Anchor", anchor(22 + var4 * 33));
      }

      var1.setObject("#QuestsPage #QuestsSplit #QuestListPane #AFFoot.Anchor", footAnchor(50 + (var4 > 0 ? 22 + var4 * 33 : 0)));
      PlayerTownJournalState var7 = state(var0);
      boolean var8 = var7 == null || var7.isHudShowQuests();
      var1.set("#QuestsPage #QuestsSplit #QuestListPane #AFFoot #AFListRow #AFQL #AFQLOn.Visible", var8);
      var1.set("#QuestsPage #QuestsSplit #QuestListPane #AFFoot #AFListRow #AFQL #AFQLOff.Visible", !var8);
      var2.addEventBinding(CustomUIEventBindingType.Activating, "#QuestsPage #QuestsSplit #QuestListPane #AFFoot #AFListRow #AFQL", (new EventData()).append("Action", "AFQuestList"), false);
   }

   private static Anchor anchor(int var0) {
      Anchor var1 = new Anchor();
      var1.setHeight(Value.of(var0));
      return var1;
   }

   private static Anchor footAnchor(int var0) {
      Anchor var1 = new Anchor();
      var1.setTop(Value.of(8));
      var1.setHeight(Value.of(var0));
      return var1;
   }

   private static PlayerTownJournalState state(PlayerRef var0) {
      try {
         var var1 = var0.getReference();
         return var1 != null && var1.isValid() ? (PlayerTownJournalState)var1.getStore().getComponent(var1, PlayerTownJournalState.getComponentType()) : null;
      } catch (Throwable var2) {
         return null;
      }
   }

   static boolean onInbound(PlayerRef var0, Packet var1) {
      // Diamond UI: "Show total gold" Auto / On / Off words in the journal settings
      if (GoldMode.inbound(var0, var1)) {
         return true;
      }

      try {
         if (var0 != null && var1 instanceof CustomPageEvent var2) {
            if (var2.type == CustomPageEventType.Data && var2.data != null) {
               boolean var3 = var2.data.contains("\"AFQuestList\"");
               boolean var4 = !var3 && var2.data.contains("\"AFUnpin\"");
               if (!var3 && !var4) {
                  return false;
               }

               String var5 = null;
               if (var4) {
                  Matcher var6 = ARG.matcher(var2.data);
                  if (var6.find()) {
                     var5 = var6.group(1);
                  }
               }

               String place = var5;
               var var7 = var0.getReference();
               if (var7 != null && var7.isValid()) {
                  var var8 = var7.getStore();
                  World var9 = ((EntityStore)var8.getExternalData()).getWorld();
                  var9.execute(() -> {
                     try {
                        if (!var7.isValid()) {
                           return;
                        }

                        PlayerTownJournalState var6 = (PlayerTownJournalState)var8.getComponent(var7, PlayerTownJournalState.getComponentType());
                        if (var3 && var6 != null) {
                           var6.setHudPreferences(var6.isHudShowTime(), var6.isHudShowDate(), var6.isHudShowGold(), !var6.isHudShowQuests(), var6.getHudStatusPlacement(), var6.getHudStatusX(), var6.getHudStatusY(), var6.getHudQuestPlacement(), var6.getHudQuestX(), var6.getHudQuestY());
                        }

                        if (var4 && place != null) {
                           NoticeLink.unpinPlace(var0.getUuid().toString(), place);
                        }

                        if (var6 != null) {
                           var6.setLastTab(JournalTab.QUESTS);
                           var8.putComponent(var7, PlayerTownJournalState.getComponentType(), var6);
                        }

                        Player var7x = (Player)var8.getComponent(var7, Player.getComponentType());
                        if (var7x != null) {
                           var7x.getPageManager().openCustomPage(var7, var8, new QuestJournalPage(var0));
                        }
                     } catch (Throwable var8x) {
                        warn(var8x);
                     }

                  });
                  return true;
               }

               return true;
            }
         }

         return false;
      } catch (Throwable var10) {
         return false;
      }
   }

   private static void warn(Throwable var0) {
      if (!warned) {
         warned = true;
         ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] journal style: " + String.valueOf(var0));
      }

   }

   static List<String> idsOf(CustomUIEventBinding[] var0) {
      ArrayList<String> var1 = new ArrayList<>();
      if (var0 != null) {
         for(CustomUIEventBinding var5 : var0) {
            if (var5 != null && var5.selector != null && var5.data != null && var5.selector.endsWith(" #Select")) {
               Matcher var6 = QUEST_ID.matcher(var5.data);
               if (var6.find()) {
                  var1.add(var6.group(1));
               }
            }
         }
      }

      return var1;
   }
}
