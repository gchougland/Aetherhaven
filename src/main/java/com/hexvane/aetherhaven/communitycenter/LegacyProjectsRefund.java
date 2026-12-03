package com.hexvane.aetherhaven.communitycenter;

import com.hexvane.aetherhaven.projects.ProjectDefinition;
import com.hexvane.aetherhaven.projects.TownProjectCatalog;
import com.hexvane.aetherhaven.projects.TownProjects;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.warehouse.TownWarehouse;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The Town Projects board is retired in favour of the Community Center. Finished old projects keep their perks; what
 * players gave to an unfinished one goes back to the town once: gold to the treasury, items to the warehouse. A row
 * given as "any" of a resource type comes back as that row's pictured item (any wood as oak logs). A row the
 * warehouse has no room for waits and is tried again later; nothing is dropped.
 */
public final class LegacyProjectsRefund {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();

    private LegacyProjectsRefund() {}

    /** Hands back what it can. Returns true when the town changed. World thread. */
    public static boolean run(@Nonnull TownRecord town) {
        TownProjects state = town.peekProjects();
        if (state == null || state.isLegacyRefunded()) return false;
        boolean changed = false;
        boolean waiting = false;
        for (Map.Entry<String, TownProjects.Progress> e : new ArrayList<>(state.byProject().entrySet())) {
            String id = e.getKey();
            TownProjects.Progress progress = e.getValue();
            if (progress == null || progress.isCompleted() || isCommunityCenter(id)) continue;
            ProjectDefinition def = TownProjectCatalog.get().byId(id);
            for (String key : new ArrayList<>(progress.delivered().keySet())) {
                int amount = progress.delivered().getOrDefault(key, 0);
                if (amount <= 0) {
                    progress.delivered().remove(key);
                    changed = true;
                    continue;
                }
                if (ProjectDefinition.GOLD_KEY.equals(key)) {
                    town.addTreasuryGoldCoins(amount);
                } else {
                    String item = itemFor(def, key);
                    TownWarehouse warehouse = town.getWarehouse();
                    if (item == null || warehouse == null || !warehouse.acceptRefund(new ItemStack(item, amount))) {
                        waiting = true;
                        continue;
                    }
                }
                progress.delivered().remove(key);
                changed = true;
                LOG.atInfo().log("Refunded %d of %s from retired project %s in town %s", amount, key, id, town.getTownId());
            }
        }
        if (!waiting) {
            state.setLegacyRefunded(true);
            changed = true;
        }
        return changed;
    }

    static boolean isCommunityCenter(@Nonnull String id) {
        return id.startsWith("cc_");
    }

    /** The item a delivered row is handed back as, or null when it cannot be told. */
    @Nullable
    static String itemFor(@Nullable ProjectDefinition def, @Nonnull String key) {
        if (key.startsWith("item:")) return key.substring(5);
        if (def != null) {
            for (ProjectDefinition.Requirement r : def.requirements()) {
                if (r.key().equals(key) && r.iconItemId != null && !r.iconItemId.isBlank()) return r.iconItemId.trim();
            }
        }
        return key.equals("type:Wood_All") ? "Wood_Oak_Trunk" : null;
    }

    /** For tests: the rows still to hand back. */
    @Nonnull
    static List<String> pending(@Nonnull TownProjects state) {
        List<String> out = new ArrayList<>();
        state.byProject().forEach((id, p) -> {
            if (p != null && !p.isCompleted() && !isCommunityCenter(id)) p.delivered().keySet().forEach(k -> out.add(id + "|" + k));
        });
        return out;
    }
}
