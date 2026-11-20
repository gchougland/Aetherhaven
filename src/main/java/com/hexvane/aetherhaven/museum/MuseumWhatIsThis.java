package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import javax.annotation.Nonnull;

/**
 * The town dialogue "What is this?" (DESIGN 5.3, Animal Crossing): asked of the Curator with a catalogue item in the
 * hand, it answers with that exhibit's wing, room and hint. OWNER: m2-words (Wave 3). Empty in B0.
 *
 * <p>m2-words registers its dialogue action, id {@link #DIALOGUE_ACTION}, inside {@link #register} with
 * {@code core.getDialogueActionRegistry().register(...)} (as {@code MuseumBootstrap.DIALOGUE_OPEN} is), and writes the
 * dialogue line that uses it. Nobody needs a line in the Bootstrap.
 */
public final class MuseumWhatIsThis {
    /** The dialogue action id the Curator's "What is this?" line calls. */
    public static final String DIALOGUE_ACTION = "museum_what_is_this";

    private MuseumWhatIsThis() {}

    /** Called once from MuseumBootstrap.register during plugin setup. Empty in B0. */
    static void register(@Nonnull AetherhavenPlugin core) {}
}
