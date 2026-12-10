package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.asset.common.CommonAsset;
import com.hypixel.hytale.server.core.asset.common.CommonAssetRegistry;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.zip.CRC32;
import java.util.zip.Deflater;

final class TextureDiet {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   static final String[] FOLDERS = new String[]{"aetherhaven/wiki/", "aetherhaven/styleshowcases/"};
   private static boolean started;
   private static int swapped;
   private static long freed;

   private TextureDiet() {
   }

   static synchronized void start(Config var0) {
      if (!started && var0 != null && var0.dropAetherhavenPictures) {
         started = true;

         for(long var4 : new long[]{0L, 4000L, 20000L}) {
            try {
               HytaleServer.get().getTaskScheduler().schedule(TextureDiet::run, var4, TimeUnit.MILLISECONDS);
            } catch (Throwable var7) {
               ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] picture diet could not be scheduled: " + String.valueOf(var7));
            }
         }

      }
   }

   static boolean matches(String var0) {
      if (var0 == null) {
         return false;
      } else {
         String var1 = var0.replace('\\', '/').toLowerCase(Locale.ROOT);
         if (!var1.endsWith(".png")) {
            return false;
         } else {
            for(String var5 : FOLDERS) {
               if (var1.contains(var5)) {
                  return true;
               }
            }

            return false;
         }
      }
   }

   private static synchronized void run() {
      try {
         ArrayList<CommonAssetRegistry.PackAsset> var0 = new ArrayList<>();

         for(var var2 : new ArrayList<>(CommonAssetRegistry.getAllAssets())) {
            for(CommonAssetRegistry.PackAsset var4 : new ArrayList<>(var2)) {
               if (matches(var4.asset().getName())) {
                  var0.add(var4);
               }
            }
         }

         int var9 = 0;
         long var10 = 0L;

         for(CommonAssetRegistry.PackAsset var5 : var0) {
            String var6 = var5.asset().getName();
            byte[] var7 = (byte[])var5.asset().getBlob().get(10L, TimeUnit.SECONDS);
            if (var7.length >= 200 || !isStandIn(var7)) {
               var10 += pixelsOf(var7);
               CommonAssetRegistry.removeCommonAssetByName(var5.pack(), var6);
               CommonAssetRegistry.addCommonAsset(var5.pack(), new StandIn(var6, blankPng(var6)));
               ++var9;
            }
         }

         if (var9 > 0) {
            swapped += var9;
            freed += var10;
            ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] picture diet: " + var9 + " Aetherhaven illustrations (" + String.format(Locale.ROOT, "%.2f", (double)var10 / (double)1000000.0F) + " million pixels) replaced by 1-pixel pictures, so the client's shared texture atlas has room again (settings: dropAetherhavenPictures). Total so far: " + swapped + " pictures, " + String.format(Locale.ROOT, "%.2f", (double)freed / (double)1000000.0F) + " million pixels.");
         } else if (swapped == 0) {
            ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] picture diet: found no Aetherhaven illustrations to replace (yet).");
         }
      } catch (Throwable var8) {
         ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] picture diet failed, nothing changed: " + String.valueOf(var8));
      }

   }

   static boolean isStandIn(byte[] var0) {
      return (new String(var0, StandardCharsets.ISO_8859_1)).contains("aetherwalk-standin");
   }

   static long pixelsOf(byte[] var0) {
      if (var0 != null && var0.length >= 24 && (var0[1] & 255) == 80 && (var0[2] & 255) == 78 && (var0[3] & 255) == 71) {
         long var1 = ((long)var0[16] & 255L) << 24 | ((long)var0[17] & 255L) << 16 | ((long)var0[18] & 255L) << 8 | (long)var0[19] & 255L;
         long var3 = ((long)var0[20] & 255L) << 24 | ((long)var0[21] & 255L) << 16 | ((long)var0[22] & 255L) << 8 | (long)var0[23] & 255L;
         return var1 * var3;
      } else {
         return 0L;
      }
   }

   static byte[] blankPng(String var0) {
      try {
         ByteArrayOutputStream var1 = new ByteArrayOutputStream();
         var1.write(new byte[]{-119, 80, 78, 71, 13, 10, 26, 10});
         chunk(var1, "IHDR", new byte[]{0, 0, 0, 1, 0, 0, 0, 1, 8, 6, 0, 0, 0});
         chunk(var1, "tEXt", ("aetherwalk-standin\u0000" + var0).getBytes(StandardCharsets.ISO_8859_1));
         Deflater var2 = new Deflater(9);
         var2.setInput(new byte[]{0, 0, 0, 0, 0});
         var2.finish();
         byte[] var3 = new byte[64];
         int var4 = var2.deflate(var3);
         var2.end();
         byte[] var5 = new byte[var4];
         System.arraycopy(var3, 0, var5, 0, var4);
         chunk(var1, "IDAT", var5);
         chunk(var1, "IEND", new byte[0]);
         return var1.toByteArray();
      } catch (IOException var6) {
         throw new IllegalStateException(var6);
      }
   }

   private static void chunk(ByteArrayOutputStream var0, String var1, byte[] var2) throws IOException {
      byte[] var3 = var1.getBytes(StandardCharsets.ISO_8859_1);
      var0.write(new byte[]{(byte)(var2.length >>> 24), (byte)(var2.length >>> 16), (byte)(var2.length >>> 8), (byte)var2.length});
      var0.write(var3);
      var0.write(var2);
      CRC32 var4 = new CRC32();
      var4.update(var3);
      var4.update(var2);
      long var5 = var4.getValue();
      var0.write(new byte[]{(byte)((int)(var5 >>> 24)), (byte)((int)(var5 >>> 16)), (byte)((int)(var5 >>> 8)), (byte)((int)var5)});
   }

   static final class StandIn extends CommonAsset {
      private final byte[] bytes;

      StandIn(String var1, byte[] var2) {
         super(var1, var2);
         this.bytes = var2;
      }

      protected CompletableFuture<byte[]> getBlob0() {
         return CompletableFuture.completedFuture(this.bytes);
      }

      // The current CommonAsset also reads a prefix of the blob; serve it from the same bytes.
      protected java.lang.foreign.MemorySegment readBlobPrefix(int length) {
         java.lang.foreign.MemorySegment all = java.lang.foreign.MemorySegment.ofArray(this.bytes);
         return all.byteSize() > (long)length ? all.asSlice(0L, (long)length) : all;
      }
   }
}
