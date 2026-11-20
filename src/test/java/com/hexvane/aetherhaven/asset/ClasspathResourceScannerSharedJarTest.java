package com.hexvane.aetherhaven.asset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Listing the files of the plugin jar must not cut a stream another reader has open on that jar. The class loader's
 * {@code getResourceAsStream} and a {@code jar:} URL connection share ONE cached {@code JarFile} per jar in the JVM;
 * a scan that closes the cached one ended a boot with {@code java.io.IOException: Stream closed} three times on
 * 2026-11-20 (the museum's room task listed its room files while the plugin was still reading its own data).
 */
class ClasspathResourceScannerSharedJarTest {
    @Test
    void aScanLeavesAStreamOpenedBeforeItReadable(@TempDir Path folder) throws Exception {
        Path jar = folder.resolve("plugin.jar");
        byte[] big = "{\"text\":\"".concat("museum ".repeat(40000)).concat("\"}").getBytes(StandardCharsets.UTF_8);
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            out.putNextEntry(new JarEntry("Server/Aetherhaven/ClasspathAnchor.json"));
            out.write("{}".getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
            out.putNextEntry(new JarEntry("Server/Aetherhaven/Museum/Rooms/one.json"));
            out.write("{}".getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
            out.putNextEntry(new JarEntry("Server/Aetherhaven/Speech/long.json"));
            out.write(big);
            out.closeEntry();
        }
        try (URLClassLoader loader = new URLClassLoader(new URL[] {jar.toUri().toURL()}, null)) {
            try (InputStream open = loader.getResourceAsStream("Server/Aetherhaven/Speech/long.json")) {
                assertTrue(open != null && open.read() == '{', "the long file opens");
                List<String> rooms = ClasspathResourceScanner.listJsonFiles(loader, "Server/Aetherhaven/Museum/Rooms/");
                assertEquals(List.of("Server/Aetherhaven/Museum/Rooms/one.json"), rooms);
                // The stream opened before the scan is read to its end after it.
                assertEquals(big.length - 1, open.readAllBytes().length);
            }
            // And the jar still answers afterwards.
            try (InputStream again = loader.getResourceAsStream("Server/Aetherhaven/Museum/Rooms/one.json")) {
                assertEquals("{}", new String(again.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
    }
}
