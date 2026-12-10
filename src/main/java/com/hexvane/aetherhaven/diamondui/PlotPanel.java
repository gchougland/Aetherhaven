package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.placement.CharterRelocationSession;
import com.hexvane.aetherhaven.placement.PlotPlacementNudgeUtil;
import com.hexvane.aetherhaven.placement.PlotPlacementSession;
import com.hexvane.aetherhaven.placement.PlotPlacementNudgeUtil.Horizontal;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPage;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageEvent;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommand;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommandType;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBinding;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.CustomUIPage;
import com.hypixel.hytale.server.core.entity.entities.player.pages.PageManager;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bson.BsonDocument;
import org.bson.BsonValue;

final class PlotPanel {
   private static final Map<UUID, Integer> STEP = new ConcurrentHashMap<>();
   private static final Map<UUID, Integer> BASE_Y = new ConcurrentHashMap<>();
   private static final Map<UUID, Boolean> BIRDS = new ConcurrentHashMap<>();
   private static final Pattern ACTION = Pattern.compile("\"Action\"\\s*:\\s*\"([A-Za-z0-9]+)\"");

   private PlotPanel() {
   }

   static void gone(UUID var0) {
      if (var0 != null) {
         STEP.remove(var0);
         BASE_Y.remove(var0);
         BIRDS.remove(var0);
      }
   }

   static CustomUICommand[] rewrite(PlayerRef var0, CustomPage var1, boolean var2) {
      return rewrite(var0 == null ? null : var0.getUuid(), var1, var2);
   }

   static CustomUICommand[] rewrite(UUID var0, CustomPage var1, boolean var2) {
      if (var0 != null && var1.commands != null) {
         if (var1.isInitial) {
            BASE_Y.remove(var0);
            STEP.remove(var0);
         }

         UICommandBuilder var3 = new UICommandBuilder();
         boolean var4 = false;
         Boolean var5 = null;
         Boolean var6 = null;
         Boolean var7 = null;
         Integer var8 = null;
         Integer var9 = null;

         for(int var10 = 0; var10 < var1.commands.length; ++var10) {
            CustomUICommand var11 = var1.commands[var10];
            if (var11 != null && var11.type == CustomUICommandType.Set && var11.selector != null) {
               switch (var11.selector) {
                  case "#Summary.TextSpans":
                     String var14 = messageId(var11.data);
                     String var15;
                     if (var14 != null && var14.endsWith("charterrelocation.summary")) {
                        var4 = true;
                        var15 = "Town charter";
                     } else {
                        var15 = stringParam(var11.data, "building");
                     }

                     if (var15 != null) {
                        var11.data = ManagementStyle.textFor(var11.selector, var15);
                     }
                     break;
                  case "#Details.TextSpans":
                     var8 = intParam(var11.data, "sy");
                     var9 = intParam(var11.data, "step");
                     break;
                  case "#BirdsEyeToggle #CheckBox.Value":
                     var5 = bool(var11.data);
                     break;
                  case "#MoveConfirmGroup.Visible":
                     var6 = bool(var11.data);
                     break;
                  case "#PlotTypeDropdown.Visible":
                     var7 = bool(var11.data);
               }
            }
         }

         if (var5 != null) {
            BIRDS.put(var0, var5);
            var3.set("#BirdsEyeToggle #BirdsEyeLabel.TextSpans", Message.raw(var5 ? "Normal view" : "Bird’s-eye"));
            var3.set("#AfPillGlow.Visible", var5);
            var3.set("#AfPillDiaOn.Visible", var5);
            var3.set("#AfPillDiaOff.Visible", !var5);
            var3.set("#AfMoveHint.TextSpans", Message.raw(var5 ? "north is up" : "relative to where you look"));
            String[] var16 = var5 ? new String[]{"North", "South", "West", "East"} : new String[]{"Forward", "Back", "Left", "Right"};
            var3.set("#AfLblF.TextSpans", Message.raw(var16[0]));
            var3.set("#AfLblB.TextSpans", Message.raw(var16[1]));
            var3.set("#AfLblL.TextSpans", Message.raw(var16[2]));
            var3.set("#AfLblR.TextSpans", Message.raw(var16[3]));
         }

         if (var8 != null) {
            Integer var17 = (Integer)BASE_Y.putIfAbsent(var0, var8);
            int var20 = var8 - (var17 == null ? var8 : var17);
            var3.set("#AfHeightValue.TextSpans", Message.raw(var20 > 0 ? "+" + var20 : String.valueOf(var20)));
         }

         if (var9 != null) {
            int var18 = Math.floorMod(var9, 4);

            for(int var21 = 0; var21 < 4; ++var21) {
               var3.set("#AfTurn" + var21 + ".Visible", var21 == var18);
            }

            var3.set("#AfTurnAngle.TextSpans", Message.raw(var18 * 90 + "°"));
         }

         if (var6 != null) {
            var3.set("#AfStepTurn.Visible", !var6);
            var3.set("#CancelButton.Visible", !var6);
         }

         if (var7 != null) {
            var3.set("#AfDdDia.Visible", var7);
         } else if (var4) {
            var3.set("#AfDdDia.Visible", false);
         }

         if (var2) {
            stepPills(var3, (Integer)STEP.getOrDefault(var0, 1));
            UIEventBuilder var19 = new UIEventBuilder();
            var19.addEventBinding(CustomUIEventBindingType.Activating, "#AfStep1", (new EventData()).append("Action", "AfStep1"), false);
            var19.addEventBinding(CustomUIEventBindingType.Activating, "#AfStep5", (new EventData()).append("Action", "AfStep5"), false);
            CustomUIEventBinding[] var22 = var19.getEvents();
            CustomUIEventBinding[] var23 = var1.eventBindings == null ? new CustomUIEventBinding[0] : var1.eventBindings;
            CustomUIEventBinding[] var24 = new CustomUIEventBinding[var23.length + var22.length];
            System.arraycopy(var23, 0, var24, 0, var23.length);
            System.arraycopy(var22, 0, var24, var23.length, var22.length);
            var1.eventBindings = var24;
         }

         return var3.getCommands();
      } else {
         return null;
      }
   }

   private static void stepPills(UICommandBuilder var0, int var1) {
      boolean var2 = var1 == 5;
      var0.set("#AfStep1On.Visible", !var2);
      var0.set("#AfStep1Txt.Visible", !var2);
      var0.set("#AfStep1TxtOff.Visible", var2);
      var0.set("#AfStep5On.Visible", var2);
      var0.set("#AfStep5Txt.Visible", var2);
      var0.set("#AfStep5TxtOff.Visible", !var2);
   }

   static boolean onClick(PlayerRef var0, CustomPageEvent var1) {
      if (var0 != null && var1 != null && var1.data != null) {
         Matcher var2 = ACTION.matcher(var1.data);
         if (!var2.find()) {
            return false;
         } else {
            String var3 = var2.group(1);
            UUID var4 = var0.getUuid();
            switch (var3) {
               case "AfStep1":
               case "AfStep5":
                  int var10 = "AfStep5".equals(var3) ? 5 : 1;
                  STEP.put(var4, var10);
                  onWorld(var0, (var1x, var2x, var3x) -> {
                     CustomUIPage page = var3x.getCustomPage();
                     if (page != null) {
                        UICommandBuilder var5 = new UICommandBuilder();
                        stepPills(var5, var10);
                        var3x.updateLegacyCustomPage(new CustomPage(page.getClass().getName(), false, false, page.getLifetime(), var5.getCommands(), UIEventBuilder.EMPTY_EVENT_BINDING_ARRAY));
                     }
                  });
                  return true;
               case "SnapToLocation":
                  BASE_Y.remove(var4);
                  return false;
               case "MoveXm":
               case "MoveXp":
               case "MoveZm":
               case "MoveZp":
                  if ((Integer)STEP.getOrDefault(var4, 1) != 5) {
                     return false;
                  }

                  PlotPlacementNudgeUtil.Horizontal var10000;
                  switch (var3) {
                     case "MoveXm" -> var10000 = Horizontal.NEG_X;
                     case "MoveXp" -> var10000 = Horizontal.POS_X;
                     case "MoveZm" -> var10000 = Horizontal.NEG_Z;
                     default -> var10000 = Horizontal.POS_Z;
                  }

                  PlotPlacementNudgeUtil.Horizontal var7 = var10000;
                  onWorld(var0, (var4x, var5, var6x) -> {
                     CustomUIPage var7x = var6x.getCustomPage();

                     try {
                        Object var8 = field(var7x, "session");
                        Object var9 = field(var7x, "birdsEyeEnabled");
                        boolean birds;
                        if (var9 instanceof Boolean var11) {
                           birds = var11;
                        } else {
                           birds = (Boolean)BIRDS.getOrDefault(var4, false);
                        }

                        float var16 = PlotPlacementNudgeUtil.getPlayerYawRadians(var4x, var5);

                        for(int var12 = 0; var12 < 4; ++var12) {
                           if (var8 instanceof PlotPlacementSession var13) {
                              PlotPlacementNudgeUtil.nudgeHorizontal(var13, birds, var16, var7);
                           } else if (var8 instanceof CharterRelocationSession var14) {
                              PlotPlacementNudgeUtil.nudgeCharterHorizontal(var14, birds, var16, var7);
                           }
                        }
                     } catch (Throwable var15) {
                        UiDebug.error(var0, "plot step of 5", var15);
                     }

                     var6x.handleLegacyCustomPageEvent(var4x, var5, var1);
                  });
                  return true;
               default:
                  return false;
            }
         }
      } else {
         return false;
      }
   }

   private static void onWorld(PlayerRef var0, OnWorld var1) {
      var var2 = var0.getReference();
      if (var2 != null && var2.isValid()) {
         World var3 = ((EntityStore)var2.getStore().getExternalData()).getWorld();
         var3.execute(() -> {
            if (var2.isValid()) {
               var store = var2.getStore();
               Player var4 = (Player)store.getComponent(var2, Player.getComponentType());
               PageManager var5 = var4 == null ? null : var4.getPageManager();
               if (var5 != null && var5.getCustomPage() != null) {
                  try {
                     var1.run(var2, store, var5);
                  } catch (Throwable var7) {
                     UiDebug.error(var0, "plot placement panel", var7);
                  }

               }
            }
         });
      }
   }

   private static Object field(Object var0, String var1) throws ReflectiveOperationException {
      if (var0 == null) {
         return null;
      } else {
         for(Class<?> var2 = var0.getClass(); var2 != null; var2 = var2.getSuperclass()) {
            try {
               Field var3 = var2.getDeclaredField(var1);
               var3.setAccessible(true);
               return var3.get(var0);
            } catch (NoSuchFieldException ignored) {
            }
         }

         return null;
      }
   }

   private static BsonValue value(String var0) {
      try {
         return var0 == null ? null : BsonDocument.parse(var0).get("0");
      } catch (Throwable var2) {
         return null;
      }
   }

   private static String messageId(String var0) {
      BsonValue var1 = value(var0);
      if (var1 != null && var1.isDocument()) {
         BsonValue var2 = var1.asDocument().get("MessageId");
         return var2 != null && var2.isString() ? var2.asString().getValue() : null;
      } else {
         return null;
      }
   }

   private static BsonValue param(String var0, String var1) {
      BsonValue var2 = value(var0);
      if (var2 != null && var2.isDocument()) {
         BsonValue var3 = var2.asDocument().get("Params");
         return var3 != null && var3.isDocument() ? var3.asDocument().get(var1) : null;
      } else {
         return null;
      }
   }

   private static String stringParam(String var0, String var1) {
      BsonValue var2 = param(var0, var1);
      if (var2 == null) {
         return null;
      } else if (var2.isString()) {
         return var2.asString().getValue();
      } else {
         return var2.isNumber() ? String.valueOf(var2.asNumber().intValue()) : null;
      }
   }

   private static Integer intParam(String var0, String var1) {
      BsonValue var2 = param(var0, var1);
      if (var2 == null) {
         return null;
      } else {
         try {
            if (var2.isNumber()) {
               return var2.asNumber().intValue();
            }

            if (var2.isString()) {
               return Integer.parseInt(var2.asString().getValue().trim());
            }
         } catch (Throwable var4) {
         }

         return null;
      }
   }

   private static Boolean bool(String var0) {
      BsonValue var1 = value(var0);
      return var1 != null && var1.isBoolean() ? var1.asBoolean().getValue() : null;
   }

   private interface OnWorld {
      void run(Ref<EntityStore> var1, Store<EntityStore> var2, PageManager var3);
   }
}
