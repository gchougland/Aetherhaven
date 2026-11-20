package com.hexvane.aetherhaven.museum;

/**
 * The fixer wave's checks for sleeping, waking and parked sections (the check museumsleep and its restart twin).
 * Owner: m2-fix-sleep. It adds its test commands inside {@link #register} with
 * {@code AetherhavenTestCommand.addFeatureCheck(...)}; MuseumBootstrap already calls this.
 */
public final class MuseumSleepCheck {
    private MuseumSleepCheck() {}

    /** Called once from MuseumBootstrap.register. */
    static void register() {}
}
