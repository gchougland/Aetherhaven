package com.hexvane.aetherhaven.lockpick;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentRegistryProxy;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** A player's own copy of their lockpicking experience, kept in or out of a town; the town record keeps one too. */
public final class LockpickPlayerSkill implements Component<EntityStore> {
    @Nonnull
    public static final BuilderCodec<LockpickPlayerSkill> CODEC =
        BuilderCodec.builder(LockpickPlayerSkill.class, LockpickPlayerSkill::new)
            .append(new KeyedCodec<>("Experience", Codec.INTEGER), (c, v) -> c.experience = v != null ? v : 0, c -> c.experience)
            .add()
            .append(new KeyedCodec<>("Opened", Codec.INTEGER), (c, v) -> c.opened = v != null ? v : 0, c -> c.opened)
            .add()
            .build();

    @Nullable
    private static volatile ComponentType<EntityStore, LockpickPlayerSkill> componentType;

    private int experience;
    private int opened;

    public LockpickPlayerSkill() {}

    public LockpickPlayerSkill(int experience, int opened) {
        this.experience = Math.max(0, experience);
        this.opened = Math.max(0, opened);
    }

    public static void register(@Nonnull ComponentRegistryProxy<EntityStore> registry) {
        componentType = registry.registerComponent(LockpickPlayerSkill.class, "AetherhavenLockpickSkill", CODEC);
    }

    /** Null while the Lockpicking pack is switched off. */
    @Nullable
    public static ComponentType<EntityStore, LockpickPlayerSkill> typeOrNull() {
        return componentType;
    }

    public int experience() {
        return Math.max(0, experience);
    }

    public int opened() {
        return Math.max(0, opened);
    }

    @Nonnull
    @Override
    public Component<EntityStore> clone() {
        return new LockpickPlayerSkill(experience, opened);
    }
}
