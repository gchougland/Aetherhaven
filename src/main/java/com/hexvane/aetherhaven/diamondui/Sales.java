package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.shopspot.ShopPriceEntry;
import com.hexvane.aetherhaven.shopspot.ShopSpotPersistence;
import com.hexvane.aetherhaven.shopspot.ShopSpotPricing;
import com.hexvane.aetherhaven.shopspot.ShopSpotRecord;
import com.hexvane.aetherhaven.shopspot.ShopSpotRegistry;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

final class Sales {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   private static final long EVERY_MS = 15000L;
   private static final Set<String> DECIDED = new HashSet<>();
   private static boolean started;
   private static boolean warned;

   private Sales() {
   }

   static synchronized void start() {
      if (!started) {
         started = true;

         try {
            HytaleServer.get().getTaskScheduler().scheduleWithFixedDelay(Sales::tick, 20000L, 15000L, TimeUnit.MILLISECONDS);
         } catch (Throwable var1) {
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] sales are off: " + String.valueOf(var1));
         }

      }
   }

   private static void tick() {
      try {
         if (!AetherhavenWalkPlugin.config().sales) {
            return;
         }

         for(World var1 : Universe.get().getWorlds().values()) {
            var1.execute(() -> apply(var1));
         }
      } catch (Throwable var2) {
         warn(var2);
      }

   }

   private static void apply(World var0) {
      try {
         AetherhavenPlugin var1 = AetherhavenPlugin.get();
         if (var1 == null) {
            return;
         }

         ShopSpotRegistry var2 = AetherhavenWorldRegistries.getOrCreateShopSpotRegistry(var0, var1);
         if (var2 == null) {
            return;
         }

         int var3 = AetherhavenWalkPlugin.config().salesChance;
         boolean var4 = false;

         for(ShopSpotRecord var6 : var2.allRecords()) {
            if (var6 != null && !var6.isPlayerControlled() && var6.hasStock() && var6.getItemId() != null && var6.getQuote() == null && var6.getSpotId() != null) {
               String var10000 = String.valueOf(var6.getSpotId());
               String var7 = var10000 + ":" + var6.getStockEpochDay() + ":" + var6.getItemId();
               synchronized(DECIDED) {
                  if (DECIDED.size() > 20000) {
                     DECIDED.clear();
                  }

                  if (!DECIDED.add(var7)) {
                     continue;
                  }
               }

               int var8 = decide(var3, var6.getSpotId(), var6.getStockEpochDay(), var6.getItemId());
               if (var8 > 0) {
                  ShopPriceEntry var9 = ShopSpotPricing.catalogEntry(var1, var6.getItemId());
                  long var10 = salePrice(var9.getGoldPerBatch(), var8);
                  if (var10 > 0L) {
                     var6.setQuote(new ShopPriceEntry(var10, var9.getBatchSize()));
                     var4 = true;
                  }
               }
            }
         }

         if (var4) {
            ShopSpotPersistence.save(var0, var1, var2);
         }
      } catch (Throwable var13) {
         warn(var13);
      }

   }

   static int decide(int var0, UUID var1, long var2, String var4) {
      Random var5 = new Random(var1.getMostSignificantBits() * 31L + var1.getLeastSignificantBits() * 17L + var2 * 1000003L + (long)(var4 == null ? 0 : var4.hashCode()));
      return var5.nextInt(100) >= Math.max(0, Math.min(100, var0)) ? 0 : percent(var5);
   }

   static int percent(Random var0) {
      int var1 = var0.nextInt(100);
      if (var1 < 17) {
         return 1 + var0.nextInt(9);
      } else if (var1 < 62) {
         return 10 + var0.nextInt(6) + var0.nextInt(6);
      } else if (var1 < 82) {
         return 21 + var0.nextInt(10);
      } else if (var1 < 94) {
         return 31 + var0.nextInt(10);
      } else {
         return var1 < 99 ? 41 + var0.nextInt(9) : 50;
      }
   }

   static long salePrice(long var0, int var2) {
      if (var0 >= 3L && var2 >= 1 && var2 <= 50) {
         long var3 = Math.round((double)(var0 * (long)(100 - var2)) / (double)100.0F);
         return var3 >= 1L && var3 < var0 ? var3 : 0L;
      } else {
         return 0L;
      }
   }

   private static void warn(Throwable var0) {
      if (!warned) {
         warned = true;
         ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] sales: " + String.valueOf(var0));
      }

   }
}
