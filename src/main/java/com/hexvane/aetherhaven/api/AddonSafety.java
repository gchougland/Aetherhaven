package com.hexvane.aetherhaven.api;

import com.hypixel.hytale.logger.HytaleLogger;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import javax.annotation.Nonnull;

/**
 * Shared guard for calls into addon code. A provider that throws is logged once and then treated as "no answer", so a
 * broken addon can never break a base feature.
 */
final class AddonSafety {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final Set<Object> REPORTED = Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));

    private AddonSafety() {}

    /** Logs the first failure of one provider at one hook; later failures of the same provider stay quiet. */
    static void failed(@Nonnull String hook, @Nonnull Object provider, @Nonnull Throwable error) {
        if (REPORTED.add(provider)) {
            LOGGER.atWarning().withCause(error).log(
                "Addon %s from %s failed; its answer is treated as no (logged once, later failures are quiet)",
                hook, provider.getClass().getName());
        }
    }
}
