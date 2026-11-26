package com.hexvane.aetherhaven.landmark;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The writable view of one record, handed out only inside {@link LandmarkRegistry#edit}, which saves the change
 * afterwards. Later stages (clearing, claiming, rosters, hosts, found houses) change records through this; they post
 * their own events with {@link LandmarkRegistry#postEvent}. Do not keep it after the edit returns.
 */
public final class LandmarkEdit {
    private final LandmarkRecord record;

    LandmarkEdit(@Nonnull LandmarkRecord record) {
        this.record = record;
    }

    /** The record as it stands (read it here; change it only through this edit). */
    @Nonnull
    public LandmarkRecord record() {
        return record;
    }

    @Nonnull
    public LandmarkEdit state(@Nonnull LandmarkState state) {
        record.setState(state);
        return this;
    }

    @Nonnull
    public LandmarkEdit clearedAt(@Nullable Long gameSeconds) {
        record.setClearedAt(gameSeconds);
        return this;
    }

    @Nonnull
    public LandmarkEdit claimedBy(@Nullable UUID townId) {
        record.setClaimedBy(townId);
        return this;
    }

    @Nonnull
    public LandmarkEdit insideTown(boolean insideTown) {
        record.setInsideTown(insideTown);
        return this;
    }

    @Nonnull
    public LandmarkEdit roster(@Nullable JsonArray roster) {
        record.setRoster(roster);
        return this;
    }

    @Nonnull
    public LandmarkEdit hosts(@Nullable JsonObject hosts) {
        record.setHosts(hosts);
        return this;
    }

    @Nonnull
    public LandmarkEdit homestead(@Nullable JsonObject homestead) {
        record.setHomestead(homestead);
        return this;
    }

    /** A namespace's own data, as {@link LandmarkRecord#getAddonData}. */
    @Nonnull
    public JsonObject addonData(@Nonnull String namespace) {
        return record.getAddonData(namespace);
    }
}
