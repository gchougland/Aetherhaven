package com.hexvane.aetherhaven.bridge;

import com.hexvane.aetherhaven.ui.AetherhavenLanguage;
import com.hexvane.aetherhaven.ui.ToolHudHotkeyRows;
import com.hexvane.aetherhaven.ui.ToolKeyPrompts;
import com.hexvane.aetherhaven.ui.ToolKeybindSlot;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.player.hud.CustomUIHud;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The panel shown while the Bridge Builder is held: the steps, and what is marked and planned. Rows name the tool's
 * actions; the game lists the player's own keys for them at the bottom right of the screen (see
 * {@link ToolKeyPrompts}), since a custom HUD cannot show a key.
 */
final class BridgeBuilderHud extends CustomUIHud {
    static final String HUD_KEY = "AetherhavenBridgeBuilder";
    static final String DOCUMENT = "Aetherhaven/BridgeBuilderHud.ui";
    private static final String LANG = "aetherhaven_bridge.hud.";
    private static final String ROWS = "#BridgeRows";

    /** The steps in the order they are used. */
    private static final List<ToolKeybindSlot> STEPS =
        List.of(ToolKeybindSlot.PRIMARY, ToolKeybindSlot.ABILITY1, ToolKeybindSlot.USE, ToolKeybindSlot.SECONDARY);

    BridgeBuilderHud(@Nonnull PlayerRef playerRef) {
        super(playerRef, HUD_KEY, 0);
    }

    @Override
    protected void build(@Nonnull UICommandBuilder commandBuilder) {
        commandBuilder.append(DOCUMENT);
    }

    /** What the panel shows, worked out on the world thread from the player's session. */
    record View(int endsMarked, int span, @Nullable String styleName, @Nullable String cost, boolean free,
                @Nullable Message blocker, boolean building) {}

    void refresh(@Nonnull View view) {
        UICommandBuilder b = new UICommandBuilder();
        commands(b, view);
        update(false, b);
    }

    /** Every command the panel's refresh sends. Kept apart so a check can render exactly what the client gets. */
    static void commands(@Nonnull UICommandBuilder b, @Nonnull View view) {
        b.set("#BridgeHudTitle.TextSpans", Message.translation(LANG + "title"));
        b.set("#BridgeHelp.TextSpans", Message.translation(LANG + "help"));
        String ends = switch (view.endsMarked()) {
            case 0 -> "endsNone";
            case 1 -> "endsOne";
            default -> "endsBoth";
        };
        b.set("#EndsLine.TextSpans", Message.translation(LANG + (view.building() ? "building" : ends)));
        boolean planned = view.span() > 0;
        b.set("#SpanLine.Visible", planned);
        if (planned) {
            b.set("#SpanLine.TextSpans", Message.translation(LANG + "span").param("length", Integer.toString(view.span())));
        }
        b.set("#StyleLine.Visible", view.styleName() != null);
        if (view.styleName() != null) {
            b.set("#StyleLine.TextSpans", Message.translation(LANG + "style").param("style", view.styleName()));
        }
        boolean showCost = planned && (view.free() || view.cost() != null);
        b.set("#CostLine.Visible", showCost);
        if (showCost) {
            b.set("#CostLine.TextSpans", view.free()
                ? Message.translation(LANG + "costFree")
                : Message.translation(LANG + "cost").param("materials", view.cost()));
        }
        b.set("#WarnLine.Visible", planned && view.blocker() != null);
        if (planned && view.blocker() != null) {
            b.set("#WarnLine.TextSpans", view.blocker());
        }
        b.clear(ROWS);
        for (int i = 0; i < STEPS.size(); i++) {
            ToolKeybindSlot slot = STEPS.get(i);
            ToolHudHotkeyRows.appendRow(b, ROWS, i, ToolKeyPrompts.BRIDGE_BUILDER, slot, LANG + "row." + slot.langSuffix());
        }
        ToolHudHotkeyRows.appendWhereKeysRow(b, ROWS, STEPS.size());
    }

    /** A style's name in this player's language. */
    @Nullable
    static String styleName(@Nonnull PlayerRef player, int styleIndex) {
        BridgeStyle style = BridgeStyleCatalog.get().at(styleIndex);
        if (style == null) {
            return null;
        }
        String text = style.nameLangKey() == null ? null : AetherhavenLanguage.message(player, style.nameLangKey());
        return text == null || text.isBlank() ? style.id() : text;
    }
}
