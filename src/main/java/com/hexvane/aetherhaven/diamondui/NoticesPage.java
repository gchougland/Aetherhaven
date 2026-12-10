package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.hud.AetherhavenCalendar;
import com.hexvane.aetherhaven.ui.NpcPortraitProvider;
import com.hexvane.aetherhaven.ui.PlayerTownJournalState;
import com.hexvane.aetherhaven.ui.QuestBoardPage;
import com.hexvane.aetherhaven.ui.QuestJournalPage;
import com.hexvane.aetherhaven.ui.PlayerTownJournalState.JournalTab;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.Packet;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageEvent;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageEventType;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.PatchStyle;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.DoubleFunction;

final class NoticesPage extends InteractiveCustomUIPage<NoticesPage.Data> {
   static final String UI = "Aetherhaven/NoticesPage_Walk.ui";
   static final String CARD = "Aetherhaven/NoticeCard_Walk.ui";
   static final String ACTION_JOURNAL = "AFJournal";
   static final String ACTION_OPEN = "AFNotices";
   static final String WALL = "#NScroll #Wall";
   static final int PAD_X = 10;
   static final int PAD_Y = 12;
   static final String[] SEASONS = new String[]{"Spring", "Summer", "Autumn", "Winter"};
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   private static boolean warned;
   private int offset;
   private String townId;
   private List<String[]> shown = new ArrayList<>();
   private static final String TEX = "Aetherhaven/AetherWalk/";
   private static final String CARD_COLOUR = "#0c1113";
   private static final String[] INFO_LABELS = new String[]{"What it is", "The land", "Where"};
   private static final Set<String> OWN_VISIBILITY = Set.of("NBody", "NDim", "NNew", "NToday", "NCin", "NHead", "NHeadC", "NMask", "NRing", "NPic", "NBlk");

   NoticesPage(PlayerRef var1) {
      super(var1, CustomPageLifetime.CanDismissOrCloseThroughInteraction, NoticesPage.Data.CODEC);
   }

   static void open(PlayerRef var0) {
      try {
         var var1 = var0.getReference();
         if (var1 == null || !var1.isValid()) {
            return;
         }

         var var2 = var1.getStore();
         World var3 = ((EntityStore)var2.getExternalData()).getWorld();
         var3.execute(() -> {
            try {
               if (!var1.isValid()) {
                  return;
               }

               Player var3x = (Player)var2.getComponent(var1, Player.getComponentType());
               if (var3x != null) {
                  var3x.getPageManager().openCustomPage(var1, var2, new NoticesPage(var0));
               }
            } catch (Throwable var4) {
               warn(var4);
            }

         });
      } catch (Throwable var4) {
         warn(var4);
      }

   }

   static void openJournal(PlayerRef var0) {
      try {
         var var1 = var0.getReference();
         if (var1 == null || !var1.isValid()) {
            return;
         }

         var var2 = var1.getStore();
         World var3 = ((EntityStore)var2.getExternalData()).getWorld();
         var3.execute(() -> {
            try {
               if (!var1.isValid()) {
                  return;
               }

               PlayerTownJournalState var4 = (PlayerTownJournalState)var2.getComponent(var1, PlayerTownJournalState.getComponentType());
               Player var5 = (Player)var2.getComponent(var1, Player.getComponentType());
               if (var4 != null && var5 != null && var4.getActiveTownId() != null) {
                  var4.setLastTab(JournalTab.QUESTS);
                  var2.putComponent(var1, PlayerTownJournalState.getComponentType(), var4);
                  var5.getPageManager().openCustomPage(var1, var2, new QuestJournalPage(var0));
                  return;
               }

               String var6 = NoticeLink.townId(var3, var0.getUuid().toString());
               if (var6 != null) {
                  try {
                     QuestJournalPage.openTown(var1, var2, var0, UUID.fromString(var6));
                     return;
                  } catch (IllegalArgumentException var8) {
                  }
               }

               Player var7 = (Player)var2.getComponent(var1, Player.getComponentType());
               if (var7 != null) {
                  var7.getPageManager().openCustomPage(var1, var2, new QuestJournalPage(var0));
               }
            } catch (Throwable var9) {
               warn(var9);
            }

         });
      } catch (Throwable var4) {
         warn(var4);
      }

   }

   static boolean onInbound(PlayerRef var0, Packet var1) {
      try {
         if (var0 != null && var1 instanceof CustomPageEvent var2) {
            if (var2.type == CustomPageEventType.Data && var2.data != null) {
               if (var2.data.contains("\"AFJournal\"")) {
                  openJournal(var0);
                  return true;
               }

               if (!var2.data.contains("\"AFNotices\"")) {
                  return false;
               }

               open(var0);
               return true;
            }
         }

         return false;
      } catch (Throwable var3) {
         return false;
      }
   }

   public void build(Ref<EntityStore> var1, UICommandBuilder var2, UIEventBuilder var3, Store<EntityStore> var4) {
      var2.append("Aetherhaven/NoticesPage_Walk.ui");
      var3.addEventBinding(CustomUIEventBindingType.Activating, "#AFTabs #AFTabQ", EventData.of("Action", "Quests"), false);
      var3.addEventBinding(CustomUIEventBindingType.Activating, "#AFTabs #AFTabJ", EventData.of("Action", "Journal"), false);

      for(int var5 = 0; var5 < 7; ++var5) {
         var3.addEventBinding(CustomUIEventBindingType.Activating, "#NDay" + var5, EventData.of("Action", "Day").append("Arg", String.valueOf(var5)), false);
      }

      World var6 = ((EntityStore)var4.getExternalData()).getWorld();
      this.header(var2, var6, var4);
      this.fill(var2, var3, var6, var4);
   }

   public void handleDataEvent(Ref<EntityStore> var1, Store<EntityStore> var2, Data var3) {
      try {
         if (var3 == null || var3.action == null) {
            return;
         }

         World var4 = ((EntityStore)var2.getExternalData()).getWorld();
         switch (var3.action) {
            case "Quests":
               Player var13 = (Player)var2.getComponent(var1, Player.getComponentType());
               if (var13 != null) {
                  var13.getPageManager().openCustomPage(var1, var2, new QuestBoardPage(this.playerRef));
               }
               break;
            case "Journal":
               openJournal(this.playerRef);
               break;
            case "Pin":
               int var12 = Integer.parseInt(var3.arg == null ? "-1" : var3.arg.trim());
               if (var12 >= 0 && var12 < this.shown.size()) {
                  String var15 = NoticeLayout.get((String[])this.shown.get(var12), 10);
                  if (var15.startsWith("locate:")) {
                     String var17 = NoticeLink.act(var4, this.playerRef.getUuid().toString(), "pin:" + var15.substring(7));
                     if (var17 != null && !var17.isBlank()) {
                        this.playerRef.sendMessage(Message.raw("[Notice board] " + var17));
                     }
                  }
               }
               break;
            case "Day":
               int var11 = Integer.parseInt(var3.arg == null ? "6" : var3.arg.trim());
               this.offset = Math.max(-6, Math.min(0, var11 - 6));
               UICommandBuilder var14 = new UICommandBuilder();
               UIEventBuilder var16 = new UIEventBuilder();
               var14.clear("#NScroll #Wall");
               this.fill(var14, var16, var4, var2);
               this.sendUpdate(var14, var16, false);
               break;
            case "Tear":
               int var7 = Integer.parseInt(var3.arg == null ? "-1" : var3.arg.trim());
               if (var7 >= 0 && var7 < this.shown.size()) {
                  String var8 = NoticeLayout.get((String[])this.shown.get(var7), 10);
                  String var9 = var8.isEmpty() ? null : NoticeLink.act(var4, this.playerRef.getUuid().toString(), var8);
                  if (var9 != null && !var9.isBlank()) {
                     this.playerRef.sendMessage(Message.raw("[Notice board] " + var9));
                  }
               }
         }
      } catch (Throwable var10) {
         warn(var10);
      }

   }

   private void header(UICommandBuilder var1, World var2, Store<EntityStore> var3) {
      try {
         LocalDateTime var4 = gameTime(var3);
         AetherhavenCalendar.CalendarDate var5 = AetherhavenCalendar.from(var4);
         int var6 = Math.max(0, Math.min(3, var5.season().ordinal()));
         var1.set("#NYear.Text", "Year " + var5.year());
         var1.set("#NDia.Visible", true);
         var1.setObject("#NDia.Background", (new PatchStyle(Value.of("Aetherhaven/AetherWalk/WDia.png"))).setColor(Value.of(InfoHud.diaTint(var6))));

         for(int var7 = 0; var7 < 4; ++var7) {
            String var10001 = SEASONS[var7];
            var1.set("#NIco" + var10001 + ".Visible", var7 == var6);
            var10001 = SEASONS[var7];
            var1.set("#NDate" + var10001 + ".Visible", var7 == var6);
         }

         String var10 = "#NDate" + SEASONS[var6] + ".Text";
         String var10002 = SEASONS[var6];
         var1.set(var10, var10002 + " " + var5.dayOfSeason());
      } catch (Throwable var8) {
         warn(var8);
      }

   }

   private static LocalDateTime gameTime(Store<EntityStore> var0) {
      try {
         WorldTimeResource var1 = (WorldTimeResource)var0.getResource(WorldTimeResource.getResourceType());
         if (var1 != null) {
            return var1.getGameDateTime();
         }
      } catch (Throwable var2) {
      }

      return LocalDateTime.of(LocalDate.ofEpochDay(0L), LocalTime.NOON);
   }

   private void fill(UICommandBuilder var1, UIEventBuilder var2, World var3, Store<EntityStore> var4) {
      String var5 = this.playerRef.getUuid().toString();
      long var6 = NoticeLink.today(var3);
      if (this.townId == null) {
         this.townId = NoticeLink.townId(var3, var5);
      }

      for(int var8 = 0; var8 < 7; ++var8) {
         boolean var9 = var8 - 6 == this.offset;
         String var10 = "";
         if (var6 != Long.MIN_VALUE) {
            try {
               var10 = String.valueOf(AetherhavenCalendar.from(LocalDateTime.of(LocalDate.ofEpochDay(var6 + (long)(var8 - 6)), LocalTime.NOON)).dayOfSeason());
            } catch (Throwable var14) {
               var10 = "";
            }
         }

         var1.set("#NDayLbl" + var8 + ".Text", var10);
         var1.set("#NDayLblOn" + var8 + ".Text", var10);
         var1.set("#NDayLbl" + var8 + ".Visible", !var9);
         var1.set("#NDayLblOn" + var8 + ".Visible", var9);
         var1.set("#NDayDot" + var8 + ".Visible", !var9);
         var1.set("#NDayDotOn" + var8 + ".Visible", var9);
         var1.set("#NDayOn" + var8 + ".Visible", var9);
      }

      this.shown = new ArrayList<>();
      if (this.townId != null && var6 != Long.MIN_VALUE) {
         for(String[] var11 : NoticeLink.board(this.townId, var5, var6 + (long)this.offset)) {
            this.shown.add(NoticeLayout.clean(var11));
         }
      }

      var1.set("#NEmpty.Visible", this.shown.isEmpty());
      NoticeLayout.Board var16 = NoticeLayout.board(this.shown);
      this.shown = var16.kept();
      NoticeLayout.Wall var18 = var16.wall();
      var1.setObject("#NScroll #Wall.Anchor", anchor(0, 0, 1098, var18.height() + 24));
      ArrayList<String> var20 = new ArrayList<>();

      for(NoticeLayout.Card var12 : var18.cards()) {
         String[] var13 = (String[])this.shown.get(var12.index);
         var1.append("#NScroll #Wall", "Aetherhaven/NoticeCard_Walk.ui");
         this.card(var1, var2, "#NScroll #Wall[" + var12.index + "]", var12, var13);
         var20.add(NoticeLayout.get(var13, 0));
      }

      if (this.townId != null && !var20.isEmpty()) {
         NoticeLink.markSeen(this.townId, var5, (String[])var20.toArray(new String[0]));
      }

   }

   private static PatchStyle picture(String var0, String var1) {
      PatchStyle var2 = new PatchStyle(Value.of("Aetherhaven/AetherWalk/" + var0 + ".png"));
      return var1 == null ? var2 : var2.setColor(Value.of(var1));
   }

   private static PatchStyle colour(String var0) {
      return (new PatchStyle()).setColor(Value.of(var0));
   }

   private void card(UICommandBuilder var1, UIEventBuilder var2, String var3, NoticeLayout.Card var4, String[] var5) {
      boolean var6 = "1".equals(NoticeLayout.get(var5, 12));
      var1.setObject(var3 + ".Anchor", anchor(var4.x + 10, var4.y + 12, var4.w, var4.h));
      var1.setObject(var3 + " #NBody.Anchor", anchor(0, 0, var4.w, var4.h));

      for(var var8 : var4.r.entrySet()) {
         NoticeLayout.Rect var9 = (NoticeLayout.Rect)var8.getValue();
         String var10 = ((String)var8.getKey()).equals("NTop") ? "NTop" + NoticeLayout.barIndex(var4.bar) : (String)var8.getKey();
         var1.setObject(var3 + " #" + var10 + ".Anchor", anchor(var9.x(), var9.y(), var9.w(), var9.h()));
         if (!OWN_VISIBILITY.contains(var8.getKey())) {
            var1.set(var3 + " #" + var10 + ".Visible", true);
         }
      }

      var1.set(var3 + " #NDim.Visible", var6);
      var1.set(var3 + " #NNew.Visible", "1".equals(NoticeLayout.get(var5, 9)));
      var1.set(var3 + " #NToday.Visible", var4.r.containsKey("NToday"));
      var1.set(var3 + " #NIcon.Visible", true);
      var1.setObject(var3 + " #NIcon.Background", picture("NB_K_" + var4.icon, var4.bar));
      var1.set(var3 + " #NLabel.Text", NoticeLayout.get(var5, 2));
      var1.set(var3 + " #NLabel.Style.TextColor", var6 ? "#8f866e" : NoticeLayout.mix("#beb08c", var4.bar, 0.45));
      String var21 = NoticeLayout.shortTill(NoticeLayout.get(var5, 8));
      if (!var4.tillBelow) {
         var1.set(var3 + " #NTill.Text", var21);
      } else {
         var1.set(var3 + " #NTillB.Text", var21);
      }

      if (var4.tint != null) {
         var1.setObject(var3 + " #NTint.Background", colour(var4.tint));
      }

      if (var4.tintFrame != null) {
         for(String var11 : new String[]{"NFrameT", "NFrameB", "NFrameL", "NFrameR"}) {
            var1.setObject(var3 + " #" + var11 + ".Background", colour(var4.tintFrame));
         }
      }

      String var23 = NoticeLayout.get(var5, 3);
      String var25 = NoticeLayout.get(var5, 4);
      boolean var27 = var4.r.containsKey("NCin") && var4.cinzel && NameFont.enabled();
      boolean var28 = var4.r.containsKey("NHeadC");
      if (var4.r.containsKey("NHead")) {
         var1.set(var3 + " #NHead.Visible", true);
         var1.set(var3 + " #NHead.Text", var23);
      }

      if (var28 && !var27) {
         var1.set(var3 + " #NHeadC.Visible", true);
         var1.set(var3 + " #NHeadC.Text", var23);
      }

      if (var27) {
         String var12 = var4.look == NoticeLayout.Look.SALE ? "#ffd9c4" : "#f0d58a";
         NoticeLayout.Rect var13 = var4.get("NCin");
         var1.set(var3 + " #NCin.Visible", true);
         var1.set(var3 + " #NCin #NCinG.Visible", true);
         NameFont.show(var1, var3 + " #NCin #NCinG", "NG", var23, (double)22.0F, (double)var13.w(), 36, 0, var12, (double)0.0F, (DoubleFunction<String>)null, 24);
      }

      NoticeLayout.Rect var29 = var4.get("NText");
      NoticeLayout.Rect var30 = var4.get("NTextC");
      var1.set(var3 + " #NText.Text", var29 == null ? var25 : NoticeLayout.fitLines(var25, var29.w(), (double)14.0F, (double)1.0F, Math.max(1, var4.textLines)));
      var1.set(var3 + " #NTextC.Text", var30 == null ? var25 : NoticeLayout.fitLines(var25, var30.w(), (double)13.0F, (double)1.0F, Math.max(1, var4.textLines)));
      var var14 = NoticeLayout.items(var5);
      if (var4.look == NoticeLayout.Look.FRESH || var4.look == NoticeLayout.Look.SALE) {
         advert(var1, var3, var4, (String[])var14.get(0), var5);
      }

      if (var4.look == NoticeLayout.Look.STOCK) {
         stock(var1, var3, var4, var14);
      }

      if (var4.look == NoticeLayout.Look.RUMOUR) {
         rumour(var1, var3, var4);
      }

      if (var4.block != null) {
         var1.set(var3 + " #NBlk.Visible", true);
         var1.setObject(var3 + " #NBlk #NBlkBar.Background", colour(seasonColour(var4.block[0])));
         var1.set(var3 + " #NBlk #NBlkS.Text", var4.block[0]);
         var1.set(var3 + " #NBlk #NBlkD.Text", var4.block[1]);
         var1.set(var3 + " #NBlk #NBlkI.Text", var4.block[2]);
      }

      String var15 = NoticeLayout.get(var5, 6);
      NoticeLayout.Rect var16 = var4.get("NSign");
      var1.set(var3 + " #NSign.Text", var4.look == NoticeLayout.Look.SALE && var16 != null ? NoticeLayout.fitLines(var15, var16.w(), (double)13.0F, (double)1.0F, 1) : var15);
      var1.set(var3 + " #NSign.Style.HorizontalAlignment", var4.signAlign);
      String var17 = NoticeLayout.get(var5, 7);
      if (!var17.isEmpty() && var4.r.containsKey("NPic")) {
         var1.set(var3 + " #NPic.Visible", true);
         var1.set(var3 + " #NPic.AssetPath", NpcPortraitProvider.portraitPathForFilename(var17));
         var1.set(var3 + " #NMask.Visible", true);
         var1.setObject(var3 + " #NMask.Background", picture("NB_PortMask", var4.tint != null ? var4.tint : "#0c1113"));
         var1.set(var3 + " #NRing.Visible", true);
      }

      String var18 = NoticeLayout.get(var5, 10);
      if (!var18.isEmpty() && var4.r.containsKey("NTearBtn")) {
         boolean var19 = "1".equals(NoticeLayout.get(var5, 19));
         String var20 = var19 ? "On your map" : tearLabel(var18);
         var1.set(var3 + " #NTearBtn.Visible", true);
         if (var4.stub) {
            var1.set(var3 + " #NStubLbl.Text", var20);
            var1.setObject(var3 + " #NStubIcon.Background", picture(var18.startsWith("locate:") ? "NB_K_rumour" : "NB_K_request", var19 ? "#8f866e" : "#d6b46a"));
         } else {
            var1.set(var3 + " #NStripLbl.Text", var20);
         }

         var2.addEventBinding(CustomUIEventBindingType.Activating, var3 + " #NTearBtn", EventData.of("Action", "Tear").append("Arg", String.valueOf(var4.index)), false);
         if (var4.r.containsKey("NPinBtn")) {
            var1.set(var3 + " #NPinBtn.Visible", true);
            var1.set(var3 + " #NPinLbl.Visible", true);
            var2.addEventBinding(CustomUIEventBindingType.Activating, var3 + " #NPinBtn", EventData.of("Action", "Pin").append("Arg", String.valueOf(var4.index)), false);
         }
      }

   }

   private static String seasonColour(String var0) {
      String var10000;
      switch (var0 == null ? "" : var0.toUpperCase(Locale.ROOT)) {
         case "SPRING" -> var10000 = "#8fd694";
         case "SUMMER" -> var10000 = "#ffb454";
         case "AUTUMN" -> var10000 = "#e2704a";
         case "WINTER" -> var10000 = "#9fd3f2";
         default -> var10000 = "#d6b46a";
      }

      return var10000;
   }

   private static void advert(UICommandBuilder var0, String var1, NoticeLayout.Card var2, String[] var3, String[] var4) {
      boolean var5 = var2.look == NoticeLayout.Look.SALE;
      var0.set(var1 + " #NItemIcon.ItemId", var3[0]);
      var0.setObject(var1 + " #NGlow.Background", picture("ShopGlow", var5 ? "#d9503f" : "#e0b84a"));
      String[] var6 = NoticeLayout.priceParts(var3[2]);
      String var7 = var6 == null ? var3[2] : var6[0];
      String var8 = var6 == null ? "" : var6[1];
      if (!var5) {
         var0.setObject(var1 + " #NBadge.Background", picture("NB_Dia", "#e0b84a"));
         var0.set(var1 + " #NBadgeNum.Text", var7);
         var0.set(var1 + " #NBadgeSub.Text", var6 == null ? "" : (var6[0].equals("1") ? "coin" : "coins"));
         var0.set(var1 + " #NBadgeFor.Text", var8.isEmpty() ? "" : "for " + var8);
         var0.set(var1 + " #NBadgeFor.Visible", !var8.isEmpty());
      } else {
         String[] var9 = NoticeLayout.salePrice(var4);
         var0.set(var1 + " #NPrice.Text", var9[0]);
         var0.set(var1 + " #NPrice.Style.HorizontalAlignment", "Center");
         var0.set(var1 + " #NOld.Style.HorizontalAlignment", "Center");
         var0.set(var1 + " #NOld.Visible", !var9[1].isEmpty());
         var0.set(var1 + " #NOldLine.Visible", !var9[1].isEmpty());
         if (!var9[1].isEmpty()) {
            var0.set(var1 + " #NOld.Text", var9[1]);
         }

      }
   }

   private static void stock(UICommandBuilder var0, String var1, NoticeLayout.Card var2, List<String[]> var3) {
      for(int var4 = 0; var4 < 5 && var4 < var3.size() && var2.r.containsKey("NRowN" + var4); ++var4) {
         String[] var5 = (String[])var3.get(var4);
         String[] var6 = NoticeLayout.priceParts(var5[2]);
         boolean var7 = !var5[4].isEmpty();
         var0.set(var1 + " #NRowI" + var4 + ".ItemId", var5[0]);
         var0.set(var1 + " #NRowN" + var4 + ".Text", var5[1] + (var6 != null && !var6[1].isEmpty() ? " x" + var6[1] : ""));
         var0.set(var1 + " #NRowP" + var4 + ".Text", var6 == null ? var5[2] : var6[0]);
         var0.set(var1 + " #NRowS" + var4 + ".Visible", var7);
         if (var7) {
            var0.set(var1 + " #NRowS" + var4 + ".Text", "-" + var5[4] + "%");
         }
      }

   }

   private static void rumour(UICommandBuilder var0, String var1, NoticeLayout.Card var2) {
      if (var2.info != null) {
         for(int var3 = 0; var3 < 3; ++var3) {
            if (var2.r.containsKey("NInfoV" + var3)) {
               String var4 = var2.info[var3].replace(", about ", ", ").trim();
               var0.set(var1 + " #NInfoL" + var3 + ".Text", INFO_LABELS[var3]);
               var0.set(var1 + " #NInfoV" + var3 + ".Text", fitText(var4, 186, (double)14.0F, 1.1));
            }
         }

      }
   }

   static String fitText(String var0, int var1, double var2, double var4) {
      if (var0 != null && !(NoticeLayout.width(var0, var2, var4) <= (double)var1)) {
         String var6;
         for(var6 = var0; var6.length() > 1 && NoticeLayout.width(var6 + "...", var2, var4) > (double)var1; var6 = var6.substring(0, var6.length() - 1)) {
         }

         return var6.stripTrailing() + "...";
      } else {
         return var0 == null ? "" : var0;
      }
   }

   static String tearLabel(String var0) {
      return var0 != null && var0.startsWith("locate:") ? "Note the place" : "Take note";
   }

   private static Anchor anchor(int var0, int var1, int var2, int var3) {
      Anchor var4 = new Anchor();
      var4.setLeft(Value.of(var0));
      var4.setTop(Value.of(var1));
      var4.setWidth(Value.of(var2));
      var4.setHeight(Value.of(var3));
      return var4;
   }

   private static void warn(Throwable var0) {
      if (!warned) {
         warned = true;
         ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] notices page: " + String.valueOf(var0));
      }

   }

   static String lower(String var0) {
      return var0 == null ? "" : var0.toLowerCase(Locale.ROOT);
   }

   static final class Data {
      static final BuilderCodec<Data> CODEC;
      String action;
      String arg;

      static {
         CODEC = BuilderCodec.builder(Data.class, Data::new).append(new KeyedCodec<>("Action", Codec.STRING), (var0, var1) -> var0.action = var1, (var0) -> var0.action).add().append(new KeyedCodec<>("Arg", Codec.STRING), (var0, var1) -> var0.arg = var1, (var0) -> var0.arg).add().build();
      }
   }
}
