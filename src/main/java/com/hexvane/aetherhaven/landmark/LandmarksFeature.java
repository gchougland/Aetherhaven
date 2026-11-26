package com.hexvane.aetherhaven.landmark;

import com.hexvane.aetherhaven.plugin.AetherhavenFeatures;
import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import javax.annotation.Nullable;

/**
 * The {@code Hexvane:Landmarks} switch in the server's mod config. Off means nothing registers, nothing loads or saves
 * {@code landmarks.json} (an existing file is left exactly as it is), every query answers empty and the admin
 * commands say the feature is off.
 */
public final class LandmarksFeature {
    /** Test seam: when set it replaces the server config answer. */
    @Nullable
    private static volatile Boolean forced;

    private LandmarksFeature() {}

    public static boolean enabled() {
        Boolean f = forced;
        return f != null ? f : AetherhavenFeatures.isEnabledInServerConfig(AetherhavenPluginIds.LANDMARKS);
    }

    /** Tests only: force the switch, or pass null to follow the server config again. */
    static void forceForTests(@Nullable Boolean value) {
        forced = value;
    }
}
