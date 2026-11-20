package com.hexvane.aetherhaven.museum;

import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * One exhibit's place in a generated plan, in INTERIOR WORLD coordinates and already turned with its room.
 * OWNER: the coordinator; frozen with the B0 seams, change it only through a REQUEST.
 *
 * <p>A seat belongs to a mount ({@code mountId} set) or to a habitat ({@code habitatId} set), never both. A seat
 * with no {@code itemId} is a SPARE: free for an exhibit of the wing that has no bound place.
 *
 * @param roomId      the room's id
 * @param mountId     the mount it belongs to, or null for a habitat seat
 * @param habitatId   the habitat it belongs to, or null for a mount seat
 * @param seat        the seat's number in its mount or habitat, 0 first
 * @param wingId      the wing whose record fills it
 * @param itemId      the exhibit, or null for a spare seat
 * @param alsoAccepts other item ids that fill the same seat
 * @param setId       the exhibit's set in its wing, or null
 * @param show        how it is shown here: one of the eight words (already the fallback when the setting says so)
 * @param x           where the exhibit stands (or a habitat resident's home point)
 * @param yawDegrees  the exhibit's yaw in the world, the mount's facing, the room's turn and the slot's own
 *                    {@code turn} included ({@code y} already includes the slot's {@code lift})
 * @param scale       the room slot's own {@code scale}, or 0: then the exhibit's {@code scale}, then the kind's pose
 */
public record MuseumSeat(
    @Nonnull String roomId,
    @Nullable String mountId,
    @Nullable String habitatId,
    int seat,
    @Nonnull String wingId,
    @Nullable String itemId,
    @Nonnull List<String> alsoAccepts,
    @Nullable String setId,
    @Nonnull String show,
    double x,
    double y,
    double z,
    float yawDegrees,
    double scale
) {
    public MuseumSeat {
        alsoAccepts = alsoAccepts == null ? List.of() : List.copyOf(alsoAccepts);
    }

    /** The slot key of DESIGN 4.4, {@code wing:itemId}; null for a spare seat. */
    @Nullable
    public String key() {
        return itemId == null ? null : key(wingId, itemId);
    }

    @Nonnull
    public static String key(@Nonnull String wingId, @Nonnull String itemId) {
        return wingId + ":" + itemId;
    }

    /** The two-player reservation key of DESIGN 4.4, {@code townId:wing:itemId}. */
    @Nonnull
    public static String reservationKey(@Nonnull java.util.UUID townId, @Nonnull String wingId, @Nonnull String itemId) {
        return townId + ":" + wingId + ":" + itemId;
    }

    public boolean spare() {
        return itemId == null;
    }

    /** Whether a held item id fills this seat: the exhibit itself or one of its aliases. */
    public boolean takes(@Nonnull String heldItemId) {
        return heldItemId.equals(itemId) || alsoAccepts.contains(heldItemId);
    }
}
