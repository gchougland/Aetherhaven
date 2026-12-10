package com.hexvane.aetherhaven.diamondui;

import java.util.List;

final class TalkRules {
   static final String TALK_NODE = "aw_talk";
   static final String TALK_CHOICE = "aetherwalk.talk";
   static final String BACK_CHOICE = "aetherwalk.talk.back";
   static final String CONDITION_MANY = "aetherwalk_talk_many";
   static final String HUB = "main_hub";
   private static final List<String> CHAT_IDS = List.of("rumors_from_the_aether.tell", "rumors_from_the_aether.where");

   private TalkRules() {
   }

   static boolean isQuestNext(String var0) {
      if (var0 != null && !var0.isBlank()) {
         String var1 = var0.trim();
         return var1.endsWith("_offer") || var1.endsWith("_finish") || var1.endsWith("_turnin") || var1.contains("_quest_") || var1.endsWith("_remind") || var1.endsWith("_waiting") || var1.endsWith("_building") || var1.endsWith("_active") || var1.startsWith("remind_") || var1.contains("_remind_");
      } else {
         return false;
      }
   }

   static boolean isChat(String var0, String var1, List<String> var2, boolean var3) {
      if (var0 != null && CHAT_IDS.contains(var0)) {
         return true;
      } else if (var1 != null && !var1.isBlank() && !var3) {
         if (var2 != null && !var2.isEmpty()) {
            return false;
         } else if (isQuestNext(var1)) {
            return false;
         } else {
            String var4 = var1.trim();
            return !var4.startsWith("gift_") && !var4.equals("main_hub") && !var4.equals("dismiss_confirm") && !var4.equals("aw_talk") && !var4.endsWith("_hub") && !var4.endsWith("_pick") && !var4.endsWith("_confirm") && !var4.endsWith("_gift");
         }
      } else {
         return false;
      }
   }

   static boolean isKnownChatId(String var0) {
      return var0 != null && CHAT_IDS.contains(var0);
   }

   static boolean worthGrouping(int var0, int var1) {
      return var0 > Math.max(1, var1);
   }
}
