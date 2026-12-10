package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.logger.HytaleLogger;
import java.util.concurrent.atomic.AtomicLong;

final class Load {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   static final long LOG_ABOVE_MS = 250L;
   static final int WORDS = 0;
   static final int WALKBY = 1;
   static final int THOUGHTS = 2;
   private static final String[] NAMES = new String[]{"words", "walk-by", "thoughts"};
   private static final AtomicLong[] NOW = new AtomicLong[]{new AtomicLong(), new AtomicLong(), new AtomicLong()};
   private static final long[] LAST = new long[3];
   private static volatile long minute = System.currentTimeMillis() / 60000L;

   private Load() {
   }

   static long start() {
      return System.nanoTime();
   }

   static void add(int var0, long var1) {
      roll();
      NOW[var0].addAndGet(System.nanoTime() - var1);
   }

   private static void roll() {
      long var0 = System.currentTimeMillis() / 60000L;
      if (var0 != minute) {
         synchronized(Load.class) {
            if (var0 != minute) {
               long var3 = 0L;

               for(int var5 = 0; var5 < 3; ++var5) {
                  LAST[var5] = var0 - minute == 1L ? NOW[var5].getAndSet(0L) : 0L;
                  if (var0 - minute != 1L) {
                     NOW[var5].set(0L);
                  }

                  var3 += LAST[var5];
               }

               minute = var0;
               if (var3 / 1000000L > 250L) {
                  ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] words above heads took " + report() + " of server time in the last minute");
               }

            }
         }
      }
   }

   static String report() {
      roll();
      StringBuilder var0 = new StringBuilder();

      for(int var1 = 0; var1 < 3; ++var1) {
         if (var1 > 0) {
            var0.append(", ");
         }

         var0.append(NAMES[var1]).append(' ').append(LAST[var1] / 1000000L).append(" ms");
      }

      return var0.append(" (last minute)").toString();
   }
}
