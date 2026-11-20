package com.hexvane.aetherhaven.museum;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The make-it-match rules: which displays to spawn and which to remove so a room shows exactly what the town record
 * says. Pure: no world, no entities.
 *
 * <p>A display is recognised by what it is and where it stands, not by a remembered id: it is the display of a slot
 * when it stands on that slot's exhibit point (within {@link #TOLERANCE}) and holds that slot's item. Nothing has to
 * be saved for this to work after a restart, and a display the record does not know can never hide.
 */
public final class MuseumDisplayPlan {
    /** How far from a slot's exhibit point a display may stand and still be that slot's display, in blocks. */
    public static final double TOLERANCE = 0.3;

    private MuseumDisplayPlan() {}

    /** A display entity found in the world. */
    public record Found(@Nonnull UUID id, @Nonnull String itemId, double x, double y, double z) {}

    /** What to do. {@code kept} counts displays that are already right. */
    public record Plan(@Nonnull List<MuseumInteriorLayout.Slot> spawn, @Nonnull List<UUID> remove, int kept) {
        public boolean nothingToDo() {
            return spawn.isEmpty() && remove.isEmpty();
        }
    }

    /** The slot whose exhibit point this position is on, or null. */
    @Nullable
    public static MuseumInteriorLayout.Slot slotOf(@Nonnull Collection<MuseumInteriorLayout.Slot> slots, double x, double y, double z) {
        MuseumInteriorLayout.Slot best = null;
        double bestDistance = TOLERANCE * TOLERANCE;
        for (MuseumInteriorLayout.Slot slot : slots) {
            double dx = slot.pointX() - x;
            double dy = slot.pointY() - y;
            double dz = slot.pointZ() - z;
            double distance = dx * dx + dy * dy + dz * dz;
            if (distance <= bestDistance) {
                best = slot;
                bestDistance = distance;
            }
        }
        return best;
    }

    /**
     * @param slots every slot of the room
     * @param shown whether the town record says this slot's exhibit was donated
     * @param found every display entity in the room
     * @param removeStrays also remove displays that stand on no slot (right inside a museum interior, where nothing
     *     else makes such entities; wrong in a world shared with shop stalls)
     */
    @Nonnull
    public static Plan plan(
        @Nonnull Collection<MuseumInteriorLayout.Slot> slots,
        @Nonnull Predicate<MuseumInteriorLayout.Slot> shown,
        @Nonnull Collection<Found> found,
        boolean removeStrays
    ) {
        List<UUID> remove = new ArrayList<>();
        Set<String> filled = new HashSet<>();
        for (Found display : found) {
            MuseumInteriorLayout.Slot slot = slotOf(slots, display.x(), display.y(), display.z());
            if (slot == null) {
                if (removeStrays) {
                    remove.add(display.id());
                }
                continue;
            }
            // Wrong item, an exhibit the record does not have, or a second display on a slot that has one: all go.
            if (!slot.itemId().equals(display.itemId()) || !shown.test(slot) || !filled.add(slot.key())) {
                remove.add(display.id());
            }
        }
        int kept = filled.size();
        List<MuseumInteriorLayout.Slot> spawn = new ArrayList<>();
        for (MuseumInteriorLayout.Slot slot : slots) {
            // filled.add also guards a layout that names one exhibit twice: it is spawned once.
            if (shown.test(slot) && filled.add(slot.key())) {
                spawn.add(slot);
            }
        }
        return new Plan(List.copyOf(spawn), List.copyOf(remove), kept);
    }

    /**
     * Whether the room shows exactly the record: one right display on every shown slot and no other display. Returns
     * null when it does, else what is wrong.
     */
    @Nullable
    public static String mismatch(
        @Nonnull Collection<MuseumInteriorLayout.Slot> slots,
        @Nonnull Predicate<MuseumInteriorLayout.Slot> shown,
        @Nonnull Collection<Found> found
    ) {
        Plan plan = plan(slots, shown, found, true);
        if (!plan.nothingToDo()) {
            return plan.spawn().size() + " shown exhibits have no display and " + plan.remove().size() + " displays should not be there";
        }
        for (Found display : found) {
            MuseumInteriorLayout.Slot slot = slotOf(slots, display.x(), display.y(), display.z());
            if (slot == null) {
                return "a display stands on no slot";
            }
            double off = Math.abs(slot.pointX() - display.x()) + Math.abs(slot.pointY() - display.y()) + Math.abs(slot.pointZ() - display.z());
            if (off > 0.02) {
                return "the display of " + slot.itemId() + " stands " + off + " blocks off its slot";
            }
        }
        return null;
    }
}
