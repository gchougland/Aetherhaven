package com.hexvane.aetherhaven.diamondui;

import java.util.List;
import java.util.Random;

final class ReactLines {
   static final List<BubbleLines.Line> WEAPON = List.of(l("Careful with that!", "Gasp", "Surprise"), l("Cool {item}!", "Laugh", "Greet"), l("Whoa, is that a {item}?", "Question", "Question"), l("Point that somewhere else, please.", "Grumble", "Disagree"));
   static final List<BubbleLines.Line> WEAPON_FRIEND = List.of(l("Cool {item}! Going on an adventure?", "Laugh", "Greet"), l("That {item} suits you.", "Talk", "Agree"), l("Don't swing that near the flowers!", "Laugh", "Laugh"), l("Careful with that {item}, {player}!", "Laugh", "Surprise"));
   static final List<BubbleLines.Line> TOOL = List.of(l("I wonder what's going up here?", "Question", "Question"), l("Building something?", "Question", "Question"), l("Ooh, a project!", "Laugh", "Surprise"), l("Planning a new plot?", "Question", "Question"));
   static final List<BubbleLines.Line> MINE = List.of(l("Off to the mines?", "Question", "Question"), l("Bring me back something shiny!", "Laugh", "Laugh"), l("Mind the cave-ins!", "Talk", "Explain"));
   static final List<BubbleLines.Line> CHOP = List.of(l("Chopping some wood?", "Question", "Question"), l("Leave a few trees standing!", "Laugh", "Laugh"), l("We could use more logs.", "Talk", "Explain"));
   static final List<BubbleLines.Line> DIG = List.of(l("Digging something up?", "Question", "Question"), l("Careful, don't dig up my garden!", "Laugh", "Laugh"), l("Treasure hunting?", "Question", "Question"));
   static final List<BubbleLines.Line> FARM = List.of(l("Working the fields?", "Question", "Question"), l("The soil looks good this year.", "Talk", "Explain"));
   static final List<BubbleLines.Line> CRAFT = List.of(l("Ooh, what are you making?", "Question", "Question"), l("A {item}? Nice work!", "Laugh", "Agree"), l("Handy! Is that a {item}?", "Question", "Question"));
   static final List<BubbleLines.Line> SHOP_GREET = List.of(l("Welcome in!", "Talk", "Greet"), l("Hello! Take your time.", "Talk", "Greet"), l("Come in, come in!", "Laugh", "Greet"), l("Welcome to the best shop in {town}!", "Laugh", "Greet"));
   static final List<BubbleLines.Line> SHOP_GREET_FRIEND = List.of(l("Oh, it's you! Welcome back!", "Laugh", "Greet"), l("My favourite customer!", "Laugh", "Greet"), l("Welcome back, {player}!", "Laugh", "Greet"), l("Hi {player}! Looking for anything?", "Question", "Greet"));
   static final List<BubbleLines.Line> SHOP_PICK = List.of(l("Nice pick!", "Talk", "Agree"), l("That {item} is a good one.", "Talk", "Explain"), l("Interested in the {item}?", "Question", "Question"));
   static final List<BubbleLines.Line> SHOP_THANKS = List.of(l("Thank you! Enjoy your {item}!", "Laugh", "Greet"), l("Thanks for your business!", "Talk", "Greet"), l("Pleasure doing business!", "Laugh", "Agree"), l("Thank you, {player}! Come again!", "Laugh", "Greet"));
   static final List<BubbleLines.Line> SHOP_AD = List.of(l("Come take a look!", "Talk", "Greet"), l("Fresh stock today!", "Laugh", "Explain"), l("Fine {item}, right here!", "Talk", "ShowItem"), l("Step inside, have a look around!", "Talk", "Greet"), l("Finest goods in all of {town}!", "Laugh", "Explain"));
   static final List<BubbleLines.Line> SHOP_AD_SALE = List.of(l("{item} on sale today!", "Laugh", "ShowItem"), l("Sale on {item}! Don't miss it!", "Laugh", "Explain"));
   static final List<BubbleLines.Line> SHOP_SALE = List.of(l("That {item} is on sale today!", "Laugh", "Explain"), l("Good eye, it's on sale!", "Laugh", "ShowItem"));
   static final List<BubbleLines.Line> NEIGHBOUR_HELLO = List.of(l("Hello there!", "Talk", "Greet"), l("Oh! A visitor.", "Gasp", "Surprise"), l("Nice day, isn't it?", "Talk", "Greet"), l("Safe travels!", "Talk", "Greet"));
   static final List<BubbleLines.Line> KWEEBEC_HELLO = List.of(l("Hello, friend of the forest!", "Talk", "Greet"), l("The trees are happy today.", "Laugh", "Greet"), l("Oh! A tall one!", "Gasp", "Surprise"), l("Is {town} treating you well?", "Question", "Question"));
   static final List<String> NEIGHBOUR_THINK = List.of("Hmm, what was I doing?", "I could use a snack.", "{town} is a nice place.", "Lovely weather.", "Where did I put that?");
   static final List<String> KWEEBEC_THINK = List.of("The roots are quiet today...", "I hope the saplings are growing.", "Leaves, leaves, leaves.");

   private ReactLines() {
   }

   private static BubbleLines.Line l(String var0, String var1, String var2) {
      return new BubbleLines.Line(var0, var1, var2);
   }

   static BubbleLines.Line pick(List<BubbleLines.Line> var0, String var1, Random var2) {
      BubbleLines.Line var3 = (BubbleLines.Line)var0.get(var2.nextInt(var0.size()));
      if (var3.text().contains("{item}")) {
         return var1 != null && !var1.isBlank() ? new BubbleLines.Line(var3.text().replace("{item}", var1), var3.voice(), var3.clip()) : pick(var0.stream().filter((var0x) -> !var0x.text().contains("{item}")).toList().isEmpty() ? var0 : var0.stream().filter((var0x) -> !var0x.text().contains("{item}")).toList(), "it", var2);
      } else {
         return var3;
      }
   }
}
