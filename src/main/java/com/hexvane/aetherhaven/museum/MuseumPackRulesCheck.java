package com.hexvane.aetherhaven.museum;

/**
 * The fixer wave's checks for what a pack's files may and may not do (the check museumpackrules).
 * Owner: m2-fix-packs. It adds its test commands inside {@link #register} with
 * {@code AetherhavenTestCommand.addFeatureCheck(...)}; MuseumBootstrap already calls this.
 */
public final class MuseumPackRulesCheck {
    private MuseumPackRulesCheck() {}

    /** Called once from MuseumBootstrap.register. */
    static void register() {}
}
