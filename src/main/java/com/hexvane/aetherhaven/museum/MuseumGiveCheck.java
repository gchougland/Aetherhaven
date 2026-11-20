package com.hexvane.aetherhaven.museum;

/**
 * The fixer wave's checks for nothing lost and nothing doubled on a placing, a take-back or at the Prep Desk (the checks museumgive and its restart or kill twins).
 * Owner: m2-fix-give. It adds its test commands inside {@link #register} with
 * {@code AetherhavenTestCommand.addFeatureCheck(...)}; MuseumBootstrap already calls this.
 */
public final class MuseumGiveCheck {
    private MuseumGiveCheck() {}

    /** Called once from MuseumBootstrap.register. */
    static void register() {}
}
