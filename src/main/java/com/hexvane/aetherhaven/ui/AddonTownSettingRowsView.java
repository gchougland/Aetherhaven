package com.hexvane.aetherhaven.ui;

import com.hexvane.aetherhaven.api.TownSettingRows;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.ui.DropdownEntryInfo;
import com.hypixel.hytale.server.core.ui.LocalizableString;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.List;
import javax.annotation.Nonnull;

/**
 * Draws addon town setting rows (hook H7) at the end of the journal's town protection section. With no row registered
 * it sends nothing at all, so the page is exactly as it was.
 */
final class AddonTownSettingRowsView {
    static final String ACTION = "AddonTownSetting";
    static final String CONTAINER = "#SettingsAddonRows";
    private static final String SECTION = "#SettingsTownProtectionSection";
    private static final String CONTAINER_UI = "Aetherhaven/AddonTownSettingRows.ui";
    private static final String ROW_UI = "Aetherhaven/AddonTownSettingRow.ui";

    private AddonTownSettingRowsView() {}

    /**
     * Adds the rows. {@code containerAdded} says whether this page already holds the container; returns whether it
     * does afterwards. Rows are cleared and drawn again on every build, so they never pile up.
     */
    static boolean build(
        @Nonnull UICommandBuilder c,
        @Nonnull UIEventBuilder e,
        @Nonnull TownRecord town,
        boolean containerAdded
    ) {
        List<TownSettingRows.Row> rows = TownSettingRows.rows();
        if (rows.isEmpty() && !containerAdded) {
            return false;
        }
        if (!containerAdded) {
            c.append(SECTION, CONTAINER_UI);
        }
        c.clear(CONTAINER);
        for (int i = 0; i < rows.size(); i++) {
            TownSettingRows.Row row = rows.get(i);
            String path = CONTAINER + "[" + i + "]";
            c.append(CONTAINER, ROW_UI);
            c.set(path + " #AddonSettingLabel.TextSpans", Message.translation(row.labelKey()));
            ObjectArrayList<DropdownEntryInfo> entries = new ObjectArrayList<>();
            for (TownSettingRows.Choice choice : row.choices()) {
                entries.add(new DropdownEntryInfo(LocalizableString.fromMessageId(choice.labelKey()), choice.value()));
            }
            c.set(path + " #AddonSettingChoice #Input.Entries", entries);
            c.set(path + " #AddonSettingChoice #Input.Value", TownSettingRows.value(town, row));
            e.addEventBinding(
                CustomUIEventBindingType.ValueChanged,
                path + " #AddonSettingChoice #Input",
                new EventData()
                    .append("Action", ACTION)
                    .append("AddonSettingRow", row.id())
                    .append("@AddonSettingValue", path + " #AddonSettingChoice #Input.Value"),
                false
            );
        }
        return true;
    }
}
