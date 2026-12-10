package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.Packet;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageEvent;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageEventType;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommand;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommandType;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBinding;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.CustomUIPage;
import com.hypixel.hytale.server.core.entity.entities.player.pages.PageManager;
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bson.BsonDocument;
import org.bson.BsonValue;

final class ShopBuy {
   static final String OLD_UI = "Aetherhaven/ShopSpotBuyPage.ui";
   static final String NEW_UI = "Aetherhaven/ShopBuyPage_Receipt.ui";
   static final String SOUND_QUANTITY = "AetherWalk_Shop_Quantity";
   static final String SOUND_BUY = "AetherWalk_Shop_Buy";
   static final long QUIET_AFTER_BUY_MS = 1500L;
   static final String PAGE_KEY = ".ShopSpotBuyPage";
   static final int SEGS = 24;
   static final int TRACK_WIDTH = 184;
   private static final Map<UUID, Integer> LAST_LEFT = new ConcurrentHashMap<>();
   private static final String RED = "#e8a0a0";
   private static final String BTN_PRICE = "#78540f";
   private static final Map<UUID, Boolean> OURS = new ConcurrentHashMap<>();
   private static final Map<UUID, Integer> LAST_N = new ConcurrentHashMap<>();
   private static final Map<UUID, Boolean> LAST_DISABLED = new ConcurrentHashMap<>();
   private static final Map<UUID, Long> BOUGHT_AT = new ConcurrentHashMap<>();
   private static final Map<UUID, String> LAST_ITEM = new ConcurrentHashMap<>();
   static final Map<UUID, Object[]> THANKS = new ConcurrentHashMap<>();
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   private static boolean warned;

   static void gone(UUID var0) {
      if (var0 != null) {
         OURS.remove(var0);
         LAST_N.remove(var0);
         LAST_DISABLED.remove(var0);
         BOUGHT_AT.remove(var0);
         LAST_ITEM.remove(var0);
         LAST_LEFT.remove(var0);
         THANKS.remove(var0);
      }

   }

   private ShopBuy() {
   }

   static boolean isBuyPage(String var0, CustomUICommand[] var1) {
      if (var0 != null && var0.endsWith(".ShopSpotBuyPage")) {
         return true;
      } else {
         if (var1 != null) {
            for(CustomUICommand var5 : var1) {
               if (var5 != null && var5.type == CustomUICommandType.Append && var5.text != null && "Aetherhaven/ShopSpotBuyPage.ui".equals(var5.text.trim())) {
                  return true;
               }
            }
         }

         return false;
      }
   }

   static Result rewrite(UUID var0, CustomUICommand[] var1, String var2) {
      String var3 = null;
      String var4 = null;
      String var5 = null;
      String var6 = null;
      String var7 = null;

      for(CustomUICommand var11 : var1) {
         if (var11 != null && var11.type == CustomUICommandType.Set && var11.selector != null && var11.data != null) {
            if (var11.selector.endsWith("#ItemLine.TextSpans")) {
               var3 = var11.data;
            } else if (var11.selector.endsWith("#PriceLine.TextSpans")) {
               var4 = var11.data;
            } else if (var11.selector.endsWith("#StockLine.TextSpans")) {
               var5 = var11.data;
            } else if (var11.selector.endsWith("#QtyValue.TextSpans")) {
               var6 = var11.data;
            } else if (var11.selector.endsWith("#BuyBtn.Disabled")) {
               var7 = var11.data;
            }
         }
      }

      Info var16 = parse(var3, var4, var5, var6, var7, var2);
      boolean var17 = false;

      for(CustomUICommand var13 : var1) {
         if (var13 != null && var13.type == CustomUICommandType.Append && var13.text != null && "Aetherhaven/ShopSpotBuyPage.ui".equals(var13.text.trim())) {
            var17 = true;
         }
      }

      if (var17 && var0 != null) {
         OURS.put(var0, var16 != null);
      }

      if (var16 == null) {
         return null;
      } else {
         if (var0 != null && var16.name() != null) {
            LAST_ITEM.put(var0, var16.name());
         }

         if (!var17 && var0 != null && !(Boolean)OURS.getOrDefault(var0, false)) {
            return null;
         } else {
            for(CustomUICommand var26 : var1) {
               if (var26 != null && var26.type == CustomUICommandType.Append && var26.text != null && "Aetherhaven/ShopSpotBuyPage.ui".equals(var26.text.trim())) {
                  var26.text = "Aetherhaven/ShopBuyPage_Receipt.ui";
               }
            }

            UICommandBuilder var20 = new UICommandBuilder();
            apply(var20, var16);
            ArrayList<CustomUICommand> var23 = new ArrayList<>(List.of(var20.getCommands()));
            if (var23.isEmpty()) {
               return null;
            } else {
               boolean var25 = false;
               if (var0 != null) {
                  Integer var27 = var17 ? null : (Integer)LAST_N.get(var0);
                  Long var14 = (Long)BOUGHT_AT.get(var0);
                  boolean var15 = var14 != null && System.currentTimeMillis() - var14 < 1500L;
                  var25 = var27 != null && var27 != var16.n() && !var15;
                  LAST_N.put(var0, var16.n());
                  LAST_LEFT.put(var0, var16.left());
                  LAST_DISABLED.put(var0, var16.disabled());
               }

               return new Result((CustomUICommand[])var23.toArray(new CustomUICommand[0]), var25);
            }
         }
      }
   }

   static boolean onInbound(PlayerRef var0, Packet var1) {
      try {
         if (var0 != null && var1 instanceof CustomPageEvent var2) {
            if (var2.type == CustomPageEventType.Data && var2.data != null) {
               UUID var3 = var0.getUuid();
               int var4 = var2.data.indexOf("\"AfSeg");
               if (var4 >= 0) {
                  if (!(Boolean)OURS.getOrDefault(var3, false)) {
                     return false;
                  }

                  int var5 = var2.data.indexOf(34, var4 + 6);
                  int var6 = Integer.parseInt(var2.data.substring(var4 + 6, var5));
                  int var7 = (Integer)LAST_LEFT.getOrDefault(var3, 1);
                  int var8 = Math.max(1, Math.min(24, var7));
                  int var9 = var7 <= 24 ? var6 + 1 : (int)Math.floor((double)(var6 + 1) * (double)var7 / (double)var8);
                  setAmount(var0, Math.max(1, Math.min(var7, var9)));
                  return true;
               }

               if (!var2.data.contains("\"Buy\"") || !(Boolean)OURS.getOrDefault(var3, false) || (Boolean)LAST_DISABLED.getOrDefault(var3, true)) {
                  return false;
               }

               BOUGHT_AT.put(var3, System.currentTimeMillis());
               THANKS.put(var3, new Object[]{LAST_ITEM.get(var3), System.currentTimeMillis()});
               play(var0, "AetherWalk_Shop_Buy");
               return false;
            }
         }

         return false;
      } catch (Throwable var10) {
         return false;
      }
   }

   private static void setAmount(PlayerRef var0, int var1) {
      var var2 = var0.getReference();
      if (var2 != null && var2.isValid()) {
         World var3 = ((EntityStore)var2.getStore().getExternalData()).getWorld();
         var3.execute(() -> {
            try {
               if (!var2.isValid()) {
                  return;
               }

               var var2x = var2.getStore();
               Player var3x = (Player)var2x.getComponent(var2, Player.getComponentType());
               PageManager var4 = var3x == null ? null : var3x.getPageManager();
               CustomUIPage var5 = var4 == null ? null : var4.getCustomPage();
               if (var5 == null || !var5.getClass().getName().endsWith(".ShopSpotBuyPage")) {
                  return;
               }

               Field var6 = var5.getClass().getDeclaredField("buyBatches");
               var6.setAccessible(true);
               var6.setInt(var5, var1 - 1);
               var4.handleLegacyCustomPageEvent(var2, var2x, new CustomPageEvent(CustomPageEventType.Data, "{\"Action\":\"Inc1\"}"));
            } catch (Throwable var7) {
               if (!warned) {
                  warned = true;
                  ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] shop bar click: " + String.valueOf(var7));
               }
            }

         });
      }
   }

   static CustomUIEventBinding[] barBindings() {
      UIEventBuilder var0 = new UIEventBuilder();

      for(int var1 = 0; var1 < 24; ++var1) {
         var0.addEventBinding(CustomUIEventBindingType.Activating, "#BQH" + var1, (new EventData()).append("Action", "AfSeg" + var1), false);
      }

      return var0.getEvents();
   }

   static void play(PlayerRef var0, String var1) {
      try {
         if (!AetherhavenWalkPlugin.config().shopSounds || !Switches.diamond(var0)) {
            return;
         }

         SoundUtil.playSoundEvent2dToPlayer(var0, var1, SoundCategory.UI);
      } catch (Throwable var3) {
         if (!warned) {
            warned = true;
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] shop sound " + var1 + " could not play: " + String.valueOf(var3));
         }
      }

   }

   private static BsonDocument params(BsonDocument var0) {
      return var0.containsKey("Params") ? var0.get("Params").asDocument() : new BsonDocument();
   }

   static Info parse(String var0, String var1, String var2, String var3, String var4, String var5) {
      try {
         if (var0 != null && var1 != null && var3 != null) {
            BsonDocument var6 = BsonDocument.parse(var0).get("0").asDocument();
            BsonValue var7 = var6.containsKey("MessageParams") ? var6.get("MessageParams").asDocument().get("item") : null;
            String var8 = var7 == null ? null : DialogueWords.plain((new BsonDocument("0", var7)).toJson(), var5);
            if (var8 == null) {
               var8 = DialogueWords.plain(var0, var5);
            }

            if (var8 != null && !var8.isBlank()) {
               BsonDocument var9 = params(BsonDocument.parse(var1).get("0").asDocument());
               if (!var9.containsKey("gold")) {
                  return null;
               } else {
                  String var10 = var9.getString("gold").getValue();
                  int var11 = var9.containsKey("count") ? Integer.parseInt(var9.getString("count").getValue().trim()) : 0;
                  int var12 = 0;
                  boolean var13 = false;
                  if (var2 != null) {
                     BsonDocument var14 = params(BsonDocument.parse(var2).get("0").asDocument());
                     if (var14.containsKey("batches")) {
                        var13 = true;
                        var12 = Integer.parseInt(var14.getString("batches").getValue().trim());
                     } else if (var14.containsKey("n")) {
                        var12 = Integer.parseInt(var14.getString("n").getValue().trim());
                     }
                  }

                  BsonDocument var19 = params(BsonDocument.parse(var3).get("0").asDocument());
                  if (var19.containsKey("n") && var19.containsKey("total")) {
                     int var15 = Integer.parseInt(var19.getString("n").getValue().trim());
                     String var16 = var19.getString("total").getValue().trim();
                     boolean var17 = var4 != null && var4.contains("true");
                     return new Info(var8.trim(), var10, var11, var12, var13, Math.max(1, var15), var16, var17);
                  } else {
                     return null;
                  }
               }
            } else {
               return null;
            }
         } else {
            return null;
         }
      } catch (Throwable var18) {
         return null;
      }
   }

   static int[] segment(int var0, int var1) {
      if (var1 <= 1) {
         return new int[]{0, 184};
      } else {
         double var2 = ((double)184.0F - (double)3.0F * (double)(var1 - 1)) / (double)var1;
         int var4 = (int)Math.round((double)var0 * (var2 + (double)3.0F));
         int var5 = (int)Math.round((double)var0 * (var2 + (double)3.0F) + var2);
         return new int[]{var4, Math.max(1, var5 - var4)};
      }
   }

   static int lit(int var0, int var1, int var2) {
      if (var1 <= 0) {
         return 0;
      } else {
         int var3 = var1 <= 24 ? var0 : (int)Math.ceil((double)var0 * (double)var2 / (double)var1);
         return Math.max(1, Math.min(var2, var3));
      }
   }

   static void apply(UICommandBuilder var0, Info var1) {
      if (NameFont.supports(var1.name())) {
         NameFont.show(var0, "#SBNGlyphs", "SBN", var1.name(), (double)24.0F, (double)252.0F, 32, 0, (String)null);
         var0.set("#SBNGlyphs.Visible", true);
         var0.set("#SBNFallback.Visible", false);
      } else {
         var0.set("#SBNGlyphs.Visible", false);
         var0.set("#SBNFallback.Text", var1.name());
         var0.set("#SBNFallback.Visible", true);
      }

      int var2 = var1.n() * Math.max(1, var1.per());
      boolean var3 = var1.batched() && var1.per() > 1;
      String var4 = String.valueOf(var1.n());
      String var5 = "/" + var1.left();
      int var6 = 19 * var4.length() + 4;
      int var7 = 9 * var5.length() + 6;
      var0.set("#BQNum.Text", var4);
      var0.set("#BQMax.Text", var5);
      var0.setObject("#BQNum.Anchor", anchor((Integer)null, (Integer)null, var6, 30));
      var0.setObject("#BQMax.Anchor", anchor((Integer)null, 11, var7, 18));
      var0.setObject("#BQNumRow.Anchor", anchor((Integer)null, (Integer)null, var6 + var7, 30));
      var0.set("#BQUnit.Text", var3 ? (var1.n() == 1 ? "set of " : "sets of ") + var1.per() + "   (" + var2 + " items)" : (var2 == 1 ? "item" : "items"));
      int var8 = Math.max(1, Math.min(24, var1.left()));
      int var9 = lit(var1.n(), var1.left(), var8);

      for(int var10 = 0; var10 < 24; ++var10) {
         if (var10 < var8) {
            int[] var11 = segment(var10, var8);
            var0.setObject("#BQ" + var10 + ".Anchor", anchor(var11[0], 0, var11[1], 12));
            var0.setObject("#BL" + var10 + ".Anchor", anchor(var11[0], 0, var11[1], 12));
            var0.setObject("#BQH" + var10 + ".Anchor", anchor(var11[0] - 1, -3, var11[1] + 2, 18));
         }

         var0.set("#BQH" + var10 + ".Visible", var10 < var8);
         var0.set("#BQ" + var10 + ".Visible", var10 < var8);
         var0.set("#BL" + var10 + ".Visible", var10 < var9);
      }

      var0.set("#BQUnitPrice.Text", var1.gold());
      int var12 = 13 * var1.gold().length() + 6;
      var0.setObject("#BQUnitPrice.Anchor", anchor((Integer)null, (Integer)null, var12, 26));
      var0.setObject("#BQPriceBox.Anchor", anchor((Integer)null, (Integer)null, var12 + 26, 26));
      int var10002 = var1.n();
      var0.set("#BQMult.Text", "x " + var10002);
      var0.set("#BQBtnPrice.Text", var1.total());
      var0.setObject("#BQBtnPrice.Anchor", anchor((Integer)null, (Integer)null, 11 * var1.total().length() + 6, 38));
      var0.set("#BQBtnPrice.Style.TextColor", var1.disabled() ? "#e8a0a0" : "#78540f");
      var0.set("#BQNote.Visible", var1.disabled());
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

   static record Info(String name, String gold, int per, int left, boolean batched, int n, String total, boolean disabled) {
   }

   static record Result(CustomUICommand[] extras, boolean amountChanged) {
   }
}
