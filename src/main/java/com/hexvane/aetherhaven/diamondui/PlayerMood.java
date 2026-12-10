package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.builtin.weather.components.WeatherTracker;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.asset.type.weather.config.Weather;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.InventoryComponent.Armor;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatValue;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;

final class PlayerMood extends EntityTickingSystem<EntityStore> {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   static final Map<UUID, State> STATES = new ConcurrentHashMap<>();
   static final String[] FANCY_WORDS = new String[]{"cloth", "silk", "cotton", "wool", "linen", "hat", "crown", "robe", "cape", "dress", "cosmetic", "mask", "circlet", "tiara", "gown", "suit", "festive", "party"};
   static final float HURT_SHARE = 0.4F;
   static final long MISSED_MS = 129600000L;
   static final long FOUGHT_MS = 720000L;
   private boolean warned;
   private static final Properties SEEN = new Properties();
   private static final Map<String, Long> OWED = new ConcurrentHashMap<>();
   private static final Map<String, Long> TOUCHED = new ConcurrentHashMap<>();
   private static volatile Path seenFile;
   private static volatile boolean dirty;
   private static volatile long nextSave;
   private static final Map<String, Long> GAP = new ConcurrentHashMap<>();

   @Nonnull
   public Query<EntityStore> getQuery() {
      return Query.<EntityStore>and(PlayerRef.getComponentType(), TransformComponent.getComponentType());
   }

   static State of(UUID var0) {
      return var0 == null ? null : (State)STATES.get(var0);
   }

   public void tick(float var1, int var2, @Nonnull ArchetypeChunk<EntityStore> var3, @Nonnull Store<EntityStore> var4, @Nonnull CommandBuffer<EntityStore> var5) {
      try {
         PlayerRef var6 = (PlayerRef)var3.getComponent(var2, PlayerRef.getComponentType());
         if (var6 == null) {
            return;
         }

         long var7 = System.currentTimeMillis();
         State var9 = (State)STATES.computeIfAbsent(var6.getUuid(), (var0) -> new State());
         if (var7 < var9.nextCheck) {
            return;
         }

         long var10 = var9.nextCheck == 0L ? 1000L : Math.min(5000L, var7 - var9.nextCheck + 1000L);
         var9.nextCheck = var7 + 1000L;
         var3.getReferenceTo(var2);
         MovementStatesComponent var13 = (MovementStatesComponent)var3.getComponent(var2, MovementStatesComponent.getComponentType());
         MovementStates var14 = var13 == null ? null : var13.getMovementStates();
         if (var14 != null && (var14.inFluid || var14.swimming)) {
            var9.wetUntil = var7 + 150000L;
         }

         boolean var15 = false;
         WeatherTracker var16 = (WeatherTracker)var3.getComponent(var2, WeatherTracker.getComponentType());
         Weather var17 = var16 == null ? null : (Weather)Weather.getAssetMap().getAsset(var16.getWeatherIndex());
         if (var17 != null && var17.getId() != null) {
            String var18 = var17.getId().toLowerCase(Locale.ROOT);
            var15 = var18.contains("rain") || var18.contains("storm") || var18.contains("thunder") || var18.contains("drizzle");
         }

         TransformComponent var35 = (TransformComponent)var3.getComponent(var2, TransformComponent.getComponentType());
         World var19 = ((EntityStore)var4.getExternalData()).getWorld();
         if (var15 && var35 != null && var19 != null && !RainShelter.roofed(var19, var35.getPosition())) {
            var9.rainSeconds += (float)var10 / 1000.0F;
            if (var9.rainSeconds > 40.0F) {
               var9.wetUntil = Math.max(var9.wetUntil, var7 + 60000L);
            }
         } else {
            var9.rainSeconds = Math.max(0.0F, var9.rainSeconds - (float)var10 / 500.0F);
         }

         EntityStatMap var20 = (EntityStatMap)var3.getComponent(var2, EntityStatMap.getComponentType());
         EntityStatValue var21 = var20 == null ? null : var20.get(DefaultEntityStatTypes.getHealth());
         if (var21 != null && var21.getMax() > 0.0F) {
            var9.health = var21.asPercentage();
         }

         if (var7 >= var9.nextGear) {
            var9.nextGear = var7 + 5000L;
            int var22 = 0;
            int var23 = 0;
            InventoryComponent.Armor var24 = (InventoryComponent.Armor)var3.getComponent(var2, Armor.getComponentType());
            ItemContainer var25 = var24 == null ? null : var24.getInventory();
            if (var25 != null) {
               for(short var26 = 0; var26 < var25.getCapacity(); ++var26) {
                  ItemStack var27 = var25.getItemStack(var26);
                  if (var27 != null && !ItemStack.isEmpty(var27) && var27.getItemId() != null) {
                     String var28 = var27.getItemId().toLowerCase(Locale.ROOT);
                     boolean var29 = false;

                     for(String var33 : FANCY_WORDS) {
                        if (var28.contains(var33)) {
                           var29 = true;
                        }
                     }

                     if (var29) {
                        ++var23;
                     } else {
                        ++var22;
                     }
                  }
               }
            }

            var9.armour = var22;
            var9.fancy = var23;
         }
      } catch (Throwable var34) {
         if (!this.warned) {
            this.warned = true;
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] player notice problem (first shown; villagers carry on): " + String.valueOf(var34));
         }
      }

   }

   static void fought(UUID var0) {
      if (var0 != null) {
         ((State)STATES.computeIfAbsent(var0, (var0x) -> new State())).foughtAt = System.currentTimeMillis();
      }
   }

   static void loadSeen(Path var0) {
      seenFile = var0;

      try {
         if (Files.isRegularFile(var0, new LinkOption[0])) {
            InputStream var1 = Files.newInputStream(var0);

            try {
               synchronized(SEEN) {
                  SEEN.load(var1);
               }
            } catch (Throwable var6) {
               if (var1 != null) {
                  try {
                     var1.close();
                  } catch (Throwable var4) {
                     var6.addSuppressed(var4);
                  }
               }

               throw var6;
            }

            if (var1 != null) {
               var1.close();
            }
         }
      } catch (Throwable var7) {
         ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] could not read when villagers last saw players: " + String.valueOf(var7));
      }

   }

   static void saw(UUID var0, String var1, long var2) {
      if (var0 != null && var1 != null && !var1.equals("all") && !var1.startsWith("n:")) {
         String var10000 = String.valueOf(var0);
         String var4 = var10000 + "|" + var1;
         Long var5 = (Long)TOUCHED.get(var4);
         if (var5 == null || var2 - var5 >= 60000L) {
            TOUCHED.put(var4, var2);
            if (TOUCHED.size() > 20000) {
               TOUCHED.clear();
            }

            long var6;
            synchronized(SEEN) {
               var6 = parse(SEEN.getProperty(var4));
               SEEN.setProperty(var4, Long.toString(var2));
            }

            if (var6 > 0L && var2 - var6 > 129600000L) {
               OWED.put(var4, var2);
            }

            dirty = true;
            if (var2 >= nextSave) {
               nextSave = var2 + 60000L;
               save();
            }

         }
      }
   }

   private static long parse(String var0) {
      try {
         return var0 == null ? 0L : Long.parseLong(var0.trim());
      } catch (NumberFormatException var2) {
         return 0L;
      }
   }

   static void save() {
      save(false);
   }

   static void save(boolean var0) {
      Path var1 = seenFile;
      if (var1 != null && dirty) {
         dirty = false;
         Properties var2;
         synchronized(SEEN) {
            var2 = (Properties)SEEN.clone();
         }

         Runnable var3 = () -> {
            try {
               Files.createDirectories(var1.getParent());
               OutputStream var2x = Files.newOutputStream(var1);

               try {
                  var2.store(var2x, "Aetherfolk: when each villager last saw each player (for the 'missed you' lines)");
               } catch (Throwable var6) {
                  if (var2x != null) {
                     try {
                        var2x.close();
                     } catch (Throwable var5) {
                        var6.addSuppressed(var5);
                     }
                  }

                  throw var6;
               }

               if (var2x != null) {
                  var2x.close();
               }
            } catch (Throwable var7) {
               ((HytaleLogger.Api)LOG.atFine()).log("[Aetherfolk] could not save when villagers last saw players: " + String.valueOf(var7));
            }

         };
         if (var0) {
            var3.run();
         } else {
            HytaleServer.get().getTaskScheduler().execute(var3);
         }

      }
   }

   private static boolean takeMissed(UUID var0, String var1, long var2) {
      var var10000 = OWED;
      String var10001 = String.valueOf(var0);
      Long var4 = (Long)var10000.get(var10001 + "|" + var1);
      if (var4 == null) {
         return false;
      } else if (var2 - var4 > 900000L) {
         var10000 = OWED;
         var10001 = String.valueOf(var0);
         var10000.remove(var10001 + "|" + var1);
         return false;
      } else {
         return true;
      }
   }

   private static boolean free(UUID var0, String var1, String var2, long var3, long var5, long var7) {
      var var10000 = GAP;
      String var10001 = String.valueOf(var0);
      Long var9 = (Long)var10000.get(var10001 + "/" + var2);
      Long var10 = (Long)GAP.get(String.valueOf(var0) + "/" + var2 + "/" + var1);
      return (var9 == null || var3 >= var9) && (var10 == null || var3 >= var10);
   }

   private static void used(UUID var0, String var1, String var2, long var3, long var5, long var7) {
      GAP.put(String.valueOf(var0) + "/" + var2, var3 + var5);
      GAP.put(String.valueOf(var0) + "/" + var2 + "/" + var1, var3 + var7);
      if (GAP.size() > 20000) {
         GAP.entrySet().removeIf((var2x) -> (Long)var2x.getValue() < var3);
      }

   }

   static String special(LineBook.Who var0, UUID var1, int var2, boolean var3, boolean var4, long var5, Random var7) {
      if (var1 == null) {
         return null;
      } else {
         String var8 = var0.own();
         State var9 = (State)STATES.get(var1);
         String var10 = null;
         long var11 = 0L;
         long var13 = 0L;
         if (var9 != null && var9.health < 0.4F && var7.nextDouble() < 0.7) {
            var10 = "r_hurt";
            var11 = 45000L;
            var13 = 120000L;
         } else {
            if (var2 >= 2 && takeMissed(var1, var8, var5)) {
               var var10000 = OWED;
               String var10001 = String.valueOf(var1);
               var10000.remove(var10001 + "|" + var8);
               return "missed";
            }

            if (var9 != null && var5 - var9.foughtAt < 720000L && var7.nextDouble() < 0.6) {
               var10 = "r_fought";
               var11 = 20000L;
               var13 = 720000L;
            } else if (var3 && var4 && var7.nextDouble() < 0.45) {
               var10 = "goodnight";
               var11 = 40000L;
               var13 = 600000L;
            } else if (var9 != null && var5 < var9.wetUntil && var7.nextDouble() < 0.45) {
               var10 = "r_soaked";
               var11 = 90000L;
               var13 = 600000L;
            } else if (var9 != null && var9.fancy > 0 && var7.nextDouble() < 0.2) {
               var10 = "r_fancy";
               var11 = 300000L;
               var13 = 7200000L;
            } else if (var9 != null && var9.armour >= 2 && var7.nextDouble() < 0.2) {
               var10 = "r_armour";
               var11 = 300000L;
               var13 = 7200000L;
            } else if (var3 && var7.nextDouble() < (double)0.25F) {
               var10 = "r_late";
               var11 = 180000L;
               var13 = 1800000L;
            }
         }

         if (var10 != null && free(var1, var8, var10, var5, var11, var13)) {
            used(var1, var8, var10, var5, var11, var13);
            return var10;
         } else {
            return null;
         }
      }
   }

   static final class State {
      volatile long wetUntil;
      volatile long foughtAt;
      volatile long nextCheck;
      volatile long nextGear;
      volatile float rainSeconds;
      volatile float health = 1.0F;
      volatile int armour;
      volatile int fancy;
   }
}
