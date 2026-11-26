package com.hexvane.aetherhaven.api;

import javax.annotation.Nullable;

/**
 * What a dialogue action asks the dialogue to do next. One outcome is shared by every action of a choice, in order;
 * the last request of each kind wins.
 */
public interface DialogueOutcome {
    /** Close the dialogue page once the actions of this choice have run. */
    void setCloseDialogue(boolean closeDialogue);

    /**
     * Work to run on the world thread after the dialogue has closed, such as opening a page of your own. Ask for the
     * close as well ({@link #setCloseDialogue(boolean)}). Null clears it.
     */
    void setAfterClose(@Nullable Runnable afterClose);

    /** Show another node of the same dialogue instead of the one the choice names. Null clears it. */
    void goTo(@Nullable String nodeId);
}