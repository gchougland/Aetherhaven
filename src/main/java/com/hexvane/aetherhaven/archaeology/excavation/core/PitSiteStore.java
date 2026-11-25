package com.hexvane.aetherhaven.archaeology.excavation.core;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The open pits of one world and the finds waiting to be handed over, kept in their own file next to the world's other
 * Aetherhaven data. Not inside the town record on purpose: a pit is filled in even if its town is gone. Every change
 * is written to disk at once (an atomic replace), so the originals of a pit are on disk before the pit is dug.
 */
public final class PitSiteStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** A find that came out while its finder was away, waiting for them. Plain fields for Gson. */
    public static final class HeldFind {
        @Nullable
        public String owner;
        @Nullable
        public String itemId;
        public int count;
        public int condition;

        public HeldFind() {}

        public HeldFind(@Nonnull UUID owner, @Nonnull String itemId, int count, int condition) {
            this.owner = owner.toString();
            this.itemId = itemId;
            this.count = count;
            this.condition = condition;
        }
    }

    /** What the file holds. */
    static final class Data {
        @Nullable
        List<PitSite> sites;
        @Nullable
        List<HeldFind> held;
    }

    @Nonnull
    private final Path file;
    @Nonnull
    private final List<PitSite> sites = new ArrayList<>();
    @Nonnull
    private final List<HeldFind> held = new ArrayList<>();

    private PitSiteStore(@Nonnull Path file) {
        this.file = file;
    }

    /** Reads the file, or starts empty when there is none. A broken file is kept aside and never overwritten silently. */
    @Nonnull
    public static PitSiteStore open(@Nonnull Path file) throws IOException {
        PitSiteStore store = new PitSiteStore(file);
        if (Files.isRegularFile(file)) {
            Data data;
            try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                data = GSON.fromJson(r, Data.class);
            } catch (RuntimeException broken) {
                Files.copy(file, file.resolveSibling(file.getFileName() + ".broken"), StandardCopyOption.REPLACE_EXISTING);
                throw new IOException("unreadable pit file " + file, broken);
            }
            if (data != null) {
                if (data.sites != null) {
                    for (PitSite site : data.sites) {
                        if (site != null && site.hasBoard()) {
                            store.sites.add(site);
                        }
                    }
                }
                if (data.held != null) {
                    for (HeldFind find : data.held) {
                        if (find != null && find.itemId != null && find.owner != null) {
                            store.held.add(find);
                        }
                    }
                }
            }
        }
        return store;
    }

    @Nonnull
    public Path file() {
        return file;
    }

    @Nonnull
    public List<PitSite> sites() {
        return List.copyOf(sites);
    }

    @Nonnull
    public List<HeldFind> held() {
        return List.copyOf(held);
    }

    /** The pit with a cell at this block, or null. */
    @Nullable
    public PitSite siteAt(int x, int y, int z) {
        for (PitSite site : sites) {
            if (site.layout().contains(x, y, z)) {
                return site;
            }
        }
        return null;
    }

    @Nonnull
    public List<PitLayout> layouts() {
        List<PitLayout> out = new ArrayList<>();
        for (PitSite site : sites) {
            out.add(site.layout());
        }
        return out;
    }

    public void add(@Nonnull PitSite site) throws IOException {
        sites.add(site);
        save();
    }

    public void remove(@Nonnull PitSite site) throws IOException {
        sites.removeIf(s -> s.id().equals(site.id()));
        save();
    }

    public void hold(@Nonnull HeldFind find) throws IOException {
        held.add(find);
        save();
    }

    public void handedOver(@Nonnull HeldFind find) throws IOException {
        held.remove(find);
        save();
    }

    /** Writes everything, replacing the file in one move. */
    public void save() throws IOException {
        Path parent = file.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Data data = new Data();
        data.sites = new ArrayList<>(sites);
        data.held = new ArrayList<>(held);
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        try (Writer w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
            GSON.toJson(data, w);
        }
        try {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
