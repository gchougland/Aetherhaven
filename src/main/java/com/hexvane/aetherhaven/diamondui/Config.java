package com.hexvane.aetherhaven.diamondui;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Locale;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;

public final class Config implements Cloneable {
   public static final int VERSION = 10;
   public boolean pathing = true;
   public boolean avoidWater = true;
   public double pathCost = 0.3;
   public double centerPenalty = 0.6;
   public double doorCost = (double)5.0F;
   public double obstaclePenalty = (double)1.5F;
   public double bankPenalty = 0.8;
   public double slabStepCost = 0.6;
   public double fullStepCost = (double)6.0F;
   public double maxClimb = 1.05;
   public int maxDrop = 3;
   public double minTrip = (double)2.5F;
   public int maxNodes = 40000;
   public double budgetMs = (double)3.0F;
   public boolean calmClimbing = true;
   public static final String OLD_AVOID_BLOCKS = "fence,fences,barrel,barrels,crate,crates,chest,chests,bench,table,chair,stool,bed,shelf,shelves,bookcase,cabinet,counter,wardrobe,throne,rack,cart,anvil,workbench,lamp,lantern,planter,sign,banner,furniture";
   public String avoidBlocks = "fence,barrel,crate,chest,bench,table,chair,stool,bed,bedroll,shelf,shelves,bookcase,bookshelf,cabinet,counter,desk,dresser,drawer,wardrobe,throne,sofa,couch,armchair,seat,pew,cushion,pillow,rack,cart,wagon,anvil,workbench,grindstone,bellows,loom,easel,furnace,oven,stove,cauldron,lamp,lantern,candle,planter,pot,urn,vase,basket,bucket,trough,keg,cask,sack,hay,haybale,bale,scarecrow,mailbox,sign,signpost,banner,well,fountain,campfire,brazier,tombstone,gravestone,grave,coffin,pillar,column,post,barricade,furniture";
   public String avoidCategories = "furniture";
   public boolean wave = true;
   public int waveMinReputation = 30;
   public double waveRange = (double)7.0F;
   public double ownRoadFactor = 0.6;
   public double ownOffRoadCost = 0.35;
   public double foreignCost = (double)6.0F;
   public double foreignDoorCost = (double)60.0F;
   public double ownDoorRadius = (double)10.0F;
   public boolean stallRecovery = true;
   public double stallSeconds = (double)2.5F;
   public int stallRetries = 3;
   public boolean guardRoutes = true;
   public boolean fallbackFlattest = true;
   private String[] avoidWords;
   private String[] avoidCats;
   private final ConcurrentHashMap<String, Boolean> avoidCache = new ConcurrentHashMap<>();
   public double maxStepUp = 1.3;
   public double freeClimb = 0.55;
   public boolean keepOffFurniture = true;
   public boolean dropAetherhavenPictures = true;
   public boolean neighbourTalk = true;
   public boolean talkGroup = true;
   public int talkGroupChats = 2;
   public boolean neighbourPrompt = true;
   public boolean tripGuard = true;
   public boolean tripDoorFirst = true;
   public double tripHoldSeconds = (double)14.0F;
   public boolean neighbourHold = true;
   public boolean neighbourAnimate = true;
   public double neighbourRange = (double)5.0F;
   public String neighbourRoles = "kweebec,vulpin,feran,merchant,shopkeeper,trader,vendor,villager,innkeeper,blacksmith,innkeep,elder,farmer";
   public String neighbourSkip = "aetherhaven,traveller,guard,sentry,raider,scout,boss,undead,skeleton,zombie";
   public double offFurnitureSeconds = (double)1.0F;
   public String roadBlocks = "pathway, path, road, cobble, cobblestone, paver, pavers, paving, pavement, flagstone";
   private transient String[] roadWords;
   private static final ConcurrentHashMap<String, Boolean> roadCache = new ConcurrentHashMap<>();
   public boolean walking = true;
   public boolean walkSpeedFromPlayers = true;
   public double walkSpeed = 2.4;
   public double walkSpeedScale = (double)1.0F;
   public boolean look = true;
   public double lookRange = (double)8.0F;
   public double lookFov = (double)200.0F;
   public double lookChance = (double)1.0F;
   public double lookHoldMin = (double)4.0F;
   public double lookHoldMax = (double)7.0F;
   public double lookCooldownMin = (double)20.0F;
   public double lookCooldownMax = (double)40.0F;
   public double lookForgetSeconds = (double)90.0F;
   public double lookRerollSeconds = (double)20.0F;
   public int lookMaxPerTarget = 3;
   public boolean lookTurnBody = true;
   public long lookFocusTailMs = 1000L;
   public double lookStayNear = (double)3.0F;
   public double lookStayMax = (double)10.0F;
   public double lookCloseRange = (double)2.0F;
   public boolean lookInterests = true;
   public double interestShopRange = (double)3.0F;
   public double interestSaleChance = 0.9;
   public double interestShopChance = 0.35;
   public double interestNpcRange = (double)4.0F;
   public double interestNpcChance = 0.4;
   public double interestPropRange = (double)6.0F;
   public double interestPropChance = 0.8;
   public double interestPropMinutes = (double)5.0F;
   public double interestForgetSeconds = (double)180.0F;
   public boolean shopFollow = true;
   public boolean lookNeighbours = true;
   public double lookNeighbourChance = 0.6;
   public boolean worldIdles = true;
   public double idleRange = (double)10.0F;
   public double idleChance = 0.35;
   public double idleCheckSeconds = (double)20.0F;
   public double idleMinSeconds = (double)20.0F;
   public double idleMaxSeconds = (double)50.0F;
   public double seatIdleSeconds = (double)30.0F;
   public String idleCraft = "bench_,workbench,anvil,loom,sawmill,tanning";
   public String idleMix = "cauldron,alchemy,cooking";
   public String idleInspect = "crate,barrel,chest,shelf";
   public String idleRead = "bookcase,bookshelf,lectern";
   public String idleTend = "flower,planter,plant_crop,crop";
   public double shopFollowRange = (double)8.0F;
   public double shopFollowKeep = (double)3.0F;
   public double shopFollowMax = (double)3.0F;
   public boolean shopWatch = true;
   public double shopWatchRange = (double)8.0F;
   public boolean shopLines = true;
   public double shopGreetMinutes = (double)5.0F;
   public double shopLookSeconds = (double)2.5F;
   public boolean reactions = true;
   public double reactRange = (double)7.0F;
   public double reactChance = (double)1.0F;
   public double reactPlayerSeconds = (double)8.0F;
   public double reactVillagerSeconds = (double)20.0F;
   public String reactToolWords = "building_staff,building_editor,workplace_tool,packaging_wand,plot_token,builder,hammer,blueprint,trowel,chisel";
   public String reactMineWords = "pickaxe,pick_";
   public String reactChopWords = "hatchet,_axe,axe_";
   public String reactDigWords = "shovel,spade";
   public String reactFarmWords = "hoe,watering,sickle,scythe";
   public boolean shopAds = true;
   public double shopAdRange = (double)10.0F;
   public double shopAdSeconds = (double)75.0F;
   public double propInspectChance = 0.6;
   public boolean neighbourBubbles = true;
   public boolean bubbleNames = true;
   public int heartFriend = 30;
   public int heartClose = 60;
   public boolean npcFootsteps = true;
   public boolean npcFootstepsNeighbours = true;
   public double npcStride = 0.9;
   public float npcStepVolume = 0.55F;
   public double npcSoundRange = (double)16.0F;
   public boolean idleSounds = true;
   public String idleLamp = "lantern,lamp,torch,brazier";
   public String idleDoor = "door";
   public double idleYawnChance = 0.15;
   public boolean rainShelter = true;
   public boolean alarmOnSight = true;
   public boolean waveSmile = true;
   public double offRoadCost = 2.2;
   public double grassCost = (double)4.0F;
   public double builtCost = 0.9;
   public double turnCost = 0.35;
   public double routeCacheMinutes = (double)10.0F;
   public int searchStartsPerTick = 3;
   public boolean smoothTurn = true;
   public double walkTurnSpeed = (double)140.0F;
   public boolean noTeleport = true;
   public double alarmSightRange = (double)12.0F;
   public double rainShelterRange = (double)24.0F;
   public double rainShelterChance = 0.7;
   public double rainShelterMinutes = (double)3.0F;
   public double neighbourHelloRange = (double)4.0F;
   public double neighbourHelloChance = 0.45;
   public double neighbourHelloSeconds = (double)120.0F;
   public double neighbourThinkSeconds = (double)90.0F;
   public double lookMaxTurn = (double)70.0F;
   public double lookMaxPitch = (double)30.0F;
   public double lookTurnSpeed = (double)200.0F;
   public double lookReturnSpeed = (double)480.0F;
   public boolean lookNpcs = true;
   public double lookNpcRange = (double)3.5F;
   public double lookNpcChance = (double)0.25F;
   public boolean lookWhenBusy = true;
   public double lookBusyFactor = 0.8;
   public boolean lookTest = false;
   public boolean lookDebug = true;
   public boolean eyes = true;
   public boolean dialogueCam = true;
   public double dialogueCamDistance = 2.2;
   public double dialogueCamAngle = (double)14.0F;
   public double dialogueCamPitch = (double)0.0F;
   public double dialogueCamHeight = -0.12;
   public double dialogueCamRange = (double)8.0F;
   public double dialogueCamLerp = 0.1;
   public long dialogueCamOutMs = 700L;
   public boolean dialogueAnim = true;
   public long dialogueBarMs = 650L;
   public double dialogueTextSpeed = (double)1500.0F;
   public int dialogueLineHeight = 24;
   public int dialogueCharsPerLine = 118;
   public long dialogueChoiceFadeMs = 450L;
   public String dialogueCamView = "auto";
   public String dialogueCamOutMode = "lerp";
   public long dialogueCamInheritMs = 350L;
   public boolean dialogueCamVeil = false;
   public String dialogueCamMatch = "A";
   public String dialogueCamMode = "zoom";
   public String dialogueZoom = "Normal";
   public long dialogueCamInMs = 600L;
   public long dialogueCamStepMs = 50L;
   public boolean dialogueCamRestoreLook = true;
   public String dialogueControls = "mouse";
   public boolean dialogueFaceNpc;
   public long dialogueFaceMs;
   public boolean dialogueLockLook;
   public boolean dialogueZoomFirstPerson = true;
   public boolean dialogueWheelZoomBackground;
   public boolean dialogueLetters;
   public long dialogueLetterMs;
   public boolean dialogueKeywords;
   public boolean dialogueHeartPop;
   public boolean dialogueHeadLook;
   public boolean dialogueEmotes;
   public String dialogueEmoteSide;
   public double dialogueSighTurn;
   public String dialogueNameFont;
   public boolean dialogueSparkle;
   public boolean dialogueFarewell;
   public boolean shopHud;
   public boolean shopSounds;
   public int shopHudBottom;
   public boolean shopHudCinzelName;
   public boolean infoHud;
   public boolean infoHudResources;
   public boolean infoHudWarehouse;
   public boolean constructionStyle;
   public boolean profileStyle;
   public boolean villagerCardStyle;
   public boolean constructionSounds;
   public boolean questBoardStyle;
   public boolean journalStyle;
   public boolean questBoardSounds;
   public boolean sales;
   public int salesChance;
   public boolean placeTitles;
   public boolean placeTitleTowns;
   public boolean placeTitleZones;
   public boolean placeTitleStructures;
   public boolean placeTitleBiomes;
   public int placeTitleNear;
   public int dialogueFarewellMinRep;
   public boolean dialogueFarewellTownsfolk;
   public boolean dialogueFarewellFriendsOnly;
   public boolean dialogueFarewellOnClose;
   public boolean dialogueThinkGlance;
   public boolean dialogueEmoteDelay;
   public boolean dialogueEmoteVariety;
   public boolean walkVariety;
   public boolean walkArrivalEase;
   public double lookNpcWaveChance;
   public boolean waveFacing;
   public double lookNpcChatChance;
   public boolean ambienceReact;
   public boolean heldItemReact;
   public boolean kweebecVoice;
   public boolean kweebecVoiceAmbient;
   public double kweebecVoiceMinSeconds;
   public double kweebecVoiceMaxSeconds;
   public double kweebecVoiceRange;
   public String kweebecVoiceRoles;
   public String kweebecVoiceGuards;
   public String kweebecVoiceYoung;
   public boolean bubbles;
   public boolean bubbleChat;
   public boolean bubbleSelf;
   public boolean bubbleSound;
   public boolean bubbleThoughts;
   public double bubbleThoughtMinSeconds;
   public double bubbleThoughtMaxSeconds;
   public double bubbleThoughtRange;
   public double bubbleTextY;
   public double bubbleArtY;
   public String bubbleSoundEvent;
   public boolean bubbleWalkBy;
   public double bubbleWalkByRange;
   public double bubbleWalkByCooldownSeconds;
   public double bubblePlayerGapSeconds;
   public int bubbleMaxNear;
   public double bubbleCrowdRadius;
   public double bubbleLineRange;
   public double bubbleChatRange;
   public long bubbleLetterMs;
   public boolean bubbleArt;
   public String bubbleLook;
   public boolean bubbleMount;
   public boolean bubbleRide;
   public String bubbleFollow;
   public boolean bubbleSelfRide;
   public double bubbleGap;
   public double bubbleBandShift;
   public boolean bubbleVeil;
   public boolean bubbleNpcChat;
   public boolean bubbleThoughtDots;
   public double bubbleVeilToward;
   public double bubbleTwoLineSay;
   public double bubbleTwoLineThought;
   public String bubbleAnchor;
   public String bubbleBandOn;
   public double bubbleDotsY;
   public boolean immersiveNpcs;
   public boolean diamondHud;
   public boolean alarm;
   public boolean alarmForVillagers;
   public boolean alarmForPlayer;
   public double alarmRange;
   public double alarmHideSeconds;
   public double alarmRunSeconds;
   public double alarmShelterRadius;
   public String alarmSkipRoles;
   public boolean dialogueMoods;
   public boolean dialogueMeetCard;
   public boolean dialogueGiftBanner;
   public boolean dialogueSounds;
   public boolean dialogueWholeWords;
   public int dialoguePageLines;
   public int dialogueWrapWidth;
   public double eyeHeadShare;
   public boolean debug;
   private final ConcurrentHashMap<String, Object[]> avoidFast;
   private final ConcurrentHashMap<String, Boolean> roadFast;
   private volatile String roadFastFor;
   private static volatile Path file;

   public Config() {
      boolean var10001 = false;
      this.dialogueFaceNpc = true;
      this.dialogueFaceMs = 280L;
      this.dialogueLockLook = true;
      this.dialogueWheelZoomBackground = false;
      this.dialogueLetters = true;
      this.dialogueLetterMs = 17L;
      this.dialogueKeywords = true;
      this.dialogueHeartPop = true;
      this.dialogueHeadLook = true;
      this.dialogueEmotes = true;
      this.dialogueEmoteSide = "right";
      this.dialogueSighTurn = (double)0.0F;
      this.dialogueNameFont = "cinzel";
      this.dialogueSparkle = true;
      this.dialogueFarewell = true;
      this.shopHud = true;
      this.shopSounds = true;
      this.shopHudBottom = 160;
      this.shopHudCinzelName = false;
      this.infoHud = true;
      this.infoHudResources = true;
      this.infoHudWarehouse = true;
      this.constructionStyle = true;
      this.profileStyle = true;
      this.villagerCardStyle = true;
      this.constructionSounds = true;
      this.questBoardStyle = true;
      this.journalStyle = true;
      this.questBoardSounds = true;
      this.sales = true;
      this.salesChance = 30;
      this.placeTitles = true;
      this.placeTitleTowns = true;
      this.placeTitleZones = true;
      this.placeTitleStructures = true;
      this.placeTitleBiomes = true;
      this.placeTitleNear = 12;
      this.dialogueFarewellMinRep = 25;
      this.dialogueFarewellTownsfolk = true;
      this.dialogueFarewellFriendsOnly = false;
      this.dialogueFarewellOnClose = true;
      this.dialogueThinkGlance = true;
      this.dialogueEmoteDelay = true;
      this.dialogueEmoteVariety = true;
      this.walkVariety = true;
      this.walkArrivalEase = true;
      this.lookNpcWaveChance = 0.3;
      this.waveFacing = true;
      this.lookNpcChatChance = 0.35;
      this.ambienceReact = true;
      this.heldItemReact = true;
      this.kweebecVoice = true;
      this.kweebecVoiceAmbient = true;
      this.kweebecVoiceMinSeconds = (double)25.0F;
      this.kweebecVoiceMaxSeconds = (double)80.0F;
      this.kweebecVoiceRange = (double)18.0F;
      this.kweebecVoiceRoles = "kweebec";
      this.kweebecVoiceGuards = "guard,razorleaf,warrior,soldier,sentinel,sentry";
      this.kweebecVoiceYoung = "sapling,sproutling,seedling,child,kid,young,baby,boy,girl,little,tiny";
      this.bubbles = true;
      this.bubbleChat = true;
      this.bubbleSelf = true;
      this.bubbleSound = true;
      this.bubbleThoughts = true;
      this.bubbleThoughtMinSeconds = (double)60.0F;
      this.bubbleThoughtMaxSeconds = (double)180.0F;
      this.bubbleThoughtRange = (double)7.0F;
      this.bubbleTextY = 2.28;
      this.bubbleArtY = 3.165;
      this.bubbleSoundEvent = "AetherWalk_Dialogue_Scroll";
      this.bubbleWalkBy = true;
      this.bubbleWalkByRange = (double)7.0F;
      this.bubbleWalkByCooldownSeconds = (double)150.0F;
      this.bubblePlayerGapSeconds = (double)8.0F;
      this.bubbleMaxNear = 2;
      this.bubbleCrowdRadius = (double)12.0F;
      this.bubbleLineRange = (double)14.0F;
      this.bubbleChatRange = (double)24.0F;
      this.bubbleLetterMs = 32L;
      this.bubbleArt = true;
      this.bubbleLook = "band";
      this.bubbleMount = false;
      this.bubbleRide = true;
      this.bubbleFollow = "sync";
      this.bubbleSelfRide = true;
      this.bubbleGap = -0.7;
      this.bubbleBandShift = 0.9;
      this.bubbleVeil = true;
      this.bubbleNpcChat = true;
      this.bubbleThoughtDots = false;
      this.bubbleVeilToward = 0.08;
      this.bubbleTwoLineSay = 0.04;
      this.bubbleTwoLineThought = 0.12;
      this.bubbleAnchor = "villager";
      this.bubbleBandOn = "holder";
      this.bubbleDotsY = 2.15;
      this.immersiveNpcs = true;
      this.diamondHud = true;
      this.alarm = true;
      this.alarmForVillagers = true;
      this.alarmForPlayer = true;
      this.alarmRange = (double)16.0F;
      this.alarmHideSeconds = (double)60.0F;
      this.alarmRunSeconds = (double)25.0F;
      this.alarmShelterRadius = (double)45.0F;
      this.alarmSkipRoles = "guard,sentry,soldier,knight,fighter,patrol";
      this.dialogueMoods = true;
      this.dialogueMeetCard = true;
      this.dialogueGiftBanner = true;
      this.dialogueSounds = true;
      this.dialogueWholeWords = false;
      this.dialoguePageLines = 4;
      this.dialogueWrapWidth = DialogueAnim.TEXT_WIDTH;
      this.eyeHeadShare = (double)0.75F;
      this.debug = false;
      this.avoidFast = new ConcurrentHashMap<>();
      this.roadFast = new ConcurrentHashMap<>();
   }

   public Config copy() {
      try {
         Config var1 = (Config)super.clone();
         var1.avoidWords = null;
         var1.avoidCats = null;
         var1.roadWords = null;
         return var1;
      } catch (CloneNotSupportedException var2) {
         throw new IllegalStateException(var2);
      }
   }

   public Config relaxed() {
      Config var1 = this.copy();
      var1.maxClimb = Math.max(this.maxClimb, 1.3);
      var1.maxDrop = Math.max(this.maxDrop, 6);
      var1.maxNodes = Math.max(this.maxNodes, 80000);
      var1.foreignDoorCost = this.foreignDoorCost * (double)0.5F;
      return var1;
   }

   public Config flatter() {
      Config var1 = this.copy();
      var1.fullStepCost = Math.max(this.fullStepCost * (double)3.0F, (double)9.0F);
      var1.slabStepCost = this.slabStepCost * (double)2.0F;
      var1.maxClimb = Math.min(this.maxClimb, 0.65);
      return var1;
   }

   private static String[] split(String var0) {
      ArrayList<String> var1 = new ArrayList<>();
      if (var0 != null) {
         for(String var5 : var0.split("[,;\\s]+")) {
            String var6 = var5.trim().toLowerCase(Locale.ROOT);
            if (!var6.isEmpty()) {
               var1.add(var6);
            }
         }
      }

      return (String[])var1.toArray(new String[0]);
   }

   public boolean avoids(String var1, String[] var2) {
      if (var1 == null) {
         return false;
      } else {
         Object[] var3 = this.avoidFast.get(var1);
         if (var3 != null && Arrays.equals((String[])var3[0], var2)) {
            return (Boolean)var3[1];
         } else {
            boolean var4 = this.avoidsSlow(var1, var2);
            if (this.avoidFast.size() > 20000) {
               this.avoidFast.clear();
            }

            this.avoidFast.put(var1, new Object[]{var2 == null ? null : var2.clone(), var4});
            return var4;
         }
      }
   }

   private boolean avoidsSlow(String var1, String[] var2) {
      if (var1 == null) {
         return false;
      } else {
         String var3 = var1.toLowerCase(Locale.ROOT);
         StringBuilder var4 = new StringBuilder(var3);
         if (var2 != null) {
            for(String var8 : var2) {
               var4.append('|').append(var8);
            }
         }

         Boolean var18 = (Boolean)this.avoidCache.get(var4.toString());
         if (var18 != null) {
            return var18;
         } else {
            if (this.avoidWords == null) {
               this.avoidWords = split(this.avoidBlocks);
            }

            if (this.avoidCats == null) {
               this.avoidCats = split(this.avoidCategories);
            }

            String[] var19 = var3.split("[^a-z0-9]+");
            boolean var20 = false;

            for(String var11 : var19) {
               if (var11.equals("door") || var11.equals("doors") || var11.equals("gate") || var11.equals("gates") || var11.equals("trapdoor")) {
                  var20 = true;
               }
            }

            boolean var22 = false;
            if (!var20) {
               for(String var12 : this.avoidWords) {
                  if (var12.indexOf(95) >= 0) {
                     if (var3.contains(var12)) {
                        var22 = true;
                        break;
                     }
                  } else {
                     for(String var16 : var19) {
                        if (var16.equals(var12) || var16.equals(var12 + "s") || var16.equals(var12 + "es")) {
                           var22 = true;
                           break;
                        }
                     }

                     if (var22) {
                        break;
                     }
                  }
               }

               if (!var22 && var2 != null) {
                  for(String var29 : var2) {
                     if (var29 != null) {
                        String var30 = var29.toLowerCase(Locale.ROOT);

                        for(String var17 : this.avoidCats) {
                           if (var30.equals(var17) || var30.startsWith(var17 + ".") || var30.startsWith(var17 + "_") || var30.startsWith(var17 + "/")) {
                              var22 = true;
                              break;
                           }
                        }

                        if (var22) {
                           break;
                        }
                     }
                  }
               }
            }

            this.avoidCache.put(var4.toString(), var22);
            return var22;
         }
      }
   }

   public boolean isRoadBlock(String var1) {
      if (var1 == null) {
         return false;
      } else {
         String var2 = this.roadBlocks;
         if (var2 != this.roadFastFor) {
            this.roadFast.clear();
            this.roadFastFor = var2;
         }

         Boolean var3 = (Boolean)this.roadFast.get(var1);
         if (var3 != null) {
            return var3;
         } else {
            boolean var4 = this.isRoadBlockSlow(var1);
            if (this.roadFast.size() > 20000) {
               this.roadFast.clear();
            }

            this.roadFast.put(var1, var4);
            return var4;
         }
      }
   }

   private boolean isRoadBlockSlow(String var1) {
      if (var1 == null) {
         return false;
      } else {
         String var2 = var1.toLowerCase(Locale.ROOT);
         String var3 = this.roadBlocks + "#" + var2;
         Boolean var4 = (Boolean)roadCache.get(var3);
         if (var4 != null) {
            return var4;
         } else {
            if (this.roadWords == null) {
               this.roadWords = split(this.roadBlocks);
            }

            String[] var5 = var2.split("[^a-z0-9]+");
            boolean var6 = false;

            for(String var10 : this.roadWords) {
               if (var10.indexOf(95) >= 0) {
                  if (var2.contains(var10)) {
                     var6 = true;
                     break;
                  }
               } else {
                  for(String var14 : var5) {
                     if (var14.equals(var10) || var14.equals(var10 + "s") || var14.equals(var10 + "es")) {
                        var6 = true;
                        break;
                     }
                  }

                  if (var6) {
                     break;
                  }
               }
            }

            roadCache.put(var3, var6);
            return var6;
         }
      }
   }

   public synchronized void persist() {
      Path var1 = file;
      if (var1 != null) {
         try {
            this.save(var1);
         } catch (Throwable var3) {
         }
      }

   }

   public static Config load(Path var0) {
      file = var0;
      Config var1 = new Config();
      Properties var2 = new Properties();
      boolean var3 = Files.isRegularFile(var0, new LinkOption[0]);
      boolean var4 = false;
      if (var3) {
         try {
            InputStream var5 = Files.newInputStream(var0);

            try {
               var2.load(var5);
            } catch (Throwable var16) {
               if (var5 != null) {
                  try {
                     var5.close();
                  } catch (Throwable var15) {
                     var16.addSuppressed(var15);
                  }
               }

               throw var16;
            }

            if (var5 != null) {
               var5.close();
            }
         } catch (IOException | RuntimeException var17) {
         }

         int var18 = (int)num(var2, "configVersion", (double)0.0F, (double)0.0F, (double)1000.0F);
         if (var18 < 10) {
            try {
               Files.copy(var0, var0.resolveSibling(String.valueOf(var0.getFileName()) + ".old"), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException | RuntimeException var14) {
            }

            Properties var6 = new Properties();

            for(String var10 : new String[]{"pathing", "avoidWater", "walking", "walkSpeedFromPlayers", "walkSpeed", "walkSpeedScale", "debug", "calmClimbing", "avoidBlocks", "avoidCategories", "wave", "waveMinReputation", "waveRange", "foreignCost", "foreignDoorCost", "ownDoorRadius", "stallRecovery", "stallSeconds", "stallRetries", "avoidBlocks", "avoidCategories", "wave", "waveMinReputation", "waveRange", "foreignCost", "foreignDoorCost", "ownDoorRadius", "ownRoadFactor", "ownOffRoadCost", "guardRoutes", "freeClimb", "fallbackFlattest", "keepOffFurniture", "offFurnitureSeconds", "roadBlocks", "look", "lookRange", "lookFov", "lookForgetSeconds", "lookMaxPerTarget", "lookMaxTurn", "lookMaxPitch", "lookTurnSpeed", "lookNpcs", "lookNpcRange", "lookNpcChance", "lookTest"}) {
               if (var2.getProperty(var10) != null) {
                  var6.setProperty(var10, var2.getProperty(var10));
               }
            }

            var2 = var6;
            var4 = true;
         }

         var1.pathing = bool(var2, "pathing", var1.pathing);
         var1.avoidWater = bool(var2, "avoidWater", var1.avoidWater);
         var1.pathCost = num(var2, "pathCost", var1.pathCost, 0.1, (double)1.0F);
         var1.centerPenalty = num(var2, "centerPenalty", var1.centerPenalty, (double)0.0F, 0.9);
         var1.bankPenalty = num(var2, "bankPenalty", var1.bankPenalty, (double)0.0F, (double)5.0F);
         var1.obstaclePenalty = num(var2, "obstaclePenalty", var1.obstaclePenalty, (double)0.0F, (double)3.0F);
         var1.doorCost = num(var2, "doorCost", var1.doorCost, (double)0.0F, (double)30.0F);
         var1.slabStepCost = num(var2, "slabStepCost", var1.slabStepCost, (double)0.0F, (double)5.0F);
         var1.fullStepCost = num(var2, "fullStepCost", var1.fullStepCost, (double)0.0F, (double)10.0F);
         var1.maxClimb = num(var2, "maxClimb", var1.maxClimb, (double)0.5F, (double)1.5F);
         var1.maxDrop = (int)num(var2, "maxDrop", (double)var1.maxDrop, (double)1.0F, (double)8.0F);
         var1.minTrip = num(var2, "minTrip", var1.minTrip, (double)2.0F, (double)200.0F);
         var1.maxNodes = (int)num(var2, "maxNodes", (double)var1.maxNodes, (double)500.0F, (double)200000.0F);
         var1.budgetMs = num(var2, "budgetMs", var1.budgetMs, (double)0.5F, (double)20.0F);
         var1.calmClimbing = bool(var2, "calmClimbing", var1.calmClimbing);
         var1.maxStepUp = num(var2, "maxStepUp", var1.maxStepUp, (double)1.0F, 1.3);
         var1.walking = bool(var2, "walking", var1.walking);
         var1.walkSpeedFromPlayers = bool(var2, "walkSpeedFromPlayers", var1.walkSpeedFromPlayers);
         var1.walkSpeed = num(var2, "walkSpeed", var1.walkSpeed, 0.3, (double)12.0F);
         var1.walkSpeedScale = num(var2, "walkSpeedScale", var1.walkSpeedScale, 0.2, (double)5.0F);
         if (var2.getProperty("avoidBlocks") != null && !var2.getProperty("avoidBlocks").trim().equals("fence,fences,barrel,barrels,crate,crates,chest,chests,bench,table,chair,stool,bed,shelf,shelves,bookcase,cabinet,counter,wardrobe,throne,rack,cart,anvil,workbench,lamp,lantern,planter,sign,banner,furniture")) {
            var1.avoidBlocks = var2.getProperty("avoidBlocks");
         }

         var1.fallbackFlattest = bool(var2, "fallbackFlattest", var1.fallbackFlattest);
         var1.freeClimb = num(var2, "freeClimb", var1.freeClimb, 0.3, 1.3);
         if (var2.getProperty("roadBlocks") != null) {
            var1.roadBlocks = var2.getProperty("roadBlocks");
         }

         var1.keepOffFurniture = bool(var2, "keepOffFurniture", var1.keepOffFurniture);
         var1.dropAetherhavenPictures = bool(var2, "dropAetherhavenPictures", var1.dropAetherhavenPictures);
         var1.neighbourTalk = bool(var2, "neighbourTalk", var1.neighbourTalk);
         var1.talkGroup = bool(var2, "talkGroup", var1.talkGroup);
         var1.talkGroupChats = (int)num(var2, "talkGroupChats", (double)var1.talkGroupChats, (double)1.0F, (double)10.0F);
         var1.neighbourPrompt = bool(var2, "neighbourPrompt", var1.neighbourPrompt);
         var1.tripGuard = bool(var2, "tripGuard", var1.tripGuard);
         var1.tripDoorFirst = bool(var2, "tripDoorFirst", var1.tripDoorFirst);
         var1.tripHoldSeconds = num(var2, "tripHoldSeconds", var1.tripHoldSeconds, (double)4.0F, (double)60.0F);
         var1.neighbourHold = bool(var2, "neighbourHold", var1.neighbourHold);
         var1.neighbourAnimate = bool(var2, "neighbourAnimate", var1.neighbourAnimate);
         var1.neighbourRange = num(var2, "neighbourRange", var1.neighbourRange, (double)2.0F, (double)12.0F);
         if (var2.getProperty("neighbourRoles") != null) {
            var1.neighbourRoles = var2.getProperty("neighbourRoles");
         }

         if (var2.getProperty("neighbourSkip") != null) {
            var1.neighbourSkip = var2.getProperty("neighbourSkip");
         }

         var1.offFurnitureSeconds = num(var2, "offFurnitureSeconds", var1.offFurnitureSeconds, 0.3, (double)30.0F);
         var1.guardRoutes = bool(var2, "guardRoutes", var1.guardRoutes);
         var1.ownRoadFactor = num(var2, "ownRoadFactor", var1.ownRoadFactor, 0.2, (double)1.0F);
         var1.ownOffRoadCost = num(var2, "ownOffRoadCost", var1.ownOffRoadCost, (double)0.0F, (double)3.0F);
         var1.foreignCost = num(var2, "foreignCost", var1.foreignCost, (double)0.0F, (double)30.0F);
         var1.foreignDoorCost = num(var2, "foreignDoorCost", var1.foreignDoorCost, (double)0.0F, (double)500.0F);
         var1.ownDoorRadius = num(var2, "ownDoorRadius", var1.ownDoorRadius, (double)2.0F, (double)40.0F);
         var1.stallRecovery = bool(var2, "stallRecovery", var1.stallRecovery);
         var1.stallSeconds = num(var2, "stallSeconds", var1.stallSeconds, (double)1.0F, (double)20.0F);
         var1.stallRetries = (int)num(var2, "stallRetries", (double)var1.stallRetries, (double)0.0F, (double)10.0F);
         var1.look = bool(var2, "look", var1.look);
         var1.lookRange = num(var2, "lookRange", var1.lookRange, (double)1.0F, (double)24.0F);
         var1.lookFov = num(var2, "lookFov", var1.lookFov, (double)60.0F, (double)360.0F);
         var1.lookChance = num(var2, "lookChance", var1.lookChance, (double)0.0F, (double)1.0F);
         var1.lookHoldMin = num(var2, "lookHoldMin", var1.lookHoldMin, 0.3, (double)30.0F);
         var1.lookHoldMax = num(var2, "lookHoldMax", var1.lookHoldMax, 0.3, (double)30.0F);
         var1.lookCooldownMin = num(var2, "lookCooldownMin", var1.lookCooldownMin, (double)0.0F, (double)600.0F);
         var1.lookCooldownMax = num(var2, "lookCooldownMax", var1.lookCooldownMax, (double)0.0F, (double)600.0F);
         var1.lookForgetSeconds = num(var2, "lookForgetSeconds", var1.lookForgetSeconds, (double)0.0F, (double)3600.0F);
         var1.lookRerollSeconds = num(var2, "lookRerollSeconds", var1.lookRerollSeconds, (double)5.0F, (double)3600.0F);
         var1.lookMaxPerTarget = (int)num(var2, "lookMaxPerTarget", (double)var1.lookMaxPerTarget, (double)1.0F, (double)50.0F);
         var1.lookMaxTurn = num(var2, "lookMaxTurn", var1.lookMaxTurn, (double)10.0F, (double)120.0F);
         var1.lookMaxPitch = num(var2, "lookMaxPitch", var1.lookMaxPitch, (double)0.0F, (double)60.0F);
         var1.lookTurnSpeed = num(var2, "lookTurnSpeed", var1.lookTurnSpeed, (double)20.0F, (double)720.0F);
         var1.lookReturnSpeed = num(var2, "lookReturnSpeed", var1.lookReturnSpeed, (double)20.0F, (double)720.0F);
         var1.lookNpcs = bool(var2, "lookNpcs", var1.lookNpcs);
         var1.lookNpcRange = num(var2, "lookNpcRange", var1.lookNpcRange, (double)1.0F, (double)12.0F);
         var1.lookNpcChance = num(var2, "lookNpcChance", var1.lookNpcChance, (double)0.0F, (double)1.0F);
         var1.lookTurnBody = bool(var2, "lookTurnBody", var1.lookTurnBody);
         var1.lookFocusTailMs = (long)num(var2, "lookFocusTailMs", (double)var1.lookFocusTailMs, (double)0.0F, (double)5000.0F);
         var1.lookStayNear = num(var2, "lookStayNear", var1.lookStayNear, (double)0.0F, (double)8.0F);
         var1.lookStayMax = num(var2, "lookStayMax", var1.lookStayMax, (double)1.0F, (double)60.0F);
         var1.lookCloseRange = num(var2, "lookCloseRange", var1.lookCloseRange, (double)0.0F, (double)6.0F);
         var1.lookInterests = bool(var2, "lookInterests", var1.lookInterests);
         var1.interestShopRange = num(var2, "interestShopRange", var1.interestShopRange, (double)0.5F, (double)10.0F);
         var1.interestSaleChance = num(var2, "interestSaleChance", var1.interestSaleChance, (double)0.0F, (double)1.0F);
         var1.interestShopChance = num(var2, "interestShopChance", var1.interestShopChance, (double)0.0F, (double)1.0F);
         var1.interestNpcRange = num(var2, "interestNpcRange", var1.interestNpcRange, (double)0.0F, (double)12.0F);
         var1.interestNpcChance = num(var2, "interestNpcChance", var1.interestNpcChance, (double)0.0F, (double)1.0F);
         var1.interestPropRange = num(var2, "interestPropRange", var1.interestPropRange, (double)0.5F, (double)16.0F);
         var1.interestPropChance = num(var2, "interestPropChance", var1.interestPropChance, (double)0.0F, (double)1.0F);
         var1.interestPropMinutes = num(var2, "interestPropMinutes", var1.interestPropMinutes, 0.1, (double)60.0F);
         var1.interestForgetSeconds = num(var2, "interestForgetSeconds", var1.interestForgetSeconds, (double)10.0F, (double)3600.0F);
         var1.shopFollow = bool(var2, "shopFollow", var1.shopFollow);
         var1.shopFollowRange = num(var2, "shopFollowRange", var1.shopFollowRange, (double)2.0F, (double)20.0F);
         var1.shopFollowKeep = num(var2, "shopFollowKeep", var1.shopFollowKeep, (double)1.0F, (double)8.0F);
         var1.shopFollowMax = num(var2, "shopFollowMax", var1.shopFollowMax, (double)0.0F, (double)10.0F);
         var1.shopWatch = bool(var2, "shopWatch", var1.shopWatch);
         var1.shopWatchRange = num(var2, "shopWatchRange", var1.shopWatchRange, (double)2.0F, (double)24.0F);
         var1.shopLines = bool(var2, "shopLines", var1.shopLines);
         var1.shopGreetMinutes = num(var2, "shopGreetMinutes", var1.shopGreetMinutes, 0.2, (double)120.0F);
         var1.shopLookSeconds = num(var2, "shopLookSeconds", var1.shopLookSeconds, (double)0.5F, (double)20.0F);
         var1.reactions = bool(var2, "reactions", var1.reactions);
         var1.reactRange = num(var2, "reactRange", var1.reactRange, (double)2.0F, (double)20.0F);
         var1.reactChance = num(var2, "reactChance", var1.reactChance, (double)0.0F, (double)1.0F);
         var1.reactPlayerSeconds = num(var2, "reactPlayerSeconds", var1.reactPlayerSeconds, (double)1.0F, (double)3600.0F);
         var1.reactVillagerSeconds = num(var2, "reactVillagerSeconds", var1.reactVillagerSeconds, (double)1.0F, (double)3600.0F);
         if ((int)num(var2, "configVersion", (double)0.0F, (double)0.0F, (double)1000.0F) < 32) {
            var1.reactChance = (double)1.0F;
            var1.reactPlayerSeconds = (double)8.0F;
            var1.reactVillagerSeconds = (double)20.0F;
         }

         if (var2.getProperty("reactToolWords") != null && !"builder,hammer,wand,blueprint,trowel,chisel".equals(var2.getProperty("reactToolWords").trim())) {
            var1.reactToolWords = var2.getProperty("reactToolWords");
         }

         if (var2.getProperty("reactMineWords") != null) {
            var1.reactMineWords = var2.getProperty("reactMineWords");
         }

         if (var2.getProperty("reactChopWords") != null) {
            var1.reactChopWords = var2.getProperty("reactChopWords");
         }

         if (var2.getProperty("reactDigWords") != null) {
            var1.reactDigWords = var2.getProperty("reactDigWords");
         }

         if (var2.getProperty("reactFarmWords") != null) {
            var1.reactFarmWords = var2.getProperty("reactFarmWords");
         }

         var1.shopAds = bool(var2, "shopAds", var1.shopAds);
         var1.shopAdRange = num(var2, "shopAdRange", var1.shopAdRange, (double)2.0F, (double)30.0F);
         var1.shopAdSeconds = num(var2, "shopAdSeconds", var1.shopAdSeconds, (double)5.0F, (double)3600.0F);
         var1.propInspectChance = num(var2, "propInspectChance", var1.propInspectChance, (double)0.0F, (double)1.0F);
         var1.neighbourBubbles = bool(var2, "neighbourBubbles", var1.neighbourBubbles);
         var1.bubbleNames = bool(var2, "bubbleNames", var1.bubbleNames);
         var1.heartFriend = (int)num(var2, "heartFriend", (double)var1.heartFriend, (double)0.0F, (double)100.0F);
         var1.heartClose = (int)num(var2, "heartClose", (double)var1.heartClose, (double)0.0F, (double)100.0F);
         var1.npcFootsteps = bool(var2, "npcFootsteps", var1.npcFootsteps);
         var1.npcFootstepsNeighbours = bool(var2, "npcFootstepsNeighbours", var1.npcFootstepsNeighbours);
         var1.npcStride = num(var2, "npcStride", var1.npcStride, 0.3, (double)3.0F);
         var1.npcStepVolume = (float)num(var2, "npcStepVolume", (double)var1.npcStepVolume, (double)0.0F, (double)2.0F);
         var1.npcSoundRange = num(var2, "npcSoundRange", var1.npcSoundRange, (double)2.0F, (double)64.0F);
         var1.idleSounds = bool(var2, "idleSounds", var1.idleSounds);
         if (var2.getProperty("idleLamp") != null) {
            var1.idleLamp = var2.getProperty("idleLamp");
         }

         if (var2.getProperty("idleDoor") != null) {
            var1.idleDoor = var2.getProperty("idleDoor");
         }

         var1.idleYawnChance = num(var2, "idleYawnChance", var1.idleYawnChance, (double)0.0F, (double)1.0F);
         var1.rainShelter = bool(var2, "rainShelter", var1.rainShelter);
         var1.alarmOnSight = bool(var2, "alarmOnSight", var1.alarmOnSight);
         var1.waveSmile = bool(var2, "waveSmile", var1.waveSmile);
         var1.offRoadCost = num(var2, "offRoadCost", var1.offRoadCost, (double)1.0F, (double)10.0F);
         var1.grassCost = num(var2, "grassCost", var1.grassCost, (double)1.0F, (double)30.0F);
         var1.builtCost = num(var2, "builtCost", var1.builtCost, 0.3, (double)10.0F);
         var1.turnCost = num(var2, "turnCost", var1.turnCost, (double)0.0F, (double)5.0F);
         if ((int)num(var2, "configVersion", (double)0.0F, (double)0.0F, (double)1000.0F) < 37) {
            if (Math.abs(var1.grassCost - (double)8.0F) < 1.0E-9) {
               var1.grassCost = (double)4.0F;
            }

            if (Math.abs(var1.obstaclePenalty - 0.6) < 1.0E-9) {
               var1.obstaclePenalty = (double)1.5F;
            }
         }

         var1.routeCacheMinutes = num(var2, "routeCacheMinutes", var1.routeCacheMinutes, (double)0.0F, (double)120.0F);
         var1.searchStartsPerTick = (int)num(var2, "searchStartsPerTick", (double)var1.searchStartsPerTick, (double)1.0F, (double)50.0F);
         var1.smoothTurn = bool(var2, "smoothTurn", var1.smoothTurn);
         var1.walkTurnSpeed = num(var2, "walkTurnSpeed", var1.walkTurnSpeed, (double)30.0F, (double)720.0F);
         var1.noTeleport = bool(var2, "noTeleport", var1.noTeleport);
         if ((int)num(var2, "configVersion", (double)0.0F, (double)0.0F, (double)1000.0F) < 34) {
            if (Math.abs(var1.slabStepCost - (double)0.25F) < 1.0E-9) {
               var1.slabStepCost = 0.6;
            }

            if (Math.abs(var1.fullStepCost - (double)3.0F) < 1.0E-9) {
               var1.fullStepCost = (double)6.0F;
            }

            if (Math.abs(var1.foreignCost - (double)4.0F) < 1.0E-9) {
               var1.foreignCost = (double)6.0F;
            }
         }

         var1.alarmSightRange = num(var2, "alarmSightRange", var1.alarmSightRange, (double)2.0F, (double)48.0F);
         var1.rainShelterRange = num(var2, "rainShelterRange", var1.rainShelterRange, (double)4.0F, (double)64.0F);
         var1.rainShelterChance = num(var2, "rainShelterChance", var1.rainShelterChance, (double)0.0F, (double)1.0F);
         var1.rainShelterMinutes = num(var2, "rainShelterMinutes", var1.rainShelterMinutes, 0.2, (double)60.0F);
         var1.neighbourHelloRange = num(var2, "neighbourHelloRange", var1.neighbourHelloRange, (double)1.0F, (double)12.0F);
         var1.neighbourHelloChance = num(var2, "neighbourHelloChance", var1.neighbourHelloChance, (double)0.0F, (double)1.0F);
         var1.neighbourHelloSeconds = num(var2, "neighbourHelloSeconds", var1.neighbourHelloSeconds, (double)5.0F, (double)3600.0F);
         var1.neighbourThinkSeconds = num(var2, "neighbourThinkSeconds", var1.neighbourThinkSeconds, (double)10.0F, (double)3600.0F);
         var1.lookNeighbours = bool(var2, "lookNeighbours", var1.lookNeighbours);
         var1.lookNeighbourChance = num(var2, "lookNeighbourChance", var1.lookNeighbourChance, (double)0.0F, (double)1.0F);
         var1.worldIdles = bool(var2, "worldIdles", var1.worldIdles);
         var1.idleRange = num(var2, "idleRange", var1.idleRange, (double)2.0F, (double)24.0F);
         var1.idleChance = num(var2, "idleChance", var1.idleChance, (double)0.0F, (double)1.0F);
         var1.idleCheckSeconds = num(var2, "idleCheckSeconds", var1.idleCheckSeconds, (double)3.0F, (double)600.0F);
         var1.idleMinSeconds = num(var2, "idleMinSeconds", var1.idleMinSeconds, (double)3.0F, (double)600.0F);
         var1.idleMaxSeconds = num(var2, "idleMaxSeconds", var1.idleMaxSeconds, (double)3.0F, (double)600.0F);
         var1.seatIdleSeconds = num(var2, "seatIdleSeconds", var1.seatIdleSeconds, (double)5.0F, (double)600.0F);

         for(String var25 : new String[]{"idleCraft", "idleMix", "idleInspect", "idleRead", "idleTend"}) {
            String var27 = var2.getProperty(var25);
            if (var27 != null) {
               switch (var25) {
                  case "idleCraft":
                     var1.idleCraft = var27;
                     break;
                  case "idleMix":
                     var1.idleMix = var27;
                     break;
                  case "idleInspect":
                     var1.idleInspect = var27;
                     break;
                  case "idleRead":
                     var1.idleRead = var27;
                     break;
                  default:
                     var1.idleTend = var27;
               }
            }
         }

         if ((int)num(var2, "configVersion", (double)0.0F, (double)0.0F, (double)1000.0F) < 23) {
            var1.lookRange = (double)8.0F;
            var1.lookCooldownMin = (double)20.0F;
            var1.lookCooldownMax = (double)40.0F;
            var1.lookMaxPerTarget = 3;
         }

         var1.lookDebug = bool(var2, "lookDebug", var1.lookDebug);
         var1.eyes = bool(var2, "eyes", var1.eyes);
         var1.dialogueCam = bool(var2, "dialogueCam", var1.dialogueCam);
         var1.dialogueCamDistance = num(var2, "dialogueCamDistance", var1.dialogueCamDistance, 0.6, (double)5.0F);
         if (Math.abs(var1.dialogueCamDistance - 1.9) < 1.0E-9) {
            var1.dialogueCamDistance = 2.2;
         }

         var1.dialogueCamAngle = num(var2, "dialogueCamAngle", var1.dialogueCamAngle, (double)-60.0F, (double)60.0F);
         var1.dialogueCamPitch = num(var2, "dialogueCamPitch", var1.dialogueCamPitch, (double)-45.0F, (double)45.0F);
         var1.dialogueCamHeight = num(var2, "dialogueCamHeight", var1.dialogueCamHeight, (double)-1.0F, (double)1.0F);
         var1.dialogueCamRange = num(var2, "dialogueCamRange", var1.dialogueCamRange, (double)2.0F, (double)24.0F);
         var1.dialogueCamLerp = num(var2, "dialogueCamLerp", var1.dialogueCamLerp, 0.02, (double)1.0F);
         var1.dialogueCamOutMs = (long)num(var2, "dialogueCamOutMs", (double)var1.dialogueCamOutMs, (double)0.0F, (double)2000.0F);
         if (var1.dialogueCamOutMs == 450L || var1.dialogueCamOutMs == 500L) {
            var1.dialogueCamOutMs = 700L;
         }

         var1.dialogueAnim = bool(var2, "dialogueAnim", var1.dialogueAnim);
         var1.dialogueBarMs = (long)num(var2, "dialogueBarMs", (double)var1.dialogueBarMs, (double)100.0F, (double)3000.0F);
         var1.dialogueTextSpeed = num(var2, "dialogueTextSpeed", var1.dialogueTextSpeed, (double)100.0F, (double)8000.0F);
         if (Math.abs(var1.dialogueTextSpeed - (double)900.0F) < 1.0E-9 || Math.abs(var1.dialogueTextSpeed - (double)700.0F) < 1.0E-9) {
            var1.dialogueTextSpeed = (double)1500.0F;
         }

         var1.dialogueLineHeight = (int)num(var2, "dialogueLineHeight", (double)var1.dialogueLineHeight, (double)12.0F, (double)60.0F);
         var1.dialogueCharsPerLine = (int)num(var2, "dialogueCharsPerLine", (double)var1.dialogueCharsPerLine, (double)30.0F, (double)300.0F);
         var1.dialogueChoiceFadeMs = (long)num(var2, "dialogueChoiceFadeMs", (double)var1.dialogueChoiceFadeMs, (double)50.0F, (double)3000.0F);
         var1.dialogueCamInheritMs = (long)num(var2, "dialogueCamInheritMs", (double)var1.dialogueCamInheritMs, (double)0.0F, (double)2000.0F);
         if ((int)num(var2, "configVersion", (double)0.0F, (double)0.0F, (double)1000.0F) >= 11) {
            var1.dialogueCamVeil = bool(var2, "dialogueCamVeil", var1.dialogueCamVeil);
         }

         String var20 = var2.getProperty("dialogueCamMatch");
         if (var20 != null && var20.trim().matches("(?i)[A-D]")) {
            var1.dialogueCamMatch = var20.trim().toUpperCase(Locale.ROOT);
         }

         var1.dialogueCamRestoreLook = bool(var2, "dialogueCamRestoreLook", var1.dialogueCamRestoreLook);
         String var22 = var2.getProperty("dialogueCamMode");
         if (var22 != null && (var22.trim().equalsIgnoreCase("zoom") || var22.trim().equalsIgnoreCase("native") || var22.trim().equalsIgnoreCase("custom"))) {
            var1.dialogueCamMode = var22.trim().toLowerCase(Locale.ROOT);
         }

         if ((int)num(var2, "configVersion", (double)0.0F, (double)0.0F, (double)1000.0F) < 12) {
            var1.dialogueCamMode = "zoom";
         }

         String var24 = var2.getProperty("dialogueControls");
         if (var24 != null && var24.trim().toLowerCase(Locale.ROOT).matches("wheel|mouse|hybrid")) {
            var1.dialogueControls = var24.trim().toLowerCase(Locale.ROOT);
         }

         var1.dialogueFaceNpc = bool(var2, "dialogueFaceNpc", var1.dialogueFaceNpc);
         if ((int)num(var2, "configVersion", (double)0.0F, (double)0.0F, (double)1000.0F) < 14) {
            var1.dialogueControls = "mouse";
         }

         if ((int)num(var2, "configVersion", (double)0.0F, (double)0.0F, (double)1000.0F) < 19) {
            var1.dialogueControls = "mouse";
         }

         if (var1.dialogueControls.equals("hybrid")) {
            var1.dialogueControls = "mouse";
         }

         if ((int)num(var2, "configVersion", (double)0.0F, (double)0.0F, (double)1000.0F) < 13) {
            var1.dialogueFaceNpc = false;
         }

         var1.dialogueFaceMs = (long)num(var2, "dialogueFaceMs", (double)var1.dialogueFaceMs, (double)0.0F, (double)2000.0F);
         var1.dialogueLockLook = bool(var2, "dialogueLockLook", var1.dialogueLockLook);
         var1.dialogueZoomFirstPerson = bool(var2, "dialogueZoomFirstPerson", var1.dialogueZoomFirstPerson);
         var1.dialogueWheelZoomBackground = bool(var2, "dialogueWheelZoomBackground", var1.dialogueWheelZoomBackground);
         var1.dialogueLetters = bool(var2, "dialogueLetters", var1.dialogueLetters);
         var1.dialogueLetterMs = (long)num(var2, "dialogueLetterMs", (double)var1.dialogueLetterMs, (double)5.0F, (double)200.0F);
         if ((int)num(var2, "configVersion", (double)0.0F, (double)0.0F, (double)1000.0F) < 15 && var1.dialogueLetterMs == 30L) {
            var1.dialogueLetterMs = 17L;
         }

         var1.dialogueKeywords = bool(var2, "dialogueKeywords", var1.dialogueKeywords);
         var1.dialogueHeartPop = bool(var2, "dialogueHeartPop", var1.dialogueHeartPop);
         var1.dialogueHeadLook = bool(var2, "dialogueHeadLook", var1.dialogueHeadLook);
         var1.dialogueEmotes = bool(var2, "dialogueEmotes", var1.dialogueEmotes);
         String var26 = var2.getProperty("dialogueEmoteSide");
         if (var26 != null && var26.trim().equalsIgnoreCase("left")) {
            var1.dialogueEmoteSide = "left";
         }

         var1.dialogueSighTurn = num(var2, "dialogueSighTurn", var1.dialogueSighTurn, (double)-360.0F, (double)360.0F);
         String var28 = var2.getProperty("dialogueNameFont");
         if (var28 != null && !var28.isBlank()) {
            var1.dialogueNameFont = var28.trim().toLowerCase(Locale.ROOT);
         }

         var1.dialogueSparkle = bool(var2, "dialogueSparkle", var1.dialogueSparkle);
         var1.dialogueFarewell = bool(var2, "dialogueFarewell", var1.dialogueFarewell);
         var1.shopHud = bool(var2, "shopHud", var1.shopHud);
         var1.shopSounds = bool(var2, "shopSounds", var1.shopSounds);
         var1.shopHudBottom = (int)num(var2, "shopHudBottom", (double)var1.shopHudBottom, (double)0.0F, (double)700.0F);
         var1.shopHudCinzelName = bool(var2, "shopHudCinzelName", var1.shopHudCinzelName);
         var1.infoHud = bool(var2, "infoHud", var1.infoHud);
         var1.infoHudResources = bool(var2, "infoHudResources", var1.infoHudResources);
         var1.infoHudWarehouse = bool(var2, "infoHudWarehouse", var1.infoHudWarehouse);
         var1.constructionStyle = bool(var2, "constructionStyle", var1.constructionStyle);
         var1.profileStyle = bool(var2, "profileStyle", var1.profileStyle);
         var1.villagerCardStyle = bool(var2, "villagerCardStyle", var1.villagerCardStyle);
         var1.constructionSounds = bool(var2, "constructionSounds", var1.constructionSounds);
         var1.questBoardStyle = bool(var2, "questBoardStyle", var1.questBoardStyle);
         var1.journalStyle = bool(var2, "journalStyle", var1.journalStyle);
         var1.questBoardSounds = bool(var2, "questBoardSounds", var1.questBoardSounds);
         var1.sales = bool(var2, "sales", var1.sales);
         var1.salesChance = (int)num(var2, "salesChance", (double)var1.salesChance, (double)0.0F, (double)100.0F);
         var1.placeTitles = bool(var2, "placeTitles", var1.placeTitles);
         var1.placeTitleTowns = bool(var2, "placeTitleTowns", var1.placeTitleTowns);
         var1.placeTitleZones = bool(var2, "placeTitleZones", var1.placeTitleZones);
         var1.placeTitleStructures = bool(var2, "placeTitleStructures", var1.placeTitleStructures);
         var1.placeTitleBiomes = bool(var2, "placeTitleBiomes", var1.placeTitleBiomes);
         var1.placeTitleNear = (int)num(var2, "placeTitleNear", (double)var1.placeTitleNear, (double)0.0F, (double)100.0F);
         var1.dialogueFarewellMinRep = (int)num(var2, "dialogueFarewellMinRep", (double)var1.dialogueFarewellMinRep, (double)0.0F, (double)100.0F);
         var1.dialogueFarewellTownsfolk = bool(var2, "dialogueFarewellTownsfolk", var1.dialogueFarewellTownsfolk);
         var1.dialogueFarewellFriendsOnly = bool(var2, "dialogueFarewellFriendsOnly", var1.dialogueFarewellFriendsOnly);
         var1.dialogueFarewellOnClose = bool(var2, "dialogueFarewellOnClose", var1.dialogueFarewellOnClose);
         var1.dialogueThinkGlance = bool(var2, "dialogueThinkGlance", var1.dialogueThinkGlance);
         var1.dialogueEmoteDelay = bool(var2, "dialogueEmoteDelay", var1.dialogueEmoteDelay);
         var1.dialogueEmoteVariety = bool(var2, "dialogueEmoteVariety", var1.dialogueEmoteVariety);
         var1.walkVariety = bool(var2, "walkVariety", var1.walkVariety);
         var1.walkArrivalEase = bool(var2, "walkArrivalEase", var1.walkArrivalEase);
         var1.lookNpcWaveChance = num(var2, "lookNpcWaveChance", var1.lookNpcWaveChance, (double)0.0F, (double)1.0F);
         var1.waveFacing = bool(var2, "waveFacing", var1.waveFacing);
         var1.lookNpcChatChance = num(var2, "lookNpcChatChance", var1.lookNpcChatChance, (double)0.0F, (double)1.0F);
         var1.ambienceReact = bool(var2, "ambienceReact", var1.ambienceReact);
         var1.heldItemReact = bool(var2, "heldItemReact", var1.heldItemReact);
         var1.kweebecVoice = bool(var2, "kweebecVoice", var1.kweebecVoice);
         var1.kweebecVoiceAmbient = bool(var2, "kweebecVoiceAmbient", var1.kweebecVoiceAmbient);
         var1.kweebecVoiceMinSeconds = num(var2, "kweebecVoiceMinSeconds", var1.kweebecVoiceMinSeconds, (double)3.0F, (double)3600.0F);
         var1.kweebecVoiceMaxSeconds = Math.max(var1.kweebecVoiceMinSeconds, num(var2, "kweebecVoiceMaxSeconds", var1.kweebecVoiceMaxSeconds, (double)3.0F, (double)7200.0F));
         var1.kweebecVoiceRange = num(var2, "kweebecVoiceRange", var1.kweebecVoiceRange, (double)4.0F, (double)64.0F);
         if (var2.getProperty("kweebecVoiceRoles") != null) {
            var1.kweebecVoiceRoles = var2.getProperty("kweebecVoiceRoles");
         }

         if (var2.getProperty("kweebecVoiceGuards") != null) {
            var1.kweebecVoiceGuards = var2.getProperty("kweebecVoiceGuards");
         }

         if (var2.getProperty("kweebecVoiceYoung") != null) {
            var1.kweebecVoiceYoung = var2.getProperty("kweebecVoiceYoung");
         }

         var1.bubbles = bool(var2, "bubbles", var1.bubbles);
         var1.bubbleChat = bool(var2, "bubbleChat", var1.bubbleChat);
         var1.bubbleSelf = bool(var2, "bubbleSelf", var1.bubbleSelf);
         var1.bubbleSound = bool(var2, "bubbleSound", var1.bubbleSound);
         var1.bubbleThoughts = bool(var2, "bubbleThoughts", var1.bubbleThoughts);
         var1.bubbleThoughtMinSeconds = num(var2, "bubbleThoughtMinSeconds", var1.bubbleThoughtMinSeconds, (double)5.0F, (double)3600.0F);
         var1.bubbleThoughtMaxSeconds = Math.max(var1.bubbleThoughtMinSeconds, num(var2, "bubbleThoughtMaxSeconds", var1.bubbleThoughtMaxSeconds, (double)5.0F, (double)7200.0F));
         var1.bubbleThoughtRange = num(var2, "bubbleThoughtRange", var1.bubbleThoughtRange, (double)2.0F, (double)30.0F);
         var1.bubbleTextY = num(var2, "bubbleTextY", var1.bubbleTextY, (double)-5.0F, (double)10.0F);
         var1.bubbleWalkBy = bool(var2, "bubbleWalkBy", var1.bubbleWalkBy);
         var1.bubbleWalkByRange = num(var2, "bubbleWalkByRange", var1.bubbleWalkByRange, (double)2.0F, (double)20.0F);
         var1.bubbleWalkByCooldownSeconds = num(var2, "bubbleWalkByCooldownSeconds", var1.bubbleWalkByCooldownSeconds, (double)5.0F, (double)3600.0F);
         var1.bubblePlayerGapSeconds = num(var2, "bubblePlayerGapSeconds", var1.bubblePlayerGapSeconds, (double)0.0F, (double)600.0F);
         var1.bubbleMaxNear = (int)num(var2, "bubbleMaxNear", (double)var1.bubbleMaxNear, (double)1.0F, (double)10.0F);
         var1.bubbleCrowdRadius = num(var2, "bubbleCrowdRadius", var1.bubbleCrowdRadius, (double)2.0F, (double)40.0F);
         var1.bubbleLineRange = num(var2, "bubbleLineRange", var1.bubbleLineRange, (double)4.0F, (double)64.0F);
         var1.bubbleChatRange = num(var2, "bubbleChatRange", var1.bubbleChatRange, (double)4.0F, (double)64.0F);
         var1.bubbleLetterMs = (long)num(var2, "bubbleLetterMs", (double)var1.bubbleLetterMs, (double)10.0F, (double)200.0F);
         var1.bubbleArt = bool(var2, "bubbleArt", var1.bubbleArt);
         var1.bubbleDotsY = num(var2, "bubbleDotsY", var1.bubbleDotsY, (double)-5.0F, (double)10.0F);
         if (var2.getProperty("bubbleLook") != null && !var2.getProperty("bubbleLook").isBlank()) {
            var1.bubbleLook = var2.getProperty("bubbleLook").trim().toLowerCase();
         }

         var1.bubbleMount = bool(var2, "bubbleMount", var1.bubbleMount);
         var1.bubbleRide = bool(var2, "bubbleRide", var1.bubbleRide);
         String var29 = var2.getProperty("bubbleFollow");
         var1.bubbleSelfRide = bool(var2, "bubbleSelfRide", var1.bubbleSelfRide);
         if ("villager".equalsIgnoreCase(String.valueOf(var2.getProperty("bubbleBandOn", "")).trim())) {
            var1.bubbleBandOn = "villager";
         }

         if (var29 != null && (var29.trim().equals("sync") || var29.trim().equals("ride") || var29.trim().equals("timer"))) {
            var1.bubbleFollow = var29.trim();
         }

         var1.bubbleGap = num(var2, "bubbleGap", var1.bubbleGap, (double)-3.0F, (double)5.0F);
         var1.bubbleBandShift = num(var2, "bubbleBandShift", var1.bubbleBandShift, (double)-3.0F, (double)3.0F);
         var1.bubbleVeil = bool(var2, "bubbleVeil", var1.bubbleVeil);
         var1.bubbleNpcChat = bool(var2, "bubbleNpcChat", var1.bubbleNpcChat);
         var1.bubbleThoughtDots = bool(var2, "bubbleThoughtDots", var1.bubbleThoughtDots);
         var1.bubbleVeilToward = num(var2, "bubbleVeilToward", var1.bubbleVeilToward, (double)-3.0F, (double)3.0F);
         var1.bubbleTwoLineSay = num(var2, "bubbleTwoLineSay", var1.bubbleTwoLineSay, (double)-1.0F, (double)1.0F);
         var1.bubbleTwoLineThought = num(var2, "bubbleTwoLineThought", var1.bubbleTwoLineThought, (double)-1.0F, (double)1.0F);
         if ((int)num(var2, "configVersion", (double)0.0F, (double)0.0F, (double)1000.0F) < 27 && Math.abs(var1.bubbleVeilToward) < 1.0E-9) {
            var1.bubbleVeilToward = 0.08;
         }

         if ("helper".equalsIgnoreCase(String.valueOf(var2.getProperty("bubbleAnchor", "")).trim())) {
            var1.bubbleAnchor = "helper";
         }

         if ((int)num(var2, "configVersion", (double)0.0F, (double)0.0F, (double)1000.0F) < 22) {
            var1.bubbleArt = true;
         }

         if ((int)num(var2, "configVersion", (double)0.0F, (double)0.0F, (double)1000.0F) < 21) {
            if (var1.bubbleThoughtMinSeconds == (double)40.0F) {
               var1.bubbleThoughtMinSeconds = (double)60.0F;
            }

            if (var1.bubbleThoughtMaxSeconds == (double)140.0F) {
               var1.bubbleThoughtMaxSeconds = (double)180.0F;
            }
         }

         var1.bubbleArtY = num(var2, "bubbleArtY", var1.bubbleArtY, (double)-5.0F, (double)15.0F);
         if (Math.abs(var1.bubbleArtY - 3.7) < 1.0E-9) {
            var1.bubbleArtY = 3.165;
         }

         if (var2.getProperty("bubbleSoundEvent") != null && !var2.getProperty("bubbleSoundEvent").isBlank()) {
            var1.bubbleSoundEvent = var2.getProperty("bubbleSoundEvent").trim();
         }

         var1.immersiveNpcs = bool(var2, "immersiveNpcs", var1.immersiveNpcs);
         var1.diamondHud = bool(var2, "diamondHud", var1.diamondHud);
         var1.alarm = bool(var2, "alarm", var1.alarm);
         var1.alarmForVillagers = bool(var2, "alarmForVillagers", var1.alarmForVillagers);
         var1.alarmForPlayer = bool(var2, "alarmForPlayer", var1.alarmForPlayer);
         var1.alarmRange = num(var2, "alarmRange", var1.alarmRange, (double)4.0F, (double)60.0F);
         var1.alarmHideSeconds = num(var2, "alarmHideSeconds", var1.alarmHideSeconds, (double)5.0F, (double)600.0F);
         var1.alarmRunSeconds = num(var2, "alarmRunSeconds", var1.alarmRunSeconds, (double)5.0F, (double)120.0F);
         var1.alarmShelterRadius = num(var2, "alarmShelterRadius", var1.alarmShelterRadius, (double)8.0F, (double)120.0F);
         if (var2.getProperty("alarmSkipRoles") != null) {
            var1.alarmSkipRoles = var2.getProperty("alarmSkipRoles");
         }

         var1.dialogueMoods = bool(var2, "dialogueMoods", var1.dialogueMoods);
         var1.dialogueMeetCard = bool(var2, "dialogueMeetCard", var1.dialogueMeetCard);
         var1.dialogueGiftBanner = bool(var2, "dialogueGiftBanner", var1.dialogueGiftBanner);
         var1.dialogueSounds = bool(var2, "dialogueSounds", var1.dialogueSounds);
         var1.dialogueWholeWords = bool(var2, "dialogueWholeWords", var1.dialogueWholeWords);
         var1.dialoguePageLines = (int)num(var2, "dialoguePageLines", (double)var1.dialoguePageLines, (double)0.0F, (double)10.0F);
         if ((int)num(var2, "configVersion", (double)0.0F, (double)0.0F, (double)1000.0F) < 17) {
            var1.dialogueWholeWords = false;
         }

         var1.dialogueWrapWidth = (int)num(var2, "dialogueWrapWidth", (double)var1.dialogueWrapWidth, (double)0.0F, (double)3000.0F);
         if (var1.dialogueWrapWidth == 550) {
            var1.dialogueWrapWidth = 800;
         }

         var29 = var2.getProperty("dialogueZoom");
         if (var29 != null) {
            String var13 = var29.trim().toLowerCase(Locale.ROOT);
            var1.dialogueZoom = var13.equals("soft") ? "Soft" : (var13.equals("close") ? "Close" : "Normal");
         }

         var1.dialogueCamInMs = (long)num(var2, "dialogueCamInMs", (double)var1.dialogueCamInMs, (double)0.0F, (double)3000.0F);
         var1.dialogueCamStepMs = (long)num(var2, "dialogueCamStepMs", (double)var1.dialogueCamStepMs, (double)16.0F, (double)500.0F);
         String var31 = var2.getProperty("dialogueCamOutMode");
         if (var31 != null && (var31.trim().equalsIgnoreCase("cutscene") || var31.trim().equalsIgnoreCase("lerp"))) {
            var1.dialogueCamOutMode = var31.trim().toLowerCase();
         }

         var31 = var2.getProperty("dialogueCamView");
         if (var31 != null && (var31.trim().equalsIgnoreCase("first") || var31.trim().equalsIgnoreCase("third") || var31.trim().equalsIgnoreCase("auto"))) {
            var1.dialogueCamView = var31.trim().toLowerCase();
         }

         var1.eyeHeadShare = num(var2, "eyeHeadShare", var1.eyeHeadShare, 0.3, (double)1.0F);
         var1.lookWhenBusy = bool(var2, "lookWhenBusy", var1.lookWhenBusy);
         var1.lookBusyFactor = num(var2, "lookBusyFactor", var1.lookBusyFactor, (double)0.0F, (double)1.0F);
         var1.lookTest = bool(var2, "lookTest", var1.lookTest);
         if (var1.lookTest) {
            var1.lookChance = (double)1.0F;
            var1.lookNpcChance = (double)1.0F;
            var1.lookCooldownMin = (double)0.0F;
            var1.lookCooldownMax = 0.3;
            var1.lookHoldMin = (double)4.0F;
            var1.lookHoldMax = (double)6.0F;
            var1.lookMaxPerTarget = 99;
            var1.lookForgetSeconds = (double)0.0F;
            var1.lookRerollSeconds = (double)5.0F;
            var1.lookRange = Math.max(var1.lookRange, (double)8.0F);
            var1.lookFov = (double)360.0F;
         }

         var1.wave = bool(var2, "wave", var1.wave);
         var1.waveMinReputation = (int)num(var2, "waveMinReputation", (double)var1.waveMinReputation, (double)0.0F, (double)100.0F);
         var1.waveRange = num(var2, "waveRange", var1.waveRange, (double)2.0F, (double)24.0F);
         if (var2.getProperty("avoidCategories") != null) {
            var1.avoidCategories = var2.getProperty("avoidCategories");
         }

         var1.debug = bool(var2, "debug", var1.debug);
      }

      if (!var3 || var4 || var2.getProperty("fallbackFlattest") == null || var2.getProperty("wave") == null || var2.getProperty("look") == null || var2.getProperty("dialogueEmotes") == null || var2.getProperty("dialogueSounds") == null || var2.getProperty("dialogueWholeWords") == null || var2.getProperty("dialogueSighTurn") == null || var2.getProperty("dialogueWrapWidth") == null || var2.getProperty("dialogueNameFont") == null || var2.getProperty("dialogueFarewell") == null || var2.getProperty("shopHud") == null || var2.getProperty("shopSounds") == null || var2.getProperty("shopHudBottom") == null || var2.getProperty("shopHudCinzelName") == null || var2.getProperty("infoHud") == null || var2.getProperty("infoHudResources") == null || var2.getProperty("infoHudWarehouse") == null || var2.getProperty("constructionStyle") == null || var2.getProperty("profileStyle") == null || var2.getProperty("villagerCardStyle") == null || var2.getProperty("constructionSounds") == null || var2.getProperty("questBoardStyle") == null || var2.getProperty("journalStyle") == null || var2.getProperty("questBoardSounds") == null || var2.getProperty("sales") == null || var2.getProperty("salesChance") == null || var2.getProperty("placeTitles") == null || var2.getProperty("placeTitleTowns") == null || var2.getProperty("placeTitleZones") == null || var2.getProperty("placeTitleStructures") == null || var2.getProperty("placeTitleBiomes") == null || var2.getProperty("placeTitleNear") == null || var2.getProperty("dropAetherhavenPictures") == null || var2.getProperty("neighbourAnimate") == null || (int)num(var2, "configVersion", (double)0.0F, (double)0.0F, (double)1000.0F) < 37 || "fence,fences,barrel,barrels,crate,crates,chest,chests,bench,table,chair,stool,bed,shelf,shelves,bookcase,cabinet,counter,wardrobe,throne,rack,cart,anvil,workbench,lamp,lantern,planter,sign,banner,furniture".equals(String.valueOf(var2.getProperty("avoidBlocks")).trim())) {
         var1.save(var0);
      }

      ShopHud.start();
      InfoHud.start();
      ConstructionStyle.start();
      ProfileStyle.start();
      VillagerCardStyle.start();
      JournalStyle.start();
      ManagementStyle.start();
      FestivalScreens.start();
      PlaceTitle.start();
      return var1;
   }

   private void save(Path var1) {
      Properties var2 = new Properties();
      var2.setProperty("configVersion", String.valueOf(37));
      var2.setProperty("pathing", String.valueOf(this.pathing));
      var2.setProperty("avoidWater", String.valueOf(this.avoidWater));
      var2.setProperty("pathCost", String.valueOf(this.pathCost));
      var2.setProperty("centerPenalty", String.valueOf(this.centerPenalty));
      var2.setProperty("bankPenalty", String.valueOf(this.bankPenalty));
      var2.setProperty("obstaclePenalty", String.valueOf(this.obstaclePenalty));
      var2.setProperty("doorCost", String.valueOf(this.doorCost));
      var2.setProperty("slabStepCost", String.valueOf(this.slabStepCost));
      var2.setProperty("fullStepCost", String.valueOf(this.fullStepCost));
      var2.setProperty("maxClimb", String.valueOf(this.maxClimb));
      var2.setProperty("maxDrop", String.valueOf(this.maxDrop));
      var2.setProperty("minTrip", String.valueOf(this.minTrip));
      var2.setProperty("maxNodes", String.valueOf(this.maxNodes));
      var2.setProperty("budgetMs", String.valueOf(this.budgetMs));
      var2.setProperty("calmClimbing", String.valueOf(this.calmClimbing));
      var2.setProperty("maxStepUp", String.valueOf(this.maxStepUp));
      var2.setProperty("walking", String.valueOf(this.walking));
      var2.setProperty("walkSpeedFromPlayers", String.valueOf(this.walkSpeedFromPlayers));
      var2.setProperty("walkSpeed", String.valueOf(this.walkSpeed));
      var2.setProperty("walkSpeedScale", String.valueOf(this.walkSpeedScale));
      var2.setProperty("fallbackFlattest", String.valueOf(this.fallbackFlattest));
      var2.setProperty("freeClimb", String.valueOf(this.freeClimb));
      var2.setProperty("keepOffFurniture", String.valueOf(this.keepOffFurniture));
      var2.setProperty("dropAetherhavenPictures", String.valueOf(this.dropAetherhavenPictures));
      var2.setProperty("neighbourTalk", String.valueOf(this.neighbourTalk));
      var2.setProperty("talkGroup", String.valueOf(this.talkGroup));
      var2.setProperty("talkGroupChats", String.valueOf(this.talkGroupChats));
      var2.setProperty("neighbourPrompt", String.valueOf(this.neighbourPrompt));
      var2.setProperty("tripGuard", String.valueOf(this.tripGuard));
      var2.setProperty("tripDoorFirst", String.valueOf(this.tripDoorFirst));
      var2.setProperty("tripHoldSeconds", String.valueOf(this.tripHoldSeconds));
      var2.setProperty("neighbourHold", String.valueOf(this.neighbourHold));
      var2.setProperty("neighbourAnimate", String.valueOf(this.neighbourAnimate));
      var2.setProperty("neighbourRange", String.valueOf(this.neighbourRange));
      var2.setProperty("neighbourRoles", this.neighbourRoles);
      var2.setProperty("neighbourSkip", this.neighbourSkip);
      var2.setProperty("roadBlocks", this.roadBlocks);
      var2.setProperty("offFurnitureSeconds", String.valueOf(this.offFurnitureSeconds));
      var2.setProperty("guardRoutes", String.valueOf(this.guardRoutes));
      var2.setProperty("ownRoadFactor", String.valueOf(this.ownRoadFactor));
      var2.setProperty("ownOffRoadCost", String.valueOf(this.ownOffRoadCost));
      var2.setProperty("foreignCost", String.valueOf(this.foreignCost));
      var2.setProperty("foreignDoorCost", String.valueOf(this.foreignDoorCost));
      var2.setProperty("ownDoorRadius", String.valueOf(this.ownDoorRadius));
      var2.setProperty("stallRecovery", String.valueOf(this.stallRecovery));
      var2.setProperty("stallSeconds", String.valueOf(this.stallSeconds));
      var2.setProperty("stallRetries", String.valueOf(this.stallRetries));
      var2.setProperty("look", String.valueOf(this.look));
      var2.setProperty("lookRange", String.valueOf(this.lookRange));
      var2.setProperty("lookFov", String.valueOf(this.lookFov));
      var2.setProperty("lookChance", String.valueOf(this.lookChance));
      var2.setProperty("lookHoldMin", String.valueOf(this.lookHoldMin));
      var2.setProperty("lookHoldMax", String.valueOf(this.lookHoldMax));
      var2.setProperty("lookCooldownMin", String.valueOf(this.lookCooldownMin));
      var2.setProperty("lookCooldownMax", String.valueOf(this.lookCooldownMax));
      var2.setProperty("lookForgetSeconds", String.valueOf(this.lookForgetSeconds));
      var2.setProperty("lookRerollSeconds", String.valueOf(this.lookRerollSeconds));
      var2.setProperty("lookMaxPerTarget", String.valueOf(this.lookMaxPerTarget));
      var2.setProperty("lookMaxTurn", String.valueOf(this.lookMaxTurn));
      var2.setProperty("lookMaxPitch", String.valueOf(this.lookMaxPitch));
      var2.setProperty("lookTurnSpeed", String.valueOf(this.lookTurnSpeed));
      var2.setProperty("lookReturnSpeed", String.valueOf(this.lookReturnSpeed));
      var2.setProperty("lookNpcs", String.valueOf(this.lookNpcs));
      var2.setProperty("lookNpcRange", String.valueOf(this.lookNpcRange));
      var2.setProperty("lookNpcChance", String.valueOf(this.lookNpcChance));
      var2.setProperty("lookDebug", String.valueOf(this.lookDebug));
      var2.setProperty("lookTurnBody", String.valueOf(this.lookTurnBody));
      var2.setProperty("lookFocusTailMs", String.valueOf(this.lookFocusTailMs));
      var2.setProperty("lookStayNear", String.valueOf(this.lookStayNear));
      var2.setProperty("lookStayMax", String.valueOf(this.lookStayMax));
      var2.setProperty("lookCloseRange", String.valueOf(this.lookCloseRange));
      var2.setProperty("lookInterests", String.valueOf(this.lookInterests));
      var2.setProperty("interestShopRange", String.valueOf(this.interestShopRange));
      var2.setProperty("interestSaleChance", String.valueOf(this.interestSaleChance));
      var2.setProperty("interestShopChance", String.valueOf(this.interestShopChance));
      var2.setProperty("interestNpcRange", String.valueOf(this.interestNpcRange));
      var2.setProperty("interestNpcChance", String.valueOf(this.interestNpcChance));
      var2.setProperty("interestPropRange", String.valueOf(this.interestPropRange));
      var2.setProperty("interestPropChance", String.valueOf(this.interestPropChance));
      var2.setProperty("interestPropMinutes", String.valueOf(this.interestPropMinutes));
      var2.setProperty("interestForgetSeconds", String.valueOf(this.interestForgetSeconds));
      var2.setProperty("shopFollow", String.valueOf(this.shopFollow));
      var2.setProperty("shopFollowRange", String.valueOf(this.shopFollowRange));
      var2.setProperty("shopFollowKeep", String.valueOf(this.shopFollowKeep));
      var2.setProperty("shopFollowMax", String.valueOf(this.shopFollowMax));
      var2.setProperty("shopWatch", String.valueOf(this.shopWatch));
      var2.setProperty("shopWatchRange", String.valueOf(this.shopWatchRange));
      var2.setProperty("shopLines", String.valueOf(this.shopLines));
      var2.setProperty("shopGreetMinutes", String.valueOf(this.shopGreetMinutes));
      var2.setProperty("shopLookSeconds", String.valueOf(this.shopLookSeconds));
      var2.setProperty("reactions", String.valueOf(this.reactions));
      var2.setProperty("reactRange", String.valueOf(this.reactRange));
      var2.setProperty("reactChance", String.valueOf(this.reactChance));
      var2.setProperty("reactPlayerSeconds", String.valueOf(this.reactPlayerSeconds));
      var2.setProperty("reactVillagerSeconds", String.valueOf(this.reactVillagerSeconds));
      var2.setProperty("reactToolWords", String.valueOf(this.reactToolWords));
      var2.setProperty("reactMineWords", String.valueOf(this.reactMineWords));
      var2.setProperty("reactChopWords", String.valueOf(this.reactChopWords));
      var2.setProperty("reactDigWords", String.valueOf(this.reactDigWords));
      var2.setProperty("reactFarmWords", String.valueOf(this.reactFarmWords));
      var2.setProperty("shopAds", String.valueOf(this.shopAds));
      var2.setProperty("shopAdRange", String.valueOf(this.shopAdRange));
      var2.setProperty("shopAdSeconds", String.valueOf(this.shopAdSeconds));
      var2.setProperty("propInspectChance", String.valueOf(this.propInspectChance));
      var2.setProperty("neighbourBubbles", String.valueOf(this.neighbourBubbles));
      var2.setProperty("bubbleNames", String.valueOf(this.bubbleNames));
      var2.setProperty("heartFriend", String.valueOf(this.heartFriend));
      var2.setProperty("heartClose", String.valueOf(this.heartClose));
      var2.setProperty("npcFootsteps", String.valueOf(this.npcFootsteps));
      var2.setProperty("npcFootstepsNeighbours", String.valueOf(this.npcFootstepsNeighbours));
      var2.setProperty("npcStride", String.valueOf(this.npcStride));
      var2.setProperty("npcStepVolume", String.valueOf(this.npcStepVolume));
      var2.setProperty("npcSoundRange", String.valueOf(this.npcSoundRange));
      var2.setProperty("idleSounds", String.valueOf(this.idleSounds));
      var2.setProperty("idleLamp", String.valueOf(this.idleLamp));
      var2.setProperty("idleDoor", String.valueOf(this.idleDoor));
      var2.setProperty("idleYawnChance", String.valueOf(this.idleYawnChance));
      var2.setProperty("rainShelter", String.valueOf(this.rainShelter));
      var2.setProperty("alarmOnSight", String.valueOf(this.alarmOnSight));
      var2.setProperty("waveSmile", String.valueOf(this.waveSmile));
      var2.setProperty("offRoadCost", String.valueOf(this.offRoadCost));
      var2.setProperty("grassCost", String.valueOf(this.grassCost));
      var2.setProperty("builtCost", String.valueOf(this.builtCost));
      var2.setProperty("turnCost", String.valueOf(this.turnCost));
      var2.setProperty("routeCacheMinutes", String.valueOf(this.routeCacheMinutes));
      var2.setProperty("searchStartsPerTick", String.valueOf(this.searchStartsPerTick));
      var2.setProperty("smoothTurn", String.valueOf(this.smoothTurn));
      var2.setProperty("walkTurnSpeed", String.valueOf(this.walkTurnSpeed));
      var2.setProperty("noTeleport", String.valueOf(this.noTeleport));
      var2.setProperty("alarmSightRange", String.valueOf(this.alarmSightRange));
      var2.setProperty("rainShelterRange", String.valueOf(this.rainShelterRange));
      var2.setProperty("rainShelterChance", String.valueOf(this.rainShelterChance));
      var2.setProperty("rainShelterMinutes", String.valueOf(this.rainShelterMinutes));
      var2.setProperty("neighbourHelloRange", String.valueOf(this.neighbourHelloRange));
      var2.setProperty("neighbourHelloChance", String.valueOf(this.neighbourHelloChance));
      var2.setProperty("neighbourHelloSeconds", String.valueOf(this.neighbourHelloSeconds));
      var2.setProperty("neighbourThinkSeconds", String.valueOf(this.neighbourThinkSeconds));
      var2.setProperty("lookNeighbours", String.valueOf(this.lookNeighbours));
      var2.setProperty("lookNeighbourChance", String.valueOf(this.lookNeighbourChance));
      var2.setProperty("worldIdles", String.valueOf(this.worldIdles));
      var2.setProperty("idleRange", String.valueOf(this.idleRange));
      var2.setProperty("idleChance", String.valueOf(this.idleChance));
      var2.setProperty("idleCheckSeconds", String.valueOf(this.idleCheckSeconds));
      var2.setProperty("idleMinSeconds", String.valueOf(this.idleMinSeconds));
      var2.setProperty("idleMaxSeconds", String.valueOf(this.idleMaxSeconds));
      var2.setProperty("seatIdleSeconds", String.valueOf(this.seatIdleSeconds));
      var2.setProperty("idleCraft", String.valueOf(this.idleCraft));
      var2.setProperty("idleMix", String.valueOf(this.idleMix));
      var2.setProperty("idleInspect", String.valueOf(this.idleInspect));
      var2.setProperty("idleRead", String.valueOf(this.idleRead));
      var2.setProperty("idleTend", String.valueOf(this.idleTend));
      var2.setProperty("eyes", String.valueOf(this.eyes));
      var2.setProperty("dialogueCam", String.valueOf(this.dialogueCam));
      var2.setProperty("dialogueCamDistance", String.valueOf(this.dialogueCamDistance));
      var2.setProperty("dialogueCamAngle", String.valueOf(this.dialogueCamAngle));
      var2.setProperty("dialogueCamPitch", String.valueOf(this.dialogueCamPitch));
      var2.setProperty("dialogueCamHeight", String.valueOf(this.dialogueCamHeight));
      var2.setProperty("dialogueCamRange", String.valueOf(this.dialogueCamRange));
      var2.setProperty("dialogueCamLerp", String.valueOf(this.dialogueCamLerp));
      var2.setProperty("dialogueCamOutMs", String.valueOf(this.dialogueCamOutMs));
      var2.setProperty("dialogueAnim", String.valueOf(this.dialogueAnim));
      var2.setProperty("dialogueBarMs", String.valueOf(this.dialogueBarMs));
      var2.setProperty("dialogueTextSpeed", String.valueOf(this.dialogueTextSpeed));
      var2.setProperty("dialogueLineHeight", String.valueOf(this.dialogueLineHeight));
      var2.setProperty("dialogueCharsPerLine", String.valueOf(this.dialogueCharsPerLine));
      var2.setProperty("dialogueChoiceFadeMs", String.valueOf(this.dialogueChoiceFadeMs));
      var2.setProperty("dialogueCamView", this.dialogueCamView);
      var2.setProperty("dialogueCamOutMode", this.dialogueCamOutMode);
      var2.setProperty("dialogueCamInheritMs", String.valueOf(this.dialogueCamInheritMs));
      var2.setProperty("dialogueCamVeil", String.valueOf(this.dialogueCamVeil));
      var2.setProperty("dialogueCamMatch", this.dialogueCamMatch);
      var2.setProperty("dialogueCamMode", this.dialogueCamMode);
      var2.setProperty("dialogueZoom", this.dialogueZoom);
      var2.setProperty("dialogueControls", this.dialogueControls);
      var2.setProperty("dialogueFaceNpc", String.valueOf(this.dialogueFaceNpc));
      var2.setProperty("dialogueFaceMs", String.valueOf(this.dialogueFaceMs));
      var2.setProperty("dialogueLockLook", String.valueOf(this.dialogueLockLook));
      var2.setProperty("dialogueZoomFirstPerson", String.valueOf(this.dialogueZoomFirstPerson));
      var2.setProperty("dialogueWheelZoomBackground", String.valueOf(this.dialogueWheelZoomBackground));
      var2.setProperty("dialogueLetters", String.valueOf(this.dialogueLetters));
      var2.setProperty("dialogueLetterMs", String.valueOf(this.dialogueLetterMs));
      var2.setProperty("dialogueKeywords", String.valueOf(this.dialogueKeywords));
      var2.setProperty("dialogueHeartPop", String.valueOf(this.dialogueHeartPop));
      var2.setProperty("dialogueHeadLook", String.valueOf(this.dialogueHeadLook));
      var2.setProperty("dialogueEmotes", String.valueOf(this.dialogueEmotes));
      var2.setProperty("dialogueEmoteSide", this.dialogueEmoteSide);
      var2.setProperty("dialogueSighTurn", String.valueOf(this.dialogueSighTurn));
      var2.setProperty("dialogueNameFont", this.dialogueNameFont);
      var2.setProperty("dialogueSparkle", String.valueOf(this.dialogueSparkle));
      var2.setProperty("dialogueFarewell", String.valueOf(this.dialogueFarewell));
      var2.setProperty("dialogueFarewellFriendsOnly", String.valueOf(this.dialogueFarewellFriendsOnly));
      var2.setProperty("dialogueFarewellOnClose", String.valueOf(this.dialogueFarewellOnClose));
      var2.setProperty("dialogueThinkGlance", String.valueOf(this.dialogueThinkGlance));
      var2.setProperty("dialogueEmoteDelay", String.valueOf(this.dialogueEmoteDelay));
      var2.setProperty("dialogueEmoteVariety", String.valueOf(this.dialogueEmoteVariety));
      var2.setProperty("walkVariety", String.valueOf(this.walkVariety));
      var2.setProperty("walkArrivalEase", String.valueOf(this.walkArrivalEase));
      var2.setProperty("lookNpcWaveChance", String.valueOf(this.lookNpcWaveChance));
      var2.setProperty("waveFacing", String.valueOf(this.waveFacing));
      var2.setProperty("lookNpcChatChance", String.valueOf(this.lookNpcChatChance));
      var2.setProperty("ambienceReact", String.valueOf(this.ambienceReact));
      var2.setProperty("heldItemReact", String.valueOf(this.heldItemReact));
      var2.setProperty("kweebecVoice", String.valueOf(this.kweebecVoice));
      var2.setProperty("kweebecVoiceAmbient", String.valueOf(this.kweebecVoiceAmbient));
      var2.setProperty("kweebecVoiceMinSeconds", String.valueOf(this.kweebecVoiceMinSeconds));
      var2.setProperty("kweebecVoiceMaxSeconds", String.valueOf(this.kweebecVoiceMaxSeconds));
      var2.setProperty("kweebecVoiceRange", String.valueOf(this.kweebecVoiceRange));
      var2.setProperty("kweebecVoiceRoles", this.kweebecVoiceRoles);
      var2.setProperty("kweebecVoiceGuards", this.kweebecVoiceGuards);
      var2.setProperty("kweebecVoiceYoung", this.kweebecVoiceYoung);
      var2.setProperty("bubbles", String.valueOf(this.bubbles));
      var2.setProperty("bubbleChat", String.valueOf(this.bubbleChat));
      var2.setProperty("bubbleSelf", String.valueOf(this.bubbleSelf));
      var2.setProperty("bubbleSound", String.valueOf(this.bubbleSound));
      var2.setProperty("bubbleThoughts", String.valueOf(this.bubbleThoughts));
      var2.setProperty("bubbleThoughtMinSeconds", String.valueOf(this.bubbleThoughtMinSeconds));
      var2.setProperty("bubbleThoughtMaxSeconds", String.valueOf(this.bubbleThoughtMaxSeconds));
      var2.setProperty("bubbleThoughtRange", String.valueOf(this.bubbleThoughtRange));
      var2.setProperty("bubbleTextY", String.valueOf(this.bubbleTextY));
      var2.setProperty("bubbleArtY", String.valueOf(this.bubbleArtY));
      var2.setProperty("bubbleSoundEvent", this.bubbleSoundEvent);
      var2.setProperty("bubbleWalkBy", String.valueOf(this.bubbleWalkBy));
      var2.setProperty("bubbleWalkByRange", String.valueOf(this.bubbleWalkByRange));
      var2.setProperty("bubbleWalkByCooldownSeconds", String.valueOf(this.bubbleWalkByCooldownSeconds));
      var2.setProperty("bubblePlayerGapSeconds", String.valueOf(this.bubblePlayerGapSeconds));
      var2.setProperty("bubbleMaxNear", String.valueOf(this.bubbleMaxNear));
      var2.setProperty("bubbleCrowdRadius", String.valueOf(this.bubbleCrowdRadius));
      var2.setProperty("bubbleLineRange", String.valueOf(this.bubbleLineRange));
      var2.setProperty("bubbleChatRange", String.valueOf(this.bubbleChatRange));
      var2.setProperty("bubbleLetterMs", String.valueOf(this.bubbleLetterMs));
      var2.setProperty("bubbleArt", String.valueOf(this.bubbleArt));
      var2.setProperty("bubbleDotsY", String.valueOf(this.bubbleDotsY));
      var2.setProperty("bubbleLook", this.bubbleLook);
      var2.setProperty("bubbleMount", String.valueOf(this.bubbleMount));
      var2.setProperty("bubbleRide", String.valueOf(this.bubbleRide));
      var2.setProperty("bubbleFollow", this.bubbleFollow);
      var2.setProperty("bubbleSelfRide", String.valueOf(this.bubbleSelfRide));
      var2.setProperty("bubbleBandOn", this.bubbleBandOn);
      var2.setProperty("bubbleGap", String.valueOf(this.bubbleGap));
      var2.setProperty("bubbleBandShift", String.valueOf(this.bubbleBandShift));
      var2.setProperty("bubbleVeil", String.valueOf(this.bubbleVeil));
      var2.setProperty("bubbleNpcChat", String.valueOf(this.bubbleNpcChat));
      var2.setProperty("bubbleThoughtDots", String.valueOf(this.bubbleThoughtDots));
      var2.setProperty("bubbleVeilToward", String.valueOf(this.bubbleVeilToward));
      var2.setProperty("bubbleTwoLineSay", String.valueOf(this.bubbleTwoLineSay));
      var2.setProperty("bubbleTwoLineThought", String.valueOf(this.bubbleTwoLineThought));
      var2.setProperty("bubbleAnchor", this.bubbleAnchor);
      var2.setProperty("immersiveNpcs", String.valueOf(this.immersiveNpcs));
      var2.setProperty("diamondHud", String.valueOf(this.diamondHud));
      var2.setProperty("alarm", String.valueOf(this.alarm));
      var2.setProperty("alarmForVillagers", String.valueOf(this.alarmForVillagers));
      var2.setProperty("alarmForPlayer", String.valueOf(this.alarmForPlayer));
      var2.setProperty("alarmRange", String.valueOf(this.alarmRange));
      var2.setProperty("alarmHideSeconds", String.valueOf(this.alarmHideSeconds));
      var2.setProperty("alarmRunSeconds", String.valueOf(this.alarmRunSeconds));
      var2.setProperty("alarmShelterRadius", String.valueOf(this.alarmShelterRadius));
      var2.setProperty("alarmSkipRoles", this.alarmSkipRoles);
      var2.setProperty("shopHud", String.valueOf(this.shopHud));
      var2.setProperty("shopSounds", String.valueOf(this.shopSounds));
      var2.setProperty("shopHudBottom", String.valueOf(this.shopHudBottom));
      var2.setProperty("shopHudCinzelName", String.valueOf(this.shopHudCinzelName));
      var2.setProperty("infoHud", String.valueOf(this.infoHud));
      var2.setProperty("infoHudResources", String.valueOf(this.infoHudResources));
      var2.setProperty("infoHudWarehouse", String.valueOf(this.infoHudWarehouse));
      var2.setProperty("constructionStyle", String.valueOf(this.constructionStyle));
      var2.setProperty("profileStyle", String.valueOf(this.profileStyle));
      var2.setProperty("villagerCardStyle", String.valueOf(this.villagerCardStyle));
      var2.setProperty("constructionSounds", String.valueOf(this.constructionSounds));
      var2.setProperty("questBoardStyle", String.valueOf(this.questBoardStyle));
      var2.setProperty("journalStyle", String.valueOf(this.journalStyle));
      var2.setProperty("questBoardSounds", String.valueOf(this.questBoardSounds));
      var2.setProperty("sales", String.valueOf(this.sales));
      var2.setProperty("salesChance", String.valueOf(this.salesChance));
      var2.setProperty("placeTitles", String.valueOf(this.placeTitles));
      var2.setProperty("placeTitleTowns", String.valueOf(this.placeTitleTowns));
      var2.setProperty("placeTitleZones", String.valueOf(this.placeTitleZones));
      var2.setProperty("placeTitleStructures", String.valueOf(this.placeTitleStructures));
      var2.setProperty("placeTitleBiomes", String.valueOf(this.placeTitleBiomes));
      var2.setProperty("placeTitleNear", String.valueOf(this.placeTitleNear));
      var2.setProperty("dialogueFarewellMinRep", String.valueOf(this.dialogueFarewellMinRep));
      var2.setProperty("dialogueFarewellTownsfolk", String.valueOf(this.dialogueFarewellTownsfolk));
      var2.setProperty("dialogueMoods", String.valueOf(this.dialogueMoods));
      var2.setProperty("dialogueMeetCard", String.valueOf(this.dialogueMeetCard));
      var2.setProperty("dialogueGiftBanner", String.valueOf(this.dialogueGiftBanner));
      var2.setProperty("dialogueSounds", String.valueOf(this.dialogueSounds));
      var2.setProperty("dialogueWholeWords", String.valueOf(this.dialogueWholeWords));
      var2.setProperty("dialoguePageLines", String.valueOf(this.dialoguePageLines));
      var2.setProperty("dialogueWrapWidth", String.valueOf(this.dialogueWrapWidth));
      var2.setProperty("dialogueCamInMs", String.valueOf(this.dialogueCamInMs));
      var2.setProperty("dialogueCamStepMs", String.valueOf(this.dialogueCamStepMs));
      var2.setProperty("dialogueCamRestoreLook", String.valueOf(this.dialogueCamRestoreLook));
      var2.setProperty("eyeHeadShare", String.valueOf(this.eyeHeadShare));
      var2.setProperty("lookWhenBusy", String.valueOf(this.lookWhenBusy));
      var2.setProperty("lookBusyFactor", String.valueOf(this.lookBusyFactor));
      var2.setProperty("lookTest", String.valueOf(this.lookTest));
      var2.setProperty("wave", String.valueOf(this.wave));
      var2.setProperty("waveMinReputation", String.valueOf(this.waveMinReputation));
      var2.setProperty("waveRange", String.valueOf(this.waveRange));
      var2.setProperty("avoidBlocks", this.avoidBlocks);
      var2.setProperty("avoidCategories", this.avoidCategories);
      var2.setProperty("debug", String.valueOf(this.debug));

      try {
         if (var1.getParent() != null) {
            Files.createDirectories(var1.getParent());
         }

         OutputStream var3 = Files.newOutputStream(var1);

         try {
            var2.store(var3, "Aetherfolk. pathCost: cost of a step on a drawn town path (1 = no preference). bankPenalty: extra cost next to water. centerPenalty: how much less the edge of a path is liked than its middle. obstaclePenalty: extra cost of walking right beside a wall or object. doorCost: extra cost of passing through a door. calmClimbing / maxStepUp: villagers step up instead of hopping, and climb at most maxStepUp on a planned step. fallbackFlattest: when no complete route exists, retry with the biggest step the game allows, then head for the flattest open ground nearest the target. roadBlocks: block ids that count as road even when no path was drawn (paved squares, cobbled lanes). keepOffFurniture: next to anything low enough to step onto (benches, crates, barrels, fences...) a villager cannot step up at all, and one found standing on top of such a thing is put back on the ground after offFurnitureSeconds. freeClimb: the highest step a villager takes when not on a planned climb (0.55 = half a block: they never walk up onto crates, barrels or fences; raise it to 1.3 to let them climb anything). slabStepCost / fullStepCost: extra cost of half-block / full-block steps. maxClimb: highest step up (1 = one block). walking: villagers use the walk animation at walking pace. walkSpeedFromPlayers: take the pace from the players' movement settings (what FlowMovement sets). walkSpeed: pace in blocks per second when it cannot be read. walkSpeedScale: multiplier on the pace. avoidBlocks: villagers never stand on or walk through these (whole words of a block name, comma separated; doors and gates are never avoided). avoidCategories: same for whole item categories. guardRoutes: guards on patrol get planned routes too. ownRoadFactor / ownOffRoadCost: inside the building or yard the villager is heading to, how much it prefers the road and how much it dislikes leaving it. foreignCost / foreignDoorCost: extra cost of cutting through a building or yard (or its door) the villager is not heading to; roads are exempt. ownDoorRadius: doors this close to the target count as its own. stallRecovery / stallSeconds / stallRetries: a villager that stops getting anywhere replans around what is in front of it, preferring flatter ground. wave: villagers wave at players as they walk by, once per game day. waveMinReputation: reputation needed (0-100, 10 per heart, so 30 = three hearts). waveRange: how close, in blocks. look: villagers glance at players who come close, and now and then at each other, like people do (a short turn of the head, then back). lookRange: how close a player must be to be noticed. lookChance: chance a villager reacts to a player coming into range (rolled once per visit; each villager is also more or less curious). lookHoldMin / lookHoldMax: how long a glance lasts (seconds). lookCooldownMin / lookCooldownMax: rest between two looks of the same villager. lookForgetSeconds: a player already looked at is mostly ignored by that villager for this long. lookRerollSeconds: a player who stays near gets another small chance of a glance after this long. lookMaxPerTarget: at most this many villagers look at one player at once. lookMaxTurn / lookMaxPitch: furthest the head turns sideways / up and down (degrees). lookTurnSpeed / lookReturnSpeed: head speed (degrees per second). lookFov: field of view in degrees (anything within 2 blocks is always noticed). lookNpcs / lookNpcRange / lookNpcChance: villagers passing close glance at each other. lookWhenBusy / lookBusyFactor: villagers at work glance too, at this fraction of the usual chance. lookTurnBody: a villager speaking, waving or reacting to you turns its body to you when you stand past how far its head turns (only when standing still). lookFocusTailMs: how long they keep looking after that line, wave or reaction ends. lookStayNear / lookStayMax: a casual glance carries on while you stay within lookStayNear blocks, up to lookStayMax seconds. lookCloseRange: a player this close to an idle or seated villager has their attention while they stay. lookInterests: villagers also glance at shop items within interestShopRange (a sale with interestSaleChance, a plain shelf with interestShopChance), the game's own NPCs and animals within interestNpcRange (interestNpcChance), and blocks a player placed in the last interestPropMinutes within interestPropRange (interestPropChance); each thing once, then not again for interestForgetSeconds. shopLines: shopkeepers greet you when you come in (once every shopGreetMinutes) and say something when you look at one of their items for shopLookSeconds (a sale gets a sale line). reactions: villagers within reactRange who see you react to a weapon or building tool taken out (reactToolWords = words in the item name that make it a building tool), to something you craft and to an emote of yours (reactChance, at most once per player every reactPlayerSeconds and per villager every reactVillagerSeconds; more in shops, less at work, calm at night). reactMineWords / reactChopWords / reactDigWords / reactFarmWords: item-name words for picks, axes, shovels and farming tools, each with their own lines. shopAds: shopkeepers call out to players walking by outside their shop (within shopAdRange, at most every shopAdSeconds each). propInspectChance: the chance a villager with nothing to do walks over to look at something placed in the last few minutes. heartFriend / heartClose: the reputation (0-100) from which a villager talks to you as a friend (your name, friendly lines) and as a close friend (teasing, caring, news). npcFootsteps: villagers (npcFootstepsNeighbours: and the game's friendly NPCs) make the footstep sound of the block they walk on every npcStride blocks (npcStepVolume, heard within npcSoundRange). idleSounds: the idles make the sound of the work. idleLamp / idleDoor: at dusk villagers tend lanterns, in the morning they sweep by doors; idleYawnChance: a yawn late in the evening, a stretch in the morning. waveSmile: villagers smile while they wave. alarmOnSight: villagers who see a hostile creature within alarmSightRange blocks get the same fright as when someone is hit (they run for a building). rainShelter: in the rain villagers with nothing to do go to a place indoors under a roof within rainShelterRange (rainShelterChance, then left alone for rainShelterMinutes). bubbleNames: villagers who know you use your name now and then (\"Hi Vann!\"). neighbourBubbles: the game's friendly NPCs say hello (within neighbourHelloRange, neighbourHelloChance, at most every neighbourHelloSeconds each) and think out loud about every neighbourThinkSeconds when a player is near. shopWatch / shopWatchRange: in a shop, its clerk, the villagers who live there and those who sell from its spots look at you the whole time while you are inside the plot or within shopWatchRange blocks. shopFollow: a shop clerk at work keeps about shopFollowKeep blocks from a player within shopFollowRange of their spot, stepping along their own side of the counter (at most shopFollowMax blocks from the spot, never through anything), looks at them the whole time and goes back when they leave. lookNeighbours / lookNeighbourChance: the game's own friendly NPCs glance at players and look at one who comes close (head only). worldIdles: a villager with nothing to do now and then walks (within idleRange blocks) to a block it can use and uses it for idleMinSeconds to idleMaxSeconds: words in idleCraft (Craft), idleMix (Mix), idleInspect (Inspect), idleRead (Read) and idleTend (Tend) are matched against block names (a word ending in _ must start the name); idleChance is the chance each idleCheckSeconds; seated villagers read, ponder or fidget about every seatIdleSeconds. Lines, waves and reactions aimed at you always get a look, whatever the rest and the limits above. lookTest=true: every villager in range looks at the nearest player at once and keeps looking, to check head turning works at all (turn it off again afterwards). lookDebug: log every glance and, once a minute, what the head-look is doing. eyes: the eyes also follow the target (glance first, then the head follows; humans only). eyeHeadShare: how much of the turn the head makes (the eyes make the rest; 1 = eyes never move). dialogueCam: while talking to a villager the camera glides in on their face (Oblivion style) and goes back afterwards. dialogueCamDistance: how far from the face. dialogueCamAngle: how far to the side the view is turned (degrees, negative = the other side, 0 = straight on). dialogueCamPitch: tilt of the view. dialogueCamHeight: where the camera aims relative to the eyes (negative puts the face higher on the screen, above the dialogue box). dialogueCamRange: only zoom when the villager is this close. dialogueCamLerp: how fast the camera glides in. dialogueCamOutMs: how long the quick zoom out takes when the conversation ends (milliseconds, 0 = none). The zoom out ends exactly where your own camera is (it reads the camera from your character, so SpecialCam or any other camera mod that changes it is followed, and a camera another mod has switched on is put back). dialogueCamInheritMs: the cutscene zoom out ends with a keyframe that takes no position of its own, meant to glide on to your live camera (milliseconds, 0 = off). dialogueCamOutMode: how the zoom out is done: lerp (the live camera rises over your character and glides to your camera; with SpecialCam 0.16.5 it glides into SpecialCam's own camera, no cut) or cutscene (the game's cutscene camera, which has a short wait at the start and a cut at the end); /af cam lerp or /af cam sequence sets it for one player. dialogueCamVeil (off by default since 0.11.0): the screen fades to black for a moment around the very end of the zoom out, where the game switches to your own camera (that switch is an instant cut the server cannot smooth, so it is hidden, the way the game's own cinematic teleport does it); false = no fade. The conversation screen (the diamond HUD, on by default; /af hud off gives Aetherhaven's own): black bars, a name tag in the villager's colour, a friendship heart left of the name that goes black, purple, green, blue, red and fills up, highlighted choices with an arrow and framed item previews. dialogueControls: always mouse since 0.41.0 (the wheel overlay was removed). dialogueFaceNpc: your view turns onto the villager when the conversation starts, so the zoom lands on them (dialogueFaceMs = how long the turn takes). dialogueLockLook: the mouse does not turn the camera while you talk (needs dialogueCamMode = zoom). dialogueLetters / dialogueLetterMs: in the cinematic look the line appears letter by letter (milliseconds per letter, with pauses at commas and full stops). dialogueKeywords: item names in gold, places in blue, people in pink. dialogueHeartPop: the heart badge bounces and +3 floats up when friendship rises, and gifts get a reaction (two hearts, heart, dots or a storm cloud). dialogueHeadLook: while you talk, the villager keeps their head turned to you. dialogueEmotes: little animated emotes by the villager's head (gloom, surprise, angry, a sigh puff, a heart for a liked gift, a star when excited); dialogueEmoteSide = right or left (as seen by you). dialogueSighTurn: degrees added to the direction the sigh puff drifts (it should float away from the mouth; 180 reverses it if it drifts the wrong way). dialogueNameFont: cinzel (the name in the Cinzel font, beige with a dark outline, built from letter pictures) or game (the game's own font, as before 0.18.11). dialogueSparkle: at full friendship the stars around the badge twinkle. dialogueFarewell / dialogueFarewellMinRep / dialogueFarewellTownsfolk: choosing goodbye makes the villager wave and say a short goodbye, when your friendship with them is at least dialogueFarewellMinRep (0-100) or, with dialogueFarewellTownsfolk, when they live in your town. placeTitles / placeTitleTowns / placeTitleZones / placeTitleStructures / placeTitleBiomes / placeTitleNear: a quiet title (the game's own fade) with the town's name when you walk or teleport into its territory and come within placeTitleNear blocks of a plot, and with the zone's name when you walk into a zone you have been in before; never at login, and not again until you have left the town (or been in another zone). placeTitleStructures (needs Rumors from the Aether 0.8.0 or later): the name of the structure you walk into when you are outside a town, as the server has named it. placeTitleBiomes: no longer used, biome names are not shown (only regions are named). Only the most important name is shown at a time: town, then structure, then region (zone); inside a town only the town is named, inside a structure only the structure. constructionSounds: a sound when you click Build on the construction screen. questBoardStyle: the quest board as pinned notices (a brass diamond stud on each, a coloured band per kind of quest, the rank diamond with its ladder and a segmented XP bar, a tear-off reward under a perforation line, and a dotted gap with a dark Abandon button where the reward was once you take a quest; Aetherhaven's own board code keeps running); false = Aetherhaven's own blue board. questBoardSounds: a paper and chime sound when you take a quest. sales / salesChance: every morning salesChance percent of the villagers' shops mark their item down by 1 to 50 percent, 15 the common one and 50 rare; the buy window and tooltips show the sale price, and Rumors from the Aether 0.9.3 puts it on the notice board. sales=false: no sales. infoHud / infoHudWarehouse: also count what is in the town warehouse (the town storerooms) in the wood / stone / soil row at a plot sign. infoHudResources: Aetherhaven's top-right info panel in our style (0.20.0: season diamond, Cinzel clock and date, a sun / sunrise / moon for the time of day; the coins always show unless the gold is hidden in the journal settings; looking at a plot sign shows how much wood, stone and soil you could deposit; infoHud=false goes back to Aetherhaven's own panel). shopHud / shopSounds / shopHudBottom: the item tooltip when you look at a shop item (centred under the interact prompt; shopHudBottom = its distance from the bottom edge of the screen in UI units, raise it to move it up; shopHudCinzelName: true draws the item name in the Cinzel letters, false (default since 0.19.9) uses the game's own font, which is lighter for the game to draw) and the sounds in the buy window. dialogueMoods: the villager's voice clip fits the moment (a loved gift gets a gasp, a liked one a laugh, a disliked one a sigh). dialogueMeetCard: the first time you talk to someone, their name and job appear as a title card. dialogueGiftBanner: after giving a gift, a banner shows what you gave. dialogueSounds: sounds when a conversation opens and closes, when you point at or pick a choice, when the scroll wheel moves the highlight, when a gift is given or received, when friendship rises (Heart gain), and the emote sounds (heard by everyone near the villager). dialogueWrapWidth: the conversation text gets its own line breaks at this width (UI units; the text column is the same width on every screen and anything wider than it is treated as 588), so a long word typed letter by letter never starts on one line and jumps to the next; 0 = let the game wrap (the jump comes back). dialogueWholeWords: show each word whole instead of letter by letter (off since 0.18.10). dialoguePageLines: a long line in the conversation screen is shown a page at a time, at most this many lines per page, each page ending on a whole sentence (a sentence longer than a page is cut at a comma or between words), with a Continue button; the choices appear on the last page (0 = show the whole line at once). dialogueCamMode: zoom (default since 0.13.0: the game's own zoom, like a scope, eases your own camera in on what you are looking at with the background blurred, and eases back out when the talk ends; the server never touches the camera, so it always ends exactly on your normal camera; dialogueZoom = Soft, Normal or Close; /af cam test tries it for 3 seconds), native (0.12.0: your own camera slides forward along your view to the villager's face and back, the game never switches cameras so nothing can snap; with SpecialCam installed this needs AetherWalkSpecialCamLink.jar) or custom (the older separate conversation camera, side angle, uses dialogueCamDistance/Angle/Pitch/Lerp/OutMode/Match). dialogueCamInMs / dialogueCamOutMs: how long the native zoom in / out takes. dialogueCamStepMs: how often the native zoom moves the camera (each move resends your character, so not too small). In native mode dialogueCamDistance is how far from the face the camera stops and dialogueCamHeight where on the face it aims. dialogueCamMatch: A, B, C or D, which of four ways of rebuilding your own camera matches it exactly (stand still and run /af cam calibrate to see them; /af cam match B to pick one). The zoom in starts from that copy and the zoom out ends on it, so nothing jumps when the game takes the camera back. dialogueCamRestoreLook: after a conversation your look direction (crosshair) is put back to where it was when you started talking. dialogueCamView: auto/first/third, the view the zoom out returns to when you have not told the game with /af cam first or /af cam third (the server cannot see your view). dialogueAnim: the bars slide in, then the text is wiped on from the left, then the choices fade in. dialogueBarMs: slide time. dialogueTextSpeed: text uncover speed (higher = quicker; the text appears one line at a time). dialogueLineHeight / dialogueCharsPerLine: estimates of one text line's height and how many characters fit on a line, so the wipe knows how many lines there are (raise dialogueLineHeight if the bottom of a line is cut off, lower it if the next line shows early). dialogueChoiceFadeMs: choice fade time. dropAetherhavenPictures: the game keeps every mod's UI pictures in one shared texture atlas on the player's PC; when it is full the game shows red X boxes (its own sliders too) and the log says 'Texture atlas rejected image'. Aetherhaven ships about 4 million pixels of illustrations (the Guide book pictures and the building-style previews); true (default since 0.30.0) swaps them for invisible 1-pixel pictures when the server starts, so the Guide and the style previews show empty space but everything else has room; false keeps them. Needs a server restart. talkGroup: when a villager has more than talkGroupChats (default 2) plain conversation choices showing (questions, small talk, \"Have you heard any rumors?\"), they move behind a first choice \"Let's talk\", with a Back choice; menus, shops, gifts, quests and goodbye stay on the main list. Needs a restart. neighbourTalk: the game's own friendly NPCs (Kweebecs, Vulpins, shopkeepers...) get the Aetherhaven talk window when you press Use, with a short greeting that changes with day, night and rain, and a \"Show me what you have\" choice when they have a shop of their own (it opens that shop). neighbourRoles: which NPCs, a comma separated list of words that must appear in the NPC's role name (lower case); any NPC that already opens a shop is included whatever its name. neighbourSkip: words that exclude a role (Aetherhaven's own villagers and the game's aggressive creatures are always excluded). neighbourPrompt: NPCs the game never lets you talk to are tagged as usable once, when they first appear (neighbourRange is no longer used). tripGuard: a villager who cannot get anywhere is kept from being teleported for tripHoldSeconds while the mod re-plans, then the trip is dropped so they pick another place. dialogueThinkGlance: on a question, a sigh or a trailing line the villager glances aside for a moment as if thinking. dialogueEmoteDelay: the emote of a line shows a moment into the sentence, not on its first letter (gifts and quest news at once). dialogueEmoteVariety: the same mood is not puffed twice within 9 seconds. walkVariety: each villager has a slightly different walking pace (elders a little slower). walkArrivalEase: a villager slows down for the last blocks before the place they walk to. lookNpcWaveChance: when a villager glances at another villager, the chance they nod or wave. waveFacing: a villager only waves at a player they are facing (not behind them). ambienceReact: villagers near a player react to the weather turning (a start of rain, the sun coming back) and the time of day (yawning as night falls, stretching at dawn); heldItemReact: a villager who sees a gift they love or like in your hand perks up (a heart) before you say a word. kweebecVoice: the game's own Kweebec NPCs speak in the Kweebec voice pack (young, guard and elder/adult, 28 clips each) in conversations: a question gets a question sound, a sigh a sigh, a happy line a laugh, and so on, and they gasp or groan when hurt. kweebecVoiceAmbient: when a player is near they also make everyday sounds now and then (idle, work, thinking, a rumbling stomach, a sigh, yawns at night), one every kweebecVoiceMinSeconds to kweebecVoiceMaxSeconds, heard within kweebecVoiceRange blocks. kweebecVoiceRoles: role names with these words get a Kweebec voice; kweebecVoiceGuards / kweebecVoiceYoung: role names with these words get the guard / young voice (any other Kweebec gets the elder/adult voice); the log says which voice every role got (\"kweebec voice: role X -> Y\"). lookNpcChatChance: when a villager glances at another close by, the chance the two stop for a chat of 6 to 11 seconds (they face each other and take turns with gestures and little emotes, then wave goodbye); 0 = off. immersiveNpcs: the master switch for everything that makes the NPCs lively (walking and route planning, glances, waves, talk gestures and emotes, neighbour talk, chats, reactions, running and hiding); false = the game's own NPCs. A server setting, not a player's: edit it here (needs a restart) or let an operator switch it live with /af npcs on|off. diamondHud: the default for players who have not chosen with /af hud on|off: our conversation screen, info panel, shop tooltip and buy window, quest board, construction and town management screens and place titles; off = Aetherhaven's own. alarm: when a villager, or you, are hurt by a creature within alarmRange blocks (alarmForVillagers / alarmForPlayer choose which), the townspeople who see it get a fright, run (faster) to the nearest building, stand still inside for alarmHideSeconds after the last damage nearby, then carry on. alarmRunSeconds: longest run before they hide where they stand; alarmShelterRadius: how far they look for a building; alarmSkipRoles: role names containing these words do not hide (guards stay). Fall, fire and drowning do not count. tripDoorFirst: when no route to a building is found, plan to its nearest door first. neighbourHold: an NPC stands still while you talk to it (and for a moment after) instead of walking away mid-sentence. neighbourAnimate: NPCs whose model Aetherhaven has a face rig for (Ferans, Kweebec Rootlings, goblins, trorks...) talk like a villager: mouth, face and body gestures, and Aetherhaven's voice clips if you have them on in its settings; other NPCs only stand still, turn to you and show the emotes. The server log says which of the two each NPC model gets (\"neighbour talk: role X model Y -> ...\"). The server log lists every role it meets once (\"neighbour talk: role X -> talks / left alone\") so you can add names. Needs a server restart. minTrip: shorter trips are left to the game. maxNodes: search size limit. budgetMs: milliseconds of each server tick the route searches may use. debug: log planned routes. offRoadCost: a step off the paths costs this much (a step on a path costs pathCost in the middle up to 1 at the edge), so villagers stay on the paths and only leave them near where they are going. grassCost: a step on grass, soil, dirt, mud, sand or snow (the most expensive ground, so a villager crosses a lawn only where nothing else gets them there, usually right in front of the door). turnCost: extra cost of each change of direction in a planned route (per 90 degrees), so routes run straight. routeCacheMinutes: a route found is used again by a villager making the same trip (the trip home, to work...) for this long instead of being searched again; a route found blocked is forgotten. searchStartsPerTick: at most this many new route searches start in one server tick (the rest start on the next ticks). builtCost: a step on built ground that is not a drawn path (stone brick, planks, tiles, cobble, polished stone; stairs and slabs of those too). smoothTurn / walkTurnSpeed: villagers turn like people while walking, the body swinging round at walkTurnSpeed degrees a second, and walk the way they face (they slow down for a sharp turn instead of snapping round). noTeleport: villagers are never teleported to where they were going when they get stuck; they give up that trip and pick something else.");
         } catch (Throwable var7) {
            if (var3 != null) {
               try {
                  var3.close();
               } catch (Throwable var6) {
                  var7.addSuppressed(var6);
               }
            }

            throw var7;
         }

         if (var3 != null) {
            var3.close();
         }
      } catch (IOException | RuntimeException var8) {
      }

   }

   private static boolean bool(Properties var0, String var1, boolean var2) {
      String var3 = var0.getProperty(var1);
      return var3 == null ? var2 : var3.trim().equalsIgnoreCase("true");
   }

   private static double num(Properties var0, String var1, double var2, double var4, double var6) {
      String var8 = var0.getProperty(var1);
      if (var8 == null) {
         return var2;
      } else {
         try {
            double var9 = Double.parseDouble(var8.trim());
            return Double.isNaN(var9) ? var2 : Math.max(var4, Math.min(var6, var9));
         } catch (NumberFormatException var11) {
            return var2;
         }
      }
   }
}
