package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.protocol.Packet;
import com.hypixel.hytale.protocol.packets.camera.SetServerCamera;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

final class CamWatch {
   private static final Map<UUID, SetServerCamera> FOREIGN = new ConcurrentHashMap<>();
   private static final Map<UUID, Long> BUMP = new ConcurrentHashMap<>();
   private static final Object[] MINE = new Object[32];
   private static int mineAt;
   private static final Map<UUID, String> VIEW = new ConcurrentHashMap<>();
   private static final Map<UUID, String> EXIT = new ConcurrentHashMap<>();
   private static final Map<UUID, String> STYLE = new ConcurrentHashMap<>();
   private static final Map<UUID, String> CONTROLS = new ConcurrentHashMap<>();
   private static volatile Path viewFile;
   private static volatile String MATCH;

   private CamWatch() {
   }

   static synchronized void mine(Packet var0) {
      MINE[mineAt++ & 31] = var0;
   }

   private static synchronized boolean isMine(Packet var0) {
      for(Object var4 : MINE) {
         if (var4 == var0) {
            return true;
         }
      }

      return false;
   }

   static boolean onOutbound(PlayerRef var0, Packet var1) {
      try {
         if (var1 instanceof SetServerCamera var2) {
            if (!isMine(var1)) {
               UUID var3 = var0.getUuid();
               if (var2.cameraSettings == null) {
                  FOREIGN.remove(var3);
               } else {
                  FOREIGN.put(var3, new SetServerCamera(var2));
               }

               BUMP.put(var3, System.currentTimeMillis());
               return false;
            }
         }

         return false;
      } catch (Throwable var4) {
         return false;
      }
   }

   static SetServerCamera foreign(UUID var0) {
      return (SetServerCamera)FOREIGN.get(var0);
   }

   static long lastForeign(UUID var0) {
      Long var1 = (Long)BUMP.get(var0);
      return var1 == null ? 0L : var1;
   }

   static void forget(UUID var0) {
      FOREIGN.remove(var0);
      BUMP.remove(var0);
   }

   static void loadViews(Path var0) {
      viewFile = var0;

      try {
         if (!Files.exists(var0, new LinkOption[0])) {
            return;
         }

         Properties var1 = new Properties();
         InputStream var2 = Files.newInputStream(var0);

         try {
            var1.load(var2);
         } catch (Throwable var6) {
            if (var2 != null) {
               try {
                  var2.close();
               } catch (Throwable var5) {
                  var6.addSuppressed(var5);
               }
            }

            throw var6;
         }

         if (var2 != null) {
            var2.close();
         }

         for(String var3 : var1.stringPropertyNames()) {
            try {
               String var4 = var1.getProperty(var3);
               if (var3.equals("match")) {
                  if (var4 != null && var4.matches("[A-D]")) {
                     MATCH = var4;
                  }
               } else if (var3.endsWith(".style")) {
                  if (!"classic".equals(var4) && !"cinematic".equals(var4)) {
                     if ("storybook".equals(var4)) {
                        STYLE.put(UUID.fromString(var3.substring(0, var3.length() - 6)), "cinematic");
                     }
                  } else {
                     STYLE.put(UUID.fromString(var3.substring(0, var3.length() - 6)), var4);
                  }
               } else if (var3.endsWith(".controls2")) {
                  if ("wheel".equals(var4) || "mouse".equals(var4) || "hybrid".equals(var4) || "auto".equals(var4)) {
                     CONTROLS.put(UUID.fromString(var3.substring(0, var3.length() - 10)), var4);
                  }
               } else if (var3.endsWith(".exit")) {
                  if ("sequence".equals(var4) || "lerp".equals(var4)) {
                     EXIT.put(UUID.fromString(var3.substring(0, var3.length() - 5)), var4);
                  }
               } else if ("first".equals(var4) || "third".equals(var4)) {
                  VIEW.put(UUID.fromString(var3), var4);
               }
            } catch (RuntimeException var7) {
            }
         }
      } catch (IOException | RuntimeException var8) {
      }

   }

   static String match() {
      return MATCH;
   }

   static void setMatch(String var0) {
      MATCH = var0;
      save();
   }

   static String style(UUID var0) {
      return (String)STYLE.get(var0);
   }

   static void setStyle(UUID var0, String var1) {
      if (var1 == null) {
         STYLE.remove(var0);
      } else {
         STYLE.put(var0, var1);
      }

      save();
   }

   static String controls(UUID var0) {
      return (String)CONTROLS.get(var0);
   }

   static void setControls(UUID var0, String var1) {
      if (var1 == null) {
         CONTROLS.remove(var0);
      } else {
         CONTROLS.put(var0, var1);
      }

      save();
   }

   static String view(UUID var0) {
      return (String)VIEW.get(var0);
   }

   static String exitMode(UUID var0) {
      return (String)EXIT.get(var0);
   }

   static void setExitMode(UUID var0, String var1) {
      if (var1 == null) {
         EXIT.remove(var0);
      } else {
         EXIT.put(var0, var1);
      }

      save();
   }

   static void setView(UUID var0, String var1) {
      if (var1 == null) {
         VIEW.remove(var0);
      } else {
         VIEW.put(var0, var1);
      }

      save();
   }

   private static void save() {
      Path var0 = viewFile;
      if (var0 != null) {
         try {
            Properties var1 = new Properties();

            for(var var3 : VIEW.entrySet()) {
               var1.setProperty(((UUID)var3.getKey()).toString(), (String)var3.getValue());
            }

            if (MATCH != null) {
               var1.setProperty("match", MATCH);
            }

            for(var var12 : STYLE.entrySet()) {
               var1.setProperty(String.valueOf(var12.getKey()) + ".style", (String)var12.getValue());
            }

            for(var var13 : CONTROLS.entrySet()) {
               var1.setProperty(String.valueOf(var13.getKey()) + ".controls2", (String)var13.getValue());
            }

            for(var var14 : EXIT.entrySet()) {
               var1.setProperty(String.valueOf(var14.getKey()) + ".exit", (String)var14.getValue());
            }

            if (var0.getParent() != null) {
               Files.createDirectories(var0.getParent());
            }

            OutputStream var11 = Files.newOutputStream(var0);

            try {
               var1.store(var11, "Aetherfolk: the view (first / third person) each player's conversation zoom-out returns to");
            } catch (Throwable var6) {
               if (var11 != null) {
                  try {
                     var11.close();
                  } catch (Throwable var5) {
                     var6.addSuppressed(var5);
                  }
               }

               throw var6;
            }

            if (var11 != null) {
               var11.close();
            }
         } catch (IOException | RuntimeException var7) {
         }
      }

   }
}
