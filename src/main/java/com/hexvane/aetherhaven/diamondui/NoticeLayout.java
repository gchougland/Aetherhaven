package com.hexvane.aetherhaven.diamondui;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class NoticeLayout {
   static final int COLS = 4;
   static final int CELL_W = 258;
   static final int CELL_H = 188;
   static final int GAP_X = 18;
   static final int GAP_Y = 17;
   static final int COL_STEP = 276;
   static final int ROW_STEP = 205;
   static final int WIDE_W = 534;
   static final int TALL_H = 393;
   static final int WALL_W = 1088;
   static final int WALL_MIN_H = 598;
   static final int TEXT_LINE = 20;
   static final int STUB_W = 66;
   static final int MAX_ROWS = 5;
   static final int ROW_H = 46;
   static final int GLYPH_SLOTS = 24;
   static final String BASE = "#0d1113";
   static final int BOARD_ROWS = 4;
   static final int BOARD_CELLS = 16;
   static final int ID = 0;
   static final int KIND = 1;
   static final int LABEL = 2;
   static final int TITLE = 3;
   static final int TEXT = 4;
   static final int POSTER_ID = 5;
   static final int POSTER_NAME = 6;
   static final int POSTER_ICON = 7;
   static final int TILL = 8;
   static final int NEW = 9;
   static final int ACTION = 10;
   static final int WEEK = 11;
   static final int OLD = 12;
   static final int ITEMS = 13;
   static final int LAYOUT = 14;
   static final int BLOCK = 15;
   static final int INFO = 16;
   static final int TODAY = 17;
   static final int CLS = 18;
   static final int KNOWN = 19;
   static final String[] BAR_COLOURS = new String[]{"#c9a43a", "#8a63c8", "#d27a9a", "#5b86b8", "#5aa07a", "#c4553d", "#e8dcb4", "#a39673", "#d9503f", "#4a4538"};

   private NoticeLayout() {
   }

   static int barIndex(String var0) {
      for(int var1 = 0; var1 < BAR_COLOURS.length; ++var1) {
         if (BAR_COLOURS[var1].equals(var0)) {
            return var1;
         }
      }

      return 7;
   }

   static String get(String[] var0, int var1) {
      return var0 != null && var1 < var0.length && var0[var1] != null ? var0[var1] : "";
   }

   static List<String[]> items(String[] var0) {
      ArrayList<String[]> var1 = new ArrayList<>();
      String var2 = get(var0, 13);
      if (var2.isEmpty()) {
         return var1;
      } else {
         for(String var6 : var2.split("\n")) {
            String[] var7 = var6.split("\t", -1);
            if (var7.length >= 3 && !var7[0].isEmpty()) {
               var1.add(new String[]{var7[0], var7[1], var7[2], var7.length > 3 ? var7[3] : "", var7.length > 4 ? var7[4] : ""});
            }
         }

         return var1;
      }
   }

   static String[] block(String[] var0) {
      String var1 = get(var0, 15);
      if (var1.isEmpty()) {
         return null;
      } else {
         String[] var2 = var1.split("\t", -1);
         return var2.length >= 3 && !var2[1].isEmpty() ? var2 : null;
      }
   }

   static String[] info(String[] var0) {
      String var1 = get(var0, 16);
      if (var1.isEmpty()) {
         return null;
      } else {
         String[] var2 = var1.split("\t", -1);
         if (var2.length < 3) {
            return null;
         } else {
            return var2[0].isBlank() && var2[1].isBlank() && var2[2].isBlank() ? null : var2;
         }
      }
   }

   static Look lookOf(String[] var0) {
      String var1 = get(var0, 14);
      var var2 = items(var0);
      switch (var1) {
         case "ad":
            if (!var2.isEmpty()) {
               return !((String[])var2.get(0))[4].isEmpty() && priceParts(((String[])var2.get(0))[3]) != null ? NoticeLayout.Look.SALE : NoticeLayout.Look.FRESH;
            }
            break;
         case "stock":
            if (!var2.isEmpty()) {
               return NoticeLayout.Look.STOCK;
            }
            break;
         case "block":
            return block(var0) != null ? NoticeLayout.Look.BLOCK : NoticeLayout.Look.WIDE;
         case "wide":
            return NoticeLayout.Look.WIDE;
         case "rumour":
            if (info(var0) != null) {
               return NoticeLayout.Look.RUMOUR;
            }
            break;
         case "quiet":
            return NoticeLayout.Look.QUIET;
      }

      return NoticeLayout.Look.STD;
   }

   static String shortTill(String var0) {
      return var0 == null ? "" : var0.replaceAll("^till (\\p{L}{3})\\p{L}* (\\d+)$", "till $1 $2");
   }

   static boolean tillFits(String var0, String var1, int var2) {
      return var1 == null || var1.isEmpty() || (var0.length() + var1.length()) * 9 + 10 <= var2 - 48 - 22;
   }

   static String[] priceParts(String var0) {
      Matcher var1 = Pattern.compile("^(\\d+) coins?(?: for (\\d+))?$").matcher(var0 == null ? "" : var0.trim());
      return var1.matches() ? new String[]{var1.group(1), var1.group(2) == null ? "" : var1.group(2)} : null;
   }

   static String mix(String var0, String var1, double var2) {
      int[] var4 = rgb(var0);
      int[] var5 = rgb(var1);
      return String.format("#%02x%02x%02x", Math.round((double)var4[0] + (double)(var5[0] - var4[0]) * var2), Math.round((double)var4[1] + (double)(var5[1] - var4[1]) * var2), Math.round((double)var4[2] + (double)(var5[2] - var4[2]) * var2));
   }

   private static int[] rgb(String var0) {
      var0 = var0.replace("#", "");
      return new int[]{Integer.parseInt(var0.substring(0, 2), 16), Integer.parseInt(var0.substring(2, 4), 16), Integer.parseInt(var0.substring(4, 6), 16)};
   }

   static String barColour(String var0, Look var1, boolean var2) {
      if (var2) {
         return "#4a4538";
      } else if (var1 == NoticeLayout.Look.SALE) {
         return "#d9503f";
      } else if (var1 == NoticeLayout.Look.RUMOUR) {
         return "#a39673";
      } else {
         String var10000;
         switch (var0 == null ? "" : var0.toLowerCase(Locale.ROOT)) {
            case "shop" -> var10000 = "#c9a43a";
            case "event" -> var10000 = "#8a63c8";
            case "birthday" -> var10000 = "#d27a9a";
            case "mayor" -> var10000 = "#5b86b8";
            case "guild" -> var10000 = "#5aa07a";
            case "danger" -> var10000 = "#c4553d";
            case "player" -> var10000 = "#e8dcb4";
            default -> var10000 = "#a39673";
         }

         return var10000;
      }
   }

   static String iconOf(String var0, String var1, Look var2) {
      if (var2 == NoticeLayout.Look.SALE) {
         return "sale";
      } else if (var2 == NoticeLayout.Look.STOCK) {
         return "stock";
      } else if (var2 == NoticeLayout.Look.RUMOUR) {
         return "rumour";
      } else if (var2 == NoticeLayout.Look.QUIET) {
         return "request";
      } else {
         String var10000;
         switch (var0 == null ? "" : var0.toLowerCase(Locale.ROOT)) {
            case "shop" -> var10000 = "shop";
            case "event" -> var10000 = "event";
            case "birthday" -> var10000 = "birthday";
            case "mayor" -> var10000 = "mayor";
            case "guild" -> var10000 = "guild";
            case "danger" -> var10000 = "danger";
            default -> var10000 = "request";
         }

         return var10000;
      }
   }

   static double tintAmount(String var0, Look var1) {
      if (var1 == NoticeLayout.Look.SALE) {
         return 0.2;
      } else if (var1 == NoticeLayout.Look.FRESH) {
         return 0.1;
      } else if (var1 == NoticeLayout.Look.STOCK) {
         return (double)0.0F;
      } else if (var1 == NoticeLayout.Look.RUMOUR) {
         return 0.07;
      } else if (var1 == NoticeLayout.Look.QUIET) {
         return (double)0.0F;
      } else {
         double var10000;
         switch (var0 == null ? "" : var0.toLowerCase(Locale.ROOT)) {
            case "birthday":
            case "event":
            case "mayor":
            case "guild":
               var10000 = 0.13;
               break;
            case "danger":
               var10000 = 0.22;
               break;
            case "player":
               var10000 = 0.08;
               break;
            default:
               var10000 = (double)0.0F;
         }

         return var10000;
      }
   }

   static Card plan(int var0, String[] var1) {
      Look var2 = lookOf(var1);
      Card var10000;
      switch (var2.ordinal()) {
         case 1 -> var10000 = plain(var0, var1, var2, new Shape[]{NoticeLayout.Shape.S11, NoticeLayout.Shape.S21, NoticeLayout.Shape.S12}, false);
         case 2 -> var10000 = block(var0, var1);
         case 3 -> var10000 = plain(var0, var1, var2, new Shape[]{NoticeLayout.Shape.S21}, true);
         case 4 -> var10000 = advert(var0, var1, var2);
         case 5 -> var10000 = saleCard(var0, var1);
         case 6 -> var10000 = stock(var0, var1);
         case 7 -> var10000 = rumour(var0, var1);
         default -> var10000 = plain(var0, var1, var2, new Shape[]{NoticeLayout.Shape.S11, NoticeLayout.Shape.S21, NoticeLayout.Shape.S12}, false);
      }

      Card var3 = var10000;
      boolean var4 = "1".equals(get(var1, 12));
      var3.look = var2;
      var3.icon = iconOf(get(var1, 1), get(var1, 2), var2);
      var3.bar = barColour(get(var1, 1), var2, var4);
      double var5 = tintAmount(get(var1, 1), var2);
      var3.tint = var5 > (double)0.0F && !var4 ? mix("#0d1113", barColour(get(var1, 1), var2, false), var5) : null;
      if (var2 == NoticeLayout.Look.STOCK && !var4) {
         var3.tint = mix("#0d1113", "#2f6a4a", 0.22);
      }

      var3.tintFrame = var2 != NoticeLayout.Look.FRESH && var2 != NoticeLayout.Look.SALE && var2 != NoticeLayout.Look.STOCK ? null : mix(var3.tint == null ? "#0d1113" : var3.tint, var2 == NoticeLayout.Look.SALE ? "#d9503f" : "#e0b84a", (double)0.5F);
      header(var3, var1);
      if (var3.tint != null) {
         boolean var7 = var3.tintFrame != null;
         var3.put("NTint", var7 ? 4 : 10, var7 ? 12 : 14, var3.w - (var7 ? 8 : 20) - (var3.stub ? 60 : 0), var3.h - (var7 ? 16 : 24));
      }

      if (var3.tintFrame != null) {
         var3.put("NFrameT", 6, 12, var3.w - 12, 1).put("NFrameB", 6, var3.h - 7, var3.w - 12, 1).put("NFrameL", 6, 12, 1, var3.h - 19).put("NFrameR", var3.w - 7, 12, 1, var3.h - 19);
      }

      return var3;
   }

   private static void header(Card var0, String[] var1) {
      String var2 = get(var1, 2);
      String var3 = shortTill(get(var1, 8));
      var0.put("NIcon", 14, 14, 28, 28);
      int var4 = var0.w - 22 - (var0.stub ? 66 : 0);
      var0.put("NLabel", 48, 20, Math.max(60, var4 - 48 - (var0.tillBelow ? 0 : Math.min(110, var3.length() * 9 + 10))), 14);
      if (!var3.isEmpty() && !var0.tillBelow) {
         var0.put("NTill", var4 - Math.min(110, var3.length() * 9 + 10), 20, Math.min(110, var3.length() * 9 + 10), 14);
      }

      if (!var3.isEmpty() && var0.tillBelow) {
         var0.put("NTillB", 48, 35, var4 - 48, 14);
      }

      var0.put("NTop", 0, 0, var0.w, 14).put("NStud", var0.w / 2 - 10, -6, 20, 20).put("NBody", 0, 0, var0.w, var0.h).put("NDim", 0, 0, var0.w, var0.h);
      var0.put("NNew", var0.w - 56, -8, 52, 24);
      if ("1".equals(get(var1, 17))) {
         boolean var5 = "1".equals(get(var1, 9));
         int var6 = var5 && var0.w < 300 ? 58 : 66;
         var0.put("NToday", (var5 ? var0.w - 56 : var0.w) - 4 - var6, -8, var6, 24);
      }

   }

   private static void portrait(Card var0, int var1, int var2, int var3) {
      var0.put("NPic", var1, var2, var3, var3).put("NMask", var1, var2, var3, var3).put("NRing", var1, var2, var3, var3);
   }

   private static boolean below(String[] var0, int var1, int var2) {
      return !tillFits(get(var0, 2), shortTill(get(var0, 8)), var1 - var2);
   }

   private static Card plain(int var0, String[] var1, Look var2, Shape[] var3, boolean var4) {
      boolean var5 = !get(var1, 10).isEmpty();

      for(int var6 = 0; var6 < var3.length; ++var6) {
         boolean var7 = var6 == var3.length - 1;
         Card var8 = tryPlain(var0, var1, var2, var3[var6], var5, var7 || var4);
         if (var8 != null) {
            return var8;
         }
      }

      return tryPlain(var0, var1, var2, NoticeLayout.Shape.S12, var5, true);
   }

   private static Card tryPlain(int var0, String[] var1, Look var2, Shape var3, boolean var4, boolean var5) {
      Card var6 = new Card(var0);
      var6.shape = var3;
      var6.w = var3.w();
      var6.h = var3.h();
      var6.strip = var4 && var3 == NoticeLayout.Shape.S12;
      var6.stub = var4 && !var6.strip;
      int var7 = var6.stub ? 66 : 0;
      var6.tillBelow = below(var1, var6.w, var7);
      int var8 = 50 + (var6.tillBelow ? 14 : 0);
      boolean var9 = var2 == NoticeLayout.Look.QUIET;
      int var10000;
      switch (var3.ordinal()) {
         case 0 -> var10000 = var6.w - 44 - var7;
         case 1 -> var10000 = var6.w - 22 - 150 - var7;
         default -> var10000 = var6.w - 44;
      }

      int var10 = var10000;
      int var11 = var9 ? 0 : Math.min(3, lines(get(var1, 3), var10, (double)17.0F, 1.12));
      if (!var5 && var11 > 1 && var3 != NoticeLayout.Shape.S12) {
         return null;
      } else {
         int var12 = var11 * 22;
         int var13 = var8 + var12 + 3;
         int var14 = var9 ? var8 : var13 + 8;
         int var15 = var3 == NoticeLayout.Shape.S11 ? 36 : 40;
         int var16 = var6.h - 8 - var15 - (var6.strip ? 38 : 0);
         int var17 = var3 == NoticeLayout.Shape.S21 ? var6.h - 8 : var16;
         int var18 = Math.min(var3 == NoticeLayout.Shape.S12 ? 9 : 5, lines(get(var1, 4), var10, (double)14.0F, (double)1.0F));
         int var19 = Math.max(1, (var17 - var14) / 20);
         if (!var5 && var18 > var19) {
            return null;
         } else {
            var6.textLines = Math.min(var18, var19);
            if (!var9) {
               var6.put("NHead", 22, var8, var10, var12);
               var6.put("NRule", 22, var13, var10, 1);
            }

            var6.put("NText", 22, var14, var10, Math.max(20, var6.textLines * 20));
            if (var3 == NoticeLayout.Shape.S21) {
               int var20 = var6.w - 22 - 116 - var7;
               portrait(var6, var20 + 26, 54, 64);
               var6.put("NSign", var20, 122, 116, 36);
               var6.signAlign = "Center";
            } else {
               int var21 = var6.w - 22 - var7;
               portrait(var6, var21 - var15, var16, var15);
               var6.put("NSign", 22, var16, var21 - var15 - 8 - 22, var15);
            }

            tear(var6, var4, canPin(var1));
            return var6;
         }
      }
   }

   static boolean canPin(String[] var0) {
      return get(var0, 10).startsWith("locate:");
   }

   private static void tear(Card var0, boolean var1, boolean var2) {
      if (var1) {
         if (var0.stub) {
            int var3 = var0.w - 66;
            var0.put("NStubBg", var3 + 3, 14, 54, var0.h - 28).put("NStubLine", var3, 12, 3, var0.h - 24).put("NNotchT", var3 - 8, -9, 18, 18).put("NNotchB", var3 - 8, var0.h - 9, 18, 18);
            var0.put("NStubIcon", var3 + 3 + 12, var0.h / 2 - 38, 30, 30).put("NStubLbl", var3 + 5, var0.h / 2 - 2, 49, 44);
            if (var2) {
               var0.put("NTearBtn", var3 + 3, 10, 55, var0.h - 62);
               var0.put("NPinLbl", var3 + 5, var0.h - 46, 49, 24).put("NPinBtn", var3 + 3, var0.h - 52, 55, 38);
            } else {
               var0.put("NTearBtn", var3 + 3, 10, 55, var0.h - 20);
            }
         } else {
            var0.put("NStripLine", 14, var0.h - 34, var0.w - 28, 3).put("NNotchL", -9, var0.h - 43, 18, 18).put("NNotchR", var0.w - 9, var0.h - 43, 18, 18);
            if (var2) {
               byte var4 = 84;
               var0.put("NStripLbl", 22, var0.h - 30, var0.w - 44 - var4, 24).put("NTearBtn", 4, var0.h - 32, var0.w - 8 - var4, 30);
               var0.put("NPinLbl", var0.w - 22 - var4 + 8, var0.h - 30, var4 - 8, 24).put("NPinBtn", var0.w - 4 - var4, var0.h - 32, var4, 30);
            } else {
               var0.put("NStripLbl", 22, var0.h - 30, var0.w - 44, 24).put("NTearBtn", 4, var0.h - 32, var0.w - 8, 30);
            }
         }

      }
   }

   private static Card block(int var0, String[] var1) {
      Card var2 = new Card(var0);
      var2.shape = NoticeLayout.Shape.S21;
      var2.w = NoticeLayout.Shape.S21.w();
      var2.h = NoticeLayout.Shape.S21.h();
      boolean var3 = !get(var1, 10).isEmpty();
      var2.stub = var3;
      int var4 = var3 ? 66 : 0;
      var2.tillBelow = below(var1, var2.w, var4);
      int var5 = 50 + (var2.tillBelow ? 14 : 0);
      var2.block = block(var1);
      byte var6 = 124;
      int var7 = var2.w - 124 - 150 - var4;
      var2.put("NBlk", 22, 54, 84, 118);
      int var8 = Math.min(2, lines(get(var1, 3), var7, (double)17.0F, 1.12));
      int var9 = var8 * 22;
      int var10 = var5 + var9 + 3;
      int var11 = var10 + 8;
      var2.textLines = Math.min((var2.h - 6 - var11) / 20, lines(get(var1, 4), var7, (double)14.0F, (double)1.0F));
      var2.put("NHead", var6, var5, var7, var9).put("NRule", var6, var10, var7, 1).put("NText", var6, var11, var7, Math.max(20, var2.textLines * 20));
      int var12 = var2.w - 22 - 116 - var4;
      portrait(var2, var12 + 26, 54, 64);
      var2.put("NSign", var12, 122, 116, 36);
      var2.signAlign = "Center";
      tear(var2, var3, canPin(var1));
      return var2;
   }

   private static Card advert(int var0, String[] var1, Look var2) {
      Card var3 = new Card(var0);
      var3.shape = NoticeLayout.Shape.S21;
      var3.w = NoticeLayout.Shape.S21.w();
      var3.h = NoticeLayout.Shape.S21.h();
      boolean var4 = var2 == NoticeLayout.Look.SALE;
      short var5 = 150;
      int var6 = var3.w - 300;
      var3.cinzel = NameFont.fits(get(var1, 3), 24);
      var3.put("NCin", var5, 44, var6, 36).put("NHeadC", var5, 48, var6, 26);
      int var7 = Math.min(var4 ? 2 : 3, lines(get(var1, 4), var6, (double)13.0F, (double)1.0F));
      var3.textLines = var7;
      var3.put("NTextC", var5, 84, var6, Math.max(18, var7 * 18));
      int var8 = var4 ? 34 : var3.w - 34 - 84;
      int var9 = var4 ? var3.w - 30 - 90 : 40;
      var3.put("NGlow", var8 - 30, 28, 144, 128).put("NItem", var8, 52, 84, 84).put("NItemIcon", var8 + 20, 72, 44, 44);
      if (var4) {
         var3.put("NBadge", var9, 52, 90, 90).put("NBadgeSub", var9, 86, 90, 12).put("NBadgeNum", var9, 96, 90, 30);
         var3.put("NOld", var5, 126, 60, 24).put("NOldLine", var5, 138, 30, 1).put("NPrice", var5 + 40, 122, var6 - 40, 32);
      } else {
         var3.put("NBadge", var9, 58, 84, 84).put("NBadgeNum", var9, 74, 84, 34).put("NBadgeSub", var9, 106, 84, 14).put("NBadgeFor", var9 - 10, 146, 104, 14);
      }

      portrait(var3, var3.w - 22 - 32, 150, 32);
      var3.put("NSign", var3.w - 22 - 32 - 8 - 170, 150, 170, 32);
      return var3;
   }

   private static Card saleCard(int var0, String[] var1) {
      Card var2 = new Card(var0);
      var2.shape = NoticeLayout.Shape.S11;
      var2.w = 258;
      var2.h = 188;
      var2.signAlign = "Start";
      var2.cinzel = NameFont.fits(get(var1, 3), 24);
      var2.put("NCin", 22, 42, 214, 34).put("NHeadC", 22, 46, 214, 26);
      var2.textLines = Math.min(2, lines(get(var1, 4), 214, (double)13.0F, (double)1.0F));
      var2.put("NTextC", 22, 78, 214, Math.max(18, var2.textLines * 18));
      String[] var3 = salePrice(var1);
      int var4 = (int)Math.ceil(width(var3[0], (double)22.0F, 1.12)) + 8;
      int var5 = var3[1].isEmpty() ? 0 : (int)Math.ceil(width(var3[1], (double)12.0F, (double)1.0F)) + 6;
      int var6 = Math.max(var4, var5);
      byte var7 = 40;
      byte var8 = 12;
      byte var9 = 114;
      int var10 = (var2.w - (var7 + var8 + var6)) / 2;
      var2.put("NGlow", var10 - 20, var9 - 2, var7 + 40, var7 + 4).put("NItem", var10, var9, var7, var7).put("NItemIcon", var10 + 8, var9 + 8, 24, 24);
      int var11 = var10 + var7 + var8;
      if (var5 > 0) {
         var2.put("NOld", var11, var9, var6, 14).put("NOldLine", var11 + (var6 - (var5 - 6)) / 2, var9 + 7, var5 - 6, 1);
         var2.put("NPrice", var11, var9 + 14, var6, 26);
      } else {
         var2.put("NPrice", var11, var9 + 7, var6, 26);
      }

      byte var12 = 24;
      int var13 = Math.min(150, (int)Math.ceil(width(get(var1, 6), (double)13.0F, (double)1.0F)) + 6);
      int var14 = (var2.w - (var12 + 8 + var13)) / 2;
      portrait(var2, var14, 156, var12);
      var2.put("NSign", var14 + var12 + 8, 156, var13, var12);
      return var2;
   }

   static String[] salePrice(String[] var0) {
      var var1 = items(var0);
      if (var1.isEmpty()) {
         return new String[]{"", ""};
      } else {
         String[] var2 = (String[])var1.get(0);
         String[] var3 = priceParts(var2[2]);
         String var4 = var3 == null ? "" : var3[1];
         String var5 = var3 == null ? var2[2] : var3[0] + (var3[0].equals("1") ? " coin" : " coins") + (var4.isEmpty() ? "" : " for " + var4);
         if (var3 != null && width(var5, (double)22.0F, 1.12) > (double)140.0F) {
            var5 = var3[0] + (var3[0].equals("1") ? " coin" : " coins");
         }

         String[] var6 = var2[3].isEmpty() ? null : priceParts(var2[3]);
         return new String[]{var5, var6 == null ? "" : var6[0]};
      }
   }

   static String saleWords(String var0) {
      if (var0 == null) {
         return "";
      } else {
         StringBuilder var1 = new StringBuilder();

         for(String var5 : var0.trim().split("(?<=[.!?])\\s+")) {
            if (!var5.isBlank() && !var5.matches(".*[0-9%].*") && !var5.toLowerCase(Locale.ROOT).matches(".*\\bcoins?\\b.*")) {
               if (var1.length() > 0) {
                  var1.append(' ');
               }

               var1.append(var5.trim());
            }
         }

         return var1.toString();
      }
   }

   static String[] clean(String[] var0) {
      if (lookOf(var0) != NoticeLayout.Look.SALE) {
         return var0;
      } else {
         String[] var1 = (String[])Arrays.copyOf(var0, Math.max(var0.length, 5));
         var1[4] = saleWords(get(var0, 4));
         return var1;
      }
   }

   static String fitLines(String var0, int var1, double var2, double var4, int var6) {
      if (var0 != null && !var0.isBlank()) {
         if (lines(var0, var1, var2, var4) <= var6) {
            return var0;
         } else {
            String[] var7 = var0.trim().split("\\s+");
            int var8 = var7.length;

            while(var8 > 1) {
               --var8;
               String var10000 = String.join(" ", (CharSequence[])Arrays.copyOf(var7, var8));
               String var9 = var10000.replaceAll("[,;:]$", "") + "...";
               if (lines(var9, var1, var2, var4) <= var6) {
                  return var9;
               }
            }

            return var7[0];
         }
      } else {
         return "";
      }
   }

   private static Card stock(int var0, String[] var1) {
      Card var2 = new Card(var0);
      var2.shape = NoticeLayout.Shape.S12;
      var2.w = NoticeLayout.Shape.S12.w();
      var2.h = NoticeLayout.Shape.S12.h();
      var2.tillBelow = below(var1, var2.w, 0);
      int var3 = var2.tillBelow ? 14 : 0;
      var2.cinzel = NameFont.fits(get(var1, 3), 24);
      var2.put("NCin", 22, 46 + var3, 214, 36).put("NHeadC", 22, 50 + var3, 214, 26);
      int var4 = Math.min(5, items(var1).size());
      var2.textLines = var4;

      for(int var5 = 0; var5 < var4; ++var5) {
         int var6 = 92 + var3 + var5 * 46;
         var2.put("NRowI" + var5, 22, var6 + 7, 32, 32).put("NRowN" + var5, 62, var6, 104, 46).put("NRowP" + var5, 170, var6 + 4, 66, 24).put("NRowS" + var5, 170, var6 + 26, 66, 14);
         var2.put("NRowL" + var5, 22, var6 + 46 - 1, 214, 1);
      }

      portrait(var2, var2.w - 22 - 40, var2.h - 8 - 40, 40);
      var2.put("NSign", 22, var2.h - 8 - 40, 166, 40);
      return var2;
   }

   private static Card rumour(int var0, String[] var1) {
      Card var2 = new Card(var0);
      var2.shape = NoticeLayout.Shape.S12;
      var2.w = NoticeLayout.Shape.S12.w();
      var2.h = NoticeLayout.Shape.S12.h();
      var2.strip = !get(var1, 10).isEmpty();
      var2.tillBelow = below(var1, var2.w, 0);
      int var3 = 50 + (var2.tillBelow ? 14 : 0);
      int var4 = Math.min(2, lines(get(var1, 3), 214, (double)17.0F, 1.12));
      int var5 = var4 * 22;
      int var6 = var3 + var5 + 3;
      int var7 = var6 + 8;
      var2.textLines = Math.min(5, lines(get(var1, 4), 214, (double)14.0F, (double)1.0F));
      var2.put("NHead", 22, var3, 214, var5).put("NRule", 22, var6, 214, 1).put("NText", 22, var7, 214, var2.textLines * 20);
      var2.info = info(var1);
      int var8 = 0;

      for(int var9 = 0; var9 < 3; ++var9) {
         if (!var2.info[var9].isBlank()) {
            ++var8;
         }
      }

      int var14 = 10 + var8 * 32 + 2;
      int var10 = var7 + var2.textLines * 20 + 10;
      var2.put("NPlate", 22, var10, 214, var14).put("NPlateIn", 23, var10 + 1, 212, var14 - 2);
      int var11 = 0;

      for(int var12 = 0; var12 < 3; ++var12) {
         if (!var2.info[var12].isBlank()) {
            int var13 = var10 + 8 + var11 * 32;
            var2.put("NInfoL" + var12, 36, var13, 186, 12).put("NInfoV" + var12, 36, var13 + 12, 186, 18);
            ++var11;
         }
      }

      byte var15 = 40;
      int var16 = var2.h - 38 - 8 - var15;
      portrait(var2, 236 - var15, var16, var15);
      var2.put("NSign", 22, var16, 236 - var15 - 8 - 22, var15);
      tear(var2, var2.strip, canPin(var1));
      return var2;
   }

   static int priority(String[] var0) {
      int var1 = 2;

      try {
         var1 = Integer.parseInt(get(var0, 18));
      } catch (NumberFormatException var3) {
      }

      Look var2 = lookOf(var0);
      if (var1 == 0) {
         return 0;
      } else if ("1".equals(get(var0, 17))) {
         return 1;
      } else if (var1 == 1) {
         return 2;
      } else if (var2 == NoticeLayout.Look.RUMOUR) {
         return 3;
      } else if (var2 == NoticeLayout.Look.SALE) {
         return 4;
      } else if (var2 == NoticeLayout.Look.STOCK) {
         return 5;
      } else {
         return var1 == 2 ? 6 : 7;
      }
   }

   static Wall layout(List<String[]> var0) {
      ArrayList<Card> var1 = new ArrayList<>();

      for(int var2 = 0; var2 < var0.size(); ++var2) {
         var1.add(plan(var2, (String[])var0.get(var2)));
      }

      return best(var1, var0);
   }

   static Board board(List<String[]> var0) {
      ArrayList<Card> var1 = new ArrayList<>();

      for(int var2 = 0; var2 < var0.size(); ++var2) {
         var1.add(plan(var2, (String[])var0.get(var2)));
      }

      ArrayList<Integer> var13 = new ArrayList<>();

      for(int var3 = 0; var3 < var0.size(); ++var3) {
         var13.add(var3);
      }

      var13.sort((var1x, var2x) -> Integer.compare(priority((String[])var0.get(var1x)), priority((String[])var0.get(var2x))));
      ArrayList<Integer> var14 = new ArrayList<>();
      int var4 = 0;

      for(int var6 : var13) {
         Card var7 = (Card)var1.get(var6);
         int var8 = var7.shape.cw * var7.shape.ch;
         if (var4 + var8 <= 16) {
            var14.add(var6);
            var4 += var8;
         }
      }

      while(true) {
         ArrayList<Integer> var15 = new ArrayList<>(var14);
         Collections.sort(var15);
         ArrayList<String[]> var16 = new ArrayList<>();
         ArrayList<Card> var17 = new ArrayList<>();

         for(int var9 : var15) {
            var16.add((String[])var0.get(var9));
            var17.add(plan(var17.size(), (String[])var0.get(var9)));
         }

         Wall var19 = best(var17, var16);
         int var20 = 0;

         for(Card var11 : var19.cards()) {
            var20 = Math.max(var20, var11.row + var11.shape.ch);
         }

         if (var20 <= 4 || var14.isEmpty()) {
            return new Board(var19, var16);
         }

         int var21 = (Integer)var14.get(0);

         for(int var12 : var14) {
            if (priority((String[])var0.get(var12)) >= priority((String[])var0.get(var21))) {
               var21 = var12;
            }
         }

         var14.remove(Integer.valueOf(var21));
      }
   }

   private static Wall best(List<Card> var0, List<String[]> var1) {
      Wall var2 = null;
      int var3 = Integer.MAX_VALUE;

      for(int var4 = 0; var4 < 48; ++var4) {
         Wall var5 = pack(var0, var1, var4);
         int var6 = score(var5);
         if (var6 < var3) {
            var3 = var6;
            var2 = var5;
            if (var6 == 0) {
               break;
            }
         }
      }

      for(Card var9 : var0) {
         for(Card var7 : var2.cards()) {
            if (var7.index == var9.index) {
               var9.col = var7.col;
               var9.row = var7.row;
               var9.x = var7.x;
               var9.y = var7.y;
            }
         }
      }

      return new Wall(var0, var2.height());
   }

   private static int score(Wall var0) {
      int var1 = 0;

      for(Card var3 : var0.cards()) {
         var1 = Math.max(var1, var3.row + var3.shape.ch);
      }

      boolean[][] var13 = new boolean[var1][4];

      for(Card var4 : var0.cards()) {
         for(int var5 = 0; var5 < var4.shape.ch; ++var5) {
            for(int var6 = 0; var6 < var4.shape.cw; ++var6) {
               var13[var4.row + var5][var4.col + var6] = true;
            }
         }
      }

      int var15 = 0;
      int var16 = 0;

      for(boolean[] var8 : var13) {
         for(boolean var12 : var8) {
            if (!var12) {
               ++var15;
            }
         }
      }

      for(Card var20 : var0.cards()) {
         if (var20.shape.cw == 2 && var20.col == 1) {
            for(int var21 = 0; var21 < var20.shape.ch; ++var21) {
               if (!var13[var20.row + var21][0]) {
                  ++var16;
               }

               if (!var13[var20.row + var21][3]) {
                  ++var16;
               }
            }
         }
      }

      return var16 * 100 + var15 * 3 + var1;
   }

   private static Wall pack(List<Card> var0, List<String[]> var1, int var2) {
      ArrayList<Card> var3 = new ArrayList<>();
      ArrayList<boolean[]> var4 = new ArrayList<>();
      int var5 = 0;

      label59:
      for(int var6 = 0; var6 < var0.size(); ++var6) {
         Card var7 = (Card)var0.get(var6);
         Card var8 = new Card(var7.index);
         var8.shape = var7.shape;
         int var9 = var8.shape.cw;
         int var10 = var8.shape.ch;
         int var11 = 0;
         int var12 = -1;

         while(true) {
            while(var4.size() >= var11 + var10) {
               ArrayList<Integer> var13 = new ArrayList<>();

               for(int var14 = 0; var14 + var9 <= 4; ++var14) {
                  if (free(var4, var11, var14, var9, var10)) {
                     var13.add(var14);
                  }
               }

               if (!var13.isEmpty()) {
                  var12 = pick(var13, get((String[])var1.get(var6), 0), var11, var9, var10, var2);

                  for(int var16 = 0; var16 < var10; ++var16) {
                     for(int var17 = 0; var17 < var9; ++var17) {
                        ((boolean[])var4.get(var11 + var16))[var12 + var17] = true;
                     }
                  }

                  var8.col = var12;
                  var8.row = var11;
                  var8.x = var12 * 276;
                  var8.y = var11 * 205;
                  var5 = Math.max(var5, var11 + var10);
                  var3.add(var8);
                  continue label59;
               }

               ++var11;
            }

            var4.add(new boolean[4]);
         }
      }

      return new Wall(var3, Math.max(598, var5 * 205 - 17));
   }

   private static boolean free(List<boolean[]> var0, int var1, int var2, int var3, int var4) {
      for(int var5 = 0; var5 < var4; ++var5) {
         for(int var6 = 0; var6 < var3; ++var6) {
            if (((boolean[])var0.get(var1 + var5))[var2 + var6]) {
               return false;
            }
         }
      }

      return true;
   }

   private static int pick(List<Integer> var0, String var1, int var2, int var3, int var4, int var5) {
      return var3 == 1 && var4 == 1 ? (Integer)var0.get(0) : (Integer)var0.get(Math.floorMod((var1 == null ? 0 : var1.hashCode()) * 31 + var2 + var5 * 7919, var0.size()));
   }

   static int lines(String var0, int var1, double var2, double var4) {
      if (var0 != null && !var0.isBlank()) {
         int var6 = 1;
         double var7 = (double)0.0F;

         for(String var12 : var0.trim().split("\\s+")) {
            double var13 = width(var12, var2, var4);
            double var15 = var2 * 0.3 * var4;
            if (var13 > (double)var1) {
               if (var7 > (double)0.0F) {
                  ++var6;
                  var7 = (double)0.0F;
               }

               int var17 = (int)(var13 / (double)var1);
               var6 += var17;
               var7 = var13 - (double)var17 * (double)var1;
            } else if (var7 > (double)0.0F && var7 + var15 + var13 > (double)var1) {
               ++var6;
               var7 = var13;
            } else {
               var7 += (var7 > (double)0.0F ? var15 : (double)0.0F) + var13;
            }
         }

         return var6;
      } else {
         return 1;
      }
   }

   static double width(String var0, double var1, double var3) {
      double var5 = (double)0.0F;

      for(int var7 = 0; var7 < var0.length(); ++var7) {
         char var8 = var0.charAt(var7);
         if ("iljtf!.,':;|I()".indexOf(var8) >= 0) {
            var5 += 0.32;
         } else if ("mwMW".indexOf(var8) >= 0) {
            var5 += 0.88;
         } else if (Character.isUpperCase(var8)) {
            var5 += 0.68;
         } else if (Character.isDigit(var8)) {
            var5 += 0.58;
         } else {
            var5 += 0.54;
         }
      }

      return var5 * var1 * var3 * 1.04;
   }

   static enum Look {
      STD,
      QUIET,
      BLOCK,
      WIDE,
      FRESH,
      SALE,
      STOCK,
      RUMOUR;
   }

   static enum Shape {
      S11(1, 1),
      S21(2, 1),
      S12(1, 2);

      final int cw;
      final int ch;

      private Shape(int var3, int var4) {
         this.cw = var3;
         this.ch = var4;
      }

      int w() {
         return this.cw == 1 ? 258 : 534;
      }

      int h() {
         return this.ch == 1 ? 188 : 393;
      }
   }

   static record Rect(int x, int y, int w, int h) {
   }

   static final class Card {
      final int index;
      Look look;
      Shape shape;
      int col;
      int row;
      int x;
      int y;
      int w;
      int h;
      String icon;
      String bar;
      String tint;
      String tintFrame;
      boolean tillBelow;
      boolean stub;
      boolean strip;
      boolean cinzel;
      String signAlign;
      int textLines;
      String[] block;
      String[] info;
      final Map<String, Rect> r;

      Card(int var1) {
         this.look = NoticeLayout.Look.STD;
         this.shape = NoticeLayout.Shape.S11;
         this.icon = "request";
         this.bar = "#a39673";
         this.signAlign = "End";
         this.r = new LinkedHashMap<>();
         this.index = var1;
      }

      Card put(String var1, int var2, int var3, int var4, int var5) {
         this.r.put(var1, new Rect(var2, var3, var4, var5));
         return this;
      }

      Rect get(String var1) {
         return (Rect)this.r.get(var1);
      }
   }

   static record Wall(List<Card> cards, int height) {
   }

   static record Board(Wall wall, List<String[]> kept) {
   }
}
