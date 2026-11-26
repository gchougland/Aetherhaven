package com.hexvane.aetherhaven.api;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.plugin.DialogueActionRegistry;
import com.hexvane.aetherhaven.plugin.DialogueConditionRegistry;
import java.util.Locale;
import java.util.Objects;
import javax.annotation.Nonnull;

/**
 * Hook H13: dialogue conditions and actions from addons, usable by any dialogue file or dialogue patch
 * ({@code Server/Aetherhaven/DialoguePatches}) in any pack. A condition is written
 * {@code {"type": "magpies.rank_at_least", "rank": 2}} and an action {@code {"type": "magpies.pay_fine"}}; the whole
 * JSON object is handed to your handler, so it may carry any fields you like.
 *
 * <p>The base already looked dialogue types up in its own registries before its built-in list; this class is the
 * addon door into them. Every type must be namespaced ({@code namespace.name}, lower case, with a dot) so an addon can
 * never replace a base type such as {@code start_quest}. A handler that throws is logged once and then counts as a
 * false condition or an action that did nothing.
 *
 * <p><b>An addon may</b> read anything in a condition, and in an action change its own data, the town record (then
 * save it through the town manager), give items and message the player. Conditions run while the dialogue page is
 * built, inside a page event on the world thread: <b>they must not</b> write anything. Actions run in the same place:
 * to spawn or remove entities or open another page, set {@code out.setCloseDialogue(true)} and do it in
 * {@code out.setAfterClose(...)}, or defer with {@code world.execute}. Register from your plugin's {@code setup()} or
 * {@code start()}, after Aetherhaven has set up (declare it as a dependency).
 */
public final class AddonDialogue {
    private AddonDialogue() {}

    /** Registers a condition type. Throws if Aetherhaven is not set up yet, the type is not namespaced or it is taken. */
    @Nonnull
    public static AddonRegistration registerCondition(@Nonnull String type, @Nonnull DialogueConditionRegistry.Handler handler) {
        return registerCondition(plugin().getDialogueConditionRegistry(), type, handler);
    }

    /** Registers an action type. Throws if Aetherhaven is not set up yet, the type is not namespaced or it is taken. */
    @Nonnull
    public static AddonRegistration registerAction(@Nonnull String type, @Nonnull DialogueActionRegistry.Handler handler) {
        return registerAction(plugin().getDialogueActionRegistry(), type, handler);
    }

    /**
     * Registers a condition type from a handler that names only {@code api} types. Same rules as the other overload.
     * A lambda written in place still compiles as before; this overload is what lets you keep a handler in a field
     * or pass a method reference typed as {@link DialogueCondition}.
     */
    @Nonnull
    public static AddonRegistration registerCondition(@Nonnull String type, @Nonnull DialogueCondition handler) {
        return registerCondition(plugin().getDialogueConditionRegistry(), type, handler);
    }

    /**
     * Registers an action type from a handler that names only {@code api} types; it receives a
     * {@link DialogueOutcome}. Same rules as the other overload.
     */
    @Nonnull
    public static AddonRegistration registerAction(@Nonnull String type, @Nonnull DialogueAction handler) {
        return registerAction(plugin().getDialogueActionRegistry(), type, handler);
    }

    @Nonnull
    static AddonRegistration registerCondition(
        @Nonnull DialogueConditionRegistry registry, @Nonnull String type, @Nonnull DialogueCondition handler
    ) {
        Objects.requireNonNull(handler, "handler");
        DialogueConditionRegistry.Handler asBase = handler::test;
        return registerCondition(registry, type, asBase, handler);
    }

    @Nonnull
    static AddonRegistration registerAction(
        @Nonnull DialogueActionRegistry registry, @Nonnull String type, @Nonnull DialogueAction handler
    ) {
        Objects.requireNonNull(handler, "handler");
        DialogueActionRegistry.Handler asBase = (action, player, store, out, npc) -> handler.run(action, player, store, (DialogueOutcome) out, npc);
        return registerAction(registry, type, asBase, handler);
    }

    @Nonnull
    static AddonRegistration registerCondition(
        @Nonnull DialogueConditionRegistry registry, @Nonnull String type, @Nonnull DialogueConditionRegistry.Handler handler
    ) {
        return registerCondition(registry, type, handler, handler);
    }

    @Nonnull
    static AddonRegistration registerAction(
        @Nonnull DialogueActionRegistry registry, @Nonnull String type, @Nonnull DialogueActionRegistry.Handler handler
    ) {
        return registerAction(registry, type, handler, handler);
    }

    /** @param owner the addon's own object, named in the log when the handler fails */
    @Nonnull
    private static AddonRegistration registerCondition(
        @Nonnull DialogueConditionRegistry registry, @Nonnull String type, @Nonnull DialogueConditionRegistry.Handler handler,
        @Nonnull Object owner
    ) {
        String id = checkType(type);
        Objects.requireNonNull(handler, "handler");
        DialogueConditionRegistry.Handler guarded = (condition, player, store, npc) -> {
            try {
                return handler.test(condition, player, store, npc);
            } catch (RuntimeException | LinkageError e) {
                AddonSafety.failed("dialogue condition " + id, owner, e);
                return false;
            }
        };
        if (!registry.registerIfAbsent(id, guarded)) {
            throw new IllegalStateException("Dialogue type " + id + " is already registered");
        }
        return () -> registry.unregister(id, guarded);
    }

    @Nonnull
    private static AddonRegistration registerAction(
        @Nonnull DialogueActionRegistry registry, @Nonnull String type, @Nonnull DialogueActionRegistry.Handler handler,
        @Nonnull Object owner
    ) {
        String id = checkType(type);
        Objects.requireNonNull(handler, "handler");
        DialogueActionRegistry.Handler guarded = (action, player, store, out, npc) -> {
            try {
                handler.run(action, player, store, out, npc);
            } catch (RuntimeException | LinkageError e) {
                AddonSafety.failed("dialogue action " + id, owner, e);
            }
        };
        if (!registry.registerIfAbsent(id, guarded)) {
            throw new IllegalStateException("Dialogue type " + id + " is already registered");
        }
        return () -> registry.unregister(id, guarded);
    }

    /** A type is lower case, has a namespace before a dot, and has a name after it. */
    @Nonnull
    static String checkType(@Nonnull String type) {
        String t = Objects.requireNonNull(type, "type").trim();
        int dot = t.indexOf('.');
        if (dot <= 0 || dot == t.length() - 1 || !t.equals(t.toLowerCase(Locale.ROOT))) {
            throw new IllegalArgumentException("Addon dialogue types are namespaced and lower case, like magpies.pay_fine: " + type);
        }
        return t;
    }

    @Nonnull
    private static AetherhavenPlugin plugin() {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            throw new IllegalStateException("Aetherhaven is not set up yet; register from your plugin's setup() or start()");
        }
        return plugin;
    }
}
