package com.hexvane.aetherhaven.projects;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Each town project shows its own painted card picture; the item icon is only the fallback. */
@Tag("curiosities")
class TownProjectIconsTest {
    private static final Path DATA = Path.of("src/main/resources/Server/Aetherhaven/Projects");
    private static final Path COMMON = Path.of("src/main/resources/Common");

    @Test
    void theCardPictureFallsBackToTheItemWhenNoTextureIsGiven() {
        ProjectDefinition def = new ProjectDefinition();
        def.iconItemId = "Container_Bucket";
        assertNull(def.cardTexture());
        def.iconTexture = "   ";
        assertNull(def.cardTexture(), "a blank texture is no texture");
        def.iconTexture = " Icons/ItemsGenerated/Aetherhaven_Project_Old_Well.png ";
        assertEquals("Icons/ItemsGenerated/Aetherhaven_Project_Old_Well.png", def.cardTexture());
    }

    @Test
    void everyShippedProjectHasItsOwnPaintedPictureThatExistsWithThisExactName() throws IOException {
        List<Path> files;
        try (Stream<Path> s = Files.list(DATA)) {
            files = s.filter(p -> p.toString().endsWith(".json")).sorted().toList();
        }
        assertFalse(files.isEmpty());
        Set<String> seen = new HashSet<>();
        for (Path file : files) {
            ProjectDefinition def;
            try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                def = new Gson().fromJson(r, ProjectDefinition.class);
            }
            String texture = def.cardTexture();
            assertNotNull(texture, def.id + " has no iconTexture");
            assertNotNull(def.iconItemId, def.id + " keeps an iconItemId as the fallback");
            assertTrue(texture.startsWith("Icons/ItemsGenerated/Aetherhaven_Project_") && texture.endsWith(".png"),
                def.id + " picture must be the mod's own: " + texture);
            assertTrue(seen.add(texture), def.id + " shares its picture with another project");
            // Windows forgives a wrong case; the jar and the client do not. Compare the name as listed on disk.
            Path png = COMMON.resolve(texture);
            assertTrue(Files.isRegularFile(png), def.id + " picture is missing: " + png);
            try (Stream<Path> siblings = Files.list(png.getParent())) {
                String name = png.getFileName().toString();
                assertTrue(siblings.anyMatch(p -> p.getFileName().toString().equals(name)), def.id + " picture name differs in case: " + name);
            }
            byte[] head = Files.readAllBytes(png);
            assertTrue(head.length > 24 && head[1] == 'P' && head[2] == 'N' && head[3] == 'G', def.id + " picture is not a PNG");
            int width = ((head[16] & 0xff) << 24) | ((head[17] & 0xff) << 16) | ((head[18] & 0xff) << 8) | (head[19] & 0xff);
            int height = ((head[20] & 0xff) << 24) | ((head[21] & 0xff) << 16) | ((head[22] & 0xff) << 8) | (head[23] & 0xff);
            assertEquals(64, width, def.id + " picture is icon sized");
            assertEquals(64, height, def.id + " picture is icon sized");
        }
    }
}
