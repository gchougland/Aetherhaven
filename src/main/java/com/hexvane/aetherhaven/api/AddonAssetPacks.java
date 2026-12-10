package com.hexvane.aetherhaven.api;

import com.hexvane.aetherhaven.plugin.AetherhavenEmbeddedSubpluginPacks;
import com.hypixel.hytale.common.plugin.PluginIdentifier;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.asset.AssetModule;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;
import javax.annotation.Nonnull;

/**
 * Hook: a second asset pack inside an addon's jar, for the assets that only load when Aetherhaven is installed
 * (blocks that name Aetherhaven hitboxes, roles that are variants of an Aetherhaven template). The addon keeps them in
 * a folder that is not its jar's root {@code Server/}, so the game never reads them by itself, and registers that
 * folder here. It is the same code the base uses for its own optional packs: the folder is read in place (a folder in
 * a dev run, a directory inside the jar otherwise) and nothing is copied to disk.
 *
 * <p>The folder holds {@code Server/} (and {@code Common/} if it needs one), an {@code asset-pack.json} that is the
 * pack's manifest (Group, Name, Version, ServerVersion, {@code "IncludesAssetPack": true}), and a small
 * {@code manifest.json} marker of any content, which the game looks for on disk. The pack is named
 * {@code <Group>:<Name>Aetherhaven} after the addon and takes the addon's version.
 *
 * <p>Call from your plugin's {@code setup()}, before assets load, and only when Aetherhaven is installed (you are
 * calling its class). Nothing here runs unless an addon calls it.
 */
public final class AddonAssetPacks {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    private AddonAssetPacks() {}

    /**
     * Registers {@code folderInJar} of the addon as an asset pack.
     *
     * @param addon the addon's plugin
     * @param folderInJar the folder inside the jar, for example {@code aetherhaven-pack}
     * @return the registration; {@code unregister()} takes the pack out again (the engine unloads its assets)
     * @throws IllegalArgumentException when the folder name is empty or climbs out of the jar
     * @throws IllegalStateException when the folder, its {@code Server} folder or its {@code asset-pack.json} is
     *     missing, or the engine refuses the pack; the message says which
     */
    @Nonnull
    public static AddonRegistration registerEmbedded(@Nonnull JavaPlugin addon, @Nonnull String folderInJar) {
        Objects.requireNonNull(addon, "addon");
        String folder = checkFolder(folderInJar);
        String packId = packId(addon.getIdentifier());
        AssetModule assets = AssetModule.get();
        Path modFile = addon.getFile();
        if (assets == null || modFile == null) {
            throw new IllegalStateException("Cannot register " + packId + ": the asset module or the addon's file is not there yet");
        }
        AetherhavenEmbeddedSubpluginPacks.Registered result;
        try {
            result = AetherhavenEmbeddedSubpluginPacks.registerFolder(
                assets, packId, modFile, addon.getClass().getClassLoader(), folder, addon.getManifest());
        } catch (IOException | RuntimeException e) {
            throw new IllegalStateException("Cannot read the folder " + folder + " of " + modFile + " for " + packId, e);
        }
        switch (result.outcome()) {
            case NOT_FOUND -> throw new IllegalStateException(
                "No folder " + folder + " with a Server folder inside was found in " + modFile);
            case NO_MANIFEST -> throw new IllegalStateException("The folder " + folder + " of " + modFile + " has no asset-pack.json");
            case REFUSED -> throw new IllegalStateException("The game refused the asset pack " + packId + " from " + result.root());
            case REGISTERED -> LOGGER.atInfo().log("Registered addon asset pack %s from %s", packId, result.root());
        }
        return () -> unregister(packId);
    }

    /** The name a pack registered here gets: the addon's own identifier with {@code Aetherhaven} after its name. */
    @Nonnull
    public static String packId(@Nonnull PluginIdentifier addon) {
        return packId(addon.getGroup(), addon.getName());
    }

    @Nonnull
    static String packId(@Nonnull String group, @Nonnull String name) {
        return group + ":" + name + "Aetherhaven";
    }

    /** Forward slashes, no slash at either end, no step out of the jar. */
    @Nonnull
    static String checkFolder(@Nonnull String folderInJar) {
        String folder = Objects.requireNonNull(folderInJar, "folderInJar").trim().replace('\\', '/');
        while (folder.startsWith("/")) {
            folder = folder.substring(1);
        }
        while (folder.endsWith("/")) {
            folder = folder.substring(0, folder.length() - 1);
        }
        if (folder.isEmpty()) {
            throw new IllegalArgumentException("Give the folder inside the jar that holds the pack, such as aetherhaven-pack");
        }
        for (String part : folder.split("/")) {
            if (part.isEmpty() || part.equals("..") || part.equals(".")) {
                throw new IllegalArgumentException("Not a folder inside the jar: " + folderInJar);
            }
        }
        return folder;
    }

    private static void unregister(@Nonnull String packId) {
        try {
            // During server shutdown a pack unload would restart file watchers on the addon's JAR.
            HytaleServer server = HytaleServer.get();
            if (server != null && server.isShuttingDown()) {
                return;
            }
            AssetModule assets = AssetModule.get();
            if (assets != null && assets.getAssetPack(packId) != null) {
                assets.unregisterPack(packId);
            }
        } catch (RuntimeException | LinkageError e) {
            LOGGER.atWarning().withCause(e).log("Could not unregister the addon asset pack %s", packId);
        }
    }
}
