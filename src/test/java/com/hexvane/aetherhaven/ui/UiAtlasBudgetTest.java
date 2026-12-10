package com.hexvane.aetherhaven.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Keeps this pack's share of the client's Custom UI texture atlas small.
 *
 * <p>Why: the client packs the textures under {@code Common/UI/Custom/} of every installed pack (the base game's
 * included, about 17.7 MPx) into one atlas 8192 px wide that grows in height. Past 8192 px high every UI texture renders
 * black on minimum-spec graphics cards, so a player with many mods loses all menus. In late 2026 this pack alone was
 * 9.07 MPx, half the base game; the trim brought it to about 2.4 MPx.
 *
 * <p>Raising the budget is allowed, but deliberately: first shrink or 9-slice what you add (draw at the size it is shown,
 * ship {@code @2x} only for small crisp pieces, use a {@code PatchStyle} with a border for panels, a colour for flat
 * fills, fewer and smaller frames for short sprite animations, and keep website-only pictures out of the pack). If it
 * still does not fit, raise {@link #BUDGET_PIXELS} in the same change and say what the room was spent on.
 */
class UiAtlasBudgetTest {
    private static final Path UI = Path.of("src/main/resources/Common/UI/Custom");
    /**
     * Sum of width x height over every PNG under Common/UI/Custom (both densities count). Raised from 2.5 to 5 MPx on
     * 2026-12-02 for the Diamond UI art (about 2.7 MPx, already trimmed) once it moved into this pack. Halving its
     * {@code @2x} pieces was tested and visibly softened their edges at higher UI scales. 4.0 shipped with 6.12 MPx.
     * Raised to 5.3 MPx on 2026-12-10 for the Diamond UI HUD pass (about 0.35 MPx): the quest objective letters
     * (QG_ @2x, QS_ shadows at 1x, 208 letters each), the season/time letter shadows (NameShadow_, 74 letters, 1x),
     * the journal tab ribbon (two ends and a stretched strip) and the tool panel fades. Soft shadows are 1x; the
     * letters stay @2x because they are read at small sizes.
     */
    private static final long BUDGET_PIXELS = 5_300_000L;
    /** No single UI texture may be larger than this (a 592 x 592 square). */
    private static final long MAX_TEXTURE_PIXELS = 350_000L;
    /**
     * Base-game textures this pack replaces at the same path, with the base game's size in pixels. A replacement takes the
     * base texture's place in the atlas instead of adding to it, so it only has to stay no larger than the base one.
     * BackgroundModal: the base game's 3840 x 1074 modal background redrawn at half size, which saves about 3.1 MPx.
     */
    private static final Map<String, Long> BASE_GAME_OVERRIDES = Map.of(
        "Common/BackgroundModal@2x.png", 3840L * 1074L);

    @Test
    void customUiTexturesStayWithinTheAtlasBudget() throws IOException {
        long total = 0;
        List<String> tooLarge = new ArrayList<>();
        List<String> biggest = new ArrayList<>();
        int count = 0;
        try (Stream<Path> files = Files.walk(UI)) {
            for (Path png : files.filter(p -> p.toString().toLowerCase().endsWith(".png")).sorted().toList()) {
                int[] size = pngSize(png);
                long pixels = (long) size[0] * size[1];
                String rel = UI.relativize(png).toString().replace('\\', '/');
                count++;
                Long base = BASE_GAME_OVERRIDES.get(rel);
                if (base != null) {
                    assertTrue(pixels <= base, rel + " replaces a base-game texture and must not be larger than it");
                    continue;
                }
                total += pixels;
                String line = rel + " " + size[0] + "x" + size[1];
                if (pixels > MAX_TEXTURE_PIXELS) tooLarge.add(line);
                if (pixels >= 100_000) biggest.add(line);
            }
        }
        assertTrue(count > 0, "no textures found under " + UI.toAbsolutePath());
        assertEquals(List.of(), tooLarge, "UI textures above " + MAX_TEXTURE_PIXELS + " px: draw them at their display size");
        assertTrue(total <= BUDGET_PIXELS,
            "Custom UI textures total " + total + " px in " + count + " files, budget " + BUDGET_PIXELS
                + ". See this class's comment before raising it. Largest: " + biggest);
    }

    /** Width and height from the PNG header (IHDR), without decoding the image. */
    private static int[] pngSize(Path png) throws IOException {
        try (InputStream in = Files.newInputStream(png); DataInputStream data = new DataInputStream(in)) {
            byte[] head = new byte[16];
            data.readFully(head);
            assertEquals('I', head[12], png + " is not a PNG");
            assertEquals('H', head[13], png + " is not a PNG");
            return new int[] { data.readInt(), data.readInt() };
        }
    }
}
