package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.npc.NpcFaceVisuals;
import com.hexvane.aetherhaven.shopspot.ShopSpotRecord;
import com.hexvane.aetherhaven.shopspot.ShopSpotRegistry;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.townsfolk.TownsfolkCharacterBinding;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.spatial.SpatialResource;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.entity.EntityModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import org.joml.Vector3d;
import org.joml.Vector3i;

final class ShopWatch extends EntityTickingSystem<EntityStore> {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   private static final long CHECK_MS = 400L;
   private static final long INDEX_MS = 10000L;
   private static final Map<World, Index> INDEX = new ConcurrentHashMap<>();
   private final Map<Ref<EntityStore>, Long> nextCheck = new ConcurrentHashMap<>();
   private boolean warned;
   private int logged;
   private int sweep;
   private final Map<String, Long> greeted = new ConcurrentHashMap<>();
   private final Map<String, Object[]> looking = new ConcurrentHashMap<>();
   private final Map<String, Long> commented = new ConcurrentHashMap<>();
   private final Random rnd = new Random();
   private final Map<Ref<EntityStore>, Long> adNext = new ConcurrentHashMap<>();
   private final Map<UUID, Long> adPlayer = new ConcurrentHashMap<>();

   @Nonnull
   public Query<EntityStore> getQuery() {
      return Query.<EntityStore>and(TownVillagerBinding.getComponentType(), NPCComponent.getComponentType(), TransformComponent.getComponentType());
   }

   public void tick(float var1, int var2, @Nonnull ArchetypeChunk<EntityStore> var3, @Nonnull Store<EntityStore> var4, @Nonnull CommandBuffer<EntityStore> var5) {
      Config var6 = AetherhavenWalkPlugin.config();
      if (var6.shopWatch && Switches.npcs()) {
         var var7 = var3.getReferenceTo(var2);
         long var8 = System.currentTimeMillis();

         try {
            if ((++this.sweep & 4095) == 0) {
               this.nextCheck.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
            }

            Long var10 = (Long)this.nextCheck.get(var7);
            if (var10 != null && var8 < var10) {
               return;
            }

            this.nextCheck.put(var7, var8 + 400L);
            World var11 = ((EntityStore)var4.getExternalData()).getWorld();
            TransformComponent var12 = (TransformComponent)var3.getComponent(var2, TransformComponent.getComponentType());
            if (var11 == null || var12 == null) {
               return;
            }

            Vector3d var13 = var12.getPosition();
            Shop var14 = shopAt(var11, var13, var8);
            if (var14 == null || !keeper(var14, var7, var3, var2, var4)) {
               return;
            }

            var var15 = customer(var6, var4, var14.plot(), var13);
            TransformComponent var16 = var15 == null ? null : (TransformComponent)var4.getComponent(var15, TransformComponent.getComponentType());
            boolean var17 = var15 != null && (inPlot(var4, var15, var14.plot()) || var16 != null && var16.getPosition().distanceSquared(var13) <= (double)16.0F);
            if (!var17) {
               this.advertise(var6, var7, var14, var11, var4, var13, var8);
            }

            if (var15 != null) {
               LookFocus.set(var7, var15, var8 + 400L + 400L);
               if (var17 || ShopBuy.THANKS.containsKey(uuidOf(var4, var15))) {
                  this.talk(var6, var7, var15, var14, var11, var4, var8);
               }

               if (var6.lookDebug && this.logged++ < 20) {
                  ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] shop: a shopkeeper keeps looking at a customer in their shop");
               }
            }
         } catch (Throwable var18) {
            if (!this.warned) {
               this.warned = true;
               ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] shop look problem (first shown; shopkeepers glance as usual): " + String.valueOf(var18));
            }
         }

      }
   }

   private void talk(Config var1, Ref<EntityStore> var2, Ref<EntityStore> var3, Shop var4, World var5, Store<EntityStore> var6, long var7) {
      if (var1.shopLines) {
         PlayerRef var9 = (PlayerRef)var6.getComponent(var3, PlayerRef.getComponentType());
         UUIDComponent var10 = (UUIDComponent)var6.getComponent(var2, UUIDComponent.getComponentType());
         NPCComponent var11 = (NPCComponent)var6.getComponent(var2, NPCComponent.getComponentType());
         if (var9 != null && var10 != null && var11 != null && Bubbles.enabled(var9.getUuid()) && !TalkLife.BY_PLAYER.containsKey(var9.getUuid())) {
            boolean var12 = !NpcFaceVisuals.isInInteractionDialogue(var2, var11) && !Bubbles.speaking(var2) && Voice.free(var2, var7) && !Gossip.inChat(var2);
            Object[] var13 = ShopBuy.THANKS.get(var9.getUuid());
            if (var13 != null) {
               if (var7 - (Long)var13[1] < 5000L && !NpcFaceVisuals.isInInteractionDialogue(var2, var11) && ShopBuy.THANKS.remove(var9.getUuid(), var13)) {
                  BubbleLines.Line var26 = LineBook.lineOr(var2, var6, "s_thanks", (String)var13[0], this.rnd, ReactLines.SHOP_THANKS);
                  var5.execute(() -> {
                     if (var2.isValid() && var3.isValid()) {
                        WalkBy.say(var2, var3, var26, var5);
                     }

                  });
                  return;
               }

               if (var7 - (Long)var13[1] >= 5000L) {
                  ShopBuy.THANKS.remove(var9.getUuid(), var13);
               }
            }

            String var10000 = String.valueOf(var10.getUuid());
            String var14 = var10000 + ":" + String.valueOf(var9.getUuid());
            if (this.greeted.size() > 2048) {
               this.greeted.entrySet().removeIf((var2x) -> var7 - (Long)var2x.getValue() > 600000L);
            }

            if (this.commented.size() > 4096) {
               this.commented.entrySet().removeIf((var2x) -> var7 - (Long)var2x.getValue() > 600000L);
            }

            Long var15 = (Long)this.greeted.get(var14);
            if (var15 != null && var7 - var15 <= (long)(var1.shopGreetMinutes * (double)60000.0F)) {
               Vector3i var27 = TargetUtil.getTargetBlock(var3, (double)6.0F, var6);
               ShopSpotRecord var28 = null;

               try {
                  AetherhavenPlugin var18 = AetherhavenPlugin.get();
                  ShopSpotRegistry var19 = var27 != null && var18 != null ? AetherhavenWorldRegistries.getOrCreateShopSpotRegistry(var5, var18) : null;
                  var28 = var19 == null ? null : var19.getAtBlock(var27.x, var27.y, var27.z);
               } catch (Throwable var25) {
               }

               if (var28 != null && var28.getPlotId() != null && var28.getPlotId().equals(var4.plot().getPlotId()) && var28.getItemId() != null && var28.hasStock()) {
                  var10000 = String.valueOf(var28.getSpotId());
                  String var29 = var10000 + ":" + var28.getItemId();
                  Object[] var30 = this.looking.get(var14);
                  if (var30 != null && var29.equals(var30[0])) {
                     if (var7 - (Long)var30[1] >= (long)(var1.shopLookSeconds * (double)1000.0F) && var12) {
                        String var20 = var14 + ":" + var29;
                        Long var21 = (Long)this.commented.get(var20);
                        if (var21 == null || var7 - var21 >= 300000L) {
                           this.commented.put(var20, var7);
                           this.looking.remove(var14);
                           boolean var22 = var28.getQuote() != null;
                           String var23 = Reactions.itemName(var28.getItemId(), var9.getLanguage());
                           BubbleLines.Line var24 = LineBook.lineOr(var2, var6, var22 ? "s_sale" : "s_pick", var23, this.rnd, var22 ? ReactLines.SHOP_SALE : ReactLines.SHOP_PICK);
                           var5.execute(() -> {
                              if (var2.isValid() && var3.isValid()) {
                                 WalkBy.say(var2, var3, var24, var5);
                              }

                           });
                           if (var1.lookDebug && this.logged++ < 40) {
                              HytaleLogger.Api var32 = (HytaleLogger.Api)LOG.atInfo();
                              String var10001 = var28.getItemId();
                              var32.log("[Aetherfolk] shop: the keeper comments on " + var10001 + (var22 ? " (on sale)" : ""));
                           }

                        }
                     }
                  } else {
                     this.looking.put(var14, new Object[]{var29, var7});
                  }
               } else {
                  this.looking.remove(var14);
               }
            } else {
               if (var12) {
                  this.greeted.put(var14, var7);
                  boolean var16 = TalkLife.hasMet(var9.getUuid(), var10.getUuid());
                  BubbleLines.Line var17 = LineBook.lineOr(var2, var6, var16 ? "s_greet_friend" : "s_greet", (String)null, this.rnd, var16 ? ReactLines.SHOP_GREET_FRIEND : ReactLines.SHOP_GREET);
                  var5.execute(() -> {
                     if (var2.isValid() && var3.isValid()) {
                        WalkBy.say(var2, var3, var17, var5);
                     }

                  });
               }

            }
         }
      }
   }

   private static boolean inPlot(Store<EntityStore> var0, Ref<EntityStore> var1, PlotInstance var2) {
      TransformComponent var3 = (TransformComponent)var0.getComponent(var1, TransformComponent.getComponentType());
      if (var3 == null) {
         return false;
      } else {
         Vector3d var4 = var3.getPosition();
         return var2.containsWorldBlock((int)Math.floor(var4.x), (int)Math.floor(var4.y), (int)Math.floor(var4.z));
      }
   }

   private static UUID uuidOf(Store<EntityStore> var0, Ref<EntityStore> var1) {
      PlayerRef var2 = (PlayerRef)var0.getComponent(var1, PlayerRef.getComponentType());
      return var2 == null ? new UUID(0L, 0L) : var2.getUuid();
   }

   private void advertise(Config var1, Ref<EntityStore> var2, Shop var3, World var4, Store<EntityStore> var5, Vector3d var6, long var7) {
      if (var1.shopAds && var1.shopLines) {
         Long var9 = (Long)this.adNext.get(var2);
         if (var9 == null || var7 >= var9) {
            NPCComponent var10 = (NPCComponent)var5.getComponent(var2, NPCComponent.getComponentType());
            if (var10 != null && !NpcFaceVisuals.isInInteractionDialogue(var2, var10) && !Bubbles.speaking(var2) && Voice.free(var2, var7) && !Gossip.inChat(var2)) {
               var var11 = var5.getResource(EntityModule.get().getPlayerSpatialResourceType());
               if (var11 != null) {
                  var var12 = SpatialResource.<EntityStore>getThreadLocalReferenceList();
                  var11.getSpatialStructure().collect(var6, var1.shopAdRange, var12);

                  for(var var17 : new ArrayList<>(var12)) {
                     PlayerRef var18 = var17 != null && var17.isValid() ? (PlayerRef)var5.getComponent(var17, PlayerRef.getComponentType()) : null;
                     if (var18 != null && Bubbles.enabled(var18.getUuid()) && !TalkLife.BY_PLAYER.containsKey(var18.getUuid()) && !inPlot(var5, var17, var3.plot()) && (var5.getComponent(var17, TransformComponent.getComponentType()) == null || !(((TransformComponent)var5.getComponent(var17, TransformComponent.getComponentType())).getPosition().distanceSquared(var6) <= (double)16.0F))) {
                        Long var19 = (Long)this.adPlayer.get(var18.getUuid());
                        if ((var19 == null || var7 >= var19) && Sight.sees(var2, var6, var17, var5, (double)180.0F)) {
                           this.adNext.put(var2, var7 + (long)(var1.shopAdSeconds * (double)1000.0F * (0.7 + 0.6 * this.rnd.nextDouble())));
                           this.adPlayer.put(var18.getUuid(), var7 + 45000L);
                           if (this.adPlayer.size() > 512) {
                              this.adPlayer.entrySet().removeIf((var2x) -> (Long)var2x.getValue() < var7);
                           }

                           if (this.adNext.size() > 512) {
                              this.adNext.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
                           }

                           String var20 = null;
                           boolean var21 = false;

                           try {
                              AetherhavenPlugin var22 = AetherhavenPlugin.get();
                              ShopSpotRegistry var23 = var22 == null ? null : AetherhavenWorldRegistries.getOrCreateShopSpotRegistry(var4, var22);
                              List<ShopSpotRecord> var24 = var23 == null ? List.of() : var23.listForPlot(var3.plot().getPlotId());
                              var var25 = var24.stream().filter((var0) -> var0 != null && var0.hasStock() && var0.getItemId() != null).toList();
                              var var26 = var25.stream().filter((var0) -> var0.getQuote() != null).toList();
                              ShopSpotRecord var27 = !var26.isEmpty() ? (ShopSpotRecord)var26.get(this.rnd.nextInt(var26.size())) : (var25.isEmpty() ? null : (ShopSpotRecord)var25.get(this.rnd.nextInt(var25.size())));
                              if (var27 != null) {
                                 var20 = Reactions.itemName(var27.getItemId(), var18.getLanguage());
                                 var21 = var27.getQuote() != null;
                              }
                           } catch (Throwable var28) {
                           }

                           BubbleLines.Line var29 = LineBook.lineOr(var2, var5, var21 ? "s_ad_sale" : "s_ad", var20, this.rnd, var21 ? ReactLines.SHOP_AD_SALE : ReactLines.SHOP_AD);
                           var4.execute(() -> {
                              if (var2.isValid() && var17.isValid()) {
                                 WalkBy.say(var2, var17, var29, var4);
                              }

                           });
                           if (var1.lookDebug && this.logged++ < 40) {
                              ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] shop: the keeper calls out to a player walking by" + (var21 ? " (a sale)" : ""));
                           }

                           return;
                        }
                     }
                  }

               }
            }
         }
      }
   }

   static boolean inShop(Ref<EntityStore> var0, Store<EntityStore> var1) {
      try {
         World var2 = ((EntityStore)var1.getExternalData()).getWorld();
         TransformComponent var3 = (TransformComponent)var1.getComponent(var0, TransformComponent.getComponentType());
         return var2 != null && var3 != null && shopAt(var2, var3.getPosition(), System.currentTimeMillis()) != null;
      } catch (Throwable var4) {
         return false;
      }
   }

   private static boolean keeper(Shop var0, Ref<EntityStore> var1, ArchetypeChunk<EntityStore> var2, int var3, Store<EntityStore> var4) {
      UUIDComponent var5 = (UUIDComponent)var2.getComponent(var3, UUIDComponent.getComponentType());
      TownsfolkCharacterBinding var6 = (TownsfolkCharacterBinding)var2.getComponent(var3, TownsfolkCharacterBinding.getComponentType());
      PlotInstance var7 = var0.plot();
      if (var6 != null && var6.getCharacterId() != null && var6.getCharacterId().equals(var7.getShopClerkId())) {
         return true;
      } else if (var5 == null) {
         return false;
      } else {
         return var0.sellers().contains(var5.getUuid()) || var7.hasHomeResident(var5.getUuid());
      }
   }

   private static Ref<EntityStore> customer(Config var0, Store<EntityStore> var1, PlotInstance var2, Vector3d var3) {
      var var4 = var1.getResource(EntityModule.get().getPlayerSpatialResourceType());
      if (var4 == null) {
         return null;
      } else {
         var var5 = SpatialResource.<EntityStore>getThreadLocalReferenceList();
         var4.getSpatialStructure().collect(var3, Math.max(var0.shopWatchRange, (double)16.0F), var5);
         Ref<EntityStore> var6 = null;
         double var7 = Double.MAX_VALUE;

         for(var var10 : var5) {
            TransformComponent var11 = var10 != null && var10.isValid() ? (TransformComponent)var1.getComponent(var10, TransformComponent.getComponentType()) : null;
            if (var11 != null && !(Math.abs(var11.getPosition().y - var3.y) > (double)3.0F)) {
               Vector3d var12 = var11.getPosition();
               double var13 = var12.distanceSquared(var3);
               boolean var15 = var2.containsWorldBlock((int)Math.floor(var12.x), (int)Math.floor(var12.y), (int)Math.floor(var12.z)) || var13 <= var0.shopWatchRange * var0.shopWatchRange;
               if (var15 && var13 < var7) {
                  var7 = var13;
                  var6 = var10;
               }
            }
         }

         return var6;
      }
   }

   private static Shop shopAt(World var0, Vector3d var1, long var2) {
      Index var4 = (Index)INDEX.get(var0);
      if (var4 == null || var2 - var4.at() > 10000L) {
         var4 = build(var0, var2);
         INDEX.put(var0, var4);
      }

      int var5 = (int)Math.floor(var1.x);
      int var6 = (int)Math.floor(var1.y);
      int var7 = (int)Math.floor(var1.z);

      for(Shop var9 : var4.shops()) {
         if (var9.plot().containsWorldBlock(var5, var6, var7)) {
            return var9;
         }
      }

      return null;
   }

   private static Index build(World var0, long var1) {
      ArrayList<Shop> var3 = new ArrayList<>();

      try {
         AetherhavenPlugin var4 = AetherhavenPlugin.get();
         if (var4 == null) {
            return new Index(var1, var3);
         }

         ShopSpotRegistry var5 = AetherhavenWorldRegistries.getOrCreateShopSpotRegistry(var0, var4);
         TownManager var6 = AetherhavenWorldRegistries.getOrCreateTownManager(var0, var4);
         if (var5 == null || var6 == null) {
            return new Index(var1, var3);
         }

         HashMap<UUID, UUID> var7 = new HashMap<>();
         HashMap<UUID, Set<UUID>> var8 = new HashMap<>();

         for(ShopSpotRecord var10 : var5.allRecords()) {
            if (var10 != null && var10.getPlotId() != null && var10.getTownId() != null) {
               var7.put(var10.getPlotId(), var10.getTownId());
               var var11 = var8.computeIfAbsent(var10.getPlotId(), (var0x) -> new HashSet<>());
               if (var10.getSellerUuid() != null) {
                  var11.add(var10.getSellerUuid());
               }
            }
         }

         for(var var16 : var7.entrySet()) {
            TownRecord var17 = var6.getTown(var16.getValue());
            if (var17 != null) {
               for(PlotInstance var13 : var17.getPlotInstances()) {
                  if (var16.getKey().equals(var13.getPlotId())) {
                     var3.add(new Shop(var13, var8.getOrDefault(var16.getKey(), Set.of())));
                     break;
                  }
               }
            }
         }
      } catch (Throwable var14) {
      }

      if (INDEX.size() > 16) {
         INDEX.keySet().removeIf((var1x) -> var1x != var0);
      }

      return new Index(var1, var3);
   }

   private static record Shop(PlotInstance plot, Set<UUID> sellers) {
   }

   private static record Index(long at, List<Shop> shops) {
   }
}
