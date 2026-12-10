package com.hexvane.aetherhaven.museum;

import com.hypixel.hytale.builtin.instances.config.InstanceWorldConfig;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.universe.world.World;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/** A town's ledger reproduces its exhibits. Direct edits to gallery chunks require keeping that particular world. */
final class MuseumGalleryRetention {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static final String EDIT_MARKER = ".aetherhaven-gallery-edited";
    private static final Set<World> EDITED = Collections.newSetFromMap(new WeakHashMap<>());

    private MuseumGalleryRetention() {}

    static boolean disposable(Path worldFolder) {
        // Unknown filesystem state must never authorize deletion.
        return Files.notExists(worldFolder.resolve(EDIT_MARKER));
    }

    static void markEdited(Path worldFolder) throws IOException {
        try {
            Files.createFile(worldFolder.resolve(EDIT_MARKER));
        } catch (FileAlreadyExistsException alreadyMarked) {
            // The marker also survives restarts and pack upgrades.
        }
    }

    /** World thread. The first permitted edit is enough to keep the world across subsequent visits. */
    static void markEdited(World world) {
        if (!MuseumInteriorService.isInterior(world)) {
            return;
        }
        synchronized (EDITED) {
            if (!EDITED.add(world)) {
                return;
            }
        }
        world.getWorldConfig().setDeleteOnRemove(false);
        world.getWorldConfig().markChanged();
        try {
            markEdited(world.getSavePath());
        } catch (IOException failure) {
            LOG.atWarning().withCause(failure).log("Could not record the edits to museum %s; keeping its world", world.getName());
        }
    }

    /** World thread. Upgrade the old keep-on-disk policy only for our own, canonically named museum instances. */
    static void prepareRemoval(World world) {
        var townId = MuseumInteriorService.townIdOf(world);
        InstanceWorldConfig instance = InstanceWorldConfig.get(world.getWorldConfig());
        if (townId == null || !MuseumInteriorService.worldName(townId).equals(world.getName()) || instance == null
            || !(MuseumInteriorLayout.DEFAULT_TEMPLATE.equals(instance.getInstanceName())
                || MuseumInteriorLayout.current().template().equals(instance.getInstanceName()))) {
            return;
        }
        boolean delete;
        synchronized (EDITED) {
            delete = !EDITED.contains(world) && disposable(world.getSavePath());
        }
        if (world.getWorldConfig().isDeleteOnRemove() != delete) {
            world.getWorldConfig().setDeleteOnRemove(delete);
            world.getWorldConfig().markChanged();
        }
    }
}
