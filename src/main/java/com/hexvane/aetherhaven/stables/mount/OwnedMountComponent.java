package com.hexvane.aetherhaven.stables.mount;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentRegistryProxy;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** On an owned mount entity: whose it is, which type, and the generation it was spawned as. Saved with the entity. */
public final class OwnedMountComponent implements Component<EntityStore> {
    @Nonnull
    public static final BuilderCodec<OwnedMountComponent> CODEC = BuilderCodec
        .builder(OwnedMountComponent.class, OwnedMountComponent::new)
        .append(new KeyedCodec<>("Owner", Codec.STRING), (o, v) -> o.owner = v, o -> o.owner)
        .add()
        .append(new KeyedCodec<>("Type", Codec.STRING), (o, v) -> o.type = v, o -> o.type)
        .add()
        .append(new KeyedCodec<>("Generation", Codec.LONG), (o, v) -> o.generation = v == null ? 0L : v, o -> o.generation)
        .add()
        .append(new KeyedCodec<>("MountId", Codec.STRING), (o, v) -> o.mountId = v, o -> o.mountId)
        .add()
        .build();

    @Nullable
    private static volatile ComponentType<EntityStore, OwnedMountComponent> componentType;

    @Nullable
    private String owner;
    @Nullable
    private String type;
    private long generation;
    /** Which of the owner's mounts this is; missing on a horse spawned before riders could own several. */
    @Nullable
    private String mountId;
    /** The model last found to match the owner's design; not saved. Lets the check skip a model it has already seen. */
    @Nullable
    transient Object checkedModel;
    /** The design that model was checked against; a new design is checked again. Not saved. */
    @Nullable
    transient Object checkedDesign;

    public OwnedMountComponent() {}

    public OwnedMountComponent(@Nonnull UUID owner, @Nonnull String type, @Nonnull String mountId, long generation) {
        this.owner = owner.toString();
        this.type = type;
        this.mountId = mountId;
        this.generation = generation;
    }

    public static void register(@Nonnull ComponentRegistryProxy<EntityStore> registry) {
        componentType = registry.registerComponent(OwnedMountComponent.class, "AetherhavenOwnedMount", CODEC);
    }

    @Nonnull
    public static ComponentType<EntityStore, OwnedMountComponent> getComponentType() {
        ComponentType<EntityStore, OwnedMountComponent> type = componentType;
        if (type == null) {
            throw new IllegalStateException("OwnedMountComponent not registered");
        }
        return type;
    }

    @Nullable
    public UUID owner() {
        if (owner == null || owner.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(owner.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    @Nonnull
    public String type() {
        return type == null ? "" : type;
    }

    public long generation() {
        return generation;
    }

    /** Which of the owner's mounts this is: {@link OwnedMountRecord#LEGACY_ID} for a horse from before several were allowed. */
    @Nonnull
    public String mountId() {
        return mountId == null || mountId.isBlank() ? OwnedMountRecord.LEGACY_ID : mountId;
    }

    /** The record this entity belongs to, or null when that mount was sold (or the mark is incomplete). */
    @Nullable
    public OwnedMountRecord record() {
        UUID who = owner();
        return who == null || type().isEmpty() ? null : OwnedMountRegistry.byId(who, type(), mountId());
    }

    @Nonnull
    @Override
    public Component<EntityStore> clone() {
        OwnedMountComponent copy = new OwnedMountComponent();
        copy.owner = owner;
        copy.type = type;
        copy.generation = generation;
        copy.mountId = mountId;
        return copy;
    }
}
