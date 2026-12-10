package com.hexvane.aetherhaven.diamondui;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

final class BubbleLines {
   static final int MAX_CHARS = 40;
   static final String[][][] CHATS = new String[][][]{{{"Morning! How are you?", "Fine, and you?", "Can't complain at all.", "Lovely weather, isn't it?"}, {"Have you eaten yet?", "Not yet, I'm starving!", "Then let's find some bread."}, {"You look well today.", "Thanks, I slept nicely.", "Good, the day is young."}, {"Anything fun today?", "Just the usual rounds.", "We should have tea soon.", "I'd like that."}, {"{other}! How are you?", "Good, {other}, and you?", "Never better!"}, {"Morning, {other}!", "Oh, hello {other}!", "Busy day ahead?", "Always is, {other}."}}, {{"Did you hear the news?", "No, tell me everything!", "A stranger came to town.", "You don't say!"}, {"I heard it from the baker.", "That sounds like a tall tale.", "Keep it between us, though."}, {"Someone saw a strange light.", "Where? When?", "Last night, by the hills.", "Oh, how exciting!"}, {"{other}, you won't believe this.", "Try me, {other}.", "The traveler is back!", "Again? Interesting."}, {"Have you seen {town} lately?", "It's growing so fast!", "Who knows what's next."}}, {{"This weather is awful.", "Don't remind me.", "My boots are never dry."}, {"Too much work lately.", "Tell me about it.", "We deserve a long rest."}, {"My back aches all day.", "Mine too, truly.", "Getting old, aren't we?"}, {"Ugh, {other}, what a day.", "I know, {other}, I know.", "Tomorrow will be better."}, {"{town} is getting crowded.", "More neighbours, more noise.", "I suppose that's good."}}};
   static final Map<Mood, List<String>> MOOD;
   static final Map<String, List<String>> JOB;
   static final Map<Mood, List<Line>> SAY;
   static final List<Line> FRIENDLY;
   static final Map<String, List<Line>> JOB_SAY;
   static final List<Line> ACQUAINT;
   static final List<Line> CLOSE;

   private BubbleLines() {
   }

   private static Line l(String var0, String var1, String var2) {
      return new Line(var0, var1, var2);
   }

   static String[] chat(int var0, Random var1) {
      String[][] var2 = CHATS[Math.max(0, Math.min(CHATS.length - 1, var0))];
      return (String[])var2[var1.nextInt(var2.length)].clone();
   }

   static String groupOf(String var0) {
      for(var var2 : MOOD.entrySet()) {
         if (((List)var2.getValue()).contains(var0)) {
            return ((Mood)var2.getKey()).name().toLowerCase(Locale.ROOT);
         }
      }

      for(var var7 : JOB.values()) {
         if (var7.contains(var0)) {
            return "job";
         }
      }

      for(var var8 : SAY.entrySet()) {
         for(Line var4 : var8.getValue()) {
            if (var4.text().equals(var0)) {
               String var10000 = ((Mood)var8.getKey()).name();
               return "say-" + var10000.toLowerCase(Locale.ROOT);
            }
         }
      }

      return "other";
   }

   static Mood mood(float var0, float var1, float var2, boolean var3, float var4, double var5) {
      if (var0 < 35.0F && var5 < 0.55) {
         return BubbleLines.Mood.HUNGRY;
      } else if (var1 < 30.0F && var5 < 0.55) {
         return BubbleLines.Mood.TIRED;
      } else if (var3 && var5 < (double)0.75F) {
         return BubbleLines.Mood.RAIN;
      } else {
         return var2 < 30.0F && var5 < 0.6 ? BubbleLines.Mood.BORED : timeMood(var4);
      }
   }

   static Mood timeMood(float var0) {
      if (var0 >= 0.25F && var0 < 0.33F) {
         return BubbleLines.Mood.MORNING;
      } else if (var0 >= 0.66F && var0 < 0.75F) {
         return BubbleLines.Mood.EVENING;
      } else {
         return !(var0 >= 0.75F) && !(var0 < 0.25F) ? BubbleLines.Mood.DAY : BubbleLines.Mood.NIGHT;
      }
   }

   static String pick(Mood var0, Random var1) {
      var var2 = (List)MOOD.get(var0);
      return (String)var2.get(var1.nextInt(var2.size()));
   }

   static String job(String var0, Random var1) {
      var var2 = forKind(JOB, var0);
      return var2 == null ? null : (String)var2.get(var1.nextInt(var2.size()));
   }

   private static <T> List<T> forKind(Map<String, List<T>> var0, String var1) {
      if (var1 == null) {
         return null;
      } else {
         String var2 = var1.toLowerCase(Locale.ROOT);

         for(var var4 : var0.entrySet()) {
            if (var2.contains((CharSequence)var4.getKey())) {
               return var4.getValue();
            }
         }

         return null;
      }
   }

   static Line forTier(int var0, Random var1) {
      if (var0 == 1 && var1.nextDouble() < 0.3) {
         return (Line)ACQUAINT.get(var1.nextInt(ACQUAINT.size()));
      } else {
         return var0 == 3 && var1.nextDouble() < 0.45 ? (Line)CLOSE.get(var1.nextInt(CLOSE.size())) : null;
      }
   }

   static Line walkBy(float var0, float var1, float var2, boolean var3, float var4, String var5, boolean var6, Random var7) {
      if (var6 && var7.nextDouble() < 0.35) {
         return (Line)FRIENDLY.get(var7.nextInt(FRIENDLY.size()));
      } else {
         Mood var8 = mood(var0, var1, var2, var3, var4, var7.nextDouble());
         boolean var9 = var8 == BubbleLines.Mood.HUNGRY || var8 == BubbleLines.Mood.TIRED || var8 == BubbleLines.Mood.BORED;
         boolean var10 = var4 >= 0.25F && var4 < 0.75F;
         if (!var9 && var10 && var8 != BubbleLines.Mood.RAIN && var7.nextDouble() < 0.4) {
            var var11 = forKind(JOB_SAY, var5);
            if (var11 != null) {
               return (Line)var11.get(var7.nextInt(var11.size()));
            }
         }

         var var12 = (List)SAY.get(var8);
         return (Line)var12.get(var7.nextInt(var12.size()));
      }
   }

   static {
      MOOD = Map.of(BubbleLines.Mood.HUNGRY, List.of("My stomach won't stop growling.", "I hope there's some bread left.", "I could eat a whole pie.", "What's for dinner tonight, I wonder?", "I forgot breakfast again, didn't I?", "Something smells so good.", "It must be nearly time to eat.", "A warm bowl of soup would be nice."), BubbleLines.Mood.TIRED, List.of("I could sleep standing up.", "A long nap sounds perfect.", "My feet hurt after today.", "Just five more minutes of rest.", "I need a good night's sleep.", "I can barely keep my eyes open.", "Where's my bed when I need it?", "What a long day it has been."), BubbleLines.Mood.BORED, List.of("Nothing ever happens around here.", "What should I do next?", "Maybe I'll go for a little walk.", "I wish something exciting happened.", "A song would liven things up.", "I've been standing here so long.", "Maybe I'll find someone to chat with."), BubbleLines.Mood.RAIN, List.of("Rain again, and my boots are soaked.", "I love the rain on the roofs.", "I should have brought a hat.", "Puddles everywhere, watch your step!", "Rain makes everything feel cosy.", "Cold and wet, I need a warm drink.", "The flowers must love this rain."), BubbleLines.Mood.MORNING, List.of("It's going to be a fine day.", "The morning air smells so fresh.", "Up with the sun, let's get going.", "What a lovely sunrise.", "A new day, and I feel ready.", "The town is just waking up."), BubbleLines.Mood.DAY, List.of("Such a nice day today.", "A lovely day to be out and about.", "The sun feels good on my face.", "Not a single cloud in the sky.", "I really like living in {town}.", "A gentle breeze, how perfect.", "A good day for a walk.", "Life is pretty good here."), BubbleLines.Mood.EVENING, List.of("The evening sky is so pretty.", "Almost time to rest.", "What a beautiful sunset.", "Evening already? That went fast.", "Nearly supper time, at last.", "The lanterns will be lit soon."), BubbleLines.Mood.NIGHT, List.of("It's so quiet tonight.", "Look at all those stars.", "Almost time for bed.", "The whole town is asleep.", "I hope nothing creeps around out there.", "Where did the day go?"));
      JOB = Map.ofEntries(Map.entry("farmer", List.of("The crops look good this season.", "The fields are getting dry.", "Time to check on the fields.", "Those weeds keep coming back.")), Map.entry("blacksmith", List.of("Where did I leave my hammer?", "The forge needs more coal.", "One more strike and it's perfect.", "Sparks everywhere in my workshop!")), Map.entry("miner", List.of("I can smell fresh ore down there.", "I hope the tunnels stay safe.", "One more swing, then home.", "I heard a rumble from the mine.")), Map.entry("chef", List.of("This soup needs more salt.", "Is the oven hot enough yet?", "A pinch of thyme does wonders.", "Dinner is almost ready.")), Map.entry("merchant", List.of("Business has been good this week.", "I should count my coins again.", "When will my next customer come?", "My prices are fair today.")), Map.entry("innkeeper", List.of("Fresh beds for every traveller.", "I should wipe down the tables.", "A busy night is ahead.", "Maybe a drink while it's quiet.")), Map.entry("priestess", List.of("May peace be with this town.", "The crystals are humming today.", "A quiet moment is good for the soul.", "The light feels gentle today.")), Map.entry("logger", List.of("That tree looks ready to cut.", "My axe needs sharpening.", "I love the smell of sawdust.", "Never stand under a falling tree!")), Map.entry("rancher", List.of("The animals seem restless today.", "Almost time to feed the herd.", "Good grass in the meadow today.", "The animals like it here.")), Map.entry("florist", List.of("The flowers smell so lovely.", "These flowers need more water.", "Time for a new bouquet.", "Every petal is a little artwork.")), Map.entry("builder", List.of("Measure twice, cut once.", "That wall looks a little crooked.", "I need a few more bricks.", "Every house starts with one beam.")), Map.entry("bard", List.of("A new tune is stuck in my head.", "What rhymes with 'town'?", "I should practise for tonight.", "Every story needs a good song.")), Map.entry("clown", List.of("Nobody laughed at my last joke.", "My juggling is getting better.", "A good laugh cures everything.", "I need a new joke.")));
      SAY = Map.of(BubbleLines.Mood.MORNING, List.of(l("Morning! Lovely day, isn't it?", "Question", "Greet"), l("Up early too, I see.", "Talk", "Greet"), l("Good morning to you!", "Talk", "Greet"), l("Fresh air, fresh start!", "Talk", "Greet"), l("Morning! Sleep well?", "Question", "Greet")), BubbleLines.Mood.DAY, List.of(l("Hello there!", "Talk", "Greet"), l("Nice day for a walk, eh?", "Question", "Greet"), l("Oh, hi! Busy day?", "Question", "Greet"), l("Good to see you around.", "Talk", "Greet"), l("Afternoon! Need anything?", "Question", "Greet"), l("Lovely weather today.", "Talk", "Talk")), BubbleLines.Mood.EVENING, List.of(l("Evening! Heading home?", "Question", "Greet"), l("Good evening to you.", "Talk", "Greet"), l("What a sunset, eh?", "Question", "Talk"), l("Long day? Mine too.", "Sigh", "Talk")), BubbleLines.Mood.NIGHT, List.of(l("Out this late? Be careful.", "Talk", "Talk"), l("Can't sleep either?", "Question", "Talk"), l("Shh, the town's asleep.", "Talk", "Talk"), l("Mind the dark corners.", "Talk", "Talk")), BubbleLines.Mood.RAIN, List.of(l("Wet one today, isn't it?", "Question", "Talk"), l("Don't catch a cold out here!", "Talk", "Talk"), l("Rain, rain, and more rain.", "Sigh", "Sigh"), l("Mind the puddles!", "Laugh", "Laugh")), BubbleLines.Mood.HUNGRY, List.of(l("Got any snacks? I'm starving.", "Stomach", "Question"), l("Is it lunch time yet?", "Question", "Question"), l("Sorry, that was my stomach.", "Stomach", "Laugh")), BubbleLines.Mood.TIRED, List.of(l("Oh, hi... sorry, so sleepy.", "Yawn", "Sigh"), l("Need... a nap...", "Yawn", "Sigh"), l("Long day. Hello though.", "Sigh", "Sigh")), BubbleLines.Mood.BORED, List.of(l("Got any news? It's so quiet.", "Question", "Question"), l("Anything fun going on?", "Question", "Question"), l("Oh good, someone to talk to!", "Laugh", "Greet")));
      FRIENDLY = List.of(l("Hey, good to see you again!", "Laugh", "Greet"), l("There you are! Hello!", "Talk", "Greet"), l("Oh, it's you! Come chat later!", "Laugh", "Greet"), l("What a nice surprise!", "Gasp", "Greet"), l("Hi, friend!", "Talk", "Greet"), l("Hi {player}!", "Talk", "Greet"), l("Oh, {player}! Good to see you!", "Laugh", "Greet"), l("Hey {player}, nice to see you!", "Talk", "Greet"), l("Welcome back to {town}, {player}!", "Laugh", "Greet"), l("{player}! How have you been?", "Question", "Greet"));
      JOB_SAY = Map.ofEntries(Map.entry("farmer", List.of(l("Crops are coming along nicely!", "Work", "Talk"), l("Hoping for rain, honestly.", "Talk", "Talk"))), Map.entry("blacksmith", List.of(l("Mind the sparks!", "Work", "Talk"), l("Need anything forged?", "Question", "Question"))), Map.entry("miner", List.of(l("Struck a good vein today!", "Laugh", "Laugh"), l("Watch out, it's dusty here.", "Work", "Talk"))), Map.entry("chef", List.of(l("Smell that? Dinner soon!", "Laugh", "Talk"), l("Hungry? Come by later.", "Question", "Question"))), Map.entry("merchant", List.of(l("Fair prices today, take a look!", "Talk", "Greet"), l("Need anything? I've got stock.", "Question", "Question"))), Map.entry("innkeeper", List.of(l("Need a bed tonight?", "Question", "Question"), l("Fresh rooms, warm beds!", "Talk", "Greet"))), Map.entry("priestess", List.of(l("Peace be with you.", "Talk", "Greet"), l("May the light guide you.", "Talk", "Greet"))), Map.entry("logger", List.of(l("Stand back, timber!", "Work", "Talk"), l("Good wood around here.", "Talk", "Talk"))), Map.entry("rancher", List.of(l("The herd's in fine shape.", "Talk", "Talk"), l("Careful, they're skittish.", "Work", "Talk"))), Map.entry("florist", List.of(l("Flowers for someone special?", "Question", "Question"), l("Smell these, aren't they lovely?", "Question", "Talk"))), Map.entry("builder", List.of(l("Mind the scaffolding!", "Work", "Talk"), l("Building something big today.", "Talk", "Talk"))), Map.entry("bard", List.of(l("Want to hear a song later?", "Question", "Question"), l("La la la... oh, hello!", "Laugh", "Laugh"))), Map.entry("clown", List.of(l("Wanna hear a joke? No? Okay.", "Laugh", "Laugh"), l("Smile, it's free!", "Laugh", "Laugh"))));
      ACQUAINT = List.of(l("Oh, hello again.", "Talk", "Greet"), l("Nice to see you around.", "Talk", "Greet"), l("Good day to you.", "Talk", "Greet"), l("Settling in all right?", "Question", "Question"));
      CLOSE = List.of(l("There's my favourite person!", "Laugh", "Greet"), l("{player}! Did you eat today?", "Question", "Question"), l("You look tired, {player}. Rest a bit!", "Talk", "Explain"), l("Psst, {player}... I heard something about {town}.", "Talk", "Story"), l("Don't be a stranger, {player}!", "Laugh", "Greet"), l("Still causing trouble, {player}?", "Laugh", "Laugh"));
   }

   static enum Mood {
      HUNGRY,
      TIRED,
      BORED,
      RAIN,
      MORNING,
      DAY,
      EVENING,
      NIGHT;
   }

   static record Line(String text, String voice, String clip) {
   }
}
