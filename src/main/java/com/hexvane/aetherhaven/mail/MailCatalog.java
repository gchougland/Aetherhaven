package com.hexvane.aetherhaven.mail;

import com.google.gson.Gson;
import com.hexvane.aetherhaven.asset.AetherhavenPackAssetScanner;
import com.hexvane.aetherhaven.asset.ClasspathResourceScanner;
import com.hypixel.hytale.logger.HytaleLogger;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Every letter the villagers can send. Other packs may add their own under the same folder. */
public final class MailCatalog {
    public static final String PATH = "Server/Aetherhaven/Mail/Letters";
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static volatile MailCatalog current = new MailCatalog(List.of());

    private final Map<String, MailLetter> byId;

    public MailCatalog(@Nonnull Collection<MailLetter> letters) {
        List<MailLetter> sorted = new ArrayList<>();
        for (MailLetter letter : letters) {
            if (letter != null && letter.problem() == null) {
                sorted.add(letter);
            }
        }
        sorted.sort(Comparator.comparing(MailLetter::id));
        Map<String, MailLetter> map = new LinkedHashMap<>();
        for (MailLetter letter : sorted) {
            map.put(letter.id(), letter);
        }
        byId = Map.copyOf(map);
        ordered = List.copyOf(map.values());
    }

    private final List<MailLetter> ordered;

    /** The letters loaded at the last catalog reload. */
    @Nonnull
    public static MailCatalog get() {
        return current;
    }

    public static void reload(@Nonnull ClassLoader loader) {
        current = load(loader);
    }

    @Nonnull
    public List<MailLetter> all() {
        return ordered;
    }

    @Nullable
    public MailLetter byId(@Nonnull String id) {
        return byId.get(id);
    }

    @Nonnull
    public static MailCatalog load(@Nonnull ClassLoader loader) {
        List<MailLetter> letters = new ArrayList<>();
        for (String path : ClasspathResourceScanner.listJsonFiles(loader, PATH + "/")) {
            try (InputStream in = loader.getResourceAsStream(path)) {
                if (in != null) {
                    read(in, letters, path);
                }
            } catch (Exception ex) {
                LOG.atWarning().withCause(ex).log("Unable to read letter %s", path);
            }
        }
        for (var file : AetherhavenPackAssetScanner.listJsonFilesUnderAllPacks(PATH)) {
            try (InputStream in = Files.newInputStream(file.absolutePath())) {
                read(in, letters, String.valueOf(file.absolutePath()));
            } catch (Exception ex) {
                LOG.atWarning().withCause(ex).log("Unable to read letter %s", file.absolutePath());
            }
        }
        return new MailCatalog(letters);
    }

    static void read(@Nonnull InputStream in, @Nonnull List<MailLetter> letters, @Nonnull String source) {
        MailLetter letter = new Gson().fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), MailLetter.class);
        String problem = letter == null ? "empty file" : letter.problem();
        if (problem == null) {
            letters.add(letter);
        } else {
            LOG.atWarning().log("Ignoring letter %s: %s", source, problem);
        }
    }
}
