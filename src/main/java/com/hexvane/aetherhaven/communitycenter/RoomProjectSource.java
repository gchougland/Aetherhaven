package com.hexvane.aetherhaven.communitycenter;

import com.hexvane.aetherhaven.projects.ProjectDefinition;
import com.hexvane.aetherhaven.projects.ProjectSource;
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

/** One Community Center room's bundles on the projects page, opened from any of the room's stations. */
public final class RoomProjectSource implements ProjectSource {
    private final String roomId;

    public RoomProjectSource(@Nonnull String roomId) {
        this.roomId = roomId;
    }

    @Nonnull
    @Override
    public List<ProjectDefinition> all() {
        CommunityRoom room = CommunityCenterCatalog.get().room(roomId);
        return room == null ? List.of() : CommunityCenterCatalog.get().bundlesOf(room);
    }

    @Nonnull
    @Override
    public Message title() {
        CommunityRoom room = CommunityCenterCatalog.get().room(roomId);
        return room == null ? Message.raw("") : Message.translation(room.nameLangKey);
    }

    @Nonnull
    @Override
    public Message intro() {
        CommunityRoom room = CommunityCenterCatalog.get().room(roomId);
        if (room == null) return Message.raw("");
        Message perk = room.perkLangKey == null ? Message.raw("") : Message.translation(room.perkLangKey);
        return Message.join(Message.translation(room.descriptionLangKey), Message.raw(" "), perk);
    }

    @Nonnull
    @Override
    public String contribute(@Nonnull World world, @Nonnull Store<EntityStore> store, @Nonnull TownManager tm, @Nonnull TownRecord town,
                             @Nonnull UUID playerUuid, @Nonnull String playerName, @Nonnull CombinedItemContainer inventory,
                             @Nonnull ProjectDefinition def, @Nonnull String key, boolean free) {
        return CommunityCenterService.contribute(world, store, tm, town, playerUuid, playerName, inventory, def, key, free);
    }
}
