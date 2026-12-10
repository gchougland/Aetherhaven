package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.townsfolk.TownsfolkCharacterBinding;
import com.hexvane.aetherhaven.townsfolk.TownsfolkProgress;
import com.hexvane.aetherhaven.townsfolk.TownsfolkWorkType;
import com.hexvane.aetherhaven.villager.AetherhavenRoleLabels;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hexvane.aetherhaven.workplace.WorkplaceRules;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPage;
import com.hypixel.hytale.server.core.entity.entities.player.pages.CustomUIPage;
import com.hypixel.hytale.server.core.entity.entities.player.pages.PageManager;
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.PatchStyle;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

final class DialogueJob {
   static final String ROOT = "#DialoguePanel #DialogueFill ";
   static final int LINE_LEFT_HEART = 70;
   static final int LINE_LEFT = 6;
   static final String UNLIT = "#42392c";
   static final String RULE_TINT = "#DialoguePanel #DialogueFill #NameRule #NameRuleCol #NameRuleL #AWRuleTint";
   private static final Map<String, String> NOUN = Map.ofEntries(Map.entry("smelting", "Smelter"), Map.entry("blacksmithing", "Blacksmith"), Map.entry("armorCrafting", "Armorer"), Map.entry("ranching", "Rancher"), Map.entry("farming", "Farmer"), Map.entry("mycology", "Mycologist"), Map.entry("berries", "Forager"), Map.entry("mining", "Miner"), Map.entry("building", "Builder"), Map.entry("blockWorkshop", "Mason"), Map.entry("alchemy", "Alchemist"), Map.entry("cultivation", "Herbalist"), Map.entry("crafting", "Crafter"), Map.entry("leatherworking", "Leatherworker"), Map.entry("cooking", "Cook"), Map.entry("jewelry", "Jeweler"), Map.entry("salvaging", "Salvager"), Map.entry("logistics", "Hauler"), Map.entry("commerce", "Shopkeeper"));
   private static final Map<String, String> DOING = Map.ofEntries(Map.entry("smelting", "smelting"), Map.entry("blacksmithing", "smithing"), Map.entry("armorCrafting", "crafting armor"), Map.entry("ranching", "ranching"), Map.entry("farming", "farming"), Map.entry("mycology", "tending mushrooms"), Map.entry("berries", "picking berries"), Map.entry("mining", "mining"), Map.entry("building", "building"), Map.entry("blockWorkshop", "cutting blocks"), Map.entry("alchemy", "brewing"), Map.entry("cultivation", "gardening"), Map.entry("crafting", "crafting"), Map.entry("leatherworking", "working leather"), Map.entry("cooking", "cooking"), Map.entry("jewelry", "setting gems"), Map.entry("salvaging", "salvaging"), Map.entry("logistics", "hauling"), Map.entry("commerce", "minding the shop"));
   static final Map<String, String> OWN = new LinkedHashMap<>();
   private static volatile Map<String, String> SUPERVISED;
   static final int NAME_DY_PLAIN = 14;
   static final int NAME_DY_JOB = 0;

   private DialogueJob() {
   }

   static String keyForVillager(String var0, String var1) {
      if (var0 != null && !var0.isBlank()) {
         String var2 = var0.trim().toLowerCase(Locale.ROOT);
         String var3 = (String)supervised().get(var2);
         if (var3 != null) {
            return JobPalette.keyOfWorkType(var3);
         }

         if (OWN.containsKey(var2)) {
            return "v:" + var2;
         }

         for(String var5 : OWN.keySet()) {
            if (var2.startsWith(var5)) {
               return "v:" + var5;
            }
         }
      }

      return keyForTrade((var0 == null ? "" : var0) + " " + (var1 == null ? "" : var1));
   }

   static String colourOf(String var0) {
      return var0 != null && var0.startsWith("v:") ? (String)OWN.getOrDefault(var0.substring(2), "#d6b46a") : JobPalette.colour(var0);
   }

   static Map<String, String> supervised() {
      var var0 = SUPERVISED;
      if (var0 != null) {
         return var0;
      } else {
         LinkedHashMap<String, List<String>> var1 = new LinkedHashMap<>();

         try {
            for(TownsfolkWorkType var5 : TownsfolkWorkType.values()) {
               String var6 = WorkplaceRules.supervisor(var5);
               if (var6 != null && !var6.isBlank()) {
                  var1.computeIfAbsent(var6.trim().toLowerCase(Locale.ROOT), (var0x) -> new ArrayList<>()).add(var5.id);
               }
            }
         } catch (Throwable var10) {
         }

         HashMap<String, String> var11 = new HashMap<>();

         for(var var13 : var1.entrySet()) {
            String var14 = var13.getKey();
            String var15 = var14.length() > 5 ? var14.substring(0, 5) : var14;
            String var7 = var13.getValue().get(0);

            for(String var9 : var13.getValue()) {
               if (var9.toLowerCase(Locale.ROOT).startsWith(var15)) {
                  var7 = var9;
                  break;
               }
            }

            if (var14.equals("merchant") && var13.getValue().contains("commerce")) {
               var7 = "commerce";
            }

            var11.put(var14, var7);
         }

         SUPERVISED = var11;
         return var11;
      }
   }

   static String keyForTrade(String var0) {
      if (var0 == null) {
         return null;
      } else {
         String var1 = var0.toLowerCase(Locale.ROOT);
         String[][] var2 = new String[][]{{"blacksmith", "smith"}, {"smith", "smith"}, {"armor", "armor"}, {"chef", "cook"}, {"cook", "cook"}, {"baker", "cook"}, {"farm", "farm"}, {"rancher", "ranch"}, {"herd", "ranch"}, {"build", "build"}, {"carpenter", "build"}, {"mason", "blocks"}, {"miner", "mine"}, {"mine", "mine"}, {"alchem", "alchemy"}, {"herb", "herbs"}, {"leather", "leather"}, {"tanner", "leather"}, {"jewel", "jewelry"}, {"merchant", "shop"}, {"shop", "shop"}, {"trader", "shop"}, {"vendor", "shop"}, {"craft", "craft"}, {"smelt", "smelt"}};

         for(String[] var6 : var2) {
            if (var1.contains(var6[0])) {
               return var6[1];
            }
         }

         return null;
      }
   }

   static Info read(Ref<EntityStore> var0, Store<EntityStore> var1) {
      try {
         TownVillagerBinding var2 = (TownVillagerBinding)var1.getComponent(var0, TownVillagerBinding.getComponentType());
         TownsfolkCharacterBinding var3 = (TownsfolkCharacterBinding)var1.getComponent(var0, TownsfolkCharacterBinding.getComponentType());
         String var4 = var3 == null ? null : var3.getAssignmentKind();
         if (var4 != null && var4.equalsIgnoreCase("guild_adventurer")) {
            return null;
         } else {
            boolean var5 = var4 != null && var4.equalsIgnoreCase("tourist");
            if (var3 != null && var2 != null) {
               TownsfolkProgress var6 = progressOf(var1, var2, var3);
               if (var6 != null && (!var5 || worker(var6))) {
                  Info var7 = townsfolk(var6);
                  if (var7 != null) {
                     return var7;
                  }
               }
            }

            if (var5) {
               return null;
            } else {
               String var11 = var2 == null ? null : var2.getKind();
               if (var11 != null && !var11.isBlank() && !TownVillagerBinding.isVisitorKind(var11) && !TownVillagerBinding.isRescueKind(var11)) {
                  String var12 = null;

                  try {
                     var12 = AetherhavenRoleLabels.kindDisplayTitle(var11);
                  } catch (Throwable var9) {
                  }

                  return var12 != null && !var12.isBlank() && !var12.equalsIgnoreCase("resident") ? new Info(var12.toUpperCase(Locale.ROOT), keyForVillager(var11, var12), -1, (String)null) : null;
               } else {
                  return null;
               }
            }
         }
      } catch (Throwable var10) {
         return null;
      }
   }

   static String progressKey(String var0) {
      return var0 == null ? null : var0.trim().toLowerCase(Locale.ROOT);
   }

   static TownsfolkProgress progressOf(Store<EntityStore> var0, TownVillagerBinding var1, TownsfolkCharacterBinding var2) {
      try {
         World var3 = ((EntityStore)var0.getExternalData()).getWorld();
         TownManager var4 = var3 == null ? null : AetherhavenWorldRegistries.getOrCreateTownManager(var3, AetherhavenPlugin.get());
         TownRecord var5 = var4 != null && var1.getTownId() != null ? var4.getTown(var1.getTownId()) : null;
         return var5 != null && var2.getCharacterId() != null ? (TownsfolkProgress)var5.getTownsfolkProgress().get(progressKey(var2.getCharacterId())) : null;
      } catch (Throwable var6) {
         return null;
      }
   }

   static boolean worker(TownsfolkProgress var0) {
      if (var0 == null) {
         return false;
      } else {
         try {
            if (var0.isEmployed()) {
               return true;
            }
         } catch (Throwable var6) {
         }

         for(TownsfolkWorkType var4 : TownsfolkWorkType.values()) {
            int var5 = var0.priority(var4);
            if (var5 >= 1 && var5 <= 4) {
               return true;
            }
         }

         return false;
      }
   }

   private static Info townsfolk(TownsfolkProgress var0) {
      if (var0 == null) {
         return null;
      } else {
         TownsfolkWorkType var1 = null;
         int var2 = 99;
         int var3 = -1;

         for(TownsfolkWorkType var7 : TownsfolkWorkType.values()) {
            int var8 = var0.priority(var7);
            int var9 = var0.skill(var7.skill);
            if (var8 >= 1 && var8 <= 4 && (var8 < var2 || var8 == var2 && var9 > var3)) {
               var1 = var7;
               var2 = var8;
               var3 = var9;
            }
         }

         if (var1 == null) {
            for(TownsfolkWorkType var16 : TownsfolkWorkType.values()) {
               int var17 = var0.skill(var16.skill);
               if (var17 > var3) {
                  var1 = var16;
                  var3 = var17;
               }
            }

            if (var1 == null) {
               return null;
            }
         }

         String var11 = JobPalette.keyOfWorkType(var1.id);
         String var13 = (String)NOUN.getOrDefault(var1.id, JobPalette.word(var11));
         String var15 = var0.isEmployed() && DOING.containsKey(var1.id) ? "working on " + (String)DOING.get(var1.id) : null;
         return new Info(var13.toUpperCase(Locale.ROOT), var11, Math.max(1, Math.min(10, var3)), var15);
      }
   }

   static int wordWidth(String var0) {
      double var1 = (double)0.0F;

      for(char var6 : var0.toCharArray()) {
         var1 += var6 == 'I' ? (double)6.0F : (var6 != 'J' && var6 != 'L' ? (var6 != 'M' && var6 != 'W' ? 10.2 : (double)13.0F) : 8.6);
      }

      return (int)Math.ceil(var1);
   }

   static void show(UICommandBuilder var0, Info var1, boolean var2, String var3) {
      if (var1 == null) {
         var0.set("#DialoguePanel #DialogueFill #NameRule #NameRuleCol #NameRuleL #AWRuleTint.Visible", false);
         var0.set("#DialoguePanel #DialogueFill #AWJobLine.Visible", false);
         var0.set("#DialoguePanel #DialogueFill #AWJobEdge.Visible", false);
         var0.set("#DialoguePanel #DialogueFill #AWJobGlow.Visible", false);
         if (var3 != null) {
            NameFont.show(var0, "#DialoguePanel #DialogueFill #HeaderRow #SpeakerNameFrame #AWNameGlyphs", "AWN", var3, (double)20.0F, (double)0.0F, 56, 14, (String)null);
         }

      } else {
         String var4 = colourOf(var1.key());
         Anchor var5 = new Anchor();
         var5.setLeft(Value.of(var2 ? 70 : 6));
         var5.setRight(Value.of(0));
         var5.setTop(Value.of(46));
         var5.setHeight(Value.of(14));
         var0.setObject("#DialoguePanel #DialogueFill #AWJobLine.Anchor", var5);
         var0.set("#DialoguePanel #DialogueFill #AWJobWord.Text", var1.word());
         var0.set("#DialoguePanel #DialogueFill #AWJobWord.Style.TextColor", var4);
         boolean var6 = var1.level() > 0;
         var0.set("#DialoguePanel #DialogueFill #AWJobBar.Visible", var6);
         var0.set("#DialoguePanel #DialogueFill #AWJobLv.Visible", var6);
         int var7 = wordWidth(var1.word()) + 18;
         if (var6) {
            Anchor var8 = new Anchor();
            var8.setLeft(Value.of(var7));
            var8.setTop(Value.of(3));
            var8.setWidth(Value.of(116));
            var8.setHeight(Value.of(8));
            var0.setObject("#DialoguePanel #DialogueFill #AWJobBar.Anchor", var8);

            for(int var9 = 0; var9 < 10; ++var9) {
               var0.setObject("#DialoguePanel #DialogueFill #AWJobBar #AWJS" + var9 + ".Background", (new PatchStyle()).setColor(Value.of(var9 < var1.level() ? var4 : "#42392c")));
            }

            Anchor var11 = new Anchor();
            var11.setLeft(Value.of(var7 + 116 + 10));
            var11.setTop(Value.of(1));
            var11.setWidth(Value.of(60));
            var11.setHeight(Value.of(12));
            var0.setObject("#DialoguePanel #DialogueFill #AWJobLv.Anchor", var11);
            var0.set("#DialoguePanel #DialogueFill #AWJobLv.Text", "LV " + var1.level());
         }

         boolean var10 = var1.task() != null;
         var0.set("#DialoguePanel #DialogueFill #AWJobTask.Visible", var10);
         if (var10) {
            var0.set("#DialoguePanel #DialogueFill #AWJobTask.Text", var1.task());
         }

         var0.set("#DialoguePanel #DialogueFill #AWJobLine.Visible", true);
         var0.setObject("#DialoguePanel #DialogueFill #NameRule #NameRuleCol #NameRuleL #AWRuleTint.Background", (new PatchStyle(Value.of("Aetherhaven/AetherWalk/RuleTintL.png"))).setColor(Value.of(var4)));
         var0.set("#DialoguePanel #DialogueFill #NameRule #NameRuleCol #NameRuleL #AWRuleTint.Visible", true);
         var0.set("#DialoguePanel #DialogueFill #AWJobEdge.Visible", false);
         var0.set("#DialoguePanel #DialogueFill #AWJobGlow.Visible", false);
         if (var3 != null) {
            NameFont.show(var0, "#DialoguePanel #DialogueFill #HeaderRow #SpeakerNameFrame #AWNameGlyphs", "AWN", var3, (double)20.0F, (double)0.0F, 56, 0, (String)null);
         }

      }
   }

   static int nameDy(Info var0) {
      return var0 == null ? 14 : 0;
   }

   static boolean has(UUID var0) {
      DialogueStyle.Rows var1 = var0 == null ? null : DialogueStyle.rows(var0);
      return var1 != null && "cinematic".equals(var1.style);
   }

   static void hide(UICommandBuilder var0) {
      var0.set("#DialoguePanel #DialogueFill #NameRule #NameRuleCol #NameRuleL #AWRuleTint.Visible", false);
      var0.set("#DialoguePanel #DialogueFill #AWJobLine.Visible", false);
      var0.set("#DialoguePanel #DialogueFill #AWJobEdge.Visible", false);
      var0.set("#DialoguePanel #DialogueFill #AWJobGlow.Visible", false);
   }

   static void restore(UICommandBuilder var0, UUID var1) {
      TalkLife.Talk var2 = (TalkLife.Talk)TalkLife.BY_PLAYER.get(var1);
      if (var2 != null && var2.job != null && has(var1)) {
         show(var0, var2.job, DialogueStyle.heartShown(var1), DialogueStyle.glyphName(var1));
      }

   }

   static void push(PageManager var0, Info var1, boolean var2, String var3) {
      CustomUIPage var4 = var0 == null ? null : var0.getCustomPage();
      if (DialogueStyle.isDialogue(var4)) {
         UICommandBuilder var5 = new UICommandBuilder();
         show(var5, var1, var2, var3);
         var0.updateLegacyCustomPage(new CustomPage(var4.getClass().getName(), false, false, var4.getLifetime(), var5.getCommands(), UIEventBuilder.EMPTY_EVENT_BINDING_ARRAY));
      }
   }

   static {
      OWN.put("elder", "#2f8f8f");
      OWN.put("innkeeper", "#c0486a");
      OWN.put("bard", "#6a4cff");
      OWN.put("priestess", "#7ec8ff");
      OWN.put("florist", "#a8d83a");
      OWN.put("logger", "#3f8f3a");
      OWN.put("doctor", "#e83a5a");
      OWN.put("guild_master", "#4a66d8");
      OWN.put("monster_hunter", "#b8302a");
      OWN.put("crystal_keeper", "#5fe0d0");
      OWN.put("pyrotechnic", "#ff3fd8");
      OWN.put("clown", "#ff6a30");
      OWN.put("halloween", "#ff8000");
      OWN.put("furniture_merchant", "#b07a48");
      OWN.put("guard", "#8f98a6");
      OWN.put("adventurer", "#d060c0");
      OWN.put("wanderer", "#c9935a");
   }

   static record Info(String word, String key, int level, String task) {
   }
}
