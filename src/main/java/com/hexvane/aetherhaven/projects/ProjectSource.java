package com.hexvane.aetherhaven.projects;

import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.inventory.container.CombinedItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * What a {@link TownProjectsPage} shows and how a Give is handled: the old Town Projects board, or one room of the
 * Community Center with its bundles.
 */
public interface ProjectSource {
    @Nonnull
    List<ProjectDefinition> all();

    @Nullable
    default ProjectDefinition byId(@Nullable String id) {
        if (id == null) return null;
        for (ProjectDefinition def : all()) if (def.id.equals(id)) return def;
        return null;
    }

    @Nonnull
    Message title();

    @Nonnull
    Message intro();

    /**
     * Takes the player's contribution to one row and returns the line shown on the page. World thread.
     *
     * @param free true for a player in Creative: the row is filled without taking anything from the pack
     */
    @Nonnull
    String contribute(
        @Nonnull World world,
        @Nonnull Store<EntityStore> store,
        @Nonnull TownManager tm,
        @Nonnull TownRecord town,
        @Nonnull UUID playerUuid,
        @Nonnull String playerName,
        @Nonnull CombinedItemContainer inventory,
        @Nonnull ProjectDefinition def,
        @Nonnull String key,
        boolean free
    );

    /** The old Town Projects board. */
    ProjectSource BOARD = new ProjectSource() {
        @Nonnull
        @Override
        public List<ProjectDefinition> all() {
            return TownProjectCatalog.get().all();
        }

        @Nullable
        @Override
        public ProjectDefinition byId(@Nullable String id) {
            return TownProjectCatalog.get().byId(id);
        }

        @Nonnull
        @Override
        public Message title() {
            return TownProjectsPage.text("title");
        }

        @Nonnull
        @Override
        public Message intro() {
            return TownProjectsPage.text("intro");
        }

        @Nonnull
        @Override
        public String contribute(@Nonnull World world, @Nonnull Store<EntityStore> store, @Nonnull TownManager tm, @Nonnull TownRecord town,
                                 @Nonnull UUID playerUuid, @Nonnull String playerName, @Nonnull CombinedItemContainer inventory,
                                 @Nonnull ProjectDefinition def, @Nonnull String key, boolean free) {
            return TownProjectsService.contribute(world, store, tm, town, playerUuid, playerName, inventory, def, key, free);
        }
    };
}
