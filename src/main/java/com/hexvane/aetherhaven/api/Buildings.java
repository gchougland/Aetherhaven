package com.hexvane.aetherhaven.api;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.construction.ConstructionCatalog;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Buildings, read only. Today: why a building of yours is not offered.
 *
 * <p>Once assets are loaded, Aetherhaven reads the prefab of every building (every pack, the plot creator's and the
 * community folder's) and leaves a building out of its catalog when the prefab names a block or fluid this server
 * has not loaded, with one log line: {@code Building <id> left out: its prefab names blocks that do not exist: [...]}.
 * Such a building cannot be crafted, placed or built until the block exists (a prefab read on a world thread with an
 * unknown block would stop that world for good). Plots of it placed before are kept as they are.
 *
 * <p><b>An addon may</b> call {@link #problems(String)} from any thread at any time after Aetherhaven has started, for
 * example from its own start-up check or a command, and show or log the answer. <b>It must not</b> treat an empty answer
 * as "this building exists": it only says that nothing in the prefab is missing.
 */
public final class Buildings {
    private Buildings() {}

    /**
     * The block and fluid names that the prefab of {@code constructionId} uses and this server has not loaded, in the
     * order the prefab first uses them; when this is not empty the building was left out of the catalog. Empty when
     * the building is in the catalog, when no building has that id, and before Aetherhaven has loaded its buildings.
     * Reflects the last catalog load (server start, {@code /ah reload}, or a newly registered asset pack).
     */
    @Nonnull
    public static List<String> problems(@Nullable String constructionId) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null || constructionId == null || constructionId.isBlank()) {
            return List.of();
        }
        return problems(plugin.getConstructionCatalog(), constructionId);
    }

    /** {@link #problems(String)} against a given catalog (base tests). */
    @Nonnull
    static List<String> problems(@Nonnull ConstructionCatalog catalog, @Nullable String constructionId) {
        return catalog.leftOutMissingNames(constructionId);
    }
}
