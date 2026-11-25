package com.hexvane.aetherhaven.api;

/**
 * What every addon registry returns. Call {@link #unregister()} from your plugin's shutdown so a reload of your addon
 * does not leave the old provider behind. Unregistering twice does nothing.
 */
@FunctionalInterface
public interface AddonRegistration {
    void unregister();
}
