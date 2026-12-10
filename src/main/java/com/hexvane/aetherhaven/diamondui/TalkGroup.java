package com.hexvane.aetherhaven.diamondui;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.dialogue.DialogueCatalog;
import com.hexvane.aetherhaven.dialogue.DialogueConditionEvaluator;
import com.hexvane.aetherhaven.dialogue.DialogueWorldView;
import com.hexvane.aetherhaven.dialogue.data.DialogueChoiceDefinition;
import com.hexvane.aetherhaven.dialogue.data.DialogueNodeDefinition;
import com.hexvane.aetherhaven.dialogue.data.DialogueTreeDefinition;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

final class TalkGroup {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   private static final Gson GSON = new Gson();
   private static final String ROOT_TEXT = "Of course. What is on your mind?";
   private static final Map<DialogueChoiceDefinition, Original> ORIGINALS = Collections.synchronizedMap(new IdentityHashMap<>());
   private static final Map<String, DialogueNodeDefinition> HUBS = new ConcurrentHashMap<>();
   private static boolean started;
   private static boolean registered;
   private static volatile int min = 2;

   private TalkGroup() {
   }

   static synchronized void start(Config var0) {
      if (!started && var0 != null && var0.talkGroup && var0.immersiveNpcs) {
         started = true;
         min = var0.talkGroupChats;

         for(long var4 : new long[]{6000L, 15000L, 40000L, 90000L, 180000L}) {
            try {
               HytaleServer.get().getTaskScheduler().schedule(TalkGroup::apply, var4, TimeUnit.MILLISECONDS);
            } catch (Throwable var7) {
               ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] talk grouping could not be scheduled: " + String.valueOf(var7));
            }
         }

      }
   }

   private static synchronized void apply() {
      try {
         AetherhavenPlugin var0 = AetherhavenPlugin.get();
         if (var0 == null || var0.getDialogueCatalog() == null || var0.getDialogueConditionRegistry() == null) {
            return;
         }

         if (!registered) {
            var0.getDialogueConditionRegistry().register("aetherwalk_talk_many", TalkGroup::tooMany);
            registered = true;
         }

         DialogueCatalog var1 = var0.getDialogueCatalog();
         int var2 = 0;

         for(var var4 : new ArrayList<>(var1.all().entrySet())) {
            try {
               var2 += group((String)var4.getKey(), (DialogueTreeDefinition)var4.getValue());
            } catch (Throwable var6) {
               HytaleLogger.Api var10000 = (HytaleLogger.Api)LOG.atWarning();
               String var10001 = (String)var4.getKey();
               var10000.log("[Aetherfolk] talk grouping skipped " + var10001 + ": " + String.valueOf(var6));
            }
         }

         if (var2 > 0) {
            ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] \"Let's talk\": " + var2 + " conversation choice(s) grouped in " + HUBS.size() + " tree(s)");
         }
      } catch (Throwable var7) {
         ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] talk grouping failed: " + String.valueOf(var7));
      }

   }

   static int group(String var0, DialogueTreeDefinition var1) {
      if (var1 == null) {
         return 0;
      } else {
         DialogueNodeDefinition var2 = var1.getNode("main_hub");
         if (var2 != null && var2.getChoices() != null) {
            ArrayList<Integer> var3 = new ArrayList<>();
            int var4 = 0;
            var var5 = var2.getChoices();

            for(int var6 = 0; var6 < var5.size(); ++var6) {
               DialogueChoiceDefinition var7 = (DialogueChoiceDefinition)var5.get(var6);
               if (!"aetherwalk.talk".equals(var7.getId()) && isChat(var1, var7)) {
                  ++var4;
                  if (!ORIGINALS.containsKey(var7)) {
                     var3.add(var6);
                  }
               }
            }

            boolean var14 = false;

            for(DialogueChoiceDefinition var8 : var5) {
               var14 |= "aetherwalk.talk".equals(var8.getId());
            }

            if (!var3.isEmpty() && (var14 || TalkRules.worthGrouping(var4, min))) {
               HUBS.put(var0, var2);
               DialogueNodeDefinition var16 = var1.getNode("aw_talk");
               if (var16 == null) {
                  var16 = buildTalkNode(var2);
                  var1.putNode("aw_talk", var16);
               }

               if (!var14) {
                  DialogueChoiceDefinition var17 = (DialogueChoiceDefinition)GSON.fromJson(talkChoiceJson(var0), DialogueChoiceDefinition.class);
                  var2.addOrReplaceChoice(var17);
                  var var9 = var2.getChoices();
                  var9.remove(var9.size() - 1);
                  var9.add(0, var17);

                  for(int var10 = 0; var10 < var3.size(); ++var10) {
                     var3.set(var10, (Integer)var3.get(var10) + 1);
                  }
               }

               var5 = var2.getChoices();

               for(int var20 : var3) {
                  DialogueChoiceDefinition var22 = copy((DialogueChoiceDefinition)var5.get(var20));
                  var16.addOrReplaceChoice(var22);
                  moveBeforeBack(var16, var22);
               }

               for(int var21 : var3) {
                  DialogueChoiceDefinition var23 = (DialogueChoiceDefinition)var5.get(var21);
                  Original var11 = new Original(var23.getCondition(), var23.getVisibilityCondition(), var23.whenFalseOrDefault());
                  DialogueChoiceDefinition var12 = wrap(var23, var0);
                  ORIGINALS.put(var12, var11);
                  var5.set(var21, var12);
               }

               return var3.size();
            } else {
               return 0;
            }
         } else {
            return 0;
         }
      }
   }

   private static boolean isChat(DialogueTreeDefinition var0, DialogueChoiceDefinition var1) {
      ArrayList<String> var2 = new ArrayList<>();
      if (var1.getActions() != null) {
         for(JsonObject var4 : var1.getActions()) {
            if (var4 != null && var4.has("type")) {
               var2.add(var4.get("type").getAsString());
            }
         }
      }

      String var5 = var1.getIcon();
      if (!TalkRules.isChat(var1.getId(), var1.getNext(), var2, var5 != null && !var5.isBlank())) {
         return false;
      } else {
         return !TalkRules.isKnownChatId(var1.getId()) && var0 != null ? talkOnly(var0, var1.getNext(), 0, new HashSet<>()) : true;
      }
   }

   static boolean talkOnly(DialogueTreeDefinition var0, String var1, int var2, Set<String> var3) {
      if (var1 != null && var2 <= 4) {
         if (!"main_hub".equals(var1) && var3.add(var1)) {
            DialogueNodeDefinition var4 = var0.getNode(var1);
            if (var4 == null) {
               return false;
            } else if (var4.getActions() != null && !var4.getActions().isEmpty()) {
               return false;
            } else if (var4.getChoices() == null) {
               return true;
            } else {
               for(DialogueChoiceDefinition var6 : var4.getChoices()) {
                  boolean var7 = false;
                  boolean var8 = false;
                  if (var6.getActions() != null) {
                     for(JsonObject var10 : var6.getActions()) {
                        if (var10 != null && var10.has("type")) {
                           if ("close".equalsIgnoreCase(var10.get("type").getAsString())) {
                              var7 = true;
                           } else {
                              var8 = true;
                           }
                        }
                     }
                  }

                  if (!var8 && !var6.isQuestOfferChoice() && !var6.isQuestProgressChoice() && (var6.getIcon() == null || var6.getIcon().isBlank())) {
                     if (var7 || var6.getNext() == null || var6.getNext().isBlank() || !TalkRules.isQuestNext(var6.getNext()) && talkOnly(var0, var6.getNext(), var2 + 1, var3)) {
                        continue;
                     }

                     return false;
                  }

                  return false;
               }

               return true;
            }
         } else {
            return true;
         }
      } else {
         return false;
      }
   }

   private static DialogueNodeDefinition buildTalkNode(DialogueNodeDefinition var0) {
      JsonObject var1 = new JsonObject();
      if (var0.getSpeaker() != null) {
         var1.addProperty("speaker", var0.getSpeaker());
      }

      var1.addProperty("text", "Of course. What is on your mind?");
      JsonArray var2 = new JsonArray();
      JsonObject var3 = new JsonObject();
      var3.addProperty("id", "aetherwalk.talk.back");
      var3.addProperty("text", "Back");
      var3.addProperty("next", "main_hub");
      var2.add((JsonElement)var3);
      var1.add("choices", var2);
      return (DialogueNodeDefinition)GSON.fromJson((JsonElement)var1, DialogueNodeDefinition.class);
   }

   private static void moveBeforeBack(DialogueNodeDefinition var0, DialogueChoiceDefinition var1) {
      var var2 = var0.getChoices();
      int var3 = var2.size() - 1;
      if (var3 >= 1 && var2.get(var3) == var1 && "aetherwalk.talk.back".equals(((DialogueChoiceDefinition)var2.get(var3 - 1)).getId())) {
         var2.remove(var3);
         var2.add(var3 - 1, var1);
      }

   }

   private static String talkChoiceJson(String var0) {
      JsonObject var1 = new JsonObject();
      var1.addProperty("id", "aetherwalk.talk");
      var1.addProperty("text", "Let's talk");
      var1.addProperty("next", "aw_talk");
      JsonObject var2 = new JsonObject();
      var2.addProperty("type", "aetherwalk_talk_many");
      var2.addProperty("tree", var0);
      var1.add("condition", var2);
      return var1.toString();
   }

   private static JsonObject notMany(String var0) {
      JsonObject var1 = new JsonObject();
      var1.addProperty("type", "aetherwalk_talk_many");
      var1.addProperty("tree", var0);
      JsonObject var2 = new JsonObject();
      var2.addProperty("type", "not");
      var2.add("condition", var1);
      return var2;
   }

   private static DialogueChoiceDefinition copy(DialogueChoiceDefinition var0) {
      return (DialogueChoiceDefinition)GSON.fromJson(GSON.toJsonTree(var0), DialogueChoiceDefinition.class);
   }

   private static DialogueChoiceDefinition wrap(DialogueChoiceDefinition var0, String var1) {
      JsonObject var2 = GSON.toJsonTree(var0).getAsJsonObject();
      JsonObject var3 = var0.getCondition();
      JsonObject var4 = var0.getVisibilityCondition();
      JsonObject var5 = notMany(var1);
      if (var4 != null) {
         var2.add("visibilityCondition", and(var4, var5));
      } else if ("disabled".equalsIgnoreCase(var0.whenFalseOrDefault())) {
         var2.add("visibilityCondition", var5);
      } else {
         var2.add("condition", var3 == null ? var5 : and(var3, var5));
      }

      return (DialogueChoiceDefinition)GSON.fromJson((JsonElement)var2, DialogueChoiceDefinition.class);
   }

   private static JsonObject and(JsonObject var0, JsonObject var1) {
      JsonObject var2 = new JsonObject();
      var2.addProperty("type", "and");
      JsonArray var3 = new JsonArray();
      var3.add((JsonElement)var0);
      var3.add((JsonElement)var1);
      var2.add("conditions", var3);
      return var2;
   }

   private static boolean tooMany(JsonObject var0, Ref<EntityStore> var1, Store<EntityStore> var2, Ref<EntityStore> var3) {
      try {
         String var4 = var0 != null && var0.has("tree") ? var0.get("tree").getAsString() : "";
         DialogueNodeDefinition var5 = (DialogueNodeDefinition)HUBS.get(var4);
         AetherhavenPlugin var6 = AetherhavenPlugin.get();
         if (var5 != null && var6 != null && var3 != null) {
            World var7 = ((EntityStore)var2.getExternalData()).getWorld();
            DialogueWorldView var8 = var6.createDialogueWorldView(var7, var3);
            DialogueConditionEvaluator var9 = new DialogueConditionEvaluator(var8);
            int var10 = 0;

            for(DialogueChoiceDefinition var12 : new ArrayList<>(var5.getChoices())) {
               if (!"aetherwalk.talk".equals(var12.getId())) {
                  Original var13 = (Original)ORIGINALS.get(var12);
                  JsonObject var14 = var13 != null ? var13.condition() : var12.getCondition();
                  JsonObject var15 = var13 != null ? var13.visibility() : var12.getVisibilityCondition();
                  String var16 = var13 != null ? var13.whenFalse() : var12.whenFalseOrDefault();
                  if (shown(var9, var14, var15, var16, var1, var2, var3) && var13 != null) {
                     ++var10;
                  }
               }
            }

            return TalkRules.worthGrouping(var10, min);
         } else {
            return false;
         }
      } catch (Throwable var17) {
         return false;
      }
   }

   private static boolean shown(DialogueConditionEvaluator var0, JsonObject var1, JsonObject var2, String var3, Ref<EntityStore> var4, Store<EntityStore> var5, Ref<EntityStore> var6) {
      if (var2 != null) {
         return var0.evaluate(var2, var4, var5, var6);
      } else {
         boolean var7 = var1 == null || var0.evaluate(var1, var4, var5, var6);
         return var7 || !"hide".equalsIgnoreCase(var3);
      }
   }

   private static record Original(JsonObject condition, JsonObject visibility, String whenFalse) {
   }
}
