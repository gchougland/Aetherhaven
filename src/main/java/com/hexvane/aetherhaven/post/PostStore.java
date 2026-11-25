package com.hexvane.aetherhaven.post;

import com.google.gson.JsonParseException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.UnaryOperator;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The text of player letters (design B.3), server-wide, saved as {@code <pluginData>/post/letters.json} with
 * {@link CustodyFile#writeAtomic}. Items and gold never live here: a letter with goods points at its custody entry, and
 * the entry decides whether the letter has been sent at all ({@link #isDelivered}). So a hard stop can leave a letter
 * written whose send never happened; it is simply never shown.
 *
 * <p>Reads are safe from any thread. Writes run one at a time on the store's own thread and complete when the file is
 * on disk; never {@code join()} them on a world thread.
 */
public final class PostStore {
    /**
     * One letter.
     *
     * @param id unique id (a UUID string); the custody entry's {@code letterRef}
     * @param to recipient
     * @param toName the recipient's name when it was sent
     * @param from sender
     * @param fromName the sender's name when it was sent
     * @param subject plain text, at most {@link PostRules#SUBJECT_MAX}
     * @param body plain text, at most {@link PostRules#BODY_MAX}
     * @param sentAt epoch millis
     * @param custodyId the custody entry holding the enclosures, or null for a letter of text only
     * @param read the recipient has opened it
     * @param deleted the recipient threw it away (only once nothing is left to take)
     */
    public record Letter(
        @Nonnull String id,
        @Nonnull UUID to,
        @Nullable String toName,
        @Nonnull UUID from,
        @Nullable String fromName,
        @Nonnull String subject,
        @Nonnull String body,
        long sentAt,
        @Nullable String custodyId,
        boolean read,
        boolean deleted
    ) {
        @Nonnull
        Letter withRead(boolean value) {
            return new Letter(id, to, toName, from, fromName, subject, body, sentAt, custodyId, value, deleted);
        }

        @Nonnull
        Letter withDeleted(boolean value) {
            return new Letter(id, to, toName, from, fromName, subject, body, sentAt, custodyId, read, value);
        }
    }

    /** The JSON root of {@code letters.json}. */
    static final class Document {
        int version = 1;
        List<Letter> letters = new ArrayList<>();
    }

    private final Path file;
    private final Executor io;
    private volatile Map<String, Letter> letters;

    private PostStore(@Nonnull Path file, @Nonnull Executor io, @Nonnull Map<String, Letter> letters) {
        this.file = file;
        this.io = io;
        this.letters = Collections.unmodifiableMap(letters);
    }

    /** Loads the store (falling back to its {@code .bak}); empty when it was never written. */
    @Nonnull
    public static PostStore open(@Nonnull Path file, @Nonnull Executor io) throws IOException {
        Document doc = CustodyFile.readWithBackup(file, bytes -> {
            Document d = CustodyFile.GSON.fromJson(new String(bytes, StandardCharsets.UTF_8), Document.class);
            if (d == null) {
                throw new JsonParseException("empty document");
            }
            return d;
        });
        Map<String, Letter> map = new LinkedHashMap<>();
        if (doc != null && doc.letters != null) {
            for (Letter l : doc.letters) {
                if (l != null && l.id() != null && l.to() != null && l.from() != null) {
                    map.put(l.id(), new Letter(l.id(), l.to(), l.toName(), l.from(), l.fromName(),
                        l.subject() == null ? "" : l.subject(), l.body() == null ? "" : l.body(), l.sentAt(), l.custodyId(),
                        l.read(), l.deleted()));
                }
            }
        }
        return new PostStore(file, io, map);
    }

    @Nonnull
    public Path file() {
        return file;
    }

    // ------------------------------------------------------------------------------------------------------------ reads

    @Nullable
    public Letter get(@Nonnull String id) {
        return letters.get(id);
    }

    @Nonnull
    public List<Letter> all() {
        return List.copyOf(letters.values());
    }

    /**
     * True when the letter has really been sent: a letter of text only as soon as it is written; a letter with goods once
     * its custody entry left PREPARED for a state that is not CANCELLED (POSTED, WAITING, CLAIMING, CLAIMED, RETURNED).
     */
    public static boolean isDelivered(@Nonnull Letter letter, @Nullable CustodyLedger ledger) {
        if (letter.custodyId() == null) {
            return true;
        }
        Custody.Entry e = ledger == null ? null : ledger.get(letter.custodyId());
        return e != null && e.state() != Custody.State.PREPARED && e.state() != Custody.State.CANCELLED;
    }

    /** The custody entry of a letter, or null for text only or when the ledger has none. */
    @Nullable
    public static Custody.Entry entryOf(@Nonnull Letter letter, @Nullable CustodyLedger ledger) {
        return letter.custodyId() == null || ledger == null ? null : ledger.get(letter.custodyId());
    }

    /** True when the letter still holds goods its recipient can take now. */
    public static boolean hasParcel(@Nonnull Letter letter, @Nullable CustodyLedger ledger) {
        Custody.Entry e = entryOf(letter, ledger);
        return e != null && e.owner().equals(letter.to()) && e.isClaimable() && (!e.stacks().isEmpty() || e.gold() > 0);
    }

    /** Delivered, not thrown away letters to this player, newest first. */
    @Nonnull
    public List<Letter> inbox(@Nonnull UUID player, @Nullable CustodyLedger ledger) {
        List<Letter> out = new ArrayList<>();
        for (Letter l : letters.values()) {
            if (l.to().equals(player) && !l.deleted() && isDelivered(l, ledger)) {
                out.add(l);
            }
        }
        out.sort((a, b) -> Long.compare(b.sentAt(), a.sentAt()));
        return out;
    }

    /** Send times of this player's delivered letters, for the rate limits. */
    @Nonnull
    public List<Long> sendTimes(@Nonnull UUID sender, @Nullable CustodyLedger ledger) {
        List<Long> out = new ArrayList<>();
        for (Letter l : letters.values()) {
            if (l.from().equals(sender) && isDelivered(l, ledger)) {
                out.add(l.sentAt());
            }
        }
        return out;
    }

    /** True when this player has an unread letter or a parcel to take (the mailbox flag and parcel). */
    public boolean hasUnread(@Nonnull UUID player, @Nullable CustodyLedger ledger) {
        for (Letter l : inbox(player, ledger)) {
            if (!l.read()) {
                return true;
            }
        }
        return false;
    }

    public boolean hasParcelFor(@Nonnull UUID player, @Nullable CustodyLedger ledger) {
        for (Letter l : inbox(player, ledger)) {
            if (hasParcel(l, ledger)) {
                return true;
            }
        }
        return false;
    }

    // ----------------------------------------------------------------------------------------------------------- writes

    /** Writes a new letter (or replaces one with the same id). */
    @Nonnull
    public CompletableFuture<Letter> put(@Nonnull Letter letter) {
        return write(map -> {
            map.put(letter.id(), letter);
            return letter;
        });
    }

    @Nonnull
    public CompletableFuture<Letter> markRead(@Nonnull String id) {
        return change(id, l -> l.withRead(true));
    }

    @Nonnull
    public CompletableFuture<Letter> markDeleted(@Nonnull String id) {
        return change(id, l -> l.withDeleted(true));
    }

    /** Completes when every write queued before it has finished. */
    @Nonnull
    public CompletableFuture<Void> flush() {
        return CompletableFuture.runAsync(() -> {}, io);
    }

    // ---------------------------------------------------------------------------------------------------------- inside

    private interface Change<T> {
        T apply(Map<String, Letter> map);
    }

    @Nonnull
    private CompletableFuture<Letter> change(@Nonnull String id, @Nonnull UnaryOperator<Letter> rule) {
        return write(map -> {
            Letter l = map.get(id);
            if (l == null) {
                throw new IllegalStateException("No letter " + id);
            }
            Letter next = rule.apply(l);
            map.put(id, next);
            return next;
        });
    }

    @Nonnull
    private <T> CompletableFuture<T> write(@Nonnull Change<T> change) {
        CompletableFuture<T> done = new CompletableFuture<>();
        try {
            io.execute(() -> {
                try {
                    Map<String, Letter> map = new LinkedHashMap<>(letters);
                    T result = change.apply(map);
                    if (!map.equals(letters)) {
                        Document doc = new Document();
                        doc.letters = new ArrayList<>(map.values());
                        CustodyFile.writeAtomic(file, CustodyFile.GSON.toJson(doc).getBytes(StandardCharsets.UTF_8));
                        letters = Collections.unmodifiableMap(map);
                    }
                    done.complete(result);
                } catch (Throwable t) {
                    done.completeExceptionally(t);
                }
            });
        } catch (RuntimeException rejected) {
            done.completeExceptionally(rejected);
        }
        return done;
    }
}
