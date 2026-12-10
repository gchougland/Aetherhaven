package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.autonomy.VillagerAutonomyState;
import com.hexvane.aetherhaven.autonomy.VillagerAutonomySystem;
import com.hexvane.aetherhaven.autonomy.VillagerLifeVisuals;
import com.hexvane.aetherhaven.npc.NpcFaceVisuals;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hexvane.aetherhaven.villager.data.VillagerDefinition;
import com.hexvane.aetherhaven.villager.gift.GiftPreference;
import com.hexvane.aetherhaven.villager.gift.VillagerGiftRules;
import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.builtin.weather.components.WeatherTracker;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.spatial.SpatialResource;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.asset.type.weather.config.Weather;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.InventoryComponent.Hotbar;
import com.hypixel.hytale.server.core.modules.entity.EntityModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

final class Ambience {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   static final double WATCH_RANGE = (double)24.0F;
   static final double ITEM_RANGE = (double)6.0F;
   static final double WORLD_CHANCE = 0.45;
   static final long ITEM_COOLDOWN_MS = 40000L;
   private static final Map<Object, Env> ENVS = new ConcurrentHashMap<>();
   private static final AtomicInteger LOGGED = new AtomicInteger();
   private static volatile boolean started;
   private static final Random RND = new Random();

   static boolean isNight(float var0) {
      return !(var0 >= 0.25F) || !(var0 < 0.75F);
   }

   static String[] reactionFor(Change var0) {
      switch (var0.ordinal()) {
         case 1 -> {
            return new String[]{"Surprise", "Surprise"};
         }
         case 2 -> {
            return new String[]{"Stretch", "Star"};
         }
         case 3 -> {
            return new String[]{"Sleepy", "Sigh"};
         }
         case 4 -> {
            return new String[]{"Stretch", null};
         }
         default -> {
            return null;
         }
      }
   }

   static String emoteForGift(GiftPreference var0, Random var1) {
      if (var0 == null) {
         return null;
      } else {
         switch (var0) {
            case LOVE:
            case LIKE:
               return "Heart";
            case DISLIKE:
               return var1.nextInt(100) < 35 ? "Gloom" : null;
            default:
               return null;
         }
      }
   }

   private Ambience() {
   }

   static synchronized void start(Config var0) {
      if (!started && var0 != null) {
         started = true;

         try {
            EntityStore.REGISTRY.registerSystem(new Tick());
         } catch (Throwable var2) {
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] ambience could not register its system: " + String.valueOf(var2));
         }

      }
   }

   private static boolean raining(Store<EntityStore> var0, Ref<EntityStore> var1) {
      try {
         WeatherTracker var2 = (WeatherTracker)var0.getComponent(var1, WeatherTracker.getComponentType());
         if (var2 == null) {
            return false;
         } else {
            Weather var3 = (Weather)Weather.getAssetMap().getAsset(var2.getWeatherIndex());
            if (var3 != null && var3.getId() != null) {
               String var4 = var3.getId().toLowerCase(Locale.ROOT);
               return var4.contains("rain") || var4.contains("storm") || var4.contains("thunder") || var4.contains("drizzle");
            } else {
               return false;
            }
         }
      } catch (Throwable var5) {
         return false;
      }
   }

   private static float dayProgress(Store<EntityStore> var0) {
      try {
         WorldTimeResource var1 = (WorldTimeResource)var0.getResource(WorldTimeResource.getResourceType());
         return var1 == null ? 0.5F : var1.getDayProgress();
      } catch (Throwable var2) {
         return 0.5F;
      }
   }

   static enum Change {
      NONE,
      RAIN_STARTED,
      RAIN_STOPPED,
      NIGHT_FELL,
      DAY_BROKE;
   }

   static final class Env {
      boolean known;
      boolean raining;
      boolean night;
      int rainEpoch;
      int nightEpoch;
      Change last;
      long lastAt;

      Env() {
         this.last = Ambience.Change.NONE;
      }

      Change update(boolean var1, float var2, long var3) {
         boolean var5 = Ambience.isNight(var2);
         if (!this.known) {
            this.known = true;
            this.raining = var1;
            this.night = var5;
            return Ambience.Change.NONE;
         } else {
            Change var6 = Ambience.Change.NONE;
            if (var1 != this.raining) {
               this.raining = var1;
               ++this.rainEpoch;
               var6 = var1 ? Ambience.Change.RAIN_STARTED : Ambience.Change.RAIN_STOPPED;
            } else if (var5 != this.night) {
               this.night = var5;
               ++this.nightEpoch;
               var6 = var5 ? Ambience.Change.NIGHT_FELL : Ambience.Change.DAY_BROKE;
            }

            if (var6 != Ambience.Change.NONE) {
               this.last = var6;
               this.lastAt = var3;
            }

            return var6;
         }
      }
   }

   static final class Tick extends EntityTickingSystem<EntityStore> {
      private final Set<Dependency<EntityStore>> deps;
      private final Map<Ref<EntityStore>, Long> nextCheck;
      private final Map<Ref<EntityStore>, Integer> seenRain;
      private final Map<Ref<EntityStore>, Integer> seenNight;
      private final Map<Ref<EntityStore>, Long> itemUntil;
      private final Map<Ref<EntityStore>, String> lastItem;
      private final Map<Ref<EntityStore>, Object[]> pending;
      private int sweep;
      private boolean warned;

      Tick() {
         this.deps = Set.of(new SystemDependency<>(Order.AFTER, VillagerAutonomySystem.class));
         this.nextCheck = new ConcurrentHashMap<>();
         this.seenRain = new ConcurrentHashMap<>();
         this.seenNight = new ConcurrentHashMap<>();
         this.itemUntil = new ConcurrentHashMap<>();
         this.lastItem = new ConcurrentHashMap<>();
         this.pending = new ConcurrentHashMap<>();
      }

      @Nonnull
      public Set<Dependency<EntityStore>> getDependencies() {
         return this.deps;
      }

      @Nonnull
      public Query<EntityStore> getQuery() {
         return Query.<EntityStore>and(VillagerAutonomyState.getComponentType(), NPCComponent.getComponentType(), TransformComponent.getComponentType(), TownVillagerBinding.getComponentType());
      }

      public void tick(float var1, int var2, @Nonnull ArchetypeChunk<EntityStore> var3, @Nonnull Store<EntityStore> var4, @Nonnull CommandBuffer<EntityStore> var5) {
         Config var6 = AetherhavenWalkPlugin.config();
         if ((var6.ambienceReact || var6.heldItemReact) && Switches.npcs()) {
            var var7 = var3.getReferenceTo(var2);
            long var8 = System.currentTimeMillis();
            Object[] var10 = this.pending.get(var7);
            if (var10 != null && var8 >= (Long)var10[0]) {
               if (Voice.free(var7, var8) && !AhBusy.theirBubbleUp(var7)) {
                  this.pending.remove(var7);
                  Voice.hold(var7, "ambience", 2500L, var8);
                  AhBusy.ourTurn(var7, 2500L);
                  play(var7, var4, var5, (String)var10[1], (String)var10[2]);
               } else {
                  if (var10.length < 4) {
                     var10 = new Object[]{var10[0], var10[1], var10[2], var8};
                     this.pending.put(var7, var10);
                  }

                  if (var8 - (Long)var10[3] < 6000L) {
                     var10[0] = var8 + 700L;
                  } else {
                     this.pending.remove(var7);
                  }
               }
            }

            Long var11 = (Long)this.nextCheck.get(var7);
            if (var11 == null || var8 >= var11) {
               this.nextCheck.put(var7, var8 + 1200L + (long)(var7.hashCode() & 255));

               try {
                  if ((++this.sweep & 1023) == 0) {
                     this.nextCheck.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
                     this.seenRain.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
                     this.seenNight.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
                     this.itemUntil.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
                     this.lastItem.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
                     this.pending.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
                  }

                  this.run(var6, var7, var8, var2, var3, var4);
               } catch (Throwable var13) {
                  if (!this.warned) {
                     this.warned = true;
                     ((HytaleLogger.Api)Ambience.LOG.atWarning()).log("[Aetherfolk] ambience problem (first occurrence shown; villagers carry on): " + String.valueOf(var13));
                  }
               }

            }
         }
      }

      private void run(Config var1, Ref<EntityStore> var2, long var3, int var5, ArchetypeChunk<EntityStore> var6, Store<EntityStore> var7) {
         NPCComponent var8 = (NPCComponent)var6.getComponent(var5, NPCComponent.getComponentType());
         TransformComponent var9 = (TransformComponent)var6.getComponent(var5, TransformComponent.getComponentType());
         VillagerAutonomyState var10 = (VillagerAutonomyState)var6.getComponent(var5, VillagerAutonomyState.getComponentType());
         if (var8 != null && var9 != null && var10 != null) {
            var var11 = var7.getResource(EntityModule.get().getPlayerSpatialResourceType());
            if (var11 != null) {
               Vector3d var12 = var9.getPosition();
               List<Ref<EntityStore>> var13 = SpatialResource.getThreadLocalReferenceList();
               var11.getSpatialStructure().collect(var12, (double)24.0F, var13);
               if (!var13.isEmpty()) {
                  Ref<EntityStore> var14 = null;
                  double var15 = Double.MAX_VALUE;

                  for(Ref<EntityStore> var19 : var13) {
                     if (var19 != null && var19.isValid()) {
                        TransformComponent var20 = (TransformComponent)var7.getComponent(var19, TransformComponent.getComponentType());
                        if (var20 != null) {
                           double var21 = Math.hypot(var20.getPosition().x - var12.x, var20.getPosition().z - var12.z);
                           if (var21 < var15) {
                              var15 = var21;
                              var14 = var19;
                           }
                        }
                     }
                  }

                  if (var14 != null) {
                     Env var26 = (Env)Ambience.ENVS.computeIfAbsent(var7, (var0) -> new Env());
                     synchronized(var26) {
                        Change var28 = var26.update(Ambience.raining(var7, var14), Ambience.dayProgress(var7), var3);
                        if (var28 != Ambience.Change.NONE && Ambience.LOGGED.incrementAndGet() <= 15) {
                           ((HytaleLogger.Api)Ambience.LOG.atInfo()).log("[Aetherfolk] ambience: " + String.valueOf(var28) + " (villagers near a player may react)");
                        }
                     }

                     boolean var27 = !Alarm.PANIC.containsKey(var2) && !Gossip.inChat(var2) && !AhBusy.busy(var2, var7) && Voice.free(var2, var3) && !NpcFaceVisuals.isInInteractionDialogue(var2, var8) && var7.getComponent(var2, MountedComponent.getComponentType()) == null && var10.getPhase() != 2;
                     if (var27) {
                        if (var1.ambienceReact) {
                           int var29 = var26.rainEpoch;
                           int var30 = var26.nightEpoch;
                           Integer var31 = (Integer)this.seenRain.put(var2, var29);
                           Integer var22 = (Integer)this.seenNight.put(var2, var30);
                           Change var23 = var31 != null && var31 != var29 ? (var26.raining ? Ambience.Change.RAIN_STARTED : Ambience.Change.RAIN_STOPPED) : (var22 != null && var22 != var30 ? (var26.night ? Ambience.Change.NIGHT_FELL : Ambience.Change.DAY_BROKE) : Ambience.Change.NONE);
                           if (var23 != Ambience.Change.NONE && Ambience.RND.nextDouble() < 0.45) {
                              String[] var24 = Ambience.reactionFor(var23);
                              this.pending.put(var2, new Object[]{var3 + 300L + (long)Ambience.RND.nextInt(3500), var24[0], var24[1]});
                              return;
                           }
                        }

                        if (var1.heldItemReact && var15 <= (double)6.0F && Sight.sees(var2, var12, var14, var7, (double)180.0F)) {
                           this.noticeItem(var2, var8, var14, var3, var7);
                        }

                     }
                  }
               }
            }
         }
      }

      private void noticeItem(Ref<EntityStore> var1, NPCComponent var2, Ref<EntityStore> var3, long var4, Store<EntityStore> var6) {
         Long var7 = (Long)this.itemUntil.get(var1);
         if (var7 == null || var4 >= var7) {
            InventoryComponent.Hotbar var8 = (InventoryComponent.Hotbar)var6.getComponent(var3, Hotbar.getComponentType());
            ItemStack var9 = var8 == null ? null : var8.getActiveItem();
            if (var9 != null && !ItemStack.isEmpty(var9) && var9.getItemId() != null) {
               String var10 = var9.getItemId();
               if (!var10.equals(this.lastItem.get(var1))) {
                  this.lastItem.put(var1, var10);
                  AetherhavenPlugin var11 = AetherhavenPlugin.get();
                  String var12 = var2.getRoleName();
                  if (var11 != null && var12 != null && !var12.isBlank()) {
                     VillagerDefinition var13 = var11.getVillagerDefinitionCatalog().byNpcRoleId(var12.trim());
                     if (var13 != null) {
                        GiftPreference var14 = VillagerGiftRules.classifyItem(var10, var13);
                        String var15 = Ambience.emoteForGift(var14, Ambience.RND);
                        if (var15 != null) {
                           this.itemUntil.put(var1, var4 + 40000L);
                           this.pending.put(var1, new Object[]{var4 + 400L, var14 == GiftPreference.LOVE ? "Surprise" : null, var15});
                           if (var14 == GiftPreference.LOVE && Ambience.RND.nextDouble() < (double)0.5F) {
                              BubbleLines.Line var16 = LineBook.say(LineBook.who(var1, var6), "r_gift", (String)null, Ambience.RND);
                              World var17 = ((EntityStore)var6.getExternalData()).getWorld();
                              if (var16 != null && var17 != null) {
                                 HytaleServer.get().getTaskScheduler().schedule(() -> var17.execute(() -> {
                                       if (var1.isValid() && var3.isValid() && !Bubbles.speaking(var1)) {
                                          WalkBy.say(var1, var3, var16, var17, true);
                                       }

                                    }), 1200L, TimeUnit.MILLISECONDS);
                              }
                           }

                           LookFocus.set(var1, var3, var4 + 3600L);
                           if (Ambience.LOGGED.incrementAndGet() <= 25) {
                              ((HytaleLogger.Api)Ambience.LOG.atInfo()).log("[Aetherfolk] ambience: " + var12 + " noticed " + var10 + " in a player's hand (" + String.valueOf(var14) + ")");
                           }

                        }
                     }
                  }
               }
            } else {
               this.lastItem.remove(var1);
            }
         }
      }

      private static void play(Ref<EntityStore> var0, Store<EntityStore> var1, CommandBuffer<EntityStore> var2, String var3, String var4) {
         if (var0.isValid() && !Alarm.PANIC.containsKey(var0) && !Gossip.inChat(var0)) {
            try {
               if (var3 != null) {
                  VillagerLifeVisuals.ambient(var0, var3, var1);
               }
            } catch (Throwable var6) {
            }

            if (var4 != null) {
               TalkLife.spawn(var0, var4, var2);
            }

         }
      }
   }
}
