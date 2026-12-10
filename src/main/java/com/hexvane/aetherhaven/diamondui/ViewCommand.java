package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;

final class ViewCommand extends AbstractPlayerCommand {
   private final RequiredArg<String> arg;

   ViewCommand() {
      super("cam", "Which view the conversation zoom-out returns to: first (first person), third (third person) or auto.");
      this.requireNoPermission();
      this.arg = this.withRequiredArg("view", "wheel, mouse, test, emotes, calibrate, a-d, first, third, auto, lerp, sequence or default", ArgTypes.STRING);
   }

   protected void execute(@Nonnull CommandContext var1, @Nonnull Store<EntityStore> var2, @Nonnull Ref<EntityStore> var3, @Nonnull PlayerRef var4, @Nonnull World var5) {
      String var6 = (String)this.arg.get(var1);
      var6 = var6 == null ? "" : var6.trim().toLowerCase();
      switch (var6) {
         case "first":
         case "1":
         case "firstperson":
            CamWatch.setView(var4.getUuid(), "first");
            var1.sendMessage(Message.raw("[Aetherfolk] After a conversation the camera zooms back to your head (first person)."));
            break;
         case "third":
         case "3":
         case "thirdperson":
            CamWatch.setView(var4.getUuid(), "third");
            var1.sendMessage(Message.raw("[Aetherfolk] After a conversation the camera zooms back to your third person camera."));
            break;
         case "auto":
         case "reset":
            CamWatch.setView(var4.getUuid(), (String)null);
            var1.sendMessage(Message.raw("[Aetherfolk] Back to the default (set by dialogueCamView in the settings file)."));
            break;
         case "sequence":
         case "seq":
            CamWatch.setExitMode(var4.getUuid(), "sequence");
            var1.sendMessage(Message.raw("[Aetherfolk] The zoom out now uses the game's cutscene camera."));
            break;
         case "lerp":
            CamWatch.setExitMode(var4.getUuid(), "lerp");
            var1.sendMessage(Message.raw("[Aetherfolk] The zoom out now glides the live camera (the older method)."));
            break;
         case "classic":
         case "cinematic":
         case "storybook":
            var1.sendMessage(Message.raw("[Aetherfolk] The conversation looks were replaced by one switch: use /af hud on (our look) or /af hud off (Aetherhaven's own)."));
            break;
         case "wheel":
         case "mouse":
         case "hybrid":
            var1.sendMessage(Message.raw("[Aetherfolk] Conversations always use the mouse window now; the wheel and hybrid modes were removed."));
            break;
         case "test":
            TalkZoom.TEST.put(var4.getUuid(), System.currentTimeMillis() + 3000L);
            var1.sendMessage(Message.raw("[Aetherfolk] Zooming in for 3 seconds (look at something), then back out."));
            break;
         case "emotes":
         case "emote":
            String var9 = TalkLife.testEmotes(var4, var5);
            var1.sendMessage(Message.raw("[Aetherfolk] Playing the six conversation emotes " + var9 + ", one every 2.5 seconds: gloom, surprise, angry, sigh, heart, star."));
            break;
         case "calibrate":
         case "cal":
            DialogueCamSystem.startCalibration(var4.getUuid());
            var1.sendMessage(Message.raw("[Aetherfolk] Stand still behind your character and don't touch the mouse for 16 seconds. Watch which copy doesn't move at all compared to the game's camera."));
            break;
         case "a":
         case "b":
         case "c":
         case "d":
            CamWatch.setMatch(var6.toUpperCase());
            var1.sendMessage(Message.raw("[Aetherfolk] Conversations now use copy " + var6.toUpperCase() + " of your camera (for everyone on the server)."));
            break;
         case "default":
            CamWatch.setExitMode(var4.getUuid(), (String)null);
            var1.sendMessage(Message.raw("[Aetherfolk] The zoom out method is back to the default (dialogueCamOutMode in the settings file)."));
            break;
         default:
            var1.sendMessage(Message.raw("[Aetherfolk] Use /af hud on | off (our look or Aetherhaven's own), /af cam test (try the conversation zoom), /af cam emotes (show the six emotes), /af cam calibrate, then /af cam a | b | c | d (which copy of your camera matches it), /af cam first | third | auto (the view to return to) or /af cam sequence | lerp | default (how the zoom out is done)."));
      }

   }
}
