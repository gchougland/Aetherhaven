package com.hexvane.aetherhaven.api;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.hexvane.aetherhaven.town.TownRecord;
import java.util.List;
import java.util.Objects;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Hook H7: a labelled choice row an addon adds to the town's settings (Town Journal, Settings, the town protection
 * section shown to members who may place plots). The chosen value is stored in the town's addon data (hook H6) under
 * the row's namespace and key, so the addon reads it with {@link #value(TownRecord, Row)} or straight from
 * {@code town.peekAddonData(namespace)}. A town that never changed the row reads the default and stores nothing.
 * With no row registered the page is exactly as it was.
 *
 * <p><b>An addon may</b> register rows at any time (they appear the next time the page is built) and read the value
 * whenever it likes. <b>It must not</b> write the key itself with a value that is not one of the row's choices; the
 * page refuses such values and shows the default. Labels are full translation keys in the addon's own lang file.
 * Changes are made by the base on the world thread, after checking the player may change town protection.
 */
public final class TownSettingRows {
    private static final ProviderList<Row> ROWS = new ProviderList<>();

    private TownSettingRows() {}

    /** One option: the value stored, and the translation key shown for it. */
    public record Choice(@Nonnull String value, @Nonnull String labelKey) {
        public Choice {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(labelKey, "labelKey");
        }
    }

    /**
     * A row. {@code namespace} is the addon data namespace and {@code key} the field inside it; {@code defaultValue}
     * must be one of the choices.
     */
    public record Row(
        @Nonnull String namespace,
        @Nonnull String key,
        @Nonnull String labelKey,
        @Nonnull List<Choice> choices,
        @Nonnull String defaultValue
    ) {
        public Row {
            Objects.requireNonNull(namespace, "namespace");
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(labelKey, "labelKey");
            choices = List.copyOf(choices);
            Objects.requireNonNull(defaultValue, "defaultValue");
            if (namespace.isBlank() || key.isBlank() || choices.isEmpty()) {
                throw new IllegalArgumentException("A town setting row needs a namespace, a key and at least one choice");
            }
            if (choices.stream().noneMatch(c -> c.value().equals(defaultValue))) {
                throw new IllegalArgumentException("The default " + defaultValue + " is not one of the choices");
            }
        }

        /** The id the page sends back when this row changes. */
        @Nonnull
        public String id() {
            return namespace + ":" + key;
        }

        boolean allows(@Nullable String value) {
            return value != null && choices.stream().anyMatch(c -> c.value().equals(value));
        }
    }

    @Nonnull
    public static AddonRegistration register(@Nonnull Row row) {
        Objects.requireNonNull(row, "row");
        if (find(row.id()) != null) {
            throw new IllegalStateException("A town setting row " + row.id() + " is already registered");
        }
        return ROWS.add(row);
    }

    /** Every registered row, in registration order. Empty when no addon added one. */
    @Nonnull
    public static List<Row> rows() {
        return List.copyOf(ROWS.snapshot());
    }

    @Nullable
    public static Row find(@Nullable String id) {
        if (id == null) {
            return null;
        }
        for (Row row : ROWS.snapshot()) {
            if (row.id().equals(id)) {
                return row;
            }
        }
        return null;
    }

    /** The town's value for a row: what was chosen, or the default when nothing valid was. Never writes. */
    @Nonnull
    public static String value(@Nonnull TownRecord town, @Nonnull Row row) {
        JsonObject data = town.peekAddonData(row.namespace());
        JsonElement stored = data == null ? null : data.get(row.key());
        String value = stored != null && stored.isJsonPrimitive() ? stored.getAsString() : null;
        return row.allows(value) ? value : row.defaultValue();
    }

    /**
     * Stores a choice for a row. Base use (the settings page), after its own permission check; the caller saves the
     * town. @return false, changing nothing, when the row is unknown or the value is not one of its choices
     */
    public static boolean set(@Nonnull TownRecord town, @Nullable String rowId, @Nullable String value) {
        Row row = find(rowId);
        if (row == null || !row.allows(value)) {
            return false;
        }
        town.getAddonData(row.namespace()).addProperty(row.key(), value);
        return true;
    }

    static void clearForTests() {
        ROWS.clear();
    }
}
