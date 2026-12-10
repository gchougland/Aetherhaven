package com.hexvane.aetherhaven.diamondui;

public final class AetherhavenWalkPlugin {
   static volatile Config config = new Config();

   private AetherhavenWalkPlugin() {
   }

   public static Config config() {
      return config;
   }
}
