package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.geode.GeodeLootFiles;
import com.hexvane.aetherhaven.geode.GeodeLootTable;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.Packet;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.protocol.packets.interface_.CustomPage;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageEvent;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageEventType;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommand;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommandType;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBinding;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.PatchStyle;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bson.BsonDocument;
import org.bson.BsonString;
import org.bson.BsonValue;

final class ManagementStyle {
   static final String PREFIX = "Aetherhaven/";
   static final String SOUND_TAB = "AetherWalk_Dialogue_Scroll";
   static final String SOUND_PICK = "AetherWalk_Dialogue_Pick";
   static final String SOUND_CLOSE = "AetherWalk_Dialogue_Close";
   static final String SOUND_GIFT = "AetherWalk_Dialogue_Gift";
   static final String SOUND_AMOUNT = "AetherWalk_Shop_Quantity";
   static final String SOUND_COIN = "AetherWalk_Shop_Buy";
   static final String SOUND_SAVE = "AetherWalk_Build";
   static final String SOUND_ACCEPT = "AetherWalk_Accept";
   private static final String[][] PAGES = new String[][]{{"NEEDS", ".VillagerNeedsOverviewPage", "VillagerNeedsOverview", "TownJournalVillagerRow", "HeartSlot"}, {"LOG", ".TownLogPage", "TownLogPage", "TownLogRow"}, {"PALETTE", ".BlockPalettePage", "BlockPalettePage", "BlockPaletteCategoryRow"}, {"STAFF", ".ShopStaffingPage", "ShopStaffingPage", "InnGuestRow", "InnGuestCard"}, {"PERMS", ".TownMemberPermissionsPage", "TownMemberPermissionsPage"}, {"WAREHOUSE", ".WarehousePage", "WarehousePage", "WarehouseItemSlot", "WarehouseItemRow", "WarehouseProductionCard", "WarehouseProductionSlot"}, {"PATTERNS", ".PatternBookPage", "PatternBookPage", "PatternBookCell", "PatternBookCost"}, {"CLINIC", ".ClinicPage", "ClinicPage", "ClinicPatient"}, {"UPGRADES", ".WorkplaceUpgradesPage", "WorkplaceUpgradesPage", "BuildingUpgradeNode", "BuildingUpgradeBand", "BuildingUpgradeCost", "RestaurantMenuRow"}, {"CALENDAR", ".CalendarPage", "CalendarPage", "CalendarDayCell", "CalendarSeasonFlourish"}, {"TREASURY", ".TreasuryPage", "TreasuryPage", "TreasuryTaxResidentRow", "TownBills", "TownBillRow"}, {"EXPANSION", ".TownExpansionPage", "TownExpansionPage", "TownExpansionChunkCell"}, {"CHARTER", ".CharterTownPage", "CharterTownPage"}, {"AMENDMENTS", ".CharterAmendmentsPage", "CharterAmendments", "BuildingUpgradeNode"}, {"STYLEPICK", ".TownStylePickerPage", "TownStylePickerPage", "TownStyleCard"}, {"HALLOWS_LB", ".HallowsEveLeaderboardPage", "HallowsEveLeaderboardPage", "HallowsEveLeaderboardRow"}, {"MARKET_LB", ".MarketLeaderboardPage", "MarketLeaderboardPage", "MarketLeaderboardRow"}, {"SNOWBALL_LB", ".SnowballLeaderboardPage", "SnowballLeaderboardPage", "SnowballLeaderboardRow"}, {"TREECLIMB_LB", ".TreeClimbLeaderboardPage", "TreeClimbLeaderboardPage", "TreeClimbLeaderboardRow"}, {"REWARD", ".FestivalRewardWindowPage", "FestivalRewardWindow", "FestivalRewardWindowRow"}, {"FEASTS", ".FeastPage", "Feasts"}, {"PROJECTS", ".BuildingProjectsPage", "BuildingProjectsPage", "BuildingProjectCard"}, {"PLOTCRAFT", ".PlotCraftingPage", "PlotCraftingPage", "PlotCraftingStyleFilterRow", "PlotCraftingBuildingRow", "PlotCraftingBuildingGridCell", "PlotCraftingInfoMaterialRow", "PlotCraftingInfoModRow"}, {"WORKPLACE", ".WorkplacePage", "WorkplacePage", "WorkplaceTypeCard", "WorkplaceTypeCardRow", "WorkplaceTypeFilter", "WorkplaceTypeHeading"}, {"ORDERS", ".WorkplaceOrdersPage", "WorkplaceOrdersPage", "WorkplaceOrderRow", "WorkplaceRecipeRow", "WorkplaceFurnaceRow", "WorkplaceMaterialRow", "WorkplaceMaterialCard", "WorkplaceMaterialGridRow", "AlchemyDesigner", "AlchemyFamilyChoice", "ArmoryDesigner", "CultivationCropChoice", "CultivationFamilyRow", "JewelryDesigner", "JewelryGemChoice", "JewelryGradeChoice", "WarehouseItemSlot"}, {"STATION", ".WorkplaceStationPage", "WorkplaceStationPage", "WorkplaceMaterialRow", "WorkplaceMaterialCard", "WorkplaceMaterialGridRow"}, {"MODE", ".WorkplaceModePage", "WorkplaceModePage"}, {"PROFKIT", ".ProfessionKitPage", "ProfessionKitPage", "ProfessionKitRow", "ProfessionKitCard"}, {"GUARDKIT", ".GuardKitPage", "GuardKitPage", "ProfessionKitRow", "ProfessionKitCard"}, {"GUARDDUTY", ".GuardDutyPage", "GuardDutyPage"}, {"FOUNDER", ".FounderStatuePage", "FounderStatuePage", "FounderStatueArmorSlot", "FounderStatueArmorChoice", "FounderStatuePose"}, {"GAIA", ".GaiaStatueRevivePage", "GaiaStatueRevivePage", "GaiaStatueReviveRow", "GaiaStatueAppearanceRow"}, {"TRAVEL", ".TouristPortalTravelPage", "TouristPortalTravelPage", "TouristPortalTravelRow"}, {"INN", ".InnOutreachPage", "InnOutreachPage", "InnGuestRow", "InnGuestCard"}, {"INTRO", ".IntroQuestPromptPage", "IntroQuestPromptPage"}, {"TRANSFER", ".SaveContentTransferPage", "SaveContentTransferPage"}, {"BACKPACK", ".BackpackPage", "BackpackPage", "BackpackChoice", "BackpackControl", "BackpackMusicChoice", "WarehouseItemSlot"}, {"BACKPACKWS", ".BackpackWorkshopPage", "BackpackWorkshopPage", "BackpackOwnedChoice", "BackpackUpgradeNode"}, {"MIRROR", ".HandMirrorPage", "HandMirror", "HandMirrorPiece", "HandMirrorPieceRow", "HandMirrorSlot"}, {"WARDROBERES", ".VillagerWardrobeResidentPage", "VillagerWardrobeResident", "VillagerWardrobeResidentRow"}, {"WARDROBE", ".VillagerWardrobeCustomizePage", "VillagerWardrobeCustomize", "VillagerWardrobeSlotSection"}, {"CREATOR", ".TownsfolkCreatorPage", "TownsfolkCreatorPage", "TownsfolkCreatorItem", "TownsfolkCreatorRequirement", "TownsfolkCreatorScore"}, {"GIFTS", ".VillagerGiftHistoryPage", "VillagerGiftHistory"}, {"FARMER", ".FarmerFieldPage", "FarmerFieldPage", "FarmAlmanacCrop", "FarmAlmanacWeek", "FarmFieldCell", "FarmFieldCrop", "GroveStock"}, {"GROWER", ".GrowerSitePage", "GrowerSitePage", "GrowerBedCard", "GrowerCropCard", "GroveStock"}, {"GROVE", ".GrovePage", "GrovePage", "GroveSapling", "GroveStone", "GroveStock"}, {"SPIRIT", ".SpiritGardenPage", "SpiritGardenPage", "SpiritGardenPlanter", "SpiritGardenSeed", "GroveStock"}, {"FOODSITE", ".FoodSitePage", "FoodSitePage"}, {"PRODSTORE", ".ProductionStoragePage", "ProductionStorage", "ProductionStorageSlot"}, {"PRODUNLOCK", ".ProductionStorageUnlocksPage", "ProductionStorageUnlocks", "ProductionUnlockCell", "ProductionUnlockGridRow"}, {"PRODPICK", ".ProductionMaterialPickerPage", "ProductionMaterialPicker", "ProductionUnlockCell", "ProductionUnlockGridRow"}, {"BARN", ".RancherHerdPage", "RancherHerdPage", "RancherAnimalShopPage", "BarnAnimalCard", "BarnAnimalRow", "BarnAnimalSlot", "BarnHeartSlot"}, {"HUNT", ".HuntPage", "HuntPage", "HuntCard", "HuntTraining"}, {"EXCAVATION", ".ExcavationPage", "ExcavationPage", "ExcavationCell"}, {"GEODE", ".GeodeOpenPage", "GeodeOpen", "GeodeOpenRow"}, {"SHAFTSETUP", ".MineshaftSetupPage", "MineshaftSetupPage"}, {"SHAFTPLAN", ".MineshaftPlannerPage", "MineshaftPlannerPage", "MineshaftPlannerCell"}, {"MINEUP", ".PlacedMineUpgradePage", "PlacedMineUpgradePage", "MiningReviewNode"}, {"REPAIR", ".BlacksmithRepairPage", "BlacksmithRepairPage", "BlacksmithRepairElement"}, {"CAULDRON", ".AlchemyCauldronPage", "AlchemyCauldronPage", "AlchemyIngredientRow"}, {"JEWELRY", ".JewelryCraftingPage", "JewelryCraftingPage"}, {"APPRAISAL", ".JewelryAppraisalPage", "JewelryAppraisal", "JewelryAppraisalRow"}, {"PROPSHOP", ".PropShopPage", "PropShopPage", "PropShopPaletteGridCell", "PlotCraftingBuildingRow", "PlotCraftingBuildingGridCell"}, {"PROPPLACE", ".PropPlacementPage", "PropPlacementPage"}, {"PREFAB", ".PropPrefabBrowserPage", "PropPrefabBrowserPage"}, {"SHOPSPOTCFG", ".ShopSpotConfigPage", "ShopSpotConfigPage"}, {"WALLPLACE", ".WallPlacementPage", "WallPlacementPage"}, {"PLOTPLACE", ".PlotPlacementPage", "PlotPlacementPage"}, {"CHARTERMOVE", ".CharterRelocationPage", "PlotPlacementPage"}, {"LOCALB", ".LocalBuildingsPage", "LocalBuildingsPage", "LocalBuildingsRow"}, {"BUILDEDIT", ".BuildingEditorPage", "BuildingEditorPage", "BuildingEditorRow"}, {"DIFFICULTY", ".DifficultyPage", "DifficultyPage"}, {"WIZARD", ".PlotCreatorWizardPage", "PlotCreatorWizardPage", "PlotCreatorToggleRow"}, {"SPOTS", ".PlotCreatorImportantSpotsPage", "PlotCreatorImportantSpotsPage", "PlotCreatorToggleRow"}, {"MATERIALS", ".PlotCreatorMaterialsPage", "PlotCreatorMaterialsPage", "PlotCreatorMaterialEditRow"}, {"POIACTIVITY", ".PlotCreatorPoiActivityPage", "PlotCreatorPoiActivityPage"}, {"RESTYPE", ".PlotCreatorResourceTypePickerPage", "PlotCreatorResourceTypePickerPage", "PlotCreatorResourceTypePickerCell", "PlotCreatorResourceTypePickerRow"}, {"STEPJUMP", ".PlotCreatorStepJumpPage", "PlotCreatorStepJumpPage", "PlotCreatorStepJumpNode"}, {"CANCELCONFIRM", ".PlotCreatorCancelConfirmPage", "PlotCreatorCancelConfirmPage"}, {"POICONFIG", ".PoiMarkerConfigPage", "PoiMarkerConfigPage"}, {"PATHMODE", ".PathToolModeJumpPage", "PathToolModeJumpPage", "PathToolModeJumpNode"}, {"PATHLIST", ".PathToolStyleListPage", "PathToolStyleListPage", "PathToolStyleListRow"}, {"PATHPICK", ".PathToolStylePickPage", "PathToolStylePickPage", "PathToolStyleListRow"}, {"PATHNAME", ".PathToolStyleNamePage", "PathToolStyleNamePage"}, {"PATHWIDTH", ".PathToolWidthPage", "PathToolWidthPage", "PathToolWidthPreviewCell", "PathToolWidthPreviewRow"}, {"PATROLASSIGN", ".PatrolWandAssignGuardPage", "PatrolWandAssignGuardPage", "PatrolWandAssignGuardRow"}, {"PATROLNAME", ".PatrolWandNameRoutePage", "PatrolWandNameRoutePage"}, {"MOUNTDESIGN", ".MountDesignerPage", "MountDesignerPage", "MountDesignSection", "MountDesignTile", "MountDesignKindTab"}, {"MOUNTHERD", ".MountHerdPage", "MountHerdPage", "MountHerdRow"}};
   private static final String[][] WORK_COLOURS = new String[][]{{"#9cdeb4", "#8fd18f"}, {"#9fc5b2", "#8fd18f"}, {"#d9c9a3", "#e6dcc0"}, {"#e8c984", "#d6b46a"}, {"#e4e9ef", "#f3e5c5"}, {"#92a0aa", "#96896c"}, {"#6f7884", "#6d6658"}, {"#5d6670", "#6d6658"}, {"#30353b", "#2a3228"}, {"#96a9be", "#96896c"}, {"#e1d7ee", "#f3e5c5"}};
   private static final Map<String, String> WORK_ICONS = new ConcurrentHashMap<>();
   private static final Pattern MESSAGE_ROW = Pattern.compile("^(.*) #MessageLabel\\.TextSpans$");
   private static final Pattern AMOUNT = Pattern.compile("\"amount\"\\s*:\\s*\"([^\"]+)\"");
   private static final Pattern ACTION = Pattern.compile("\"Action\"\\s*:\\s*\"([^\"]+)\"");
   private static final Pattern CHANCE = Pattern.compile("^\\s*(\\d+\\s*%)\\s*(.*)$");
   private static final int SEGMENTS = 10;
   private static final int CLINIC_SEGMENTS = 20;
   private static final Pattern PATTERN_SUMMARY = Pattern.compile("^\\s*PATTERNS\\s+(\\d+)\\s*/\\s*(\\d+)\\s*$");
   private static final Pattern MEDICINE = Pattern.compile("^\\s*(\\d+)\\s*/\\s*(\\d+)\\s+medicine\\s*$");
   private static final String[][] UPGRADE_COLOURS = new String[][]{{"#48576a", "#42392c"}, {"#ab9060", "#8a7440"}, {"#7bad99", "#d6b46a"}, {"#c5cdd5", "#e6dcc0"}, {"#e8c984", "#d6b46a"}, {"#98a3ae", "#96896c"}, {"#96d4b4", "#8fd18f"}, {"#889bad", "#6d6658"}, {"#acb5bf", "#e6dcc0"}, {"#b4becb", "#beb08c"}};
   private static final Pattern TREASURY_TAB = Pattern.compile("^#Tab(Coins|Tithe|Bills)Button\\.Disabled$");
   private static final int CAP_SEGMENTS = 8;
   private static final Pattern FRACTION = Pattern.compile("^\\s*(\\d+)\\s*/\\s*(\\d+)\\s*$");
   static final int INVENTORY_TALL = 375;
   static final int INVENTORY_SHORT = 168;
   private static final Map<UUID, String> LAST_KEY = new ConcurrentHashMap<>();
   private static final Map<UUID, Kind> OURS = new ConcurrentHashMap<>();
   static final String[] PLOT_TABS = new String[]{"Core", "Decorations", "Festivals", "Favorites", "Community"};
   private static final Pattern COMMERCE = Pattern.compile("Commerce (\\d+)");
   private static final Pattern CHANCE_PCT = Pattern.compile("^(\\d+%)");
   private static final Map<UUID, String> APPRAISE_PICK = new ConcurrentHashMap<>();
   private static final Pattern SLOT = Pattern.compile("\"Slot\"\\s*:\\s*\"?(-?\\d+)");
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   private static volatile boolean started;
   private static volatile boolean warned;
   static final String GIFT_WINDOW = "Aetherhaven/FestivalGiftWindow_Walk.ui";
   private static final Pattern REPAIR_ALL_ROW = Pattern.compile("^#ElementList\\[(\\d+)] #Durability\\.TextSpans$");
   private static final Pattern GOLD_FEE = Pattern.compile("(\\d+)\\s*gold", 2);
   private static final Pattern REPAIR_DURABILITY = Pattern.compile("^#ElementList\\[(\\d+)] #Durability\\.Text$");
   private static final Pattern PERCENT = Pattern.compile("(\\d+)\\s*%");
   static final int REPAIR_BAR = 210;
   static final int FOUND_PER_ROW = 9;
   static final int FOUND_CELL = 58;
   static final int FOUND_WIDTH = 548;
   static final int FOUND_ROWS = 4;

   static void gone(UUID var0) {
      if (var0 != null) {
         LAST_KEY.remove(var0);
         OURS.remove(var0);
         PlotPanel.gone(var0);
      }
   }

   static CustomUICommand[] plotTabLabels(CustomUICommand[] var0) {
      UICommandBuilder var1 = new UICommandBuilder();

      for(CustomUICommand var5 : var0) {
         if (var5 != null && var5.type == CustomUICommandType.Set && "#PlotCraftTabs.SelectedTab".equals(var5.selector) && var5.data != null) {
            for(int var6 = 0; var6 < PLOT_TABS.length; ++var6) {
               String var10001 = "#AfTabLbl" + var6 + ".Style.TextColor";
               String var10003 = PLOT_TABS[var6];
               var1.set(var10001, var5.data.contains("\"" + var10003 + "\"") ? "#d6b46a" : "#96896c");
            }
         }
      }

      return var1.getCommands();
   }

   static CustomUICommand[] staffRows(CustomUICommand[] var0) {
      UICommandBuilder var1 = new UICommandBuilder();
      String var2 = null;
      CustomUICommand var3 = null;

      for(CustomUICommand var7 : var0) {
         if (var7 != null && var7.type == CustomUICommandType.Set && var7.selector != null && var7.data != null) {
            if (var7.selector.endsWith(" #Skill.Text")) {
               Matcher var13 = COMMERCE.matcher(String.valueOf(text(var7.data, (String)null)));
               int var14 = var13.find() ? Integer.parseInt(var13.group(1)) : 0;
               String var10 = var7.selector.substring(0, var7.selector.length() - " #Skill.Text".length());

               for(int var11 = 1; var11 <= 10; ++var11) {
                  var1.set(var10 + " #Pip" + var11 + ".Background", var11 <= var14 ? "#d6b46a" : "#3a3226");
               }
            } else if (var7.selector.equals("#Chance.Text")) {
               String var8 = String.valueOf(text(var7.data, (String)null));
               Matcher var9 = CHANCE_PCT.matcher(var8.trim());
               if (var9.find()) {
                  var7.data = quote(var9.group(1));
               }

               var1.set("#ChanceSub.Visible", !var8.isBlank());
            } else if (var7.selector.equals("#ClerkName.Text")) {
               var2 = text(var7.data, (String)null);
            } else if (var7.selector.equals("#Assign.Text")) {
               var3 = var7;
            }
         }
      }

      if (var3 != null && var2 != null && !var2.isBlank() && !"Choose a clerk".equals(var2) && "Assign clerk".equals(text(var3.data, (String)null))) {
         String var12 = var2.trim();
         if (var12.length() > 14 && var12.indexOf(32) > 0) {
            var12 = var12.substring(0, var12.indexOf(32));
         }

         var3.data = quote("Make " + var12 + " the clerk");
      }

      return var1.getCommands();
   }

   static CustomUICommand[] appraisalTray(UUID var0, CustomPage var1, boolean var2) {
      if (var0 != null && var2) {
         APPRAISE_PICK.remove(var0);
      }

      UICommandBuilder var3 = new UICommandBuilder();
      HashMap<String, CustomUICommand> var4 = new HashMap<>();
      boolean var5 = false;

      for(CustomUICommand var9 : var1.commands) {
         if (var9 != null && var9.type == CustomUICommandType.Set && var9.selector != null && var9.data != null) {
            if (var9.selector.endsWith(" #Line.TextSpans")) {
               var5 = true;
               String var10 = var9.selector.substring(0, var9.selector.length() - " #Line.TextSpans".length());
               var3.set(var10 + " #Unid.Visible", var9.data.contains("statusUnidentified"));
            } else if (var9.selector.endsWith(" #JewelryAppraisalItemGrid.Slots")) {
               var4.put(var9.selector.substring(0, var9.selector.length() - " #JewelryAppraisalItemGrid.Slots".length()), var9);
            } else if (var9.selector.equals("#DetailPick.TextSpans") && var0 != null && (var9.data.contains("jewelryAppraisal.pick") || var9.data.contains("jewelryAppraisal.empty"))) {
               APPRAISE_PICK.remove(var0);
            }
         }
      }

      if (!var5) {
         return var3.getCommands();
      } else {
         String var14 = var0 == null ? null : (String)APPRAISE_PICK.get(var0);
         CustomUICommand var15 = null;
         if (var1.eventBindings != null) {
            for(CustomUIEventBinding var11 : var1.eventBindings) {
               if (var11 != null && var11.selector != null && var11.data != null && var11.selector.contains("#JewelryAppraisalRows[")) {
                  Matcher var12 = SLOT.matcher(var11.data);
                  boolean var13 = var14 != null && var12.find() && var12.group(1).equals(var14);
                  var3.set(var11.selector + " #Sel.Visible", var13);
                  if (var13) {
                     var15 = (CustomUICommand)var4.get(var11.selector);
                  }
               }
            }
         }

         if (var15 != null) {
            var3.set("#SelGrid.Visible", true);
         } else {
            var3.set("#SelGrid.Visible", false);
         }

         CustomUICommand[] var17 = var3.getCommands();
         if (var15 == null) {
            return var17;
         } else {
            CustomUICommand[] var19 = (CustomUICommand[])Arrays.copyOf(var17, var17.length + 1);
            var19[var17.length] = new CustomUICommand(CustomUICommandType.Set, "#SelGrid.Slots", var15.data, (String)null);
            return var19;
         }
      }
   }

   static CustomUICommand[] withoutPlotAnchors(CustomUICommand[] var0) {
      ArrayList<CustomUICommand> var1 = new ArrayList<>();

      for(CustomUICommand var5 : var0) {
         if (var5 == null || var5.selector == null || !var5.selector.equals("#CraftPanelStack.Anchor") && !var5.selector.equals("#BuildingListScroll.Anchor")) {
            var1.add(var5);
         }
      }

      return var1.size() == var0.length ? var0 : (CustomUICommand[])var1.toArray(new CustomUICommand[0]);
   }

   private static CustomUICommand[] join(CustomUICommand[] var0, CustomUICommand[] var1) {
      if (var0 != null && var0.length != 0) {
         if (var1 != null && var1.length != 0) {
            CustomUICommand[] var2 = new CustomUICommand[var0.length + var1.length];
            System.arraycopy(var0, 0, var2, 0, var0.length);
            System.arraycopy(var1, 0, var2, var0.length, var1.length);
            return var2;
         } else {
            return var0;
         }
      } else {
         return var1;
      }
   }

   private ManagementStyle() {
   }

   static synchronized void start() {
      if (!started) {
         started = true;

         try {
            PacketAdapters.registerOutbound(ManagementStyle::onOutbound);
            PacketAdapters.registerInbound(ManagementStyle::onInbound);
         } catch (Throwable var1) {
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] management screen style off: " + String.valueOf(var1));
         }

      }
   }

   private static boolean enabled() {
      try {
         return AetherhavenWalkPlugin.config().constructionStyle;
      } catch (Throwable var1) {
         return true;
      }
   }

   private static boolean soundsOn() {
      try {
         return AetherhavenWalkPlugin.config().constructionSounds;
      } catch (Throwable var1) {
         return true;
      }
   }

   static Kind kindOf(String var0, CustomUICommand[] var1) {
      if (var0 != null) {
         for(String[] var5 : PAGES) {
            if (var0.endsWith(var5[1])) {
               return ManagementStyle.Kind.valueOf(var5[0]);
            }
         }
      }

      if (var1 != null) {
         for(CustomUICommand var14 : var1) {
            if (var14 != null && var14.type == CustomUICommandType.Append && var14.text != null) {
               String var6 = var14.text.trim();

               for(String[] var10 : PAGES) {
                  if (("Aetherhaven/" + var10[2] + ".ui").equals(var6)) {
                     return ManagementStyle.Kind.valueOf(var10[0]);
                  }
               }
            }
         }
      }

      return null;
   }

   private static String[] pageOf(Kind var0) {
      for(String[] var4 : PAGES) {
         if (var4[0].equals(var0.name())) {
            return var4;
         }
      }

      return null;
   }

   static String swap(Kind var0, String var1) {
      String[] var2 = pageOf(var0);
      if (var2 != null && var1 != null && var1.startsWith("Aetherhaven/") && var1.endsWith(".ui")) {
         String var3 = var1.substring("Aetherhaven/".length(), var1.length() - 3);

         for(int var4 = 2; var4 < var2.length; ++var4) {
            if (var2[var4].equals(var3)) {
               if (var0 == ManagementStyle.Kind.NEEDS && var3.equals("HeartSlot")) {
                  return "Aetherhaven/HeartSlotSmall_Walk.ui";
               }

               if (var0 == ManagementStyle.Kind.STAFF && var3.equals("InnGuestRow")) {
                  return "Aetherhaven/ShopStaffRow_Walk.ui";
               }

               if (var0 == ManagementStyle.Kind.STAFF && var3.equals("InnGuestCard")) {
                  return "Aetherhaven/ShopStaffCard_Walk.ui";
               }

               return "Aetherhaven/" + var3 + "_Walk.ui";
            }
         }

         return null;
      } else {
         return null;
      }
   }

   static String firstFile(Kind var0) {
      String[] var1 = pageOf(var0);
      return var1 == null ? null : "Aetherhaven/" + var1[2] + ".ui";
   }

   static List<String> uiFiles() {
      ArrayList<String> var0 = new ArrayList<>();

      for(String[] var4 : PAGES) {
         for(int var5 = 2; var5 < var4.length; ++var5) {
            var0.add("Aetherhaven/" + var4[var5] + "_Walk.ui");
         }
      }

      var0.add("Aetherhaven/ShopStaffRow_Walk.ui");
      var0.add("Aetherhaven/ShopStaffCard_Walk.ui");
      return var0;
   }

   static boolean onOutbound(PlayerRef var0, Packet var1) {
      if (var1 instanceof CustomPage var2) {
         if (var2.commands != null) {
            try {
               UUID var3 = var0 == null ? null : var0.getUuid();
               if (var3 != null && var2.key != null) {
                  LAST_KEY.put(var3, var2.key);
               }

               Kind var4 = kindOf(var2.key, var2.commands);
               if (var4 == null) {
                  if (var3 != null) {
                     OURS.remove(var3);
                  }

                  if (var2.key != null && var2.key.startsWith("com.hexvane.aetherhaven")) {
                     UiDebug.noteOnce(var0, var2.key, "page " + simple(var2.key) + ": not one of the management screens (Aetherhaven's own, or restyled by another part)");
                  }

                  return false;
               }

               if (!enabled() || !Switches.diamond(var0)) {
                  UiDebug.noteOnce(var0, "off|" + var2.key, "page " + simple(var2.key) + ": left alone (the diamond HUD or constructionStyle is off)");
                  return false;
               }

               if (var4 == ManagementStyle.Kind.WAREHOUSE) {
                  var2.commands = warehouseColours(withoutBagsButton(var2.commands));
               }

               if (var4 == ManagementStyle.Kind.CALENDAR) {
                  var2.commands = TownScreens.calendar(var2.commands);
               }

               if (var4 == ManagementStyle.Kind.PLOTCRAFT) {
                  var2.commands = withoutPlotAnchors(var2.commands);
               }

               boolean var5 = false;

               for(CustomUICommand var9 : var2.commands) {
                  if (var9 != null && var9.type == CustomUICommandType.Append && var9.text != null && swap(var4, var9.text.trim()) != null) {
                     String var10000 = var9.text.trim();
                     String[] var10001 = pageOf(var4);
                     // The barn opens either on its herd view or straight on the animal shop (and the pen chooser), each its own document.
                     if (var10000.endsWith(var10001[2] + ".ui") || var4 == ManagementStyle.Kind.BARN && var10000.endsWith("/RancherAnimalShopPage.ui")) {
                        var5 = true;
                     }
                  }
               }

               if (var5 && var3 != null) {
                  OURS.put(var3, var4);
               } else if (!var5 && var3 != null && OURS.get(var3) != var4) {
                  return false;
               }

               CustomUICommand[] var11 = rewrite(var0, var4, var2.commands, var5);
               if (var4 == ManagementStyle.Kind.PLOTPLACE || var4 == ManagementStyle.Kind.CHARTERMOVE) {
                  var11 = join(var11, PlotPanel.rewrite(var0, var2, var5));
               }

               if (var4 == ManagementStyle.Kind.BACKPACK) {
                  var11 = join(var11, BackpackPanel.rewrite(var2));
               }

               if (var4 == ManagementStyle.Kind.UPGRADES) {
                  var11 = join(var11, UpgradesPanel.rewrite(var2.commands));
               }

               if (var4 == ManagementStyle.Kind.AMENDMENTS) {
                  var11 = join(var11, CharterPanel.rewrite(var2.commands));
               }

               if (var4 == ManagementStyle.Kind.PLOTCRAFT) {
                  var11 = join(var11, plotTabLabels(var2.commands));
               }

               if (var4 == ManagementStyle.Kind.STAFF) {
                  var11 = join(var11, staffRows(var2.commands));
               }

               if (var4 == ManagementStyle.Kind.APPRAISAL) {
                  var11 = join(var11, appraisalTray(var3, var2, var5));
               }

               if (UiDebug.on(var0) && (var5 || var11 != null && var11.length > 0)) {
                  UiDebug.note(var0, (var5 ? "page " : "update of ") + simple(var2.key) + " [" + String.valueOf(var4) + "]: " + swapped(var2.commands) + (var11 != null && var11.length != 0 ? ", added " + var11.length + " commands" : ""));
               }

               if (var11 != null && var11.length > 0) {
                  CustomUICommand[] var12 = new CustomUICommand[var2.commands.length + var11.length];
                  System.arraycopy(var2.commands, 0, var12, 0, var2.commands.length);
                  System.arraycopy(var11, 0, var12, var2.commands.length, var11.length);
                  var2.commands = var12;
               }
            } catch (Throwable var10) {
               UiDebug.error(var0, "management screen", var10);
               if (!warned) {
                  warned = true;
                  ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] management screen style: " + String.valueOf(var10));
               }
            }

            return false;
         }
      }

      return false;
   }

   private static String simple(String var0) {
      if (var0 == null) {
         return "?";
      } else {
         int var1 = var0.lastIndexOf(46);
         return var1 < 0 ? var0 : var0.substring(var1 + 1);
      }
   }

   static String swapped(CustomUICommand[] var0) {
      ArrayList<String> var1 = new ArrayList<>();
      if (var0 != null) {
         for(CustomUICommand var5 : var0) {
            if (var5 != null && var5.type == CustomUICommandType.Append && var5.text != null && var5.text.trim().endsWith("_Walk.ui") && !var5.text.contains("RaidBarSeparator")) {
               String var6 = var5.text.trim();
               String var7 = var6.substring(var6.lastIndexOf(47) + 1);
               if (!var1.contains(var7)) {
                  var1.add(var7);
               }
            }
         }
      }

      return var1.isEmpty() ? "no file of ours in it" : "swapped to " + String.join(", ", var1);
   }

   static CustomUICommand[] withoutBagsButton(CustomUICommand[] var0) {
      int var1 = 0;

      for(CustomUICommand var5 : var0) {
         if (isBagsInsert(var5)) {
            ++var1;
         }
      }

      if (var1 == 0) {
         return var0;
      } else {
         CustomUICommand[] var8 = new CustomUICommand[var0.length - var1];
         int var9 = 0;

         for(CustomUICommand var7 : var0) {
            if (!isBagsInsert(var7)) {
               var8[var9++] = var7;
            }
         }

         return var8;
      }
   }

   static CustomUICommand[] warehouseColours(CustomUICommand[] var0) {
      ArrayList<CustomUICommand> var1 = new ArrayList<>();

      for(CustomUICommand var5 : var0) {
         if (var5 != null && var5.type == CustomUICommandType.Set && var5.selector != null && var5.data != null) {
            if (var5.selector.endsWith(".Background") && (var5.data.contains("#1a2932") || var5.data.contains("#2b3038"))) {
               continue;
            }

            if (var5.data.contains("#929da7")) {
               var5.data = var5.data.replace("#929da7", "#6d6658");
            }
         }

         var1.add(var5);
      }

      return (CustomUICommand[])var1.toArray(new CustomUICommand[0]);
   }

   private static boolean isBagsInsert(CustomUICommand var0) {
      return var0 != null && (var0.type == CustomUICommandType.InsertBefore || var0.type == CustomUICommandType.Append) && var0.text != null && var0.text.startsWith("NoCube/");
   }

   static boolean isGiftWindow(CustomUICommand[] var0) {
      boolean var1 = false;

      for(CustomUICommand var5 : var0) {
         if (var5 != null && var5.type == CustomUICommandType.Set && var5.data != null) {
            if (var5.data.contains("window.headline.lost") || var5.data.contains("window.subtext.empty")) {
               return false;
            }

            if (var5.data.contains("window.headline.won") || var5.data.contains("window.headline.gifted") || var5.data.contains("window.subtext.items")) {
               var1 = true;
            }
         }
      }

      return var1;
   }

   static CustomUICommand[] rewrite(PlayerRef var0, Kind var1, CustomUICommand[] var2, boolean var3) {
      String var4 = var0 == null ? null : var0.getLanguage();
      UICommandBuilder var5 = new UICommandBuilder();
      boolean var6 = false;
      boolean var7 = var1 == ManagementStyle.Kind.REWARD && var3 && isGiftWindow(var2);
      if (var7) {
         var5.set("#FestivalRewardTitleText.TextSpans", Message.raw("Received gift"));
         var5.set("#FestivalRewardHeadline.TextSpans", Message.raw("A gift for you!"));
         var6 = true;
      }

      for(CustomUICommand var11 : var2) {
         if (var11 != null) {
            if (var11.type == CustomUICommandType.Set && var11.data != null && var11.data.contains("UI/Custom/padlock.png")) {
               var11.data = var11.data.replace("UI/Custom/padlock.png", "UI/Custom/Aetherhaven/AetherWalk/AF_Lock.png");
            }

            if (var1 == ManagementStyle.Kind.UPGRADES || var1 == ManagementStyle.Kind.AMENDMENTS) {
               if (var11.type == CustomUICommandType.AppendInline && var11.text != null) {
                  var11.text = recolour(var1 == ManagementStyle.Kind.AMENDMENTS ? TownScreens.amendmentsTree(var11.text) : var11.text);
               } else if (var11.type == CustomUICommandType.Set && var11.data != null) {
                  var11.data = recolour(var11.data);
               }
            }

            if (var1 == ManagementStyle.Kind.AMENDMENTS && var11.type == CustomUICommandType.Set && var11.selector != null && var11.data != null && (var11.selector.endsWith(" #Icon.AssetPath") || var11.selector.equals("#DetailIcon.AssetPath"))) {
               String var12 = TownScreens.charterIcon(var11.data);
               if (var12 != null) {
                  var11.data = quote(var12);
               }
            }

            if ((var11.type == CustomUICommandType.Append || var11.type == CustomUICommandType.InsertBefore) && var11.text != null) {
               String var18 = swap(var1, var11.text.trim());
               if (var18 != null) {
                  var11.text = var7 && var18.endsWith("/FestivalRewardWindow_Walk.ui") ? "Aetherhaven/FestivalGiftWindow_Walk.ui" : var18;
               }
            } else if (var11.type == CustomUICommandType.Set && var11.selector != null && var11.data != null) {
               String var17 = var11.selector;
               switch (var1.ordinal()) {
                  case 0:
                     int var30 = var17.equals("#HungerBar.Value") ? 0 : (var17.equals("#EnergyBar.Value") ? 1 : (var17.equals("#FunBar.Value") ? 2 : -1));
                     if (var30 >= 0) {
                        Double var34 = number(var11.data);
                        if (var34 != null) {
                           segments(var5, "N" + var30 + "L", var34);
                           var6 = true;
                        }
                     } else if (var17.equals("#ResidentName.Text")) {
                        String var35 = text(var11.data, var4);
                        if (var35 != null) {
                           nameGlyphs(var5, "#RNameGlyphs", "RNG", "#ResidentName", var35, (double)26.0F, (double)310.0F, 40);
                           var6 = true;
                        }
                     }
                     break;
                  case 1:
                     Matcher var29 = MESSAGE_ROW.matcher(var17);
                     if (var29.matches()) {
                        String var33 = var29.group(1);
                        if (var11.data.contains("notificationTaxCollected")) {
                           Matcher var36 = AMOUNT.matcher(var11.data);
                           if (var36.find()) {
                              var5.set(var33 + " #AmountBox.Visible", true);
                              var5.set(var33 + " #AmountBox #AmountLabel.Text", var36.group(1).trim());
                              var5.setObject(var33 + " #Pip.Background", pip("#d6b46a"));
                              var6 = true;
                           }
                        } else if (var11.data.contains("villagerDeath")) {
                           var5.setObject(var33 + " #Pip.Background", pip("#e5645c"));
                           var5.set(var33 + " #MessageLabel.Style.TextColor", "#e8a0a0");
                           var6 = true;
                        }
                     }
                     break;
                  case 2:
                  case 8:
                  case 11:
                  case 13:
                  case 14:
                  case 19:
                  case 20:
                  case 21:
                  default:
                     if (var1.ordinal() >= ManagementStyle.Kind.BACKPACK.ordinal()) {
                        var11.data = workColours(var11.data);
                     }
                     break;
                  case 3:
                     if (var17.equals("#Chance.Text")) {
                        String var28 = text(var11.data, var4);
                        Matcher var32 = var28 == null ? null : CHANCE.matcher(var28);
                        if (var32 != null && var32.matches()) {
                           var11.data = quote(var32.group(1).replace(" ", ""));
                           var5.set("#ChanceSub.Text", var32.group(2).trim());
                           var6 = true;
                        } else {
                           var5.set("#ChanceSub.Text", "");
                           var6 = true;
                        }
                     }
                     break;
                  case 4:
                     if (var17.equals("#MemberPermTargetName.TextSpans")) {
                        String var27 = DialogueWords.plain(var11.data, var4);
                        if (var27 != null) {
                           nameGlyphs(var5, "#PNameGlyphs", "PNG", "#MemberPermTargetName", var27, (double)30.0F, (double)700.0F, 44);
                           var6 = true;
                        }
                     }
                     break;
                  case 5:
                     if (var17.equals("#Production.Visible")) {
                        Anchor var26 = new Anchor();
                        var26.setTop(Value.of(12));
                        var26.setHeight(Value.of(var11.data.contains("true") ? 168 : 375));
                        var5.setObject("#InvPanel.Anchor", var26);
                        var6 = true;
                     } else if (var17.endsWith(" #Capacity.Text")) {
                        var6 |= capacity(var5, var11, var17.substring(0, var17.length() - "#Capacity.Text".length()), var4);
                     }
                     break;
                  case 6:
                     if (var17.equals("#Summary.Text")) {
                        String var24 = text(var11.data, var4);
                        Matcher var31 = var24 == null ? null : PATTERN_SUMMARY.matcher(var24);
                        if (var31 != null && var31.matches()) {
                           var5.set("#SumCount.Text", var31.group(1));
                           var5.set("#SumTotal.Text", "/ " + var31.group(2));
                           var6 = true;
                        }
                     } else if (var17.equals("#BenchProgress.Value")) {
                        Double var25 = number(var11.data);
                        if (var25 != null) {
                           segments(var5, "PB", var25, 10);
                           var6 = true;
                        }
                     }
                     break;
                  case 7:
                     if (var17.equals("#Supply.Text")) {
                        String var22 = text(var11.data, var4);
                        Matcher var14 = var22 == null ? null : MEDICINE.matcher(var22);
                        if (var14 != null && var14.matches()) {
                           int var15 = Integer.parseInt(var14.group(1));
                           int var16 = Integer.parseInt(var14.group(2));
                           var11.data = quote(var15 + " / " + var16);
                           segments(var5, "CS", var16 <= 0 ? (double)0.0F : (double)var15 / (double)var16, 20);
                           var6 = true;
                        }
                     } else if (var17.equals("#State.Text")) {
                        String var23 = text(var11.data, var4);
                        if (var23 != null) {
                           var5.set("#State.Style.TextColor", stateColour(var23));
                           var6 = true;
                        }
                     }
                     break;
                  case 9:
                     if (var17.endsWith(" #TodayHighlight.Visible") && var11.data.contains("true")) {
                        String var21 = var17.substring(0, var17.length() - " #TodayHighlight.Visible".length());
                        var5.set(var21 + " #DayNumber.Style.TextColor", "#f3e5c5");
                        var6 = true;
                     }
                     break;
                  case 10:
                     Matcher var20 = TREASURY_TAB.matcher(var17);
                     if (var20.matches()) {
                        var5.set("#Tab" + var20.group(1) + "Glow.Visible", var11.data.contains("true"));
                        var6 = true;
                     }
                     break;
                  case 12:
                     if (var17.equals("#TownInfo.TextSpans")) {
                        String[] var19 = TownScreens.charterFacts(text(var11.data, var4));
                        if (var19 != null) {
                           var5.set("#FactTier.Text", var19[0]);
                           var5.set("#FactLand.Text", var19[1]);
                           var5.set("#FactSpot.Text", var19[2]);
                           var5.set("#CharterFacts.Visible", true);
                           var5.set("#TownInfo.Visible", false);
                           var6 = true;
                        }
                     }
                     break;
                  case 15:
                  case 16:
                  case 17:
                  case 18:
                     var6 |= FestivalScreens.leaderboard(var0, var5, var11, var4);
                     break;
                  case 22:
                  case 24:
                     var11.data = workColours(var11.data);
                     break;
                  case 23:
                     var11.data = workColours(var11.data);
                     var6 |= workCardIcon(var0, var5, var11);
                     break;
                  case 25:
                     if (var17.equals("#Progress.Value")) {
                        Double var13 = number(var11.data);
                        if (var13 != null) {
                           segments(var5, "WSP", var13, 24);
                           var6 = true;
                        }
                     }
               }
            }
         }
      }

      if (var1 == ManagementStyle.Kind.REPAIR) {
         var6 |= repairAllRow(var2, var5) | repairBars(var2, var5);
      }

      if (var1 == ManagementStyle.Kind.GEODE) {
         var6 |= geodeTooltips(var2, var5) | (var3 && geodeFound(var5));
      }

      if (var1 == ManagementStyle.Kind.CAULDRON) {
         var6 |= CauldronScreens.apply(var0, var2, var3, var5, var4);
      }

      return var6 ? var5.getCommands() : null;
   }

   static boolean repairAllRow(CustomUICommand[] var0, UICommandBuilder var1) {
      HashSet<Integer> var2 = new HashSet<>();

      for(CustomUICommand var6 : var0) {
         if (var6 != null && var6.type == CustomUICommandType.Set && var6.selector != null) {
            Matcher var7 = REPAIR_ALL_ROW.matcher(var6.selector);
            if (var7.matches()) {
               var2.add(Integer.parseInt(var7.group(1)));
            }
         }
      }

      if (var2.isEmpty()) {
         return false;
      } else {
         for(int var10 : var2) {
            var1.set("#ElementList[" + var10 + "] #Name.TextSpans", Message.raw("Repair all"));
         }

         int var9 = 0;

         for(CustomUICommand var14 : var0) {
            if (var14 != null && var14.type == CustomUICommandType.Append && var14.text != null && "#ElementList".equals(var14.selector) && var14.text.trim().endsWith("BlacksmithRepairElement_Walk.ui")) {
               if (var2.contains(var9)) {
                  var14.text = "Aetherhaven/BlacksmithRepairAllElement_Walk.ui";
               }

               ++var9;
            }
         }

         return true;
      }
   }

   static boolean repairBars(CustomUICommand[] var0, UICommandBuilder var1) {
      boolean var2 = false;

      for(CustomUICommand var6 : var0) {
         if (var6 != null && var6.type == CustomUICommandType.Set && var6.selector != null && var6.data != null) {
            Matcher var7 = REPAIR_DURABILITY.matcher(var6.selector);
            if (var7.matches()) {
               Matcher var8 = PERCENT.matcher(var6.data);
               if (var8.find()) {
                  int var9 = Math.max(0, Math.min(100, Integer.parseInt(var8.group(1))));
                  String var10 = var9 >= 70 ? "#DurGood" : (var9 >= 35 ? "#DurMid" : "#DurLow");
                  String var10001 = var7.group(1);
                  var1.setObject("#ElementList[" + var10001 + "] " + var10 + ".Anchor", CauldronScreens.anchor(0, 0, Math.max(var9 == 0 ? 0 : 6, 210 * var9 / 100), 8));
                  var2 = true;
               }
            }
         }
      }

      return var2;
   }

   static boolean geodeTooltips(CustomUICommand[] var0, UICommandBuilder var1) {
      String var2 = "Open one geode";
      String var3 = "";
      int var4 = 0;

      for(CustomUICommand var8 : var0) {
         if (var8 != null && var8.selector != null) {
            if (var8.type == CustomUICommandType.Set && var8.selector.equals("#Hint.TextSpans") && var8.data != null) {
               if (var8.data.contains("hintAnvil")) {
                  var2 = "Open one geode (no fee at your anvil)";
                  var3 = "FREE";
               } else {
                  Matcher var9 = GOLD_FEE.matcher(var8.data);
                  if (var9.find()) {
                     var2 = "Open one geode (" + var9.group(1) + " gold)";
                     var3 = var9.group(1);
                  } else {
                     var2 = "Open one geode (gold fee)";
                  }
               }
            } else if (var8.type == CustomUICommandType.Append && var8.selector.equals("#Content #GeodeRows")) {
               ++var4;
            }
         }
      }

      for(int var10 = 0; var10 < var4; ++var10) {
         var1.set("#Content #GeodeRows[" + var10 + "] #Open.TooltipText", var2);
         var1.set("#Content #GeodeRows[" + var10 + "] #Fee.Text", var3);
      }

      if (var4 > 0) {
         var1.set("#GeodeOpenTitleText.TextSpans", Message.raw("Crack open"));
      }

      return var4 > 0;
   }

   static boolean geodeFound(UICommandBuilder var0) {
      GeodeLootTable var1;
      try {
         var1 = GeodeLootFiles.loadTable(AetherhavenPlugin.get());
      } catch (Throwable var3) {
         return false;
      }

      return geodeFound(var0, var1);
   }

   static boolean geodeFound(UICommandBuilder var0, GeodeLootTable var1) {
      if (var1 != null && var1.getTotalWeight() > 0 && !var1.getEntries().isEmpty()) {
         List<GeodeLootTable.Entry> var2 = new ArrayList<>(var1.getEntries());
         var2.sort((var0x, var1x) -> var0x.getWeight() != var1x.getWeight() ? Integer.compare(var0x.getWeight(), var1x.getWeight()) : var0x.getItemId().compareTo(var1x.getItemId()));
         if (var2.size() > 36) {
            var2 = var2.subList(0, 36);
         }

         int[] var3 = new int[4];

         for(int var4 = 0; var4 < var2.size(); ++var4) {
            ++var3[var4 / 9];
         }

         for(int var13 = 0; var13 < 4; ++var13) {
            if (var3[var13] != 0) {
               String var5 = "#Content #FoundRow" + var13;
               var0.set(var5 + ".Visible", true);
               int var6 = Math.max(0, (548 - var3[var13] * 58) / 2);
               var0.setObject(var5 + " #Lead.Anchor", CauldronScreens.anchor(0, 0, var6, 1));
            }
         }

         double var14 = (double)var1.getTotalWeight();

         for(int var15 = 0; var15 < var2.size(); ++var15) {
            GeodeLootTable.Entry var7 = var2.get(var15);
            String var8 = "#Content #FoundRow" + var15 / 9;
            int var9 = var15 % 9;
            double var10 = (double)100.0F * (double)var7.getWeight() / var14;
            var0.append(var8, "Aetherhaven/GeodeFoundItem_Walk.ui");
            String var12 = var8 + "[" + (var9 + 1) + "] ";
            var0.set(var12 + "#Item.ItemId", var7.getItemId());
            var0.set(var12 + "#" + foundTier(var10) + ".Visible", true);
            String var10001 = var12 + "#Cell.TooltipText";
            int var10002 = var7.getCount();
            var0.set(var10001, var10002 + " x " + foundName(var7.getItemId()) + "  (" + foundChance(var10) + ")");
         }

         return true;
      } else {
         return false;
      }
   }

   static String foundTier(double var0) {
      return var0 >= (double)6.0F ? "RarC" : (var0 >= (double)4.0F ? "RarU" : (var0 >= (double)2.0F ? "RarR" : "RarL"));
   }

   static String foundChance(double var0) {
      return var0 >= (double)10.0F ? String.format(Locale.ROOT, "%.0f%%", var0) : String.format(Locale.ROOT, "%.1f%%", var0);
   }

   static String foundName(String var0) {
      String[] var1 = var0.split("_");
      if (var0.startsWith("Rock_Gem_") && var1.length >= 3) {
         return join(var1, 2);
      } else if (var0.startsWith("Ingredient_Crystal_") && var1.length >= 3) {
         return join(var1, 2) + " Crystal";
      } else {
         return var0.startsWith("Ore_") && var1.length >= 2 ? join(var1, 1) + " Ore" : var0.replace('_', ' ');
      }
   }

   private static String join(String[] var0, int var1) {
      StringBuilder var2 = new StringBuilder();

      for(int var3 = var1; var3 < var0.length; ++var3) {
         var2.append(var3 > var1 ? " " : "").append(var0[var3]);
      }

      return var2.toString();
   }

   static boolean capacity(UICommandBuilder var0, CustomUICommand var1, String var2, String var3) {
      String var4 = text(var1.data, var3);
      Matcher var5 = var4 == null ? null : FRACTION.matcher(var4);
      if (var5 != null && var5.matches()) {
         int var6 = Integer.parseInt(var5.group(1));
         int var7 = Integer.parseInt(var5.group(2));
         int var8 = capSegments(var6, var7);

         for(int var9 = 0; var9 < 8; ++var9) {
            var0.set(var2 + "#Cap" + var9 + ".Visible", var9 < var8);
         }

         boolean var10 = var7 > 0 && var6 >= var7;
         var0.set(var2 + "#FullRing.Visible", var10);
         if (var10) {
            var1.data = textFor(var1.selector, "FULL");
         }

         return true;
      } else {
         return false;
      }
   }

   static int capSegments(int var0, int var1) {
      if (var1 > 0 && var0 > 0) {
         return var0 >= var1 ? 8 : Math.max(1, Math.min(7, (int)Math.round((double)var0 / (double)var1 * (double)8.0F)));
      } else {
         return 0;
      }
   }

   static String quote(String var0) {
      return (new BsonDocument("0", new BsonString(var0))).toJson();
   }

   static String textFor(String var0, String var1) {
      if (var0 != null && var0.endsWith(".TextSpans")) {
         UICommandBuilder var2 = new UICommandBuilder();
         var2.set("#X.TextSpans", Message.raw(var1 == null ? "" : var1));
         return var2.getCommands()[0].data;
      } else {
         return quote(var1);
      }
   }

   static PatchStyle pip(String var0) {
      return (new PatchStyle(Value.of("Aetherhaven/AetherWalk/TM_Pip.png"))).setColor(Value.of(var0));
   }

   static Double number(String var0) {
      try {
         BsonValue var1 = BsonDocument.parse(var0).get("0");
         if (var1 == null) {
            return null;
         }

         if (var1.isNumber()) {
            return var1.asNumber().doubleValue();
         }

         if (var1.isString()) {
            return Double.parseDouble(var1.asString().getValue().trim());
         }
      } catch (Throwable var2) {
      }

      return null;
   }

   static String text(String var0, String var1) {
      try {
         BsonValue var2 = BsonDocument.parse(var0).get("0");
         if (var2 != null && var2.isString()) {
            return var2.asString().getValue();
         }
      } catch (Throwable var3) {
      }

      return DialogueWords.plain(var0, var1);
   }

   static void segments(UICommandBuilder var0, String var1, double var2) {
      segments(var0, var1, var2, 10);
   }

   static void segments(UICommandBuilder var0, String var1, double var2, int var4) {
      int var5 = (int)Math.round(Math.max((double)0.0F, Math.min((double)1.0F, var2)) * (double)var4);
      if (var5 == 0 && var2 > 0.02) {
         var5 = 1;
      }

      for(int var6 = 0; var6 < var4; ++var6) {
         var0.set("#" + var1 + var6 + ".Visible", var6 < var5);
      }

   }

   static String workColours(String var0) {
      if (var0 == null) {
         return null;
      } else {
         for(String[] var4 : WORK_COLOURS) {
            var0 = var0.replace(var4[0], var4[1]);
         }

         return var0;
      }
   }

   static boolean workCardIcon(PlayerRef var0, UICommandBuilder var1, CustomUICommand var2) {
      String var3 = var2.selector;
      String var4 = var0 == null ? "" : String.valueOf(var0.getUuid());
      if (var3.endsWith(" #Icon.AssetPath")) {
         WORK_ICONS.put(var4 + var3.substring(0, var3.length() - " #Icon.AssetPath".length()), var2.data);
      } else if (var3.endsWith(" #Selected.Visible") && var2.data != null && var2.data.contains("true")) {
         String var5 = (String)WORK_ICONS.get(var4 + var3.substring(0, var3.length() - " #Selected.Visible".length()));
         String var6 = null;

         try {
            BsonValue var7 = var5 == null ? null : BsonDocument.parse(var5).get("0");
            if (var7 != null && var7.isString()) {
               var6 = var7.asString().getValue();
            }
         } catch (Throwable var8) {
         }

         if (var6 != null) {
            var1.set("#WkCardIcon.AssetPath", var6);
            return true;
         }
      }

      return false;
   }

   static String recolour(String var0) {
      for(String[] var4 : UPGRADE_COLOURS) {
         var0 = var0.replace(var4[0], var4[1]);
      }

      return var0;
   }

   static String stateColour(String var0) {
      String var1 = var0.toUpperCase(Locale.ROOT);
      if (var1.startsWith("READY")) {
         return "#8fd18f";
      } else {
         return !var1.contains("NEEDS") && !var1.contains("EMPTY") && !var1.contains("UNAVAILABLE") ? "#d6b46a" : "#e8a0a0";
      }
   }

   static void nameGlyphs(UICommandBuilder var0, String var1, String var2, String var3, String var4, double var5, double var7, int var9) {
      String var10 = var4.trim().toUpperCase(Locale.ROOT);
      if (!var10.isEmpty() && NameFont.supports(var10)) {
         NameFont.show(var0, var1, var2, var10, var5, var7, var9, 0, (String)null);
         var0.set(var1 + ".Visible", true);
         var0.set(var3 + ".Visible", false);
      } else {
         var0.set(var1 + ".Visible", false);
         var0.set(var3 + ".Visible", true);
      }

   }

   static String soundFor(String var0, String var1) {
      if (var1 == null) {
         return null;
      } else {
         switch (var1) {
            case "SwitchTabPlot":
            case "SwitchTabPlayers":
            case "OpenTownNeeds":
            case "OpenTownLog":
            case "OpenBlockPalette":
            case "BeginMoveBuilding":
               return "AetherWalk_Dialogue_Scroll";
            default:
               boolean var2 = var0.endsWith(".PlotConstructionPage");
               if (var2) {
                  String var22;
                  switch (var1) {
                     case "InviteMember":
                     case "OpenMemberPermissions":
                     case "BeginReconstructBuilding":
                     case "BeginGetMoveToken":
                     case "BeginPickUpPlot":
                        var22 = "AetherWalk_Dialogue_Pick";
                        break;
                     case "CancelReconstructBuilding":
                     case "CancelGetMoveToken":
                     case "CancelPickUpPlot":
                     case "CancelMoveBuilding":
                        var22 = "AetherWalk_Dialogue_Scroll";
                        break;
                     case "KickMember":
                     case "ConfirmPickUpPlot":
                        var22 = "AetherWalk_Dialogue_Close";
                        break;
                     case "ConfirmReconstructBuilding":
                     case "ConfirmMoveBuilding":
                        var22 = "AetherWalk_Build";
                        break;
                     case "ConfirmGetMoveToken":
                        var22 = "AetherWalk_Accept";
                        break;
                     default:
                        var22 = null;
                  }

                  return var22;
               } else if (var0.endsWith(".VillagerNeedsOverviewPage")) {
                  String var21;
                  switch (var1) {
                     case "Select":
                     case "FilterAll":
                     case "FilterCore":
                     case "FilterTownsfolk":
                        var21 = "AetherWalk_Dialogue_Scroll";
                        break;
                     case "Profile":
                        var21 = "AetherWalk_Dialogue_Pick";
                        break;
                     case "GiftHistory":
                        var21 = "AetherWalk_Dialogue_Gift";
                        break;
                     case "RescueTeleport":
                        var21 = "AetherWalk_Accept";
                        break;
                     default:
                        var21 = null;
                  }

                  return var21;
               } else if (var0.endsWith(".TownLogPage")) {
                  String var20;
                  switch (var1) {
                     case "BeginClearLog" -> var20 = "AetherWalk_Dialogue_Pick";
                     case "ConfirmClearLog" -> var20 = "AetherWalk_Dialogue_Close";
                     case "CancelClearLog" -> var20 = "AetherWalk_Dialogue_Scroll";
                     default -> var20 = null;
                  }

                  return var20;
               } else if (var0.endsWith(".BlockPalettePage")) {
                  String var19;
                  switch (var1) {
                     case "PalettePrev":
                     case "PaletteNext":
                        var19 = "AetherWalk_Shop_Quantity";
                        break;
                     case "Save":
                        var19 = "AetherWalk_Build";
                        break;
                     case "Copy":
                     case "Paste":
                        var19 = "AetherWalk_Dialogue_Pick";
                        break;
                     default:
                        var19 = null;
                  }

                  return var19;
               } else if (var0.endsWith(".ShopStaffingPage")) {
                  String var18;
                  switch (var1) {
                     case "Choose" -> var18 = "AetherWalk_Dialogue_Pick";
                     case "Assign" -> var18 = "AetherWalk_Accept";
                     case "Unassign" -> var18 = "AetherWalk_Dialogue_Close";
                     case "Refresh" -> var18 = "AetherWalk_Dialogue_Scroll";
                     default -> var18 = null;
                  }

                  return var18;
               } else if (var0.endsWith(".WarehousePage")) {
                  String var17;
                  switch (var1) {
                     case "GENERAL":
                     case "OUTPUT":
                     case "PRODUCTION":
                     case "Tab":
                     case "SwitchTab":
                     case "Sort":
                     case "View":
                     case "Previous":
                     case "Next":
                     case "Refresh":
                     case "Return":
                        var17 = "AetherWalk_Dialogue_Scroll";
                        break;
                     case "Transfer":
                     case "Upgrade":
                        var17 = "AetherWalk_Dialogue_Pick";
                        break;
                     case "QuickStack":
                     case "NoCubeDepositBags":
                        var17 = "AetherWalk_Build";
                        break;
                     default:
                        var17 = null;
                  }

                  return var17;
               } else if (var0.endsWith(".PatternBookPage")) {
                  String var16;
                  switch (var1) {
                     case "Select":
                        var16 = "AetherWalk_Dialogue_Pick";
                        break;
                     case "Learn":
                     case "Collect":
                     case "Take":
                        var16 = "AetherWalk_Accept";
                        break;
                     case "Commission":
                        var16 = "AetherWalk_Build";
                        break;
                     case "Salvage":
                     case "Cancel":
                        var16 = "AetherWalk_Dialogue_Close";
                        break;
                     case "Refresh":
                        var16 = "AetherWalk_Dialogue_Scroll";
                        break;
                     default:
                        var16 = null;
                  }

                  return var16;
               } else if (var0.endsWith(".ClinicPage")) {
                  String var15;
                  switch (var1) {
                     case "SupplyOne":
                     case "SupplyFive":
                        var15 = "AetherWalk_Shop_Buy";
                        break;
                     case "Pause":
                     case "Resume":
                     case "Refresh":
                        var15 = "AetherWalk_Dialogue_Scroll";
                        break;
                     default:
                        var15 = null;
                  }

                  return var15;
               } else if (var0.endsWith(".WorkplaceUpgradesPage")) {
                  String var14;
                  switch (var1) {
                     case "Tab":
                     case "Type":
                     case "Previous":
                     case "Next":
                        var14 = "AetherWalk_Dialogue_Scroll";
                        break;
                     case "Select":
                        var14 = "AetherWalk_Dialogue_Pick";
                        break;
                     case "Purchase":
                        var14 = "AetherWalk_Accept";
                        break;
                     default:
                        var14 = null;
                  }

                  return var14;
               } else if (var0.endsWith(".TreasuryPage")) {
                  String var10000;
                  switch (var1) {
                     case "Deposit":
                     case "Withdraw":
                     case "PayBill":
                        var10000 = "AetherWalk_Shop_Buy";
                        break;
                     case "SwitchTabTreasuryCoins":
                     case "SwitchTabTreasuryTithe":
                     case "SwitchTabTreasuryBills":
                        var10000 = "AetherWalk_Dialogue_Scroll";
                        break;
                     default:
                        var10000 = null;
                  }

                  return var10000;
               } else {
                  if (var0.endsWith(".TownMemberPermissionsPage")) {
                     if (var1.startsWith("TogglePerm")) {
                        return "AetherWalk_Shop_Quantity";
                     }

                     if (var1.equals("BackToPlayers")) {
                        return "AetherWalk_Dialogue_Scroll";
                     }
                  }

                  return null;
               }
         }
      }
   }

   static boolean onInbound(PlayerRef var0, Packet var1) {
      try {
         if (var0 != null && var1 instanceof CustomPageEvent var2) {
            if (var2.type == CustomPageEventType.Data && var2.data != null) {
               Kind var3 = (Kind)OURS.get(var0.getUuid());
               if ((var3 == ManagementStyle.Kind.PLOTPLACE || var3 == ManagementStyle.Kind.CHARTERMOVE) && enabled() && Switches.diamond(var0) && PlotPanel.onClick(var0, var2)) {
                  return true;
               }

               if (var3 == ManagementStyle.Kind.APPRAISAL && var2.data.contains("\"Select\"")) {
                  Matcher var4 = SLOT.matcher(var2.data);
                  if (var4.find()) {
                     APPRAISE_PICK.put(var0.getUuid(), var4.group(1));
                  }
               }

               String var8 = (String)LAST_KEY.get(var0.getUuid());
               if (var8 == null || !enabled() || !Switches.diamond(var0) || !soundsOn()) {
                  return false;
               }

               Matcher var5 = ACTION.matcher(var2.data);
               if (!var5.find()) {
                  return false;
               }

               String var6 = soundFor(var8, var5.group(1));
               if (var6 != null && isManagementPage(var8)) {
                  play(var0, var6);
               }

               return false;
            }
         }

         return false;
      } catch (Throwable var7) {
         return false;
      }
   }

   static boolean isManagementPage(String var0) {
      if (var0 == null) {
         return false;
      } else if (var0.endsWith(".PlotConstructionPage")) {
         return true;
      } else {
         for(String[] var4 : PAGES) {
            if (var0.endsWith(var4[1])) {
               return true;
            }
         }

         return false;
      }
   }

   private static void play(PlayerRef var0, String var1) {
      try {
         SoundUtil.playSoundEvent2dToPlayer(var0, var1, SoundCategory.UI);
      } catch (Throwable var3) {
      }

   }

   static enum Kind {
      NEEDS,
      LOG,
      PALETTE,
      STAFF,
      PERMS,
      WAREHOUSE,
      PATTERNS,
      CLINIC,
      UPGRADES,
      CALENDAR,
      TREASURY,
      EXPANSION,
      CHARTER,
      AMENDMENTS,
      STYLEPICK,
      HALLOWS_LB,
      MARKET_LB,
      SNOWBALL_LB,
      TREECLIMB_LB,
      REWARD,
      FEASTS,
      PROJECTS,
      PLOTCRAFT,
      WORKPLACE,
      ORDERS,
      STATION,
      MODE,
      PROFKIT,
      GUARDKIT,
      GUARDDUTY,
      FOUNDER,
      GAIA,
      TRAVEL,
      INN,
      INTRO,
      TRANSFER,
      BACKPACK,
      BACKPACKWS,
      MIRROR,
      WARDROBERES,
      WARDROBE,
      CREATOR,
      GIFTS,
      FARMER,
      GROWER,
      GROVE,
      SPIRIT,
      FOODSITE,
      PRODSTORE,
      PRODUNLOCK,
      PRODPICK,
      BARN,
      HUNT,
      EXCAVATION,
      GEODE,
      SHAFTSETUP,
      SHAFTPLAN,
      MINEUP,
      REPAIR,
      CAULDRON,
      JEWELRY,
      APPRAISAL,
      PROPSHOP,
      PROPPLACE,
      PREFAB,
      SHOPSPOTCFG,
      WALLPLACE,
      PLOTPLACE,
      CHARTERMOVE,
      LOCALB,
      BUILDEDIT,
      DIFFICULTY,
      WIZARD,
      SPOTS,
      MATERIALS,
      POIACTIVITY,
      RESTYPE,
      STEPJUMP,
      CANCELCONFIRM,
      POICONFIG,
      PATHMODE,
      PATHLIST,
      PATHPICK,
      PATHNAME,
      PATHWIDTH,
      PATROLASSIGN,
      PATROLNAME,
      MOUNTDESIGN,
      MOUNTHERD;
   }
}
