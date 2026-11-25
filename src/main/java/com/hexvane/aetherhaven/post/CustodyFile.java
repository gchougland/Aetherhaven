package com.hexvane.aetherhaven.post;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Function;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The post package's file IO, free of the game engine. Every post file ({@code custody.json}, {@code players.json}
 * and later {@code letters.json}) is written by {@link #writeAtomic} and read by {@link #readWithBackup}.
 *
 * <p><b>A write</b> (synchronous; call it on the post IO thread): the bytes go to {@code <file>.tmp}, which is forced to
 * disk; the current file, if any, is copied whole to {@code <file>.bak} (through {@code .bak.tmp}, forced, then moved);
 * then the temp file is moved over the real one with {@code ATOMIC_MOVE}. The method returns only after all of that,
 * so a caller that saw it return knows the new content is on disk. A kill at any moment leaves the old file or the new
 * one, never half of one, and the {@code .bak} always holds a whole earlier version.
 *
 * <p><b>A read</b> uses the real file; when it is missing, empty or does not parse, the {@code .bak}, and then puts
 * the backup's bytes back as the real file at once, so the next write backs up a good file and never copies the damaged
 * one over the only good copy. A {@code .tmp} is never trusted (it may be half written) and is simply overwritten by the
 * next write.
 */
public final class CustodyFile {
    /** Points between the writes of one {@link #writeAtomic}, for the kill tests. */
    enum Step {
        TEMP_WRITTEN,
        BACKUP_WRITTEN,
        REPLACED
    }

    /** Test hook: called after each step; a test throws from it to stop the write there, as a kill would. */
    @Nullable
    static volatile java.util.function.Consumer<Step> afterStep;

    static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();
    private static final int MOVE_ATTEMPTS = 8;
    /** Files whose real copy was found damaged and could not be healed: the next write must not back it up. */
    private static final java.util.Set<Path> DAMAGED = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private CustodyFile() {}

    /** The {@code .bak} beside a file. */
    @Nonnull
    public static Path backupOf(@Nonnull Path file) {
        return file.resolveSibling(file.getFileName() + ".bak");
    }

    /** Writes the bytes as described in the class comment. Throws when the new content is not on disk. */
    public static void writeAtomic(@Nonnull Path file, @Nonnull byte[] bytes) throws IOException {
        Path dir = file.toAbsolutePath().getParent();
        if (dir != null) {
            Files.createDirectories(dir);
        }
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        writeForced(tmp, bytes);
        step(Step.TEMP_WRITTEN);
        boolean damaged = DAMAGED.contains(file.toAbsolutePath().normalize());
        if (!damaged && Files.isRegularFile(file)) {
            Path bakTmp = file.resolveSibling(file.getFileName() + ".bak.tmp");
            writeForced(bakTmp, Files.readAllBytes(file));
            move(bakTmp, backupOf(file));
        }
        step(Step.BACKUP_WRITTEN);
        move(tmp, file);
        forceDirectory(dir);
        DAMAGED.remove(file.toAbsolutePath().normalize());
        step(Step.REPLACED);
    }

    /**
     * Reads a file, falling back to its {@code .bak}.
     *
     * @param parse turns the bytes into the content; a {@link RuntimeException} from it counts as unreadable
     * @return the content, or null when neither file exists
     * @throws IOException when a file exists but neither it nor the backup can be read (nothing is guessed)
     */
    @Nullable
    public static <T> T readWithBackup(@Nonnull Path file, @Nonnull Function<byte[], T> parse) throws IOException {
        Path bak = backupOf(file);
        boolean mainExists = Files.isRegularFile(file);
        boolean bakExists = Files.isRegularFile(bak);
        if (!mainExists && !bakExists) {
            return null;
        }
        IOException failure = null;
        for (Path candidate : mainExists ? List.of(file, bak) : List.of(bak)) {
            if (!Files.isRegularFile(candidate)) {
                continue;
            }
            try {
                byte[] bytes = Files.readAllBytes(candidate);
                if (bytes.length == 0) {
                    throw new IOException(candidate + " is empty");
                }
                T value = parse.apply(bytes);
                if (value == null) {
                    throw new IOException(candidate + " holds nothing");
                }
                if (candidate.equals(bak)) {
                    heal(file, bytes);
                }
                return value;
            } catch (IOException | RuntimeException e) {
                IOException wrapped = e instanceof IOException io ? io : new IOException(candidate + " cannot be read", e);
                if (failure == null) {
                    failure = wrapped;
                } else {
                    failure.addSuppressed(wrapped);
                }
            }
        }
        throw failure != null ? failure : new IOException(file + " cannot be read");
    }

    /** Puts a good backup back as the real file (no backup step: the real one is the damaged copy). */
    private static void heal(@Nonnull Path file, @Nonnull byte[] goodBytes) {
        Path key = file.toAbsolutePath().normalize();
        try {
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            writeForced(tmp, goodBytes);
            move(tmp, file);
            forceDirectory(key.getParent());
            DAMAGED.remove(key);
        } catch (IOException | RuntimeException e) {
            DAMAGED.add(key);
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // The ledger's own document.

    /** The JSON root of {@code custody.json}. */
    static final class LedgerDocument {
        int version = 1;
        long revision;
        List<Custody.Entry> entries = new ArrayList<>();
    }

    /** The ledger as saved: every entry and the revision it reached. */
    record Ledger(long revision, @Nonnull List<Custody.Entry> entries) {}

    static void saveLedger(@Nonnull Path file, long revision, @Nonnull Collection<Custody.Entry> entries) throws IOException {
        LedgerDocument doc = new LedgerDocument();
        doc.revision = revision;
        doc.entries = new ArrayList<>(entries);
        writeAtomic(file, GSON.toJson(doc).getBytes(StandardCharsets.UTF_8));
    }

    /** The saved ledger, or an empty one when the file has never been written. */
    @Nonnull
    static Ledger loadLedger(@Nonnull Path file) throws IOException {
        Ledger ledger = readWithBackup(file, bytes -> {
            LedgerDocument doc = GSON.fromJson(new String(bytes, StandardCharsets.UTF_8), LedgerDocument.class);
            if (doc == null) {
                throw new JsonParseException("empty document");
            }
            List<Custody.Entry> entries = new ArrayList<>();
            if (doc.entries != null) {
                for (Custody.Entry e : doc.entries) {
                    if (e == null || e.id() == null || e.state() == null || e.kind() == null || e.owner() == null) {
                        throw new JsonParseException("an entry is incomplete");
                    }
                    entries.add(e);
                }
            }
            return new Ledger(doc.revision, entries);
        });
        return ledger != null ? ledger : new Ledger(0, List.of());
    }

    // ------------------------------------------------------------------------------------------------------------

    private static void step(@Nonnull Step step) {
        java.util.function.Consumer<Step> hook = afterStep;
        if (hook != null) {
            hook.accept(step);
        }
    }

    private static void writeForced(@Nonnull Path path, @Nonnull byte[] bytes) throws IOException {
        try (FileChannel ch = FileChannel.open(path, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
            StandardOpenOption.WRITE)) {
            ByteBuffer buf = ByteBuffer.wrap(bytes);
            while (buf.hasRemaining()) {
                ch.write(buf);
            }
            ch.force(true);
        }
    }

    /**
     * Replaces {@code target} with {@code source} in one rename. On Windows a scanner or a sync client (OneDrive) can
     * hold the target open for a moment, so a refused rename is retried briefly. It never falls back to rewriting the
     * target in place.
     */
    private static void move(@Nonnull Path source, @Nonnull Path target) throws IOException {
        for (int attempt = 1; ; attempt++) {
            try {
                Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                return;
            } catch (AtomicMoveNotSupportedException e) {
                // A filesystem without atomic rename (some network shares): a replacing move is the best it offers.
                Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
                return;
            } catch (AccessDeniedException e) {
                retryOrThrow(attempt, e);
            } catch (FileSystemException e) {
                if (e.getCause() instanceof AccessDeniedException || isSharingViolation(e)) {
                    retryOrThrow(attempt, e);
                } else {
                    throw e;
                }
            }
        }
    }

    private static boolean isSharingViolation(@Nonnull FileSystemException e) {
        String reason = e.getReason();
        return reason != null && reason.toLowerCase(java.util.Locale.ROOT).contains("being used by another process");
    }

    private static void retryOrThrow(int attempt, @Nonnull IOException e) throws IOException {
        if (attempt >= MOVE_ATTEMPTS) {
            throw e;
        }
        try {
            Thread.sleep(25L * attempt);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw e;
        }
    }

    /** Makes the rename itself durable where the platform allows it (Linux, macOS); Windows refuses and needs none. */
    private static void forceDirectory(@Nullable Path dir) {
        if (dir == null) {
            return;
        }
        try (FileChannel ch = FileChannel.open(dir, StandardOpenOption.READ)) {
            ch.force(true);
        } catch (IOException | RuntimeException ignored) {
            // Not supported here; NTFS journals the rename itself.
        }
    }
}
