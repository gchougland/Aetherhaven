package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.protocol.packets.interface_.CustomUICommand;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommandType;
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.PatchStyle;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import java.util.Arrays;
import java.util.function.DoubleFunction;

/** The info HUD's letter shadows. Look: option A (Brandon's pick 2026-12-09), a soft dark copy of each shape like his
 *  "Link... Navi..." reference; the pictures NameShadow_xxxx carry the look.
 *  - InfoHud.applyClock / applyDate / titleCommands call show(...) instead of NameFont.show: season, day, clock, quest titles.
 *  - The Year line and the season diamond follow along (setText / setBool).
 *  - InfoHud.rewrite hands its result to quest(...): the quest line's words are copied to its five dark copies. */
final class DiamondHudShadow {
    static final int SLOTS = 28;        // season / day / clock
    static final int QUEST_SLOTS = 36;  // a quest title (InfoHud.titleCommands uses 36)
    static final int GROW = 3;          // a shadow picture is its letter picture grown by 3 UI px on each side
    static final int QUEST_COPIES = 4;

    private DiamondHudShadow() {}

    /** same as NameFont.show (the clock), then the shadows */
    static void show(UICommandBuilder ui, String group, String prefix, String text, double size, double x, int height, int top, String tint) {
        NameFont.show(ui, group, prefix, text, size, x, height, top, tint);
        shadows(ui, group, prefix, text, size, x, height, top, SLOTS);
    }

    /** same as NameFont.show with the season tint (season and day), then the shadows */
    static void show(UICommandBuilder ui, String group, String prefix, String text, double size, double x, int height, int top, String tint,
                     double from, DoubleFunction<String> shade) {
        NameFont.show(ui, group, prefix, text, size, x, height, top, tint, from, shade);
        shadows(ui, group, prefix, text, size, x, height, top, SLOTS);
    }

    /** same as NameFont.show for a quest title (36 slots), then the shadows */
    static void show(UICommandBuilder ui, String group, String prefix, String text, double size, double x, int height, int top, String tint,
                     double from, DoubleFunction<String> shade, int slots) {
        WIDE.set(Boolean.TRUE);       // quest titles: a little more room between letters and words (debug13)
        try {
            NameFont.show(ui, group, prefix, text, size, x, height, top, tint, from, shade, slots);
            shadows(ui, group, prefix, text, size, x, height, top, Math.min(slots, QUEST_SLOTS));
        } finally {
            WIDE.set(Boolean.FALSE);
        }
    }

    /** NameFont.layout's letter spacing (font units at size 20; NameFont used a fixed 0.6). Quest titles get 1.6, and 2.4
     *  next to a space, so the words sit a little further apart; everything else keeps 0.6. */
    private static final ThreadLocal<Boolean> WIDE = ThreadLocal.withInitial(() -> Boolean.FALSE);
    static final double TRACK = 0.6, TRACK_TITLE = 1.6, TRACK_TITLE_WORD = 2.4;

    static double tracking(int prev, int ch) {
        if (!Boolean.TRUE.equals(WIDE.get())) return TRACK;
        return prev == ' ' || ch == ' ' ? TRACK_TITLE_WORD : TRACK_TITLE;
    }

    /** width of a quest title laid out with the quest-title spacing (InfoHud.titleCommands sizes the title's group with it) */
    static double titleWidth(String text, double size, double max) {
        WIDE.set(Boolean.TRUE);
        try {
            return NameFont.layout(text, size, max).width();
        } finally {
            WIDE.set(Boolean.FALSE);
        }
    }

    static void shadows(UICommandBuilder ui, String group, String prefix, String text, double size, double x, int height, int top, int slots) {
        int i = 0;
        try {
            NameFont.Line line = NameFont.layout(text, size, x);
            int y = (int) Math.round((height - line.height()) / 2.0) + top;          // as NameFont.show places a letter
            int h = (int) Math.round(line.height());
            for (NameFont.Glyph g : line.glyphs()) {
                if (i >= slots) break;
                String sel = group + " #" + prefix + "s" + i;
                Anchor a = new Anchor();
                a.setLeft(Value.of((int) Math.round(g.left()) - GROW));
                a.setTop(Value.of(y - GROW));
                a.setWidth(Value.of(Math.max(1, (int) Math.round(g.width())) + 2 * GROW));
                a.setHeight(Value.of(h + 2 * GROW));
                ui.setObject(sel + ".Anchor", a);
                ui.setObject(sel + ".Background", new PatchStyle(Value.of(String.format("Aetherhaven/AetherWalk/NameShadow_%04x.png", g.ch()))));
                ui.set(sel + ".Visible", true);
                i++;
            }
        } catch (RuntimeException e) {
            // no shadows is better than no letters
        }
        for (; i < slots; i++) ui.set(group + " #" + prefix + "s" + i + ".Visible", false);
    }

    /** InfoHud.applyDate's text: the Year line's four shadow copies get the same words */
    static UICommandBuilder setText(UICommandBuilder ui, String sel, String value) {
        ui.set(sel, value);
        if ("#WYear.Text".equals(sel)) for (int k = 0; k < 4; k++) ui.set("#WYearS" + k + ".Text", value);
        return ui;
    }

    /** InfoHud.applyDate's switches: the diamond's shadow shows with the diamond */
    static UICommandBuilder setBool(UICommandBuilder ui, String sel, boolean value) {
        ui.set(sel, value);
        if ("#WDia.Visible".equals(sel)) ui.set("#WDiaShadow.Visible", value);
        return ui;
    }

    /** InfoHud.rewrite's result: every Set on a quest line (#QuestObjectives) is repeated on its five dark copies:
     *  the words as plain text (so the copies keep their own dark colour), the visibility and the alignment. */
    /** InfoHud.rewrite(uuid, cmds, lang) returns only the commands it ADDS to the packet (null = none); the objective text
     *  itself stays in the packet's own commands. So the shadows are made from both: the packet's commands (orig) and
     *  the added ones (extra), and returned after the added ones. debug5 looked only at the added ones, so no shadow. */
    static CustomUICommand[] quest(CustomUICommand[] extra, CustomUICommand[] orig, String lang) {
        try {
            CustomUICommand[] a = shadows(orig, lang), b = shadows(extra, lang);
            if (a.length == 0 && b.length == 0) return extra;
            int n = extra == null ? 0 : extra.length;
            CustomUICommand[] out = new CustomUICommand[n + a.length + b.length];
            if (n > 0) System.arraycopy(extra, 0, out, 0, n);
            System.arraycopy(a, 0, out, n, a.length);
            System.arraycopy(b, 0, out, n + a.length, b.length);
            return out;
        } catch (RuntimeException e) {
            return extra;
        }
    }

    static CustomUICommand[] quest(CustomUICommand[] cmds, String lang) {
        CustomUICommand[] more = shadows(cmds, lang);
        if (cmds == null || more.length == 0) return cmds;
        CustomUICommand[] out = Arrays.copyOf(cmds, cmds.length + more.length);
        System.arraycopy(more, 0, out, cmds.length, more.length);
        return out;
    }

    private static final CustomUICommand[] NONE = new CustomUICommand[0];

    static CustomUICommand[] shadows(CustomUICommand[] cmds, String lang) {
        if (cmds == null) return NONE;
        try {
            UICommandBuilder ui = null;
            final String key = "#QuestObjectives.";
            for (CustomUICommand c : cmds) {
                if (c == null || c.type != CustomUICommandType.Set || c.selector == null || c.data == null) continue;
                int at = c.selector.indexOf(key);
                if (at < 0) continue;
                String before = c.selector.substring(0, at), prop = c.selector.substring(at + key.length());
                String words = null, align = null;
                Boolean shown = null;
                if (prop.equals("TextSpans") || prop.equals("Text")) {
                    words = DialogueWords.plain(c.data, lang);
                    if (words == null) continue;
                } else if (prop.equals("Visible")) {
                    shown = c.data.contains("true");
                } else if (prop.equals("Style.HorizontalAlignment")) {
                    align = c.data.contains("Start") ? "Start" : c.data.contains("Center") ? "Center" : c.data.contains("End") ? "End" : null;
                    if (align == null) continue;
                } else continue;
                if (ui == null) ui = new UICommandBuilder();
                for (int k = 0; k < QUEST_COPIES; k++) {
                    String sel = before + "#QuestObjS" + k + ".";
                    if (words != null) ui.set(sel + "Text", words);
                    else if (shown != null) ui.set(sel + "Visible", shown.booleanValue());
                    else ui.set(sel + "Style.HorizontalAlignment", align);
                }
            }
            if (ui == null) return NONE;
            CustomUICommand[] more = ui.getCommands();
            return more == null ? NONE : more;
        } catch (RuntimeException e) {
            return NONE;            // the quest line without its shadow is better than no HUD update
        }
    }
}
