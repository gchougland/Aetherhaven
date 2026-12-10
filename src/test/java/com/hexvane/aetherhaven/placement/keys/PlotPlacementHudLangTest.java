package com.hexvane.aetherhaven.placement.keys;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hexvane.aetherhaven.placement.PlotPlacementSession;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** Every text the placement window asks for is in aetherhaven_placement.lang, so the window never shows a raw key. */
class PlotPlacementHudLangTest {
    private static final Path HUD = Path.of("src/main/java/com/hexvane/aetherhaven/placement/keys/PlotPlacementHud.java");
    private static final Path LANG = Path.of("src/main/resources/Server/Languages/en-US/aetherhaven_placement.lang");

    @Test
    void everyKeyTheWindowUsesExists() throws IOException {
        Set<String> lang = new HashSet<>();
        for (String line : Files.readAllLines(LANG, StandardCharsets.UTF_8)) {
            int eq = line.indexOf('=');
            if (eq > 0 && !line.startsWith("#")) {
                lang.add(line.substring(0, eq).trim());
            }
        }
        String source = Files.readString(HUD, StandardCharsets.UTF_8);
        Matcher literal = Pattern.compile("LANG [+] \"([A-Za-z.]+)\"([ \t]*[+])?").matcher(source);
        int checked = 0;
        while (literal.find()) {
            String key = "hud." + literal.group(1);
            if (literal.group(2) != null) {
                // A key finished at run time with a mode's name (mode.move, modeName.walk, row.nudge.overhead...).
                for (PlotPlacementSession.ControlMode mode : PlotPlacementSession.ControlMode.values()) {
                    String full = key + mode.name().toLowerCase();
                    if (key.equals("hud.row.nudge.") && mode == PlotPlacementSession.ControlMode.WALK) {
                        continue; // Walk shows Bring here instead of the nudge row
                    }
                    assertTrue(lang.contains(full), "missing " + full);
                    checked++;
                }
            } else {
                assertTrue(lang.contains(key), "missing " + key);
                checked++;
            }
        }
        // descKey literals passed through action(...)
        Matcher desc = Pattern.compile("\"(row[.][a-z.]+)\"").matcher(source);
        while (desc.find()) {
            String key = "hud." + desc.group(1);
            if (!key.endsWith(".")) {
                assertTrue(lang.contains(key), "missing " + key);
                checked++;
            }
        }
        assertTrue(checked > 15, "the scan found too few keys (" + checked + "); has the window's code changed shape?");
    }
}
