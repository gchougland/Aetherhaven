package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.protocol.packets.interface_.CustomUICommand;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommandType;
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.PatchStyle;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The quest lines (objectives) under the quest titles, drawn from letter pictures so they get the same soft shadow as the
 * season, the clock and the quest titles: each letter QG_xxxx sits over its shadow QS_xxxx.
 * InfoHud.rewrite(uuid, cmds, lang) hands both the commands it adds and the packet's own commands here.
 * A line with a letter we have no picture for (Japanese, Korean, Chinese, Russian...) stays the game's own text with
 * the Year line's shadow copies (#QuestObjS0-3).
 */
final class QuestLetters {
    static final int ROWS = 3;
    static final int SLOTS = 150;              // letters per quest line
    static final int LINE = 17;                // UI px between lines
    static final int MAX_LINES = 3;
    static final int GROW = 3;                 // a shadow picture is its letter grown by 3 UI px on each side
    static final int COPIES = 4;               // the label's shadow copies (#QuestObjS0-3)
    private static final Pattern ROW = Pattern.compile("#QuestRow(\\d+)");
    private static final String KEY = "#QuestObjectives.";

    static final class Row {
        String text, align = "End", before;
        Boolean shown;
        String sent;      // what is drawn now (text|align|width), null = draw again
        int used;         // letter slots in use
    }

    private static final Map<UUID, Row[]> STATE = new ConcurrentHashMap<>();

    private QuestLetters() {}

    static void forget(UUID id) { if (id != null) STATE.remove(id); }

    static CustomUICommand[] quest(CustomUICommand[] extra, CustomUICommand[] orig, UUID id, String lang) {
        try {
            if (id == null) return DiamondHudShadow.quest(extra, orig, lang);
            Row[] rows = STATE.computeIfAbsent(id, k -> { Row[] r = new Row[ROWS]; for (int i = 0; i < ROWS; i++) r[i] = new Row(); return r; });
            if (rebuilt(orig) || rebuilt(extra)) for (Row r : rows) { r.sent = null; r.used = 0; }
            boolean[] touched = new boolean[ROWS];
            scan(orig, rows, touched, lang);
            scan(extra, rows, touched, lang);
            UICommandBuilder ui = null;
            for (int n = 0; n < ROWS; n++) {
                if (!touched[n]) continue;
                if (ui == null) ui = new UICommandBuilder();
                emit(ui, rows[n], n, width(id));
            }
            if (ui == null) return extra;
            CustomUICommand[] more = ui.getCommands();
            if (more == null || more.length == 0) return extra;
            int k = extra == null ? 0 : extra.length;
            CustomUICommand[] out = new CustomUICommand[k + more.length];
            if (k > 0) System.arraycopy(extra, 0, out, 0, k);
            System.arraycopy(more, 0, out, k, more.length);
            return out;
        } catch (RuntimeException e) {
            return extra;   // the quest line as the game draws it is better than no HUD update
        }
    }

    /** the whole HUD was sent again (its .ui appended): every slot is back to hidden */
    private static boolean rebuilt(CustomUICommand[] cmds) {
        if (cmds == null) return false;
        for (CustomUICommand c : cmds)
            if (c != null && c.type == CustomUICommandType.Append && c.text != null && (c.text.contains("InfoHud_Walk.ui") || c.text.contains("AetherhavenHud.ui")))
                return true;
        return false;
    }

    private static void scan(CustomUICommand[] cmds, Row[] rows, boolean[] touched, String lang) {
        if (cmds == null) return;
        for (CustomUICommand c : cmds) {
            if (c == null || c.type != CustomUICommandType.Set || c.selector == null || c.data == null) continue;
            int at = c.selector.indexOf(KEY);
            if (at < 0) continue;
            Matcher m = ROW.matcher(c.selector);
            if (!m.find()) continue;
            int n = Integer.parseInt(m.group(1)) - 1;
            if (n < 0 || n >= ROWS) continue;
            Row r = rows[n];
            r.before = c.selector.substring(0, at);
            String prop = c.selector.substring(at + KEY.length());
            if (prop.equals("TextSpans") || prop.equals("Text")) {
                String words = DialogueWords.plain(c.data, lang);
                if (words == null) continue;
                r.text = words;
            } else if (prop.equals("Visible")) {
                r.shown = c.data.contains("true");
            } else if (prop.equals("Style.HorizontalAlignment")) {
                r.align = c.data.contains("Start") ? "Start" : c.data.contains("Center") ? "Center" : "End";
            } else continue;
            touched[n] = true;
        }
    }

    private static int width(UUID id) {
        try {
            InfoHud.St st = InfoHud.state(id);
            Integer w = st == null ? null : st.qW;
            return (w == null || w < 100 ? 370 : w) - 36;     // #QuestContent has 18 px of padding on each side
        } catch (RuntimeException e) {
            return 334;
        }
    }

    private static boolean drawable(String text) {
        if (text == null) return false;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i); i += Character.charCount(cp);
            if (cp == ' ' || cp == '\n') continue;
            if (QuestFont.index(cp) < 0) return false;
        }
        return true;
    }

    private static void emit(UICommandBuilder ui, Row r, int n, int width) {
        String before = r.before == null ? "#QuestRow" + (n + 1) + " " : r.before;
        String label = before + "#QuestObjectives";
        String group = "#Q" + (n + 1) + "OG";
        if (drawable(r.text)) {
            ui.set(label + ".Visible", false);
            for (int k = 0; k < COPIES; k++) ui.set(before + "#QuestObjS" + k + ".Visible", false);
            ui.set(group + ".Visible", r.shown == null || r.shown);
            String key = r.text + "|" + r.align + "|" + width;
            if (!key.equals(r.sent)) {
                r.used = layout(ui, group, n + 1, r.text, r.align, width, r.used);
                r.sent = key;
            }
        } else {
            ui.set(group + ".Visible", false);
            r.sent = null;
            if (r.shown != null) ui.set(label + ".Visible", r.shown.booleanValue());
            for (int k = 0; k < COPIES; k++) {
                String sel = before + "#QuestObjS" + k + ".";
                if (r.text != null) ui.set(sel + "Text", r.text);
                if (r.shown != null) ui.set(sel + "Visible", r.shown.booleanValue());
                ui.set(sel + "Style.HorizontalAlignment", r.align);
            }
        }
    }

    private static double advance(int cp) {
        if (cp == ' ') return QuestFont.SPACE;
        int i = QuestFont.index(cp);
        return i < 0 ? QuestFont.SPACE : QuestFont.ADV[i];
    }

    private static double measure(String s) {
        double w = 0;
        for (int i = 0; i < s.length(); ) { int cp = s.codePointAt(i); i += Character.charCount(cp); w += advance(cp); }
        return w;
    }

    /** word wrap at the label's width, as many lines as needed (up to MAX_LINES; the rest is cut with an ellipsis) */
    static List<String> lines(String text, double width) {
        List<String> out = new ArrayList<>();
        for (String para : text.split("\n")) {
            String line = "";
            for (String word : para.trim().split(" +")) {
                if (word.isEmpty()) continue;
                // a word wider than the whole line is broken between letters
                while (measure(word) > width && word.length() > 1) {
                    if (!line.isEmpty()) { out.add(line); line = ""; }
                    int cut = word.offsetByCodePoints(0, 1);
                    while (cut < word.length() && measure(word.substring(0, word.offsetByCodePoints(cut, 1))) <= width)
                        cut = word.offsetByCodePoints(cut, 1);
                    out.add(word.substring(0, cut));
                    word = word.substring(cut);
                }
                String next = line.isEmpty() ? word : line + " " + word;
                if (!line.isEmpty() && measure(next) > width) { out.add(line); line = word; }
                else line = next;
            }
            out.add(line);
        }
        if (out.size() > MAX_LINES) {
            List<String> cut = new ArrayList<>(out.subList(0, MAX_LINES));
            String last = cut.get(MAX_LINES - 1);
            while (!last.isEmpty() && measure(last + "…") > width) last = last.substring(0, last.length() - 1);
            cut.set(MAX_LINES - 1, last + "…");
            return cut;
        }
        return out;
    }

    private static int layout(UICommandBuilder ui, String group, int q, String text, String align, int width, int usedBefore) {
        int slot = 0;
        List<String> ls = lines(text, width);
        for (int k = 0; k < ls.size(); k++) {
            String s = ls.get(k);
            double lw = measure(s);
            double x = align.equals("Start") ? 0 : align.equals("Center") ? (width - lw) / 2.0 : width - lw;
            int y = k * LINE;
            for (int i = 0; i < s.length(); ) {
                int cp = s.codePointAt(i); i += Character.charCount(cp);
                int g = cp == ' ' ? -1 : QuestFont.index(cp);
                if (g >= 0 && slot < SLOTS) {
                    int left = (int) Math.round(x + QuestFont.LEFT[g]);
                    String hex = String.format("%04x", cp);
                    String sh = group + " #Q" + q + "Os" + slot, gl = group + " #Q" + q + "Og" + slot;
                    ui.setObject(sh + ".Anchor", box(left - GROW, y - GROW, QuestFont.WIDTH[g] + 2 * GROW, QuestFont.BOX_H + 2 * GROW));
                    ui.setObject(sh + ".Background", new PatchStyle(Value.of("Aetherhaven/AetherWalk/QS_" + hex + ".png")));
                    ui.set(sh + ".Visible", true);
                    ui.setObject(gl + ".Anchor", box(left, y, QuestFont.WIDTH[g], QuestFont.BOX_H));
                    ui.setObject(gl + ".Background", new PatchStyle(Value.of("Aetherhaven/AetherWalk/QG_" + hex + ".png")));
                    ui.set(gl + ".Visible", true);
                    slot++;
                }
                x += advance(cp);
            }
        }
        for (int i = slot; i < Math.max(usedBefore, slot) && i < SLOTS; i++) {
            ui.set(group + " #Q" + q + "Os" + i + ".Visible", false);
            ui.set(group + " #Q" + q + "Og" + i + ".Visible", false);
        }
        return slot;
    }

    private static Anchor box(int left, int top, int w, int h) {
        Anchor a = new Anchor();
        a.setLeft(Value.of(left));
        a.setTop(Value.of(top));
        a.setWidth(Value.of(Math.max(1, w)));
        a.setHeight(Value.of(Math.max(1, h)));
        return a;
    }
}
