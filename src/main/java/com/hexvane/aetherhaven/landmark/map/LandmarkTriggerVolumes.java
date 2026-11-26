package com.hexvane.aetherhaven.landmark.map;

import com.hexvane.aetherhaven.landmark.LandmarkBox;
import com.hypixel.hytale.builtin.triggervolumes.EntityTargetType;
import com.hypixel.hytale.builtin.triggervolumes.TriggerVolumesPlugin;
import com.hypixel.hytale.builtin.triggervolumes.event.TriggerVolumeEvent;
import com.hypixel.hytale.builtin.triggervolumes.effect.TriggerEventType;
import com.hypixel.hytale.builtin.triggervolumes.manager.TriggerVolumeManager;
import com.hypixel.hytale.builtin.triggervolumes.manager.VolumeEntry;
import com.hypixel.hytale.builtin.triggervolumes.shape.BoxShape;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.BiConsumer;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * The only class that touches the TriggerVolumes plugin. A landmark's entry volume is a runtime box with no effects
 * and no conditions, aimed at players (spike S2: ENTER and EXIT fire for such a box). It never keeps its chunk loaded.
 * The world saves it; {@link LandmarkVolumeBook} keeps exactly one per landmark.
 */
final class LandmarkTriggerVolumes {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();

    private LandmarkTriggerVolumes() {}

    /** Whether runtime volumes can be used now: the plugin is present and enabled. */
    static boolean available() {
        try {
            TriggerVolumesPlugin plugin = TriggerVolumesPlugin.get();
            return plugin != null && plugin.isEnabled() && plugin.getManagerResourceType() != null;
        } catch (LinkageError e) {
            return false;
        }
    }

    /** Listens for ENTER on any volume; {@code onEnter} gets the event's world name and volume id. */
    static void listen(@Nonnull JavaPlugin host, @Nonnull EnterListener onEnter) {
        try {
            host.getEventRegistry().registerGlobal(TriggerVolumeEvent.class, e -> {
                // Which landmark owns the volume is decided on the world thread, against the records.
                if (e.getTriggerEventType() != TriggerEventType.ENTER || e.getVolumeId() == null) {
                    return;
                }
                onEnter.entered(e.getWorldName(), e.getVolumeId(), e.getEntityUuid());
            });
        } catch (LinkageError e) {
            LOG.atWarning().log("Trigger volumes are not available; landmarks use the proximity check");
        }
    }

    @FunctionalInterface
    interface EnterListener {
        void entered(@Nonnull String worldName, @Nonnull String volumeId, @Nullable java.util.UUID entityUuid);
    }

    /** The world's volume store, or null when volumes are not available. World thread. */
    @Nullable
    static LandmarkVolumeBook.Store store(@Nonnull World world, @Nonnull BiConsumer<String, String> log) {
        if (!available()) {
            return null;
        }
        TriggerVolumeManager manager = world.getEntityStore().getStore().getResource(TriggerVolumesPlugin.get().getManagerResourceType());
        if (manager == null) {
            return null;
        }
        String worldName = world.getName().toLowerCase(Locale.ROOT);
        return new LandmarkVolumeBook.Store() {
            @Nonnull
            @Override
            public Map<String, LandmarkBox> ours() {
                Map<String, LandmarkBox> out = new TreeMap<>();
                for (Map.Entry<String, VolumeEntry> e : manager.getVolumesMap().entrySet()) {
                    if (LandmarkVolumeBook.landmarkOfName(e.getValue().getName()) != null) {
                        out.put(e.getKey(), boxOf(e.getValue()));
                    }
                }
                return out;
            }

            @Override
            public void create(@Nonnull java.util.UUID landmarkId, @Nonnull LandmarkBox box) {
                String id = LandmarkVolumeBook.volumeId(landmarkId);
                if (manager.hasVolume(id)) {
                    return;
                }
                Vector3d at = new Vector3d(box.minX(), box.minY(), box.minZ());
                Vector3d size = new Vector3d(
                    box.maxX() - box.minX() + 1, box.maxY() - box.minY() + 1, box.maxZ() - box.minZ() + 1);
                VolumeEntry entry = new VolumeEntry(id, worldName, at, new BoxShape(new Vector3d(0, 0, 0), size),
                    new ArrayList<>(), EnumSet.of(EntityTargetType.PLAYER), true);
                entry.setName(LandmarkVolumeBook.volumeName(landmarkId));
                manager.register(id, entry);
                manager.notifyViewersAdd(entry);
                log.accept("created", id + " (" + entry.getName() + ")");
            }

            @Override
            public void remove(@Nonnull String id) {
                if (!manager.hasVolume(id)) {
                    return;
                }
                manager.unregister(id);
                manager.notifyViewersRemove(id);
                log.accept("removed", id);
            }
        };
    }

    /** The block box a volume of ours covers, or null for a shape this class did not make. */
    @Nullable
    private static LandmarkBox boxOf(@Nonnull VolumeEntry v) {
        if (!(v.getShape() instanceof BoxShape box) || box.hasRotation() || v.getPosition() == null) {
            return null;
        }
        Vector3d p = v.getPosition();
        Vector3d min = box.getMin();
        Vector3d max = box.getMax();
        try {
            return new LandmarkBox(
                (int) Math.round(p.x() + min.x()), (int) Math.round(p.y() + min.y()), (int) Math.round(p.z() + min.z()),
                (int) Math.round(p.x() + max.x()) - 1, (int) Math.round(p.y() + max.y()) - 1, (int) Math.round(p.z() + max.z()) - 1);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
