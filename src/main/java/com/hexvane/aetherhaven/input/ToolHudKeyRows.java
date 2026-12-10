package com.hexvane.aetherhaven.input;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import javax.annotation.Nonnull;

/**
 * Appends key-cap rows ({@code [G] Switch mode  Place}) into a window.
 *
 * <p>These are new documents ({@code ToolHudKeyRow.ui} and {@code ToolHudKeyRow_Diamond.ui}), separate from the
 * older {@code ToolHudHotkeyRow} rows, which the built-in Diamond runtime rewrites by id and lang key for three tool
 * HUDs. A window choosing these rows picks the Diamond document itself.
 */
public final class ToolHudKeyRows {
    public static final String ROW_UI = "Aetherhaven/ToolHudKeyRow.ui";
    public static final String ROW_UI_DIAMOND = "Aetherhaven/ToolHudKeyRow_Diamond.ui";

    private ToolHudKeyRows() {}

    /**
     * Appends a row for an Aetherhaven input action: its key cap (default key, with any modifier in its own cap), the
     * action's name and {@code description}. Returns the next row index.
     */
    public static int appendAction(
        @Nonnull UICommandBuilder builder,
        @Nonnull String container,
        int index,
        boolean diamond,
        @Nonnull String actionId,
        @Nonnull Message actionName,
        @Nonnull Message description
    ) {
        String label = ToolKeyLabels.of(actionId);
        int split = label.lastIndexOf(" + ");
        String modifier = split < 0 ? "" : label.substring(0, split);
        String key = split < 0 ? label : label.substring(split + 3);
        return appendKeys(builder, container, index, diamond, modifier, key, actionName, description);
    }

    /**
     * Appends a row with literal cap text, for inputs that are not Aetherhaven actions (movement, a mouse button).
     * An empty {@code modifier} hides the modifier cap. Returns the next row index.
     */
    public static int appendKeys(
        @Nonnull UICommandBuilder builder,
        @Nonnull String container,
        int index,
        boolean diamond,
        @Nonnull String modifier,
        @Nonnull String key,
        @Nonnull Message actionName,
        @Nonnull Message description
    ) {
        String row = container + "[" + index + "]";
        builder.append(container, diamond ? ROW_UI_DIAMOND : ROW_UI);
        if (!modifier.isEmpty()) {
            builder.set(row + " #ModCap.Visible", true);
            builder.set(row + " #ModCapLabel.Text", modifier);
        }
        if (key.isEmpty()) {
            builder.set(row + " #KeyCap.Visible", false);
        } else {
            builder.set(row + " #KeyCapLabel.Text", key);
        }
        builder.set(row + " #ActionLabel.TextSpans", actionName);
        builder.set(row + " #DescLabel.TextSpans", description);
        return index + 1;
    }
}
