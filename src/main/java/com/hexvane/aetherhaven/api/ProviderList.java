package com.hexvane.aetherhaven.api;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.annotation.Nonnull;

/** An ordered, thread-safe list of addon providers. Registration order is the order they are asked. */
final class ProviderList<T> {
    private final CopyOnWriteArrayList<T> providers = new CopyOnWriteArrayList<>();

    @Nonnull
    AddonRegistration add(@Nonnull T provider) {
        Objects.requireNonNull(provider, "provider");
        providers.add(provider);
        return () -> providers.remove(provider);
    }

    boolean isEmpty() {
        return providers.isEmpty();
    }

    /** Iterating this is a stable snapshot (copy-on-write); providers added meanwhile are asked next time. */
    @Nonnull
    List<T> snapshot() {
        return Collections.unmodifiableList(providers);
    }

    void clear() {
        providers.clear();
    }
}
