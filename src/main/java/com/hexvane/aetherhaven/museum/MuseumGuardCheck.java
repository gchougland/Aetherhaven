package com.hexvane.aetherhaven.museum;

/**
 * The fixer wave's checks for who may change what inside a town's galleries (the check museumguard).
 * Owner: m2-fix-guard. It adds its test commands inside {@link #register} with
 * {@code AetherhavenTestCommand.addFeatureCheck(...)}; MuseumBootstrap already calls this.
 */
public final class MuseumGuardCheck {
    private MuseumGuardCheck() {}

    /** Called once from MuseumBootstrap.register. */
    static void register() {}
}
