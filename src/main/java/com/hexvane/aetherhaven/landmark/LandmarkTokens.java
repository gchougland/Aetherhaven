package com.hexvane.aetherhaven.landmark;

import com.hypixel.hytale.server.core.Message;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The text tokens a dialogue line or a quest step may use for a landmark (design 14.5):
 * <ul>
 *   <li>{@code {landmarkName}}: the type's name, translated for the reader;</li>
 *   <li>{@code {landmarkDirection}}: one of eight compass words, from where the speaker stands;</li>
 *   <li>{@code {landmarkDistance}}: blocks, rounded to the nearest 50 (never below 50).</li>
 * </ul>
 * They are message parameters ({@link Message#param}), so a lang line writes them as it writes any other. North is
 * minus Z and east is plus X, as the engine's own {@code Vector3iUtil.NORTH} and {@code EAST} say.
 *
 * <p>Stage 8 may expose these to addons; nothing here knows about quests.
 */
public final class LandmarkTokens {
    public static final String NAME = "landmarkName";
    public static final String DIRECTION = "landmarkDirection";
    public static final String DISTANCE = "landmarkDistance";
    /** Lang file of the words. */
    public static final String LANG = "aetherhaven_landmarkquests.";
    public static final String UNKNOWN_PLACE_KEY = LANG + "unknownPlace";
    public static final String NEARBY_KEY = LANG + "direction.here";

    /** The eight directions, clockwise from north. */
    public static final String[] DIRECTIONS = {
        "north", "northEast", "east", "southEast", "south", "southWest", "west", "northWest"
    };

    private LandmarkTokens() {}

    /** The compass word for a step of {@code (dx, dz)} blocks, or {@code here} when it is under 1 block. */
    @Nonnull
    public static String direction(double dx, double dz) {
        if (dx * dx + dz * dz < 1.0) {
            return "here";
        }
        // Angle clockwise from north (minus Z): east (plus X) is 90 degrees.
        double degrees = Math.toDegrees(Math.atan2(dx, -dz));
        if (degrees < 0) {
            degrees += 360.0;
        }
        int sector = (int) Math.floor((degrees + 22.5) / 45.0) % 8;
        return DIRECTIONS[sector];
    }

    /** Blocks, rounded to the nearest 50, at least 50. */
    public static int roundedDistance(double dx, double dz) {
        double d = Math.sqrt(dx * dx + dz * dz);
        long rounded = Math.round(d / 50.0) * 50L;
        return (int) Math.max(50L, Math.min(Integer.MAX_VALUE, rounded));
    }

    /**
     * Sets the three tokens on a message for a landmark at {@code (lx, lz)} seen from {@code (fromX, fromZ)}.
     *
     * @param nameKey the landmark type's name key, or null when the place is not known (a plain "an old place")
     */
    @Nonnull
    public static Message apply(
        @Nonnull Message message, @Nullable String nameKey, double lx, double lz, double fromX, double fromZ
    ) {
        double dx = lx - fromX;
        double dz = lz - fromZ;
        String dir = direction(dx, dz);
        return message
            .param(NAME, Message.translation(nameKey != null && !nameKey.isBlank() ? nameKey : UNKNOWN_PLACE_KEY))
            .param(DIRECTION, Message.translation(LANG + "direction." + dir))
            .param(DISTANCE, Integer.toString(roundedDistance(dx, dz)));
    }

    /** Sets the tokens to plain stand-ins, for a line whose landmark cannot be told (none bound, feature off). */
    @Nonnull
    public static Message applyUnknown(@Nonnull Message message) {
        return message
            .param(NAME, Message.translation(UNKNOWN_PLACE_KEY))
            .param(DIRECTION, Message.translation(NEARBY_KEY))
            .param(DISTANCE, "?");
    }

    /** The centre of a landmark's footprint, x and z. */
    @Nonnull
    public static double[] centre(@Nonnull LandmarkRecord r) {
        LandmarkBox b = r.bounds();
        return new double[] {(b.minX() + b.maxX() + 1) / 2.0, (b.minZ() + b.maxZ() + 1) / 2.0};
    }
}
