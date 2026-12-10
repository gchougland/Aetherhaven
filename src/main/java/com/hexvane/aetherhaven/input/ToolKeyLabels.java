package com.hexvane.aetherhaven.input;

import com.hypixel.hytale.protocol.InputKey;
import com.hypixel.hytale.server.core.asset.type.inputaction.InputActionDefinition;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The text on an action's key cap.
 *
 * <p>The client never tells the server which key a player bound (see docs/design/INPUT_ACTIONS_AND_TOOL_KEYS.md,
 * "S1 result"), so for now a cap shows the action's default key from its JSON. A player who rebinds will later be able
 * to calibrate their keys in the Journal; until then their caps show the default.
 */
public final class ToolKeyLabels {
    private ToolKeyLabels() {}

    /** The key cap text for an action, for example {@code "G"} or {@code "Shift + V"}. Empty when it has no default key. */
    @Nonnull
    public static String of(@Nonnull String actionId) {
        InputActionDefinition def = InputActionDefinition.getAssetMap().getAsset(actionId);
        if (def == null || def.isUnknown()) {
            return "";
        }
        InputKey key = def.getKeycode() != null ? def.getKeycode() : def.getScancode();
        return label(key, def.isCtrl(), def.isAlt(), def.isShift());
    }

    /** The modifiers and the key, joined with " + ". Empty when there is no key. */
    @Nonnull
    public static String label(@Nullable InputKey key, boolean ctrl, boolean alt, boolean shift) {
        if (key == null) {
            return "";
        }
        List<String> parts = new ArrayList<>(4);
        if (ctrl) parts.add("Ctrl");
        if (alt) parts.add("Alt");
        if (shift) parts.add("Shift");
        parts.add(keyName(key));
        return String.join(" + ", parts);
    }

    /** A short name for one key, as printed on a key cap. */
    @Nonnull
    public static String keyName(@Nonnull InputKey key) {
        String name = key.name();
        if (name.length() == 1) {
            return name;
        }
        if (name.startsWith("Number")) {
            return name.substring("Number".length());
        }
        if (name.matches("Kp\\d")) {
            return "Num " + name.substring(2);
        }
        return switch (key) {
            case Return -> "Enter";
            case Minus -> "-";
            case Equals -> "=";
            case LeftBracket -> "[";
            case RightBracket -> "]";
            case Backslash -> "\\";
            case Semicolon -> ";";
            case Apostrophe -> "'";
            case Comma -> ",";
            case Period -> ".";
            case CapsLock -> "Caps Lock";
            case PageUp -> "Page Up";
            case PageDown -> "Page Down";
            case Delete -> "Del";
            case Insert -> "Ins";
            case NumLockClear -> "Num Lock";
            case KpDivide -> "Num /";
            case KpMultiply -> "Num *";
            case KpMinus -> "Num -";
            case KpPlus -> "Num +";
            case KpEnter -> "Num Enter";
            case KpPeriod -> "Num .";
            case LCtrl, RCtrl -> "Ctrl";
            case LShift, RShift -> "Shift";
            case LAlt, RAlt -> "Alt";
            case LGui, RGui -> "Win";
            default -> name;
        };
    }
}
