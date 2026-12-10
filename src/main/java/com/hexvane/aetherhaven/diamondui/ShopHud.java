package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.Packet;
import com.hypixel.hytale.protocol.packets.interface_.CustomHud;
import com.hypixel.hytale.protocol.packets.interface_.CustomPage;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommand;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommandType;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBinding;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bson.BsonDocument;
import org.bson.BsonValue;

final class ShopHud {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   static final String HUD_ID = "AetherhavenShopSpot";
   static final String OLD_UI = "Aetherhaven/ShopSpotStatusHud.ui";
   static final String NEW_UI = "Aetherhaven/ShopHud_Medallion.ui";
   private static final Pattern ITEM_KEY = Pattern.compile("^(?:server\\.)?items\\.(.+)\\.name$");
   private static volatile boolean started;
   private static volatile boolean warned;

   private ShopHud() {
   }

   static synchronized void start() {
      if (!started) {
         started = true;

         try {
            PacketAdapters.registerOutbound(ShopHud::onOutbound);
            PacketAdapters.registerInbound(ShopBuy::onInbound);
            TitlePlate.start();
         } catch (Throwable var1) {
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] shop tooltip style off: " + String.valueOf(var1));
         }
      }

   }

   private static boolean enabled() {
      try {
         return AetherhavenWalkPlugin.config().shopHud;
      } catch (Throwable var1) {
         return true;
      }
   }

   static boolean onOutbound(PlayerRef var0, Packet var1) {
      if (var1 instanceof CustomHud var2) {
         if ("AetherhavenShopSpot".equals(var2.hudId) && var2.commands != null) {
            try {
               if (enabled() && Switches.diamond(var0)) {
                  var2.commands = join(var2.commands, rewrite(var2.commands, var0 == null ? null : var0.getLanguage()));
                  return false;
               }

               return false;
            } catch (Throwable var9) {
               warn(var9);
               return false;
            }
         }
      }

      if (var1 instanceof CustomPage var3) {
         if (var3.commands != null && ShopBuy.isBuyPage(var3.key, var3.commands)) {
            try {
               if (!enabled() || !Switches.diamond(var0)) {
                  return false;
               }

               boolean var4 = false;

               for(CustomUICommand var8 : var3.commands) {
                  if (var8 != null && var8.type == CustomUICommandType.Append && var8.text != null && "Aetherhaven/ShopSpotBuyPage.ui".equals(var8.text.trim())) {
                     var4 = true;
                  }
               }

               ShopBuy.Result var11 = ShopBuy.rewrite(var0 == null ? null : var0.getUuid(), var3.commands, var0 == null ? null : var0.getLanguage());
               if (var11 != null) {
                  var3.commands = join(var3.commands, var11.extras());
                  if (var4) {
                     CustomUIEventBinding[] var12 = ShopBuy.barBindings();
                     CustomUIEventBinding[] var13 = var3.eventBindings == null ? new CustomUIEventBinding[0] : var3.eventBindings;
                     CustomUIEventBinding[] var14 = new CustomUIEventBinding[var13.length + var12.length];
                     System.arraycopy(var13, 0, var14, 0, var13.length);
                     System.arraycopy(var12, 0, var14, var13.length, var12.length);
                     var3.eventBindings = var14;
                  }

                  if (var11.amountChanged()) {
                     ShopBuy.play(var0, "AetherWalk_Shop_Quantity");
                  }
               }
            } catch (Throwable var10) {
               warn(var10);
            }
         }
      }

      return false;
   }

   private static CustomUICommand[] join(CustomUICommand[] var0, CustomUICommand[] var1) {
      if (var1 == null) {
         return var0;
      } else {
         CustomUICommand[] var2 = new CustomUICommand[var0.length + var1.length];
         System.arraycopy(var0, 0, var2, 0, var0.length);
         System.arraycopy(var1, 0, var2, var0.length, var1.length);
         return var2;
      }
   }

   private static void warn(Throwable var0) {
      if (!warned) {
         warned = true;
         ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] shop style: " + String.valueOf(var0));
      }

   }

   static CustomUICommand[] rewrite(CustomUICommand[] var0, String var1) {
      String var2 = null;
      String var3 = null;
      String var4 = null;
      boolean var5 = false;

      for(CustomUICommand var9 : var0) {
         if (var9 != null) {
            if (var9.type == CustomUICommandType.Append && var9.text != null && "Aetherhaven/ShopSpotStatusHud.ui".equals(var9.text.trim())) {
               var9.text = "Aetherhaven/ShopHud_Medallion.ui";
               var5 = true;
            } else if (var9.type == CustomUICommandType.Set && var9.selector != null && var9.data != null) {
               if (var9.selector.endsWith("#ItemLine.TextSpans")) {
                  var2 = var9.data;
               } else if (var9.selector.endsWith("#PriceLine.TextSpans")) {
                  var3 = var9.data;
               } else if (var9.selector.endsWith("#StockLine.TextSpans")) {
                  var4 = var9.data;
               }
            }
         }
      }

      if (var2 == null && var3 == null && var4 == null) {
         return null;
      } else {
         Info var11 = parse(var2, var3, var4, var1);
         UICommandBuilder var12 = new UICommandBuilder();
         if (var11 == null) {
            var12.set("#ShopLegacy.Visible", true);
         } else {
            apply(var12, var11);
         }

         ArrayList<CustomUICommand> var13 = new ArrayList<>(List.of(var12.getCommands()));
         return var13.isEmpty() ? null : (CustomUICommand[])var13.toArray(new CustomUICommand[0]);
      }
   }

   static Info parse(String var0, String var1, String var2, String var3) {
      try {
         String var4 = null;
         String var5 = null;
         if (var0 != null) {
            BsonDocument var6 = BsonDocument.parse(var0).get("0").asDocument();
            BsonDocument var7 = var6.containsKey("MessageParams") ? var6.get("MessageParams").asDocument() : null;
            BsonValue var8 = var7 == null ? null : var7.get("item");
            if (var8 != null) {
               var4 = DialogueWords.plain((new BsonDocument("0", var8)).toJson(), var3);
               if (var8.isDocument() && var8.asDocument().containsKey("MessageId")) {
                  Matcher var9 = ITEM_KEY.matcher(var8.asDocument().getString("MessageId").getValue());
                  if (var9.matches()) {
                     var5 = var9.group(1);
                  }
               }
            }

            if (var4 == null) {
               var4 = DialogueWords.plain(var0, var3);
            }
         }

         if (var5 == null && var4 != null) {
            var5 = DialogueWords.itemIdForName(var4);
         }

         String var13 = null;
         int var14 = 0;
         if (var1 != null) {
            BsonDocument var15 = BsonDocument.parse(var1).get("0").asDocument();
            BsonDocument var17 = var15.containsKey("Params") ? var15.get("Params").asDocument() : new BsonDocument();
            if (var17.containsKey("gold")) {
               var13 = var17.getString("gold").getValue();
            }

            if (var17.containsKey("count")) {
               var14 = Integer.parseInt(var17.getString("count").getValue().trim());
            }
         }

         int var16 = 0;
         boolean var18 = false;
         if (var2 != null) {
            BsonDocument var10 = BsonDocument.parse(var2).get("0").asDocument();
            BsonDocument var11 = var10.containsKey("Params") ? var10.get("Params").asDocument() : new BsonDocument();
            if (var11.containsKey("batches")) {
               var18 = true;
               var16 = Integer.parseInt(var11.getString("batches").getValue().trim());
            } else if (var11.containsKey("n")) {
               var16 = Integer.parseInt(var11.getString("n").getValue().trim());
            }
         }

         return var4 != null && !var4.isBlank() && var13 != null ? new Info(var4.trim(), var5, var13, var14, var16, var18) : null;
      } catch (Throwable var12) {
         return null;
      }
   }

   static String icon(String var0) {
      try {
         Item var1 = var0 == null ? null : (Item)Item.getAssetMap().getAsset(var0);
         String var2 = var1 == null ? null : var1.getIcon();
         return var2 != null && !var2.isBlank() ? var2 : null;
      } catch (Throwable var3) {
         return null;
      }
   }

   static boolean cinzel() {
      try {
         return AetherhavenWalkPlugin.config().shopHudCinzelName;
      } catch (Throwable var1) {
         return false;
      }
   }

   static int bottom() {
      try {
         return AetherhavenWalkPlugin.config().shopHudBottom;
      } catch (Throwable var1) {
         return 160;
      }
   }

   static void apply(UICommandBuilder var0, Info var1) {
      Anchor var2 = new Anchor();
      var2.setLeft(Value.of(0));
      var2.setRight(Value.of(0));
      var2.setBottom(Value.of(bottom()));
      var2.setHeight(Value.of(124));
      var0.setObject("#ShopWrap.Anchor", var2);
      boolean var3 = cinzel() && NameFont.supports(var1.name());
      if (var3) {
         NameFont.show(var0, "#SHNameGlyphs", "SHN", var1.name(), (double)25.0F, (double)270.0F, 34, 0, (String)null);
         var0.set("#SHNameGlyphs.Visible", true);
         var0.set("#SHNameFallback.Visible", false);
      } else {
         var0.set("#SHNameGlyphs.Visible", false);
         var0.set("#SHNameFallback.Text", var1.name());
         var0.set("#SHNameFallback.Visible", true);
      }

      String var4 = icon(var1.itemId());
      if (var4 != null) {
         var0.set("#ShopIcon.AssetPath", var4);
      }

      var0.set("#ShopIcon.Visible", var4 != null);
      Anchor var5 = new Anchor();
      var5.setWidth(Value.of(11 * var1.gold().length() + 5));
      var5.setHeight(Value.of(24));
      var0.setObject("#ShopPriceNum.Anchor", var5);
      var0.set("#ShopPriceNum.Text", var1.gold());
      var0.set("#ShopPriceFor.Text", var1.count() > 1 ? "for " + var1.count() : "each");
      var0.set("#ShopStock.Text", var1.batched() ? var1.left() + (var1.left() == 1 ? " lot left" : " lots left") : var1.left() + " left");
   }

   static record Info(String name, String itemId, String gold, int count, int left, boolean batched) {
   }
}
