package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.Locale;
import javax.annotation.Nonnull;

final class BubbleCommand extends AbstractCommandCollection {
   BubbleCommand() {
      super("bubble", "Words above heads: on, off, self, sound, status, say, think (for you); test, walkby, probe, all, thoughts, chat, lines, art, balloon, ride, anchor, gap, band, veil, veiltoward, npcchat, npctalk (operators).");
      this.requireNoPermission();
      this.addSubCommand(new Flag("on", "Show bubbles for you."));
      this.addSubCommand(new Flag("off", "Hide bubbles for you (and yours from you)."));
      this.addSubCommand(new Flag("status", "Say how bubbles are set."));
      this.addSubCommand(new Toggle("self", "See your own bubble: on or off."));
      this.addSubCommand(new Toggle("sound", "The little tick sound of bubbles: on or off."));
      this.addSubCommand(new Say("say", false));
      this.addSubCommand(new Say("think", true));
      this.addSubCommand(new Server("all", "Bubbles for the whole server: on or off (operators)."));
      this.addSubCommand(new Server("thoughts", "Villager thoughts: on or off (operators)."));
      this.addSubCommand(new Server("chat", "Chat messages as bubbles: on or off (operators)."));
      this.addSubCommand(new Server("lines", "Villagers saying a short line to players who come close: on or off (operators)."));
      this.addSubCommand(new Server("art", "A picture behind the words (the soft dark band): on or off (operators)."));
      this.addSubCommand(new Server("balloon", "The 0.61 balloons behind the words instead of the soft band: on or off (operators)."));
      this.addSubCommand(new Test());
      this.addSubCommand(new WalkByTest());
      Probe var1 = new Probe();
      var1.addUsageVariant(new ProbeSized());
      this.addSubCommand(var1);
      this.addSubCommand(new Tune("gap", "No longer used: the words are placed automatically."));
      this.addSubCommand(new Tune("band", "No longer used: the band is placed automatically."));
      this.addSubCommand(new Tune("twoline", "Where the band sits behind two lines of spoken words: blocks lower than the middle (default 0.04); shows a test line over you."));
      this.addSubCommand(new Tune("twolinethought", "The same for a two-line thought (default 0.12); shows a test thought over you."));
      this.addSubCommand(new Server("npcchat", "Villagers who stop for a chat say their lines as speech bubbles: on or off (operators)."));
      this.addSubCommand(new NpcTalkTest());
      this.addSubCommand(new Server("veil", "A see-through beige veil over the words of a thought so they look dim: on or off (operators)."));
      this.addSubCommand(new Tune("veiltoward", "How far from the villager towards you the veil sits, in blocks (operators), default 0; try 0.4 to put it in front of the words."));
      this.addSubCommand(new Server("anchor", "What the band behind the words is tied to: helper (the words, so they move and fade as one) or villager (operators)."));
      this.addSubCommand(new Server("ride", "Old test (operators): on = the words ride on the villager (it stuttered); off = back to sync."));
      this.addSubCommand(new Server("bandonholder", "The band drawn on the words' holder so it sits right on every villager (default on); off = on the villager, the 0.62.53 way (operators)."));
      this.addSubCommand(new Server("selfride", "Your own words ride on your character so they keep up (default on); off = moved by our own packets (operators)."));
      this.addSubCommand(new Server("follow", "How the words keep on the villager (operators): sync (default, in the villager's own movement packets), ride or timer."));
   }

   private static boolean yes(String var0) {
      String var1 = var0 == null ? "" : var0.toLowerCase(Locale.ROOT);
      return var1.equals("on") || var1.equals("true") || var1.equals("yes") || var1.equals("1");
   }

   private static boolean no(String var0) {
      String var1 = var0 == null ? "" : var0.toLowerCase(Locale.ROOT);
      return var1.equals("off") || var1.equals("false") || var1.equals("no") || var1.equals("0");
   }

   private static String state(boolean var0) {
      return var0 ? "on" : "off";
   }

   private static void runProbe(CommandContext var0, Store<EntityStore> var1, World var2, PlayerRef var3, float var4) {
      if (var3.getTransform() == null) {
         var0.sendMessage(Message.raw("[Aetherfolk] No position for you right now."));
      } else {
         try {
            String var10001 = CombatWords.probe(var1, var2, var3, var3.getTransform().getPosition(), var4);
            var0.sendMessage(Message.raw("[Aetherfolk] Probe: " + var10001));
         } catch (Throwable var6) {
            var0.sendMessage(Message.raw("[Aetherfolk] Probe failed: " + String.valueOf(var6)));
         }

      }
   }

   private static final class Flag extends AbstractPlayerCommand {
      private final String what;

      Flag(String var1, String var2) {
         super(var1, var2);
         this.requireNoPermission();
         this.what = var1;
      }

      protected void execute(@Nonnull CommandContext var1, @Nonnull Store<EntityStore> var2, @Nonnull Ref<EntityStore> var3, @Nonnull PlayerRef var4, @Nonnull World var5) {
         switch (this.what) {
            case "on":
               Bubbles.setEnabled(var4.getUuid(), true);
               var1.sendMessage(Message.raw("[Aetherfolk] Bubbles are on for you."));
               break;
            case "off":
               Bubbles.setEnabled(var4.getUuid(), false);
               Bubbles.forgetPlayer(var4.getUuid());
               var1.sendMessage(Message.raw("[Aetherfolk] Bubbles are off for you: you see none, and yours show to nobody."));
               break;
            default:
               Config var8 = AetherhavenWalkPlugin.config();
               String var10001 = BubbleCommand.state(var8.bubbles);
               var1.sendMessage(Message.raw("[Aetherfolk] Bubbles: server " + var10001 + " (chat " + BubbleCommand.state(var8.bubbleChat) + ", villager lines " + BubbleCommand.state(var8.bubbleWalkBy) + " within " + var8.bubbleWalkByRange + " blocks, villager thoughts " + BubbleCommand.state(var8.bubbleThoughts) + ", picture behind the words " + (var8.bubbleArt ? var8.bubbleLook : "off") + "). For you: " + BubbleCommand.state(Bubbles.enabled(var4.getUuid())) + ", your own " + BubbleCommand.state(Bubbles.seesSelf(var4.getUuid())) + ", sound " + BubbleCommand.state(Bubbles.hearsBlips(var4.getUuid())) + ". Showing now: " + Bubbles.active() + ", villager lines said so far: " + WalkBy.spoken + ". Placement: automatic, " + ("ride".equals(var8.bubbleFollow) ? "riding on the villager (test)" : ("timer".equals(var8.bubbleFollow) ? "following on our own timer (0.62.38)" : "moving in the villager's own packets (" + Sync.size() + " now)")) + ", thought veil " + (var8.bubbleVeil ? "on, " + var8.bubbleVeilToward + " towards you" : "off") + ". One voice: " + Voice.size() + " villagers tracked. Work this minute: " + Load.report() + "."));
         }

      }
   }

   private static final class Toggle extends AbstractPlayerCommand {
      private final String what;
      private final RequiredArg<String> arg;

      Toggle(String var1, String var2) {
         super(var1, var2);
         this.requireNoPermission();
         this.what = var1;
         this.arg = this.withRequiredArg("state", "on or off", ArgTypes.STRING);
      }

      protected void execute(@Nonnull CommandContext var1, @Nonnull Store<EntityStore> var2, @Nonnull Ref<EntityStore> var3, @Nonnull PlayerRef var4, @Nonnull World var5) {
         String var6 = (String)this.arg.get(var1);
         if (this.what.equals("anchor")) {
            var1.sendMessage(Message.raw("[Aetherfolk] The band is tied to the words automatically now (0.62.38); there is nothing to set."));
         } else if (this.what.equals("anchor-old")) {
            String var9 = var6 == null ? "" : var6.trim().toLowerCase(Locale.ROOT);
            if (!var9.equals("helper") && !var9.equals("villager")) {
               var1.sendMessage(Message.raw("[Aetherfolk] Use /af bubble anchor helper or /af bubble anchor villager."));
            } else {
               Config var8 = AetherhavenWalkPlugin.config();
               var8.bubbleAnchor = var9;
               var8.persist();
               var1.sendMessage(Message.raw("[Aetherfolk] The band behind the words is now tied to the " + (var9.equals("helper") ? "words (helper)" : "villager") + " for the whole server (saved). New bubbles use it."));
            }
         } else if (!BubbleCommand.yes(var6) && !BubbleCommand.no(var6)) {
            var1.sendMessage(Message.raw("[Aetherfolk] Use /af bubble " + this.what + " on or /af bubble " + this.what + " off."));
         } else {
            boolean var7 = BubbleCommand.yes(var6);
            if (this.what.equals("self")) {
               Bubbles.setSelf(var4.getUuid(), var7);
               if (!var7) {
                  Bubbles.forgetPlayer(var4.getUuid());
               }

               var1.sendMessage(Message.raw("[Aetherfolk] Your own bubble is " + BubbleCommand.state(var7) + " for you (others still see it)."));
            } else {
               Bubbles.setBlips(var4.getUuid(), var7);
               var1.sendMessage(Message.raw("[Aetherfolk] The bubble tick sound is " + BubbleCommand.state(var7) + " for you."));
            }

         }
      }
   }

   private static final class Say extends AbstractPlayerCommand {
      private final boolean thought;
      private final RequiredArg<String> arg;

      Say(String var1, boolean var2) {
         super(var1, var2 ? "Think something above your head." : "Say something in a bubble above your head (also works with the chat bubbles off).");
         this.requireNoPermission();
         this.thought = var2;
         this.arg = this.withRequiredArg("text", "what to show", ArgTypes.GREEDY_STRING);
      }

      protected void execute(@Nonnull CommandContext var1, @Nonnull Store<EntityStore> var2, @Nonnull Ref<EntityStore> var3, @Nonnull PlayerRef var4, @Nonnull World var5) {
         if (!AetherhavenWalkPlugin.config().bubbles) {
            var1.sendMessage(Message.raw("[Aetherfolk] Bubbles are off on this server (/af bubble all on)."));
         } else {
            if (!Bubbles.say(var4, (String)this.arg.get(var1), this.thought)) {
               var1.sendMessage(Message.raw("[Aetherfolk] Could not show it right now."));
            }

         }
      }
   }

   private static final class Server extends AbstractPlayerCommand {
      private final String what;
      private final RequiredArg<String> arg;

      Server(String var1, String var2) {
         super(var1, var2);
         this.what = var1;
         this.arg = this.withRequiredArg("state", "on or off", ArgTypes.STRING);
      }

      protected void execute(@Nonnull CommandContext var1, @Nonnull Store<EntityStore> var2, @Nonnull Ref<EntityStore> var3, @Nonnull PlayerRef var4, @Nonnull World var5) {
         String var6 = (String)this.arg.get(var1);
         if (this.what.equals("follow")) {
            String var11 = var6 == null ? "" : var6.trim().toLowerCase(Locale.ROOT);
            if (!var11.equals("sync") && !var11.equals("ride") && !var11.equals("timer")) {
               var1.sendMessage(Message.raw("[Aetherfolk] /af bubble follow sync|ride|timer (now " + AetherhavenWalkPlugin.config().bubbleFollow + "): sync = the words move in the villager's own movement packets (default), ride = mounted on it, timer = the 0.62.38 way."));
            } else {
               AetherhavenWalkPlugin.config().bubbleFollow = var11;
               AetherhavenWalkPlugin.config().persist();
               var1.sendMessage(Message.raw("[Aetherfolk] Bubbles now follow by " + var11 + " (new bubbles)."));
            }
         } else if (!BubbleCommand.yes(var6) && !BubbleCommand.no(var6)) {
            var1.sendMessage(Message.raw("[Aetherfolk] Use /af bubble " + this.what + " on or /af bubble " + this.what + " off."));
         } else {
            boolean var7 = BubbleCommand.yes(var6);
            Config var8 = AetherhavenWalkPlugin.config();
            switch (this.what) {
               case "all" -> var8.bubbles = var7;
               case "thoughts" -> var8.bubbleThoughts = var7;
               case "lines" -> var8.bubbleWalkBy = var7;
               case "art" -> var8.bubbleArt = var7;
               case "balloon" -> var8.bubbleLook = var7 ? "balloon" : "band";
               case "ride" -> var8.bubbleFollow = var7 ? "ride" : "sync";
               case "selfride" -> var8.bubbleSelfRide = var7;
               case "bandonholder" -> var8.bubbleBandOn = var7 ? "holder" : "villager";
               case "veil" -> var8.bubbleVeil = var7;
               case "npcchat" -> var8.bubbleNpcChat = var7;
               default -> var8.bubbleChat = var7;
            }

            var8.persist();
            String var9 = "";
            if (this.what.equals("veil")) {
               String var10000 = Thoughts.testAll(var2, var5, var4);
               var9 = " Test: " + var10000;
            }

            String var10001 = this.what;
            var1.sendMessage(Message.raw("[Aetherfolk] Bubble setting '" + var10001 + "' is " + BubbleCommand.state(var7) + " for the whole server (saved in the settings file)." + var9));
         }
      }
   }

   private static final class Tune extends AbstractPlayerCommand {
      private final String what;
      private final RequiredArg<Double> arg;

      Tune(String var1, String var2) {
         super(var1, var2);
         this.what = var1;
         this.arg = this.withRequiredArg("value", "a number, e.g. 2.4", ArgTypes.DOUBLE);
      }

      protected void execute(@Nonnull CommandContext var1, @Nonnull Store<EntityStore> var2, @Nonnull Ref<EntityStore> var3, @Nonnull PlayerRef var4, @Nonnull World var5) {
         double var6 = (Double)this.arg.get(var1);
         Config var8 = AetherhavenWalkPlugin.config();
         double var9;
         switch (this.what) {
            case "gap":
            case "band":
               var1.sendMessage(Message.raw("The words and the band are placed automatically now (0.62.38); there is nothing to set."));
               return;
            case "veiltoward":
               var9 = var8.bubbleVeilToward = Math.max((double)-3.0F, Math.min((double)3.0F, var6));
               break;
            case "twoline":
               var9 = var8.bubbleTwoLineSay = Math.max((double)-1.0F, Math.min((double)1.0F, var6));
               break;
            case "twolinethought":
               var9 = var8.bubbleTwoLineThought = Math.max((double)-1.0F, Math.min((double)1.0F, var6));
               break;
            default:
               var9 = var8.bubbleGap;
         }

         var8.persist();
         if (this.what.startsWith("twoline")) {
            boolean var14 = this.what.equals("twolinethought");
            String var15 = var14 ? "Wouldn't mind something hot for a change, honestly." : "I know that Bone Sword. Gave me a fright anyway.";
            if (var4.getTransform() != null) {
               Bubbles.show(var3, var5, var3, var4.getUuid(), var15, var14 ? Bubbles.Kind.THOUGHT : Bubbles.Kind.SAY, false);
            }

            var1.sendMessage(Message.raw("[Aetherfolk] " + this.what + " is now " + var9 + " (saved). Your own two-line " + (var14 ? "thought" : "words") + " are up (/af bubble self on to see them). Raise the number to move the band DOWN, lower it to move it UP."));
         } else {
            String var11 = this.what.equals("veiltoward") ? Thoughts.testAll(var2, var5, var4) : (var4.getTransform() == null ? "no position" : WalkBy.testNearest(var2, var5, var3, var4.getTransform().getPosition()));
            var1.sendMessage(Message.raw("[Aetherfolk] " + this.what + " is now " + var9 + " (saved). Test: " + var11 + (this.what.equals("veiltoward") ? ". Raise the number to bring the veil nearer to you." : ". Raise the number to lift it.")));
         }
      }
   }

   private static final class NpcTalkTest extends AbstractPlayerCommand {
      NpcTalkTest() {
         super("npctalk", "TEST (operators): the two villagers nearest to you say a short chat to each other as speech bubbles.");
      }

      protected void execute(@Nonnull CommandContext var1, @Nonnull Store<EntityStore> var2, @Nonnull Ref<EntityStore> var3, @Nonnull PlayerRef var4, @Nonnull World var5) {
         String var6 = var4.getTransform() == null ? "no position" : WalkBy.testChat(var2, var5, var4.getTransform().getPosition());
         var1.sendMessage(Message.raw("[Aetherfolk] " + var6 + "."));
      }
   }

   private static final class Probe extends AbstractPlayerCommand {
      Probe() {
         super("probe", "TEST (operators): three lines over the nearest NPC through the game's own floating combat text (add a font size, default 40).");
      }

      protected void execute(@Nonnull CommandContext var1, @Nonnull Store<EntityStore> var2, @Nonnull Ref<EntityStore> var3, @Nonnull PlayerRef var4, @Nonnull World var5) {
         BubbleCommand.runProbe(var1, var2, var5, var4, 40.0F);
      }
   }

   private static final class ProbeSized extends AbstractPlayerCommand {
      private final RequiredArg<Double> size;

      ProbeSized() {
         super("TEST (operators): the probe with a font size.");
         this.size = this.withRequiredArg("size", "font size, e.g. 40", ArgTypes.DOUBLE);
      }

      protected void execute(@Nonnull CommandContext var1, @Nonnull Store<EntityStore> var2, @Nonnull Ref<EntityStore> var3, @Nonnull PlayerRef var4, @Nonnull World var5) {
         BubbleCommand.runProbe(var1, var2, var5, var4, (float)Math.max((double)8.0F, Math.min((double)200.0F, (Double)this.size.get(var1))));
      }
   }

   private static final class WalkByTest extends AbstractPlayerCommand {
      WalkByTest() {
         super("walkby", "TEST (operators): the nearest villager within 12 blocks says a short line to you now, with its voice, a gesture and a look.");
      }

      protected void execute(@Nonnull CommandContext var1, @Nonnull Store<EntityStore> var2, @Nonnull Ref<EntityStore> var3, @Nonnull PlayerRef var4, @Nonnull World var5) {
         if (!AetherhavenWalkPlugin.config().bubbles) {
            var1.sendMessage(Message.raw("[Aetherfolk] Bubbles are off on this server (/af bubble all on)."));
         } else if (var4.getTransform() == null) {
            var1.sendMessage(Message.raw("[Aetherfolk] No position for you right now."));
         } else {
            String var10001 = WalkBy.testNearest(var2, var5, var3, var4.getTransform().getPosition());
            var1.sendMessage(Message.raw("[Aetherfolk] Walk-by test: " + var10001));
         }
      }
   }

   private static final class Test extends AbstractPlayerCommand {
      Test() {
         super("test", "TEST (operators): every NPC within 60 blocks thinks something that fits its real state (hunger, energy, weather, time, job).");
      }

      protected void execute(@Nonnull CommandContext var1, @Nonnull Store<EntityStore> var2, @Nonnull Ref<EntityStore> var3, @Nonnull PlayerRef var4, @Nonnull World var5) {
         if (!AetherhavenWalkPlugin.config().bubbles) {
            var1.sendMessage(Message.raw("[Aetherfolk] Bubbles are off on this server (/af bubble all on)."));
         } else {
            String var10001 = Thoughts.testAll(var2, var5, var4);
            var1.sendMessage(Message.raw("[Aetherfolk] Bubble test: " + var10001));
         }
      }
   }
}
