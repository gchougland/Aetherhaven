package com.hexvane.aetherhaven.post;

import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentRegistryProxy;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.block.BlockEntity;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Whose mailbox this is (design B.2): the member who placed it, kept on the block itself ("AetherhavenMailboxOwner"),
 * so it moves with the block and goes when the block is broken. Every Mailbox placed from now on carries the component
 * (its item declares it, with no owner) and the placer is written in at once ({@link MailboxFlags.Place}). A Mailbox
 * placed before has no component until its page is opened, and no owner until a member presses "Make this my mailbox".
 * A mailbox without an owner is a shared one: its flag shows that someone in its town has post.
 */
public final class MailboxOwner implements Component<ChunkStore> {
    public static final String MAILBOX_ID = "Aetherhaven_Mailbox";
    /** Flag up: an unread letter. */
    public static final String STATE_MAIL = "Mail";
    /** Flag up and a parcel on the shelf: something to take. */
    public static final String STATE_PARCEL = "Parcel";
    private static final String STATE_PREFIX = "*" + MAILBOX_ID + "_State_Definitions_";

    @Nonnull
    public static final BuilderCodec<MailboxOwner> CODEC = BuilderCodec.builder(MailboxOwner.class, MailboxOwner::new)
        .append(new KeyedCodec<>("Owner", Codec.STRING), (c, v) -> c.owner = v == null ? "" : v, c -> c.owner)
        .add()
        .build();

    @Nullable
    private static volatile ComponentType<ChunkStore, MailboxOwner> componentType;

    private String owner = "";

    public MailboxOwner() {}

    public MailboxOwner(@Nullable UUID owner) {
        this.owner = owner == null ? "" : owner.toString();
    }

    /** Called once from the mail feature's setup. */
    public static void register(@Nonnull ComponentRegistryProxy<ChunkStore> registry) {
        componentType = registry.registerComponent(MailboxOwner.class, "AetherhavenMailboxOwner", CODEC);
    }

    @Nonnull
    public static ComponentType<ChunkStore, MailboxOwner> getComponentType() {
        ComponentType<ChunkStore, MailboxOwner> type = componentType;
        if (type == null) {
            throw new IllegalStateException("MailboxOwner is not registered yet");
        }
        return type;
    }

    /** The owner, or null for a shared mailbox. */
    @Nullable
    public UUID owner() {
        if (owner == null || owner.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(owner);
        } catch (IllegalArgumentException damaged) {
            return null;
        }
    }

    @Nonnull
    @Override
    public Component<ChunkStore> clone() {
        MailboxOwner copy = new MailboxOwner();
        copy.owner = owner;
        return copy;
    }

    // ---------------------------------------------------------------------------------------------------------- blocks

    /** True for the Mailbox and its flag and parcel states. */
    public static boolean isMailboxId(@Nullable String blockId) {
        return blockId != null && (MAILBOX_ID.equals(blockId) || blockId.startsWith(STATE_PREFIX));
    }

    public static boolean isMailbox(@Nullable BlockType blockType) {
        return blockType != null && isMailboxId(blockType.getId());
    }

    /** The mailbox's base cell for any of its cells (a filler cell of its tall hitbox points back to it). */
    @Nonnull
    public static int[] baseOf(@Nonnull World world, int x, int y, int z) {
        int filler = ChunkSectionBlockUtil.filler(world, x, y, z);
        if (filler == FillerBlockUtil.NO_FILLER) {
            return new int[] {x, y, z};
        }
        return new int[] {x - FillerBlockUtil.unpackX(filler), y - FillerBlockUtil.unpackY(filler), z - FillerBlockUtil.unpackZ(filler)};
    }

    /** The component of the mailbox at a base cell, or null (not loaded, not a mailbox, no component yet). World thread. */
    @Nullable
    public static MailboxOwner at(@Nonnull World world, int x, int y, int z) {
        if (!isMailbox(ChunkSectionBlockUtil.blockType(world, x, y, z))) {
            return null;
        }
        Ref<ChunkStore> ref = ChunkSectionBlockUtil.blockEntityRefAt(world, x, y, z);
        return ref != null && ref.isValid() ? ref.getStore().getComponent(ref, getComponentType()) : null;
    }

    /**
     * Writes the owner of the mailbox at a base cell, creating its block entity for a mailbox placed before this
     * feature. World thread, outside a tick. Returns false when the cell is not a loaded mailbox.
     */
    public static boolean set(@Nonnull World world, int x, int y, int z, @Nullable UUID owner) {
        BlockType type = ChunkSectionBlockUtil.blockType(world, x, y, z);
        if (!isMailbox(type) || ChunkSectionBlockUtil.filler(world, x, y, z) != FillerBlockUtil.NO_FILLER) {
            return false;
        }
        Ref<ChunkStore> sectionRef = ChunkSectionBlockUtil.sectionRefAt(world, x, y, z);
        if (sectionRef == null || !sectionRef.isValid()) {
            return false;
        }
        Store<ChunkStore> store = sectionRef.getStore();
        BlockComponentSection section = store.getComponent(sectionRef, BlockComponentSection.getComponentType());
        BlockSection blocks = store.getComponent(sectionRef, BlockSection.getComponentType());
        if (section == null || blocks == null) {
            return false;
        }
        int index = ChunkUtil.indexBlock(x, y, z);
        MailboxOwner value = new MailboxOwner(owner);
        Ref<ChunkStore> ref = section.getBlockReference(index);
        if (ref != null && ref.isValid()) {
            store.putComponent(ref, getComponentType(), value);
        } else {
            Holder<ChunkStore> parked = section.getBlockHolder(index);
            if (parked != null) {
                parked.putComponent(getComponentType(), value);
            } else {
                Holder<ChunkStore> template = type.getBlockEntity();
                if (template == null) {
                    return false;
                }
                Holder<ChunkStore> created = template.clone();
                created.putComponent(getComponentType(), value);
                BlockEntity.setBlockEntity(store, sectionRef, section, x, y, z, type, blocks.getRotationIndex(x, y, z), created);
            }
        }
        section.markBlockNeedsSaving(index);
        return true;
    }
}
