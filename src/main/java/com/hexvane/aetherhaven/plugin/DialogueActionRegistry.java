package com.hexvane.aetherhaven.plugin;

import com.google.gson.JsonObject;
import com.hexvane.aetherhaven.dialogue.DialogueActionBatchResult;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Extensible dialogue action dispatch keyed by JSON {@code "type"} field. */
public final class DialogueActionRegistry {
    /** The registry's own handler type. Addons name {@link com.hexvane.aetherhaven.api.DialogueAction} instead. */
    @FunctionalInterface
    public interface Handler extends com.hexvane.aetherhaven.api.DialogueAction {
        /** The addon form of the call. The base only ever hands out its own batch result, so the cast holds. */
        @Override
        default void run(
            @Nonnull JsonObject action,
            @Nonnull Ref<EntityStore> playerRef,
            @Nonnull Store<EntityStore> store,
            @Nonnull com.hexvane.aetherhaven.api.DialogueOutcome out,
            @Nullable Ref<EntityStore> npcRef
        ) {
            run(action, playerRef, store, (DialogueActionBatchResult) out, npcRef);
        }

        void run(
            @Nonnull JsonObject action,
            @Nonnull Ref<EntityStore> playerRef,
            @Nonnull Store<EntityStore> store,
            @Nonnull DialogueActionBatchResult out,
            @Nullable Ref<EntityStore> npcRef
        );
    }

    private final Map<String, Handler> handlers = new ConcurrentHashMap<>();

    public void register(@Nonnull String type, @Nonnull Handler handler) {
        handlers.put(type, handler);
    }

    public void unregister(@Nonnull String type) {
        handlers.remove(type);
    }

    /** Registers only when the type is free. @return false when another handler already has it */
    public boolean registerIfAbsent(@Nonnull String type, @Nonnull Handler handler) {
        return handlers.putIfAbsent(type, handler) == null;
    }

    /** Removes the type only while it still belongs to this handler. */
    public boolean unregister(@Nonnull String type, @Nonnull Handler handler) {
        return handlers.remove(type, handler);
    }

    public boolean dispatch(
        @Nonnull String type,
        @Nonnull JsonObject action,
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nonnull DialogueActionBatchResult out,
        @Nullable Ref<EntityStore> npcRef
    ) {
        Handler handler = handlers.get(type);
        if (handler == null) {
            return false;
        }
        handler.run(action, playerRef, store, out, npcRef);
        return true;
    }

    public void registerAll(@Nonnull Map<String, Handler> batch) {
        handlers.putAll(batch);
    }

    @Nonnull
    public BiConsumer<String, Handler> asRegistrar() {
        return this::register;
    }
}
