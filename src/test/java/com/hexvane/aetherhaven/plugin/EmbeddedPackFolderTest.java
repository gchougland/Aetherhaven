package com.hexvane.aetherhaven.plugin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** An addon's second asset pack is found the way the base finds its own: in a folder, on the class path, in a jar. */
class EmbeddedPackFolderTest {
    @org.junit.jupiter.api.AfterEach
    void closeJars() {
        AetherhavenEmbeddedSubpluginPacks.closeArchivesForTests();
    }

    private static final ClassLoader NOTHING = new URLClassLoader(new URL[0], null);

    private static void writePack(Path root, String marker) throws IOException {
        Files.createDirectories(root.resolve("Server/Item/Items"));
        Files.writeString(root.resolve("asset-pack.json"), "{\"Group\":\"Test\",\"Name\":\"" + marker + "\"}", StandardCharsets.UTF_8);
        Files.writeString(root.resolve("manifest.json"), "{}", StandardCharsets.UTF_8);
    }

    private static Path jarWithPack(Path dir, String jarName, String folder, String marker) throws IOException {
        Path jar = dir.resolve(jarName);
        try (FileSystem zip = FileSystems.newFileSystem(URI.create("jar:" + jar.toUri()), Map.of("create", "true"))) {
            writePack(zip.getPath("/" + folder), marker);
            // A main pack beside it, as a real mod has: the second pack is not under the root Server folder.
            Files.createDirectories(zip.getPath("/Server"));
        }
        return jar;
    }

    @Test
    void aFolderOfAnExplodedModIsUsedInPlace(@TempDir Path mod) throws IOException {
        writePack(mod.resolve("aetherhaven-pack"), "Exploded");
        Path root = AetherhavenEmbeddedSubpluginPacks.resolvePackRoot(mod, NOTHING, "aetherhaven-pack");
        assertEquals(mod.resolve("aetherhaven-pack").normalize(), root);
    }

    @Test
    void aDevRunFindsTheFolderOnTheAddonsOwnClassPath(@TempDir Path resources, @TempDir Path elsewhere) throws IOException {
        writePack(resources.resolve("aetherhaven-pack"), "ClassPath");
        try (URLClassLoader addonLoader = new URLClassLoader(new URL[] {resources.toUri().toURL()}, null)) {
            Path root = AetherhavenEmbeddedSubpluginPacks.resolvePackRoot(elsewhere, addonLoader, "aetherhaven-pack");
            assertNotNull(root);
            assertTrue(Files.isSameFile(resources.resolve("aetherhaven-pack"), root));
        }
        // The base's own class loader does not see an addon's resources: the addon's loader must be the one asked.
        assertNull(AetherhavenEmbeddedSubpluginPacks.resolvePackRoot(elsewhere, NOTHING, "aetherhaven-pack"));
    }

    @Test
    void aFolderInsideAJarIsReadWithoutCopying(@TempDir Path dir) throws IOException {
        Path jar = jarWithPack(dir, "addon.jar", "aetherhaven-pack", "InJar");
        Path root = AetherhavenEmbeddedSubpluginPacks.resolvePackRoot(jar, NOTHING, "aetherhaven-pack");
        assertNotNull(root);
        assertNotEquals(FileSystems.getDefault(), root.getFileSystem(), "the pack is a directory inside the jar");
        assertTrue(Files.isDirectory(root.resolve("Server")));
        assertTrue(Files.readString(root.resolve("asset-pack.json")).contains("InJar"));
    }

    @Test
    void twoJarsEachGiveTheirOwnPack(@TempDir Path dir) throws IOException {
        Path first = jarWithPack(dir, "first.jar", "aetherhaven-pack", "First");
        Path second = jarWithPack(dir, "second.jar", "aetherhaven-pack", "Second");
        Path a = AetherhavenEmbeddedSubpluginPacks.resolvePackRoot(first, NOTHING, "aetherhaven-pack");
        Path b = AetherhavenEmbeddedSubpluginPacks.resolvePackRoot(second, NOTHING, "aetherhaven-pack");
        assertNotNull(a);
        assertNotNull(b);
        assertTrue(Files.readString(a.resolve("asset-pack.json")).contains("First"));
        assertTrue(Files.readString(b.resolve("asset-pack.json")).contains("Second"));
        // Asking again reuses the open archive.
        Path again = AetherhavenEmbeddedSubpluginPacks.resolvePackRoot(first, NOTHING, "aetherhaven-pack");
        assertNotNull(again);
        assertEquals(a.getFileSystem(), again.getFileSystem());
    }

    @Test
    void aMissingFolderOrOneWithoutServerIsNotAPack(@TempDir Path dir) throws IOException {
        Path jar = jarWithPack(dir, "addon.jar", "aetherhaven-pack", "InJar");
        assertNull(AetherhavenEmbeddedSubpluginPacks.resolvePackRoot(jar, NOTHING, "other-pack"));
        Path mod = Files.createDirectories(dir.resolve("mod"));
        Files.createDirectories(mod.resolve("no-server"));
        assertNull(AetherhavenEmbeddedSubpluginPacks.resolvePackRoot(mod, NOTHING, "no-server"));
    }
}
