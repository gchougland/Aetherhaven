package com.hexvane.aetherhaven.museum;

/**
 * The fixer wave's checks for the Curator's letters reach the player and the Placard buttons work (the check museumletters).
 * Owner: m2-fix-letters. It adds its test commands inside {@link #register} with
 * {@code AetherhavenTestCommand.addFeatureCheck(...)}; MuseumBootstrap already calls this.
 */
public final class MuseumLettersCheck {
    private MuseumLettersCheck() {}

    /** Called once from MuseumBootstrap.register. */
    static void register() {}
}
