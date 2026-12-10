package com.hexvane.aetherhaven.diamondui;

/**
 * Framing maths for the conversation zoom: where a villager's face is and which look direction puts it in the
 * middle of the player's screen. Pure numbers, so it can be tested without a server.
 *
 * <p>Angles follow the game's own convention (PhysicsMath): radians, yaw 0 looks along -Z, yaw = atan2(-dx, -dz),
 * pitch positive looks up, pitch = atan2(dy, horizontal distance). The view direction for (pitch, yaw) is
 * (-sin yaw cos pitch, sin pitch, -cos yaw cos pitch) and the camera's right is (cos yaw, 0, -sin yaw).
 */
final class TalkFraming {
   /** Re-aim when the face has drifted further than this from the middle of the screen. */
   static final double REAIM_RADIANS = Math.toRadians(1.0);

   private TalkFraming() {
   }

   /**
    * Height of the face above the entity's feet. The model's eye height is what the game itself uses for the eyes:
    * {@code Model.createScaledModel} already multiplies it by the model scale and {@code Model.getEyeHeight(ref, ..)}
    * adds the crouch, sitting and sleeping offsets. An {@code EntityScaleComponent} scales the drawn entity on top
    * of that, so it is applied here as well. For the human villagers (parent Player) the eye height, 1.6, is the
    * centre of the game's own Head hit box.
    */
   static double faceHeight(double modelEyeHeight, double entityScale) {
      double s = entityScale > 0.0 && Double.isFinite(entityScale) ? entityScale : 1.0;
      return modelEyeHeight * s;
   }

   /** {pitch, yaw} that look from the eye straight at the target. */
   static float[] lookAt(double ex, double ey, double ez, double tx, double ty, double tz) {
      double dx = tx - ex;
      double dy = ty - ey;
      double dz = tz - ez;
      return new float[]{(float)Math.atan2(dy, Math.hypot(dx, dz)), (float)Math.atan2(-dx, -dz)};
   }

   /**
    * {pitch, yaw} for a camera held at a fixed offset from the eye in the look frame (x to the right, y up,
    * z backwards along the view), so that the camera's view ray passes through the target. This is the camera of
    * a third-person view whose offset is known. With a zero offset it is {@link #lookAt}.
    */
   static float[] aimCameraAt(double ex, double ey, double ez, double offRight, double offUp, double offBack, double tx, double ty, double tz) {
      float[] a = lookAt(ex, ey, ez, tx, ty, tz);
      if (offRight == 0.0 && offUp == 0.0 && offBack == 0.0) {
         return a;
      }

      for(int i = 0; i < 64; ++i) {
         double[] c = cameraPosition(ex, ey, ez, a[0], a[1], offRight, offUp, offBack);
         float[] n = lookAt(c[0], c[1], c[2], tx, ty, tz);
         boolean done = Math.abs(n[0] - a[0]) < 1.0E-6F && Math.abs(n[1] - a[1]) < 1.0E-6F;
         a = n;
         if (done) {
            break;
         }
      }

      return a;
   }

   /** Position of a camera held at (right, up, back) from the eye in the look frame. */
   static double[] cameraPosition(double ex, double ey, double ez, double pitch, double yaw, double offRight, double offUp, double offBack) {
      double[] f = forward(pitch, yaw);
      return new double[]{ex + Math.cos(yaw) * offRight - f[0] * offBack, ey + offUp - f[1] * offBack, ez - Math.sin(yaw) * offRight - f[2] * offBack};
   }

   static double[] forward(double pitch, double yaw) {
      double cp = Math.cos(pitch);
      return new double[]{-Math.sin(yaw) * cp, Math.sin(pitch), -Math.cos(yaw) * cp};
   }

   /**
    * How far the target is from the middle of the screen, measured at the target: {right, up} in blocks, in the
    * camera's frame, for a camera at (cx, cy, cz) looking along (pitch, yaw).
    */
   static double[] miss(double cx, double cy, double cz, double pitch, double yaw, double tx, double ty, double tz) {
      double[] f = forward(pitch, yaw);
      double vx = tx - cx;
      double vy = ty - cy;
      double vz = tz - cz;
      double along = vx * f[0] + vy * f[1] + vz * f[2];
      double px = vx - f[0] * along;
      double py = vy - f[1] * along;
      double pz = vz - f[2] * along;
      double rx = Math.cos(yaw);
      double rz = -Math.sin(yaw);
      double right = px * rx + pz * rz;
      // up = right x forward = (ry*fz - rz*fy, rz*fx - rx*fz, rx*fy - ry*fx), with ry = 0
      double ux = -rz * f[1];
      double uy = rz * f[0] - rx * f[2];
      double uz = rx * f[1];
      double upward = px * ux + py * uy + pz * uz;
      return new double[]{right, upward};
   }

   /** Angle in radians between two look directions. */
   static double angleBetween(double pitchA, double yawA, double pitchB, double yawB) {
      double[] a = forward(pitchA, yawA);
      double[] b = forward(pitchB, yawB);
      double dot = a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
      return Math.acos(Math.max(-1.0, Math.min(1.0, dot)));
   }
}
