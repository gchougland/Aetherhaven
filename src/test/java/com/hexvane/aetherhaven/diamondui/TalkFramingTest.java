package com.hexvane.aetherhaven.diamondui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class TalkFramingTest {
   private static final double PLAYER_EYE = 1.6;
   // Player.json Camera.PositionOffset (vanilla): X -0.35, Y 0.4, Z 2.75
   private static final double TP_RIGHT = -0.35;
   private static final double TP_UP = 0.4;
   private static final double TP_BACK = 2.75;

   @Test
   void faceHeightUsesScaledEyeHeightAndEntityScale() {
      // Model.createScaledModel already multiplies EyeHeight by the model scale: a 0.8 child of a 1.6 human is 1.28.
      assertEquals(1.28, TalkFraming.faceHeight(1.6 * 0.8, 1.0), 1e-9);
      // An EntityScaleComponent scales what is drawn on top of that.
      assertEquals(1.6 * 0.8 * 1.25, TalkFraming.faceHeight(1.6 * 0.8, 1.25), 1e-9);
      // A missing or broken entity scale counts as 1.
      assertEquals(1.4, TalkFraming.faceHeight(1.4, 0.0), 1e-9);
      assertEquals(1.4, TalkFraming.faceHeight(1.4, Double.NaN), 1e-9);
   }

   @Test
   void lookAtFollowsTheGameAngleConvention() {
      // yaw 0 looks along -Z
      float[] a = TalkFraming.lookAt(0, 0, 0, 0, 0, -5);
      assertEquals(0.0, a[0], 1e-6);
      assertEquals(0.0, a[1], 1e-6);
      // a target at -X is a quarter turn: yaw = atan2(-dx, -dz) = atan2(1, 0) = +PI/2
      a = TalkFraming.lookAt(0, 0, 0, -5, 0, 0);
      assertEquals(Math.PI / 2, a[1], 1e-6);
      // above is positive pitch
      a = TalkFraming.lookAt(0, 0, 0, 0, 1, -1);
      assertEquals(Math.PI / 4, a[0], 1e-6);
   }

   @Test
   void firstPersonAimPutsTheFaceInTheMiddle() {
      double[] npcFeet = {3.0, 64.0, -2.0};
      double face = TalkFraming.faceHeight(1.6, 1.0);
      double[] player = {0.5, 64.0, 0.5};
      float[] a = TalkFraming.aimCameraAt(player[0], player[1] + PLAYER_EYE, player[2], 0, 0, 0, npcFeet[0], npcFeet[1] + face, npcFeet[2]);
      double[] m = TalkFraming.miss(player[0], player[1] + PLAYER_EYE, player[2], a[0], a[1], npcFeet[0], npcFeet[1] + face, npcFeet[2]);
      assertEquals(0.0, m[0], 1e-4);
      assertEquals(0.0, m[1], 1e-4);
   }

   @Test
   void thirdPersonAimIsRightForThatCameraAndWrongForTheEye() {
      double[] npcFeet = {0.0, 64.0, -2.5};
      double faceY = npcFeet[1] + 1.6;
      double ex = 0.0;
      double ey = 64.0 + PLAYER_EYE;
      double ez = 0.0;
      float[] a = TalkFraming.aimCameraAt(ex, ey, ez, TP_RIGHT, TP_UP, TP_BACK, npcFeet[0], faceY, npcFeet[2]);
      double[] cam = TalkFraming.cameraPosition(ex, ey, ez, a[0], a[1], TP_RIGHT, TP_UP, TP_BACK);
      double[] fromCamera = TalkFraming.miss(cam[0], cam[1], cam[2], a[0], a[1], npcFeet[0], faceY, npcFeet[2]);
      assertEquals(0.0, fromCamera[0], 1e-3);
      assertEquals(0.0, fromCamera[1], 1e-3);

      // The same angles seen from the eye (a player in first person, which the server cannot tell apart): the view
      // ray is parallel to the camera's, so the face is off the middle by about the camera offset. The face is to
      // the left of the crosshair (the crosshair is on the villager's shoulder) and above it.
      double[] fromEye = TalkFraming.miss(ex, ey, ez, a[0], a[1], npcFeet[0], faceY, npcFeet[2]);
      assertTrue(Math.abs(fromEye[0] - TP_RIGHT) < 0.06, "sideways miss " + fromEye[0]);
      assertTrue(Math.abs(fromEye[1] - TP_UP) < 0.06, "upward miss " + fromEye[1]);
      assertTrue(Math.hypot(fromEye[0], fromEye[1]) > 0.45, "a shoulder-sized miss");
   }

   @Test
   void theOldThirdPersonGuessMissesWorseUpCloseAndFirstPersonAimDoesNot() {
      // Owner's report (2026-12-05): in first person the zoom missed the face, more often when standing close. The
      // old aim used the third-person camera offset unless the view was known to be first person (default "auto"):
      // a fixed miss of about half a block, which is a far bigger angle up close, and the 2x zoom magnifies it.
      double ey = 64.0 + PLAYER_EYE;
      double previousOld = Double.MAX_VALUE;
      for (double d : new double[]{0.8, 1.2, 1.6, 2.5, 4.0, 6.0}) {
         double faceY = 64.0 + 1.6;
         float[] old = TalkFraming.aimCameraAt(0, ey, 0, TP_RIGHT, TP_UP, TP_BACK, 0, faceY, -d);
         double[] oldMiss = TalkFraming.miss(0, ey, 0, old[0], old[1], 0, faceY, -d);
         double oldAngle = Math.toDegrees(Math.atan2(Math.hypot(oldMiss[0], oldMiss[1]), d));
         assertTrue(oldAngle < previousOld, "the old miss grows as the player comes closer, at " + d);
         previousOld = oldAngle;

         float[] fp = TalkFraming.aimCameraAt(0, ey, 0, 0, 0, 0, 0, faceY, -d);
         double[] fpMiss = TalkFraming.miss(0, ey, 0, fp[0], fp[1], 0, faceY, -d);
         assertTrue(Math.hypot(fpMiss[0], fpMiss[1]) < 1e-4, "first-person aim is centred at " + d);
      }
      // at arm's length the old aim was more than a quarter of a 2x-zoomed screen off
      float[] near = TalkFraming.aimCameraAt(0, ey, 0, TP_RIGHT, TP_UP, TP_BACK, 0, 65.6, -1.2);
      double[] m = TalkFraming.miss(0, ey, 0, near[0], near[1], 0, 65.6, -1.2);
      assertTrue(Math.toDegrees(Math.atan2(Math.hypot(m[0], m[1]), 1.2)) > 15.0);
   }

   @Test
   void aMovedPlayerOrVillagerIsAimedAgain() {
      double ey = 64.0 + PLAYER_EYE;
      float[] first = TalkFraming.aimCameraAt(0, ey, 0, 0, 0, 0, 0, 65.6, -3.0);
      // the villager steps half a block to its side after the shot was set
      float[] after = TalkFraming.aimCameraAt(0, ey, 0, 0, 0, 0, 0.5, 65.6, -3.0);
      double stale = Math.hypot(
         TalkFraming.miss(0, ey, 0, first[0], first[1], 0.5, 65.6, -3.0)[0],
         TalkFraming.miss(0, ey, 0, first[0], first[1], 0.5, 65.6, -3.0)[1]);
      assertTrue(stale > 0.45, "the old aim misses the moved face by " + stale);
      assertTrue(TalkFraming.angleBetween(first[0], first[1], after[0], after[1]) > TalkFraming.REAIM_RADIANS);
      double[] m = TalkFraming.miss(0, ey, 0, after[0], after[1], 0.5, 65.6, -3.0);
      assertTrue(Math.hypot(m[0], m[1]) < 0.02);
      // a small sway inside the threshold does not turn the view
      float[] sway = TalkFraming.aimCameraAt(0, ey, 0, 0, 0, 0, 0.02, 65.6, -3.0);
      assertTrue(TalkFraming.angleBetween(first[0], first[1], sway[0], sway[1]) < TalkFraming.REAIM_RADIANS);
   }

   @Test
   void everyZoomHasAFirstPersonVariant() throws Exception {
      for (String zoom : new String[]{"Soft", "Normal", "Close"}) {
         for (String lock : new String[]{"", "_Lock"}) {
            String id = "AetherWalk_TalkZoom_" + zoom + lock + "_FirstPerson";
            String root = read("/Server/Item/RootInteractions/AetherWalk/" + id + ".json");
            assertTrue(root.contains("\"" + id + "_Hold\""), id);
            String hold = read("/Server/Item/Interactions/AetherWalk/" + id + "_Hold.json");
            assertTrue(hold.contains("\"ForcePerspective\": \"FirstPerson\""), id);
            String plain = read("/Server/Item/Interactions/AetherWalk/AetherWalk_TalkZoom_" + zoom + lock + "_Hold.json");
            // Line endings differ between checkouts (core.autocrlf), so compare the text only.
            assertEquals(plain.replace("\"ForcePerspective\": \"None\"", "\"ForcePerspective\": \"FirstPerson\"")
                .replace("\r\n", "\n"), hold.replace("\r\n", "\n"), id);
         }
      }
   }

   private static String read(String path) throws Exception {
      try (InputStream in = TalkFramingTest.class.getResourceAsStream(path)) {
         if (in == null) {
            throw new AssertionError("missing " + path);
         }
         return new String(in.readAllBytes(), StandardCharsets.UTF_8);
      }
   }
}
