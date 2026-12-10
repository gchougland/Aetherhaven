package com.hexvane.aetherhaven.dialogue;

import com.hypixel.hytale.protocol.FormattedMessage;
import com.hypixel.hytale.server.core.Message;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Lets a villager say one dialogue line in several steps, with a Continue choice between them.
 *
 * <p>Pages are data: a line whose lang key is {@code K} continues on {@code K.page2}, {@code K.page3} and so on, up to
 * {@link #MAX_PAGES}, in the same lang file. Dialogue files, quest flows, patches and add-on packs keep naming {@code K}
 * only; a pack splits a line by adding {@code .pageN} keys next to it. A line without them is shown exactly as before.
 *
 * <p>The page only ever shows one node: node-enter actions still run once when the node is entered, the body is
 * resolved once and kept while the player pages through it (a greeting is not picked again, a one-time opener is not
 * lost), and the node's real choices, with their actions, appear on the last page only.
 */
public final class DialogueNodePaging {
    /** Lang key suffix of the second, third ... page of a line: {@code K.page2}. */
    public static final String PAGE_KEY_SUFFIX = ".page";
    public static final int MAX_PAGES = 9;
    /** Event action of the Continue row. */
    public static final String CONTINUE_ACTION = "Continue";
    /** Text of the Continue row. */
    public static final String CONTINUE_LANG = "aetherhaven_ui_shell.aetherhaven.ui.dialogue.continue";
    private static final String ENGLISH = "en-US";

    @Nullable
    private String enteredNodeId;
    @Nullable
    private String pagedNodeId;
    @Nonnull
    private List<Message> pages = List.of();
    private int index;

    /** True when the node-enter actions of {@code nodeId} have not run for this visit yet. */
    public boolean shouldRunEntryActions(@Nonnull String nodeId) {
        return !Objects.equals(enteredNodeId, nodeId);
    }

    public void entryActionsRan(@Nonnull String nodeId) {
        enteredNodeId = nodeId;
    }

    /**
     * The body to show for {@code nodeId} now. Resolves the node's pages when the node is new to this page (or after
     * {@link #navigated()}); while a line of several pages is being read, returns its current page without resolving
     * again.
     */
    @Nonnull
    public Message body(@Nonnull String nodeId, @Nonnull Supplier<List<Message>> resolvePages) {
        if (nodeId.equals(pagedNodeId) && pages.size() > 1) {
            return pages.get(index);
        }
        List<Message> resolved = resolvePages.get();
        pages = resolved == null || resolved.isEmpty() ? List.of(Message.raw("")) : List.copyOf(resolved);
        index = 0;
        pagedNodeId = nodeId;
        return pages.get(0);
    }

    /** True while a later page follows: show Continue instead of the node's choices. */
    public boolean showContinue() {
        return index < pages.size() - 1;
    }

    /** Turns to the next page; false (and nothing changes) on the last page. */
    public boolean advance() {
        if (!showContinue()) {
            return false;
        }
        index++;
        return true;
    }

    /** The player picked a choice that leads somewhere (even back to the same node): start the next line afresh. */
    public void navigated() {
        pagedNodeId = null;
        pages = List.of();
        index = 0;
    }

    public int pageIndex() {
        return index;
    }

    public int pageCount() {
        return pages.size();
    }

    /**
     * Splits a dialogue body into its pages: the body itself, then a copy of it (same parameters and style) for each
     * {@code K.pageN} key that exists. Bodies that are not a single translated line (raw text, joined messages) stay
     * one page.
     */
    @Nonnull
    public static List<Message> split(@Nonnull Message body, @Nonnull Predicate<String> keyExists) {
        String key = body.getMessageId();
        if (key == null || key.isBlank() || !body.getChildren().isEmpty()) {
            return List.of(body);
        }
        List<Message> out = new ArrayList<>();
        out.add(body);
        for (int n = 2; n <= MAX_PAGES; n++) {
            String pageKey = key + PAGE_KEY_SUFFIX + n;
            if (!keyExists.test(pageKey)) {
                break;
            }
            out.add(withKey(body, pageKey));
        }
        return out;
    }

    /**
     * Whether a reader in {@code language} gets page {@code pageKey}. The game fills keys missing from a translation
     * with English, so a language that has translated the whole line under {@code K} but not yet its {@code .pageN}
     * keys would see the line once in its own words and then again, in part, in English: such a page is left out.
     *
     * @param lookup the text of a key in a language, with the game's fallback ({@code I18nModule.getMessage})
     */
    public static boolean pageShown(
        @Nonnull String pageKey, @Nullable String language, @Nonnull BiFunction<String, String, String> lookup
    ) {
        String text = lookup.apply(language, pageKey);
        if (text == null) {
            return false;
        }
        if (language == null || ENGLISH.equalsIgnoreCase(language)) {
            return true;
        }
        int cut = pageKey.lastIndexOf(PAGE_KEY_SUFFIX);
        if (cut <= 0) {
            return true;
        }
        String base = pageKey.substring(0, cut);
        String baseHere = lookup.apply(language, base);
        boolean baseTranslated = baseHere != null && !baseHere.equals(lookup.apply(ENGLISH, base));
        boolean pageTranslated = !text.equals(lookup.apply(ENGLISH, pageKey));
        return !baseTranslated || pageTranslated;
    }

    @Nonnull
    private static Message withKey(@Nonnull Message body, @Nonnull String key) {
        FormattedMessage copy = new FormattedMessage(body.getFormattedMessage());
        copy.messageId = key;
        return new Message(copy);
    }
}
