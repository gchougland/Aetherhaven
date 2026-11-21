package com.hexvane.aetherhaven.museum;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentRegistryProxy;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * m2-play-code (Gibson: "the letters can't be picked up where they are found because they are in instances with
 * breaking disabled. So instead you need to detect and remember what notes players have read and use that for the
 * exhibit"). The lore notes a player has READ, kept on the player (saved with them, in every world).
 *
 * <p>A lore note is a block whose Use opens the base game's {@code BlockLore} page ({@code Template_Lore_Note}: an
 * {@code OpenCustomUI} interaction, page id {@code BlockLore}, {@code BlockLorePageSupplier}). Reading it raises
 * {@code UseBlockEvent.Post} (raised by {@code UseBlockInteraction} after the block's own Use root has started, read
 * with javap on the 0.7.7 jar), which {@link Reading} hears for every player in every world. A block counts as a note
 * when its item carries the family tag {@code Lore_Note} (the base game's notes do, through their template; a pack's
 * own notes may too), or its item id starts with {@code Lore_Note_}.
 *
 * <p>The Reading Room's seats are filled from it: {@link MuseumDonations} lets a member who has read a note lodge it at
 * its shelf with an empty hand; the Curator copies it out, nothing leaves a pack ({@link MuseumStacks#curatorCopy}).
 */
public final class MuseumNotesRead implements Component<EntityStore> {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    /** The family tag the base game's lore notes carry (Template_Lore_Note). */
    public static final String FAMILY = "Lore_Note";

    @Nonnull
    public static final BuilderCodec<MuseumNotesRead> CODEC = BuilderCodec.builder(MuseumNotesRead.class, MuseumNotesRead::new)
        .append(new KeyedCodec<>("Read", Codec.STRING_ARRAY),
            (c, v) -> c.read = v == null ? new LinkedHashSet<>() : new LinkedHashSet<>(Arrays.asList(v)),
            c -> c.read.toArray(String[]::new))
        .add()
        .build();

    @Nullable
    private static volatile ComponentType<EntityStore, MuseumNotesRead> componentType;

    private Set<String> read = new LinkedHashSet<>();

    public MuseumNotesRead() {}

    private MuseumNotesRead(@Nonnull Set<String> read) {
        this.read = new LinkedHashSet<>(read);
    }

    static void register(@Nonnull ComponentRegistryProxy<EntityStore> registry) {
        componentType = registry.registerComponent(MuseumNotesRead.class, "AetherhavenMuseumNotesRead", CODEC);
        registry.registerSystem(new Reading());
    }

    /** Null while the Museum pack is switched off. */
    @Nullable
    public static ComponentType<EntityStore, MuseumNotesRead> typeOrNull() {
        return componentType;
    }

    /** The note item ids read, in the order first read. */
    @Nonnull
    public Set<String> read() {
        return Collections.unmodifiableSet(read);
    }

    @Nonnull
    @Override
    public Component<EntityStore> clone() {
        return new MuseumNotesRead(read);
    }

    /** Whether a block is a readable lore note: its item has the Lore_Note family, or its id says it is one. */
    public static boolean isNote(@Nullable Item item) {
        if (item == null || item.getId() == null) {
            return false;
        }
        if (item.getId().startsWith("Lore_Note_")) {
            return true;
        }
        var data = item.getData();
        String[] families = data == null ? null : data.getRawTags().get("Family");
        if (families != null) {
            for (String family : families) {
                if (FAMILY.equals(family)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** The note ids a player has read (empty when none, or the component is not registered). World thread of the player. */
    @Nonnull
    public static Set<String> of(@Nonnull Ref<EntityStore> player) {
        ComponentType<EntityStore, MuseumNotesRead> type = componentType;
        if (type == null || !player.isValid()) {
            return Set.of();
        }
        MuseumNotesRead notes = player.getStore().getComponent(player, type);
        return notes == null ? Set.of() : notes.read();
    }

    /**
     * World thread of the player. Remembers one note as read. Returns true when it was new. Used by {@link Reading}
     * and by the check (which reads a real note block through the same press).
     */
    public static boolean remember(@Nonnull Ref<EntityStore> player, @Nonnull String noteId, @Nullable CommandBuffer<EntityStore> buffer) {
        ComponentType<EntityStore, MuseumNotesRead> type = componentType;
        if (type == null || !player.isValid()) {
            return false;
        }
        Store<EntityStore> store = player.getStore();
        MuseumNotesRead now = buffer != null ? buffer.getComponent(player, type) : store.getComponent(player, type);
        if (now != null && now.read.contains(noteId)) {
            return false;
        }
        MuseumNotesRead next = now == null ? new MuseumNotesRead() : new MuseumNotesRead(now.read);
        next.read.add(noteId);
        if (buffer != null) {
            buffer.putComponent(player, type, next);
        } else {
            store.putComponent(player, type, next);
        }
        return true;
    }

    /** Hears every Use of a block by a player; a lore note read is remembered. */
    public static final class Reading extends EntityEventSystem<EntityStore, UseBlockEvent.Post> {
        public Reading() {
            super(UseBlockEvent.Post.class);
        }

        @Nonnull
        @Override
        public Query<EntityStore> getQuery() {
            return Player.getComponentType();
        }

        @Override
        public void handle(
            int index,
            @Nonnull ArchetypeChunk<EntityStore> chunk,
            @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> buffer,
            @Nonnull UseBlockEvent.Post event
        ) {
            if (event.getInteractionType() != InteractionType.Use) {
                return;
            }
            BlockType block = event.getBlockType();
            Item item = block == null ? null : block.getItem();
            if (!isNote(item)) {
                return;
            }
            Ref<EntityStore> player = chunk.getReferenceTo(index);
            if (remember(player, item.getId(), buffer)) {
                LOG.atInfo().log("Museum: a player read the note %s; it can be lodged in the Reading Room", item.getId());
            }
        }
    }
}
