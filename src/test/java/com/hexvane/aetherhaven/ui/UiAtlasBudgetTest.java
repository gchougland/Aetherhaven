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
    /** Sum of width x height over every PNG under Common/UI/Custom (both densities count). */
    private static final long BUDGET_PIXELS = 2_500_000L;
    /** No single UI texture may be larger than this (a 592 x 592 square). */
    private static final long MAX_TEXTURE_PIXELS = 350_000L;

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
                total += pixels;
                count++;
                String line = UI.relativize(png).toString().replace('\\', '/') + " " + size[0] + "x" + size[1];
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
