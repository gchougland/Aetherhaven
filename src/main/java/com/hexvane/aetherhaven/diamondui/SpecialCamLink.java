package com.hexvane.aetherhaven.diamondui;

import java.lang.reflect.Method;
import java.util.UUID;

final class SpecialCamLink {
   private static volatile boolean tried;
   private static Method owns;
   private static Method suspend;
   private static Method resume;

   private SpecialCamLink() {
   }

   private static boolean init() {
      if (!tried) {
         tried = true;

         try {
            var var0 = Class.forName("dev.specialcam.SpecialCamApi", true, SpecialCamLink.class.getClassLoader());
            owns = var0.getMethod("owns", UUID.class);
            suspend = var0.getMethod("suspend", UUID.class);
            resume = var0.getMethod("resume", UUID.class, Float.TYPE, Long.TYPE, Float.TYPE);
         } catch (Throwable var1) {
            owns = null;
         }
      }

      return owns != null;
   }

   static boolean owns(UUID var0) {
      try {
         return init() && (Boolean)owns.invoke((Object)null, var0);
      } catch (Throwable var2) {
         return false;
      }
   }

   static void suspend(UUID var0) {
      try {
         if (init()) {
            suspend.invoke((Object)null, var0);
         }
      } catch (Throwable var2) {
      }

   }

   static boolean resume(UUID var0, float var1, long var2, float var4) {
      try {
         return init() && (Boolean)resume.invoke((Object)null, var0, var1, var2, var4);
      } catch (Throwable var6) {
         return false;
      }
   }
}
