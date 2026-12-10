package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.speech.DialogueMessagePlainText;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import org.bson.BsonDocument;
import org.bson.BsonValue;

final class DialogueWords {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   static final int NONE = 0;
   static final int ITEM = 1;
   static final int PLACE = 2;
   static final int PERSON = 3;
   static final String[] COLOURS = new String[]{null, "#f6d66b", "#8fc4ff", "#ff9ec7"};
   private static final int MAX_WORDS = 4;
   private static final int MAX_NAME_WORDS = 7;
   private static volatile Map<String, Integer> words = Map.of();
   private static final Map<String, Integer> PEOPLE = new ConcurrentHashMap<>();
   private static final Map<String, String> IDS = new ConcurrentHashMap<>();
   private static volatile boolean building;
   private static final Set<String> STOP = Set.of("air", "empty", "water", "light", "fire", "stone", "grass", "dirt", "sand", "wood", "door", "sign", "rock", "house", "home", "town", "shop", "food", "stick", "rope", "bush", "tree", "trees", "leaves", "log", "logs", "plank", "planks", "glass", "ice", "snow", "clay", "mud", "gravel", "flower", "flowers", "plant", "seed", "seeds", "bone", "bones", "meat", "fish", "egg", "eggs", "bucket", "book", "books", "paper", "string", "wool", "leather", "coin", "coins", "gold", "silver", "iron", "copper", "path", "road", "wall", "roof", "floor", "window", "table", "chair", "bed", "box", "bag", "rug", "lamp", "fence", "gate", "post", "farm", "park", "barn", "inn", "work", "time", "day", "night", "morning", "song", "music", "nice", "round", "good", "bad", "best", "test", "player", "spawn", "debug", "block", "item", "items", "none", "null", "default");
   private static final double[] EM = new double[]{0.319, 0.417, 0.477, 0.767, 0.637, 0.917, 0.798, 0.28, 0.418, 0.418, 0.479, 0.767, 0.348, 0.38, 0.348, 0.334, 0.637, 0.637, 0.637, 0.637, 0.637, 0.637, 0.637, 0.637, 0.637, 0.637, 0.366, 0.366, 0.767, 0.767, 0.767, 0.531, 0.915, 0.708, 0.698, 0.672, 0.76, (double)0.625F, (double)0.625F, 0.751, 0.766, 0.341, 0.341, 0.709, 0.583, 0.911, 0.766, 0.778, 0.671, 0.778, 0.705, 0.659, 0.624, 0.743, 0.708, 1.01, 0.706, 0.663, 0.664, 0.418, 0.334, 0.418, 0.767, 0.458, 0.458, 0.618, 0.655, 0.543, 0.655, 0.621, 0.398, 0.655, 0.652, 0.314, 0.314, 0.609, 0.314, 0.954, 0.652, 0.629, 0.655, 0.655, 0.451, 0.545, 0.438, 0.652, 0.597, 0.846, 0.59, 0.597, 0.533, 0.652, 0.334, 0.652, 0.767};
   private static final double FONT = (double)17.0F;
   private static final double SPACING = 0.3;
   private static final Set<String> ABBREV = Set.of("mr", "mrs", "ms", "dr", "st", "vs", "etc", "prof", "sr", "jr", "no", "mt");

   static String itemIdForName(String var0) {
      if (var0 == null) {
         return null;
      } else {
         ensureBuilt();
         return (String)IDS.get(var0.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " "));
      }
   }

   private DialogueWords() {
   }

   static String plain(String var0, String var1) {
      try {
         BsonValue var2 = BsonDocument.parse(var0).get("0");
         if (var2 == null) {
            return null;
         } else {
            Message var3 = Message.CODEC.decode(var2, new ExtraInfo());
            return var3 == null ? null : DialogueMessagePlainText.resolve(var3, var1 == null ? "en-US" : var1);
         }
      } catch (Throwable var4) {
         return null;
      }
   }

   static void learnPerson(String var0) {
      if (var0 != null) {
         String var1 = var0.trim();
         if (var1.length() >= 3 && var1.length() <= 40) {
            PEOPLE.put(var1.toLowerCase(Locale.ROOT), 3);
            int var2 = var1.indexOf(32);
            if (var2 >= 3) {
               PEOPLE.putIfAbsent(var1.substring(0, var2).toLowerCase(Locale.ROOT), 3);
            }

         }
      }
   }

   static int[] kinds(String var0) {
      int[] var1 = new int[var0.length()];
      if (!AetherhavenWalkPlugin.config().dialogueKeywords) {
         return var1;
      } else {
         ensureBuilt();
         var var2 = words;
         var var3 = RumorsLink.placeWords(2);
         ArrayList<int[]> var4 = new ArrayList<>();
         int var5 = 0;
         int var6 = var0.length();

         while(var5 < var6) {
            while(var5 < var6 && !wordChar(var0.charAt(var5))) {
               ++var5;
            }

            int var7;
            for(var7 = var5; var5 < var6 && wordChar(var0.charAt(var5)); ++var5) {
            }

            if (var5 > var7) {
               var4.add(new int[]{var7, var5});
            }
         }

         for(int var15 = 0; var15 < var4.size(); ++var15) {
            for(int var8 = Math.min(7, var4.size() - var15); var8 >= 1; --var8) {
               int var9 = ((int[])var4.get(var15))[0];
               int var10 = ((int[])var4.get(var15 + var8 - 1))[1];
               String var11 = var0.substring(var9, var10).toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
               Integer var12 = (Integer)PEOPLE.get(var11);
               if (var12 == null) {
                  var12 = (Integer)var3.get(var11);
               }

               String var13 = var11;
               if (var8 <= 4) {
                  if (var12 == null) {
                     var12 = (Integer)var2.get(var11);
                  }

                  if (var12 == null && var11.length() > 4 && var11.endsWith("s")) {
                     var12 = (Integer)var2.get(var11.substring(0, var11.length() - 1));
                     var13 = var11.substring(0, var11.length() - 1);
                  }

                  if (var12 == null && var11.length() > 5 && var11.endsWith("es")) {
                     var12 = (Integer)var2.get(var11.substring(0, var11.length() - 2));
                     var13 = var11.substring(0, var11.length() - 2);
                  }
               }

               if (var12 != null && (var8 != 1 || var12 != 1 || !STOP.contains(var11) && !STOP.contains(var13))) {
                  for(int var14 = var9; var14 < var10; ++var14) {
                     var1[var14] = var12;
                  }

                  var15 += var8 - 1;
                  break;
               }
            }
         }

         return var1;
      }
   }

   private static boolean wordChar(char var0) {
      return Character.isLetterOrDigit(var0) || var0 == '\'' || var0 == '-';
   }

   static Message render(String var0, int[] var1, int var2, String var3) {
      int var4 = var0.length();
      var2 = Math.max(0, Math.min(var4, var2));
      ArrayList<int[]> var5 = new ArrayList<>();
      ArrayList<String> var6 = new ArrayList<>();

      int var9;
      for(int var7 = 0; var7 < var2; var7 = var9) {
         int var8 = var1 == null ? 0 : var1[var7];

         for(var9 = var7; var9 < var2 && (var1 == null ? 0 : var1[var9]) == var8; ++var9) {
         }

         var5.add(new int[]{var7, var9});
         var6.add(var8 == 0 ? null : COLOURS[var8]);
      }

      if (var2 < var4) {
         var5.add(new int[]{var2, var4});
         var6.add(var3);
      }

      for(int var13 = 0; var13 + 1 < var5.size(); ++var13) {
         int[] var15 = (int[])var5.get(var13);

         int var18;
         for(int[] var10 = (int[])var5.get(var13 + 1); var15[1] - 1 > var15[0] && Character.isWhitespace(var0.charAt(var15[1] - 1)) && !Character.isWhitespace(var0.charAt(var10[0])); var18 = var10[0]--) {
            var18 = var15[1]--;
         }
      }

      ArrayList<Message> var14 = new ArrayList<>();

      for(int var16 = 0; var16 < var5.size(); ++var16) {
         int[] var17 = (int[])var5.get(var16);
         if (var17[1] > var17[0]) {
            Message var11 = Message.raw(var0.substring(var17[0], var17[1]));
            if (var6.get(var16) != null) {
               var11 = var11.color((String)var6.get(var16));
            }

            var14.add(var11);
         }
      }

      if (var14.isEmpty()) {
         return Message.raw("");
      } else {
         return var14.size() == 1 ? (Message)var14.get(0) : Message.join((Message[])var14.toArray(new Message[0]));
      }
   }

   private static void ensureBuilt() {
      if (words.isEmpty() && !building) {
         building = true;
         HytaleServer.get().getTaskScheduler().schedule(DialogueWords::build, 0L, TimeUnit.MILLISECONDS);
      }
   }

   private static void build() {
      HashMap<String, Integer> var0 = new HashMap<>();
      int var1 = 0;
      int var2 = 0;

      try {
         for(Item var4 : Item.getAssetMap().getAssetMap().values()) {
            try {
               String var5 = DialogueMessagePlainText.resolve(var4.getTranslationMessage(), "en-US");
               if (usable(var5)) {
                  var0.putIfAbsent(var5.toLowerCase(Locale.ROOT).replaceAll("\\s+", " "), 1);
                  IDS.putIfAbsent(var5.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " "), var4.getId());
                  ++var1;
               }
            } catch (Throwable var9) {
            }
         }
      } catch (Throwable var12) {
         ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] item names for coloured words not available: " + String.valueOf(var12));
      }

      try {
         InputStream var13 = AetherhavenPlugin.class.getResourceAsStream("/Server/Languages/en-US/aetherhaven_buildings.lang");

         try {
            if (var13 != null) {
               BufferedReader var14 = new BufferedReader(new InputStreamReader(var13, StandardCharsets.UTF_8));

               String var15;
               while((var15 = var14.readLine()) != null) {
                  int var6 = var15.indexOf("displayName=");
                  if (var6 >= 0) {
                     String var7 = var15.substring(var6 + "displayName=".length()).trim();
                     if (!var7.contains("'s ") && !var7.startsWith("Wall") && !var7.equalsIgnoreCase("House") && !var7.contains("Workplace") && !var7.equalsIgnoreCase("Player Shop") && usable(var7)) {
                        var0.put(var7.toLowerCase(Locale.ROOT), 2);
                        ++var2;
                     }
                  }
               }
            }
         } catch (Throwable var10) {
            if (var13 != null) {
               try {
                  var13.close();
               } catch (Throwable var8) {
                  var10.addSuppressed(var8);
               }
            }

            throw var10;
         }

         if (var13 != null) {
            var13.close();
         }
      } catch (Throwable var11) {
         ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] building names for coloured words not available: " + String.valueOf(var11));
      }

      words = var0;
      building = false;
      ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] coloured words ready: %d item names, %d places", var1, var2);
   }

   private static boolean usable(String var0) {
      if (var0 == null) {
         return false;
      } else {
         String var1 = var0.trim();
         if (var1.length() >= 4 && var1.length() <= 40) {
            for(int var2 = 0; var2 < var1.length(); ++var2) {
               char var3 = var1.charAt(var2);
               if (var3 == '.' || var3 == '_' || var3 == '{' || var3 == '<' || var3 == '(' || Character.isDigit(var3)) {
                  return false;
               }
            }

            return var1.split("\\s+").length <= 4;
         } else {
            return false;
         }
      }
   }

   static double width(CharSequence var0, int var1, int var2) {
      double var3 = (double)0.0F;

      for(int var5 = var1; var5 < var2; ++var5) {
         char var6 = var0.charAt(var5);
         double var7 = var6 >= ' ' && var6 < 127 ? EM[var6 - 32] : (var6 == 8230 ? (double)1.0F : 0.66);
         var3 += var7 * (double)17.0F + 0.3;
      }

      return var3;
   }

   static String wrap(String var0, int var1) {
      if (var0 != null && var1 > 0) {
         char[] var2 = var0.toCharArray();
         int var3 = 0;
         int var4 = -1;

         for(int var5 = 0; var5 < var2.length; ++var5) {
            char var6 = var2[var5];
            if (var6 == '\n') {
               var3 = var5 + 1;
               var4 = -1;
            } else {
               if (var6 == ' ') {
                  var4 = var5;
               }

               if (width(var0, var3, var5 + 1) > (double)var1 && var4 > var3) {
                  var2[var4] = '\n';
                  var3 = var4 + 1;
                  var4 = -1;
               }
            }
         }

         return new String(var2);
      } else {
         return var0;
      }
   }

   static int lineCount(String var0, int var1, int var2, int var3) {
      String var4 = var0.substring(var1, var2);
      String var5 = var3 > 0 ? wrap(var4, var3) : var4;
      int var6 = 1;

      for(int var7 = 0; var7 < var5.length(); ++var7) {
         if (var5.charAt(var7) == '\n') {
            ++var6;
         }
      }

      return var6;
   }

   static List<Integer> sentenceEnds(String var0) {
      ArrayList<Integer> var1 = new ArrayList<>();
      int var2 = var0.length();

      for(int var3 = 0; var3 < var2; ++var3) {
         char var4 = var0.charAt(var3);
         boolean var5 = var4 == '.' || var4 == '!' || var4 == '?' || var4 == 8230;
         if (var4 == '\n') {
            int var9;
            for(var9 = var3; var9 > 0 && Character.isWhitespace(var0.charAt(var9 - 1)); --var9) {
            }

            if (var9 > 0) {
               var1.add(var9);
            }
         } else if (var5) {
            int var6;
            for(var6 = var3 + 1; var6 < var2 && (var0.charAt(var6) == '.' || var0.charAt(var6) == '!' || var0.charAt(var6) == '?' || var0.charAt(var6) == 8230); ++var6) {
            }

            while(var6 < var2 && "\"'”’)]".indexOf(var0.charAt(var6)) >= 0) {
               ++var6;
            }

            if (var6 < var2 && !Character.isWhitespace(var0.charAt(var6))) {
               var3 = var6 - 1;
            } else {
               if (var4 == '.' && var6 == var3 + 1) {
                  int var7;
                  for(var7 = var3; var7 > 0 && Character.isLetter(var0.charAt(var7 - 1)); --var7) {
                  }

                  if (ABBREV.contains(var0.substring(var7, var3).toLowerCase(Locale.ROOT)) && var6 < var2) {
                     var3 = var6 - 1;
                     continue;
                  }
               }

               if (var1.isEmpty() || (Integer)var1.get(var1.size() - 1) != var6) {
                  var1.add(var6);
               }

               var3 = var6 - 1;
            }
         }
      }

      int var8;
      for(var8 = var2; var8 > 0 && Character.isWhitespace(var0.charAt(var8 - 1)); --var8) {
      }

      if (var8 > 0 && (var1.isEmpty() || (Integer)var1.get(var1.size() - 1) < var8)) {
         var1.add(var8);
      }

      return var1;
   }

   static int[][] paginate(String var0, int var1, int var2) {
      int var3 = var0 == null ? 0 : var0.length();
      if (var3 == 0) {
         return new int[][]{{0, 0}};
      } else {
         int var4;
         for(var4 = var3; var4 > 0 && Character.isWhitespace(var0.charAt(var4 - 1)); --var4) {
         }

         if (var2 > 0 && lineCount(var0, 0, var4, var1) > var2) {
            var var5 = sentenceEnds(var0);
            ArrayList<int[]> var6 = new ArrayList<>();

            int var8;
            for(int var7 = 0; var7 < var4; var7 = var8) {
               while(var7 < var4 && Character.isWhitespace(var0.charAt(var7))) {
                  ++var7;
               }

               if (var7 >= var4) {
                  break;
               }

               var8 = -1;
               int var9 = -1;

               for(int var11 : var5) {
                  if (var11 > var7) {
                     if (var9 < 0) {
                        var9 = var11;
                     }

                     if (lineCount(var0, var7, var11, var1) > var2) {
                        break;
                     }

                     var8 = var11;
                  }
               }

               if (var8 < 0) {
                  var8 = cut(var0, var7, var9 < 0 ? var4 : var9, var1, var2);
               }

               var6.add(new int[]{var7, var8});
            }

            if (var6.isEmpty()) {
               return new int[][]{{0, var3}};
            } else {
               ((int[])var6.get(var6.size() - 1))[1] = var3;
               return (int[][])var6.toArray(new int[0][]);
            }
         } else {
            return new int[][]{{0, var3}};
         }
      }
   }

   private static int cut(String var0, int var1, int var2, int var3, int var4) {
      int var5 = -1;
      int var6 = -1;

      for(int var7 = var1 + 1; var7 < var2; ++var7) {
         char var8 = var0.charAt(var7 - 1);
         if (Character.isWhitespace(var0.charAt(var7)) && !Character.isWhitespace(var8)) {
            if (lineCount(var0, var1, var7, var3) > var4) {
               break;
            }

            var6 = var7;
            if (var8 == ',' || var8 == ';' || var8 == ':' || var8 == 8212 || var8 == 8211) {
               var5 = var7;
            }
         }
      }

      if (var5 > var1 && var6 > var1 && (var5 - var1) * 2 >= var6 - var1) {
         return var5;
      } else {
         return var6 > var1 ? var6 : var2;
      }
   }
}
