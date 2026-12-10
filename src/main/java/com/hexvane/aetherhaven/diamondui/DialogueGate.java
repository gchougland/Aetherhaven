package com.hexvane.aetherhaven.diamondui;

import java.lang.reflect.Field;
import java.util.Map;
import java.util.UUID;

final class DialogueGate {
   private static final int SHOWN = 15;
   private static final long STUCK_NS = 20000000000L;
   private static volatile boolean broken;
   private static volatile Field states;
   private static volatile Field lastK;
   private static volatile Field done;
   private static volatile Field startNs;

   private DialogueGate() {
   }

   static boolean choicesShown(UUID var0) {
      if (broken) {
         return true;
      } else {
         try {
            Field var1 = states;
            if (var1 == null) {
               var1 = DialogueAnim.class.getDeclaredField("STATES");
               var1.setAccessible(true);
               states = var1;
            }

            Object var2 = var1.get((Object)null);
            if (var2 instanceof Map) {
               var var3 = (Map)var2;
               Object var4 = var3.get(var0);
               if (var4 == null) {
                  return true;
               } else {
                  Field var5 = lastK;
                  Field var6 = done;
                  Field var7 = startNs;
                  if (var5 == null || var6 == null || var7 == null) {
                     var var8 = var4.getClass();
                     var5 = var8.getDeclaredField("lastK");
                     var6 = var8.getDeclaredField("done");
                     var7 = var8.getDeclaredField("startNs");
                     var5.setAccessible(true);
                     var6.setAccessible(true);
                     var7.setAccessible(true);
                     lastK = var5;
                     done = var6;
                     startNs = var7;
                  }

                  if (var6.getBoolean(var4)) {
                     return true;
                  } else if (System.nanoTime() - var7.getLong(var4) > 20000000000L) {
                     return true;
                  } else {
                     return var5.getInt(var4) >= 15;
                  }
               }
            } else {
               return true;
            }
         } catch (Throwable var9) {
            broken = true;
            return true;
         }
      }
   }
}
