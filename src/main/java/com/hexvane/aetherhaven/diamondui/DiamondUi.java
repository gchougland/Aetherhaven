package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.common.plugin.PluginManifest;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.io.adapter.PacketFilter;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.PluginBase;
import com.hypixel.hytale.server.core.plugin.PluginManager;
import java.util.UUID;

public final class DiamondUi {
   private static boolean booted;
   private static PacketFilter camFilter;
   private static PacketFilter uiFilter;
   private static PacketFilter styleOut;
   private static PacketFilter styleIn;
   private static PacketFilter lifeOut;

   private DiamondUi() {
   }

   static boolean aetherfolkInstalled() {
      try {
         for(PluginBase var1 : PluginManager.get().getPlugins()) {
            PluginManifest var2 = var1.getManifest();
            if (var2 != null && "aetherhaven_walk".equalsIgnoreCase(var2.getName())) {
               return true;
            }
         }
      } catch (Throwable var3) {
      }

      return false;
   }

   public static synchronized void boot(JavaPlugin var0) {
      if (!booted) {
         if (!DiamondUi.class.getName().startsWith("com.hexvane.aetherhaven.")) {
            try {
               Class.forName("com.hexvane.aetherhaven.diamondui.DiamondUi", false, DiamondUi.class.getClassLoader());
               ((HytaleLogger.Api)var0.getLogger().atInfo()).log("[Diamond UI] this Aetherhaven already has Diamond UI built in: the separate Diamond UI mod stays idle (you can remove it).");
               return;
            } catch (Throwable var9) {
            }
         }

         if (aetherfolkInstalled()) {
            ((HytaleLogger.Api)var0.getLogger().atInfo()).log("[Diamond UI] Aetherfolk is installed: it draws Diamond UI with these pictures and pages, so Diamond UI itself stays idle.");
         } else {
            booted = true;
            Config var1 = Config.load(var0.getDataDirectory().resolve("diamondui.properties"));
            var1.dialogueEmotes = false;
            var1.dialogueFarewell = false;
            var1.neighbourAnimate = false;
            var1.immersiveNpcs = false;
            AetherhavenWalkPlugin.config = var1;
            var0.getEntityStoreRegistry().registerSystem(new DialogueCamSystem());

            try {
               var0.getEntityStoreRegistry().registerSystem(new TalkLookSystem());
            } catch (Throwable var8) {
               ((HytaleLogger.Api)var0.getLogger().atWarning()).log("[Diamond UI] talking head-turn off: " + String.valueOf(var8));
            }

            TalkLife.loadMet(var0.getDataDirectory().resolve("met-villagers.properties"));

            try {
               var0.getCodecRegistry(Interaction.CODEC).register("AetherWalkDlgPress", DialogueKeys.Press.class, DialogueKeys.Press.CODEC);
               var0.getCodecRegistry(Interaction.CODEC).register("AetherWalkDlgWheel", DialogueKeys.Wheel.class, DialogueKeys.Wheel.CODEC);
            } catch (Throwable var7) {
               ((HytaleLogger.Api)var0.getLogger().atWarning()).log("[Diamond UI] conversation wheel controls off: " + String.valueOf(var7));
            }

            try {
               var0.getEventRegistry().registerGlobal(PlayerDisconnectEvent.class, (var0x) -> {
                  UUID playerId = var0x.getPlayerRef() == null ? null : var0x.getPlayerRef().getUuid();
                  if (playerId != null) {
                     try {
                        CamWatch.forget(playerId);
                     } catch (Throwable var20) {
                     }

                     try {
                        DialogueAnim.drop(playerId);
                     } catch (Throwable var19) {
                     }

                     try {
                        DialogueStyle.forget(playerId);
                     } catch (Throwable var18) {
                     }

                     try {
                        DialogueKeys.forget(playerId);
                     } catch (Throwable var17) {
                     }

                     try {
                        DialogueFx.forget(playerId);
                     } catch (Throwable var16) {
                     }

                     try {
                        TalkLife.end(playerId);
                     } catch (Throwable var15) {
                     }

                     try {
                        InfoHud.drop(playerId);
                     } catch (Throwable var14) {
                     }

                     try {
                        FestivalScreens.forget(playerId);
                     } catch (Throwable var13) {
                     }

                     try {
                        ConstructionStyle.gone(playerId);
                     } catch (Throwable var12) {
                     }

                     try {
                        DialogueFarewell.gone(playerId);
                     } catch (Throwable var11) {
                     }

                     try {
                        CauldronScreens.gone(playerId);
                     } catch (Throwable var10) {
                     }

                     try {
                        DialogueCamSystem.gone(playerId);
                     } catch (Throwable var9) {
                     }

                     try {
                        PlaceTitle.gone(playerId);
                     } catch (Throwable var8) {
                     }

                     try {
                        ManagementStyle.gone(playerId);
                     } catch (Throwable var7) {
                     }

                     try {
                        ProfileStyle.gone(playerId);
                     } catch (Throwable var6) {
                     }

                     try {
                        VillagerCardStyle.gone(playerId);
                     } catch (Throwable var5) {
                     }

                     try {
                        ShopBuy.gone(playerId);
                     } catch (Throwable var4) {
                     }

                     try {
                        UiTest.gone(playerId);
                     } catch (Throwable var3) {
                     }

                  }
               });
            } catch (Throwable var6) {
               ((HytaleLogger.Api)var0.getLogger().atWarning()).log("[Diamond UI] disconnect hook: " + String.valueOf(var6));
            }

            CamWatch.loadViews(var0.getDataDirectory().resolve("dialoguecam-view.properties"));

            try {
               var0.getCommandRegistry().registerCommand(new DuiCommand());
            } catch (Throwable var5) {
               ((HytaleLogger.Api)var0.getLogger().atWarning()).log("[Diamond UI] /dui not registered: " + String.valueOf(var5));
            }

            try {
               camFilter = PacketAdapters.registerOutbound(CamWatch::onOutbound);
            } catch (Throwable var4) {
               ((HytaleLogger.Api)var0.getLogger().atWarning()).log("[Diamond UI] camera watch off: " + String.valueOf(var4));
            }

            DialogueAnim.start();
            DialogueFx.start();

            try {
               uiFilter = PacketAdapters.registerOutbound(DialogueAnim::onOutbound);
               styleOut = PacketAdapters.registerOutbound(DialogueStyle::onOutbound);
               styleIn = PacketAdapters.registerInbound(DialogueStyle::onInbound);
               lifeOut = PacketAdapters.registerOutbound(TalkLife::onOutbound);
            } catch (Throwable var3) {
               ((HytaleLogger.Api)var0.getLogger().atWarning()).log("[Diamond UI] dialogue looks off: " + String.valueOf(var3));
            }

            ((HytaleLogger.Api)var0.getLogger().atInfo()).log("[Diamond UI] loaded: screens, HUDs, dialogue looks and the conversation camera (settings in diamondui.properties, command /dui).");
         }
      }
   }

   public static synchronized void shutdown(JavaPlugin var0) {
      if (booted) {
         try {
            DialogueAnim.stop();
         } catch (Throwable var4) {
         }

         try {
            DialogueFx.stop();
         } catch (Throwable var3) {
         }

         try {
            if (camFilter != null) {
               PacketAdapters.deregisterOutbound(camFilter);
            }

            if (uiFilter != null) {
               PacketAdapters.deregisterOutbound(uiFilter);
            }

            if (styleOut != null) {
               PacketAdapters.deregisterOutbound(styleOut);
            }

            if (styleIn != null) {
               PacketAdapters.deregisterInbound(styleIn);
            }

            if (lifeOut != null) {
               PacketAdapters.deregisterOutbound(lifeOut);
            }
         } catch (Throwable var2) {
         }

      }
   }
}
